package app.cineark.tv.feature.player

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 播放会话内复用的单个堆外 DirectByteBuffer 槽位，按流归属隔离字节统计（防下集预载污染当前集 HUD）。 */
internal class SessionDirectBufferSlot(val capacityBytes: Int) {
    private var buffer: ByteBuffer? = null
    private var inUse: Boolean = false
    private var disposed: Boolean = false
    private var ownerKey: String? = null

    @Volatile
    private var bufferedBytesCount: Int = 0

    val bufferedBytes: Int
        get() = bufferedBytesCount

    val isInUse: Boolean
        get() = synchronized(this) { inUse && !disposed }

    fun bufferedBytesForOwner(expectedOwnerKey: String?): Int = synchronized(this) {
        if (expectedOwnerKey == null || ownerKey == expectedOwnerKey) bufferedBytesCount else 0
    }

    fun isInUseByOwner(expectedOwnerKey: String?): Boolean = synchronized(this) {
        inUse && !disposed && (expectedOwnerKey == null || ownerKey == expectedOwnerKey)
    }

    internal fun updateBufferedBytes(bytes: Int) {
        bufferedBytesCount = bytes.coerceAtLeast(0)
    }

    fun borrow(ownerKey: String? = null): ByteBuffer? = synchronized(this) {
        if (disposed || inUse || capacityBytes <= 0) return null
        val existing = buffer ?: try {
            ByteBuffer.allocateDirect(capacityBytes).also { buffer = it }
        } catch (_: OutOfMemoryError) {
            return null
        }
        existing.clear()
        inUse = true
        this.ownerKey = ownerKey
        bufferedBytesCount = 0
        existing
    }

    fun release(buf: ByteBuffer) = synchronized(this) {
        if (buffer === buf) {
            inUse = false
            ownerKey = null
            bufferedBytesCount = 0
            if (disposed) {
                buffer = null
            }
        }
    }

    fun dispose() = synchronized(this) {
        disposed = true
        ownerKey = null
        bufferedBytesCount = 0
        if (!inUse) {
            buffer = null
        }
    }
}

private val NON_READAHEAD_EXTENSIONS = listOf(
    ".m3u8", ".mpd", ".srt", ".vtt", ".ass", ".ssa", ".sup", ".sub", ".xml",
)

internal fun shouldEnableReadAhead(
    scheme: String?,
    path: String?,
    length: Long,
    capacityBytes: Int,
): Boolean {
    if (capacityBytes <= 0) return false
    val lowerScheme = scheme?.lowercase() ?: return false
    if (lowerScheme != "http" && lowerScheme != "https") return false
    val lowerPath = path?.substringBefore('?')?.lowercase().orEmpty()
    if (NON_READAHEAD_EXTENSIONS.any { lowerPath.endsWith(it) }) return false
    if (length != C.LENGTH_UNSET.toLong() && length <= 512L * 1024L) return false
    return true
}

@OptIn(UnstableApi::class)
internal fun shouldEnableReadAhead(dataSpec: DataSpec, capacityBytes: Int): Boolean {
    val uri = dataSpec.uri
    return shouldEnableReadAhead(
        scheme = uri.scheme,
        path = uri.path ?: uri.toString(),
        length = dataSpec.length,
        capacityBytes = capacityBytes,
    )
}

internal const val READAHEAD_PROBE_INITIAL_CAP_BYTES: Int = 2 * 1024 * 1024
internal const val READAHEAD_PROBE_UNLOCK_BYTES: Long = 256L * 1024L
internal const val READAHEAD_CONSUMER_CACHE_BYTES: Int = 16 * 1024

internal fun computeReadAheadResumeFreeBytes(capacity: Int, chunkBytes: Int): Int {
    if (capacity <= 0) return 0
    val quarter = (capacity / 4).coerceAtLeast(1)
    val desired = maxOf(chunkBytes * 4, capacity / 8)
    return desired.coerceAtMost(2 * 1024 * 1024).coerceAtMost(quarter)
}

/**
 * 严格单连接、纯内存、有界背压堆外环形预读数据源：
 * - 与常规播放共用唯一一条 HTTP/TCP 连接，绝不并发拉流、绝不落盘；
 * - 满缓冲后按低水位阈值（256 KiB–2 MiB）批量唤醒回填，杜绝 4B–8KB 微小读抖动与频繁锁争用；
 * - `pos=0` 容器探测期先封顶 2 MiB，待消费者读满 256 KiB 稳态起播后瞬间放开全量预读；
 * - Seek 或关闭时立即取消活跃 OkHttp Call 毫秒级解阻塞并安全归还 DirectByteBuffer 槽位。
 */
@OptIn(UnstableApi::class)
internal class SingleStreamReadAheadDataSource(
    private val upstream: DataSource,
    private val bufferSlot: SessionDirectBufferSlot,
    private val chunkBytes: Int = 128 * 1024,
    private val onCancelUpstream: (() -> Unit)? = null,
) : DataSource {

    private var passThrough = true
    private var ringBuffer: ByteBuffer? = null
    private var readerThread: Thread? = null
    private var activeBufferReleased: AtomicBoolean? = null
    private val upstreamClosed = AtomicBoolean(false)

    private val lock = ReentrantLock()
    private val notEmpty = lock.newCondition()
    private val notFull = lock.newCondition()

    private var readPos = 0
    private var writePos = 0
    private var available = 0
    private var capacity = 0
    private var initialFillCap = 0
    private var totalConsumedBytes = 0L
    private var waitingForDrain = false
    private var waitingConsumers = 0
    @Volatile
    private var hasWaitingConsumer = false
    private var producerWaiting = false
    private var eof = false
    private var closed = false
    private var readerError: IOException? = null

    // 仅由单线程消费者（ExoPlayer:Loader 的 open()/read()）访问的 16 KiB 本地小块读缓存，
    // 消除 DefaultExtractorInput.readFully() 逐 1–8 字节读取 EBML/ID_CUES 时的百万次加锁与 JNI Memory.peekByteArray。
    private var consumerCache: ByteArray? = null
    private var consumerPos = 0
    private var consumerLimit = 0
    internal var ringBufferReadCount: Int = 0
        private set

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        consumerPos = 0
        consumerLimit = 0
        ringBufferReadCount = 0
        upstreamClosed.set(false)
        val openedLength = upstream.open(dataSpec)
        val eligible = shouldEnableReadAhead(dataSpec, bufferSlot.capacityBytes) &&
            (openedLength == C.LENGTH_UNSET.toLong() || openedLength > 512L * 1024L)
        if (!eligible) {
            passThrough = true
            return openedLength
        }
        val probeCap = if (dataSpec.position == 0L) READAHEAD_PROBE_INITIAL_CAP_BYTES else Int.MAX_VALUE
        return startReadAhead(
            openedLength = openedLength,
            initialCapBytes = probeCap,
            ownerKey = dataSpec.uri.toString(),
        )
    }

    /** 启动单连接堆外预读线程（独立抽离以便 JVM 单测直接覆盖并发 read/close、低水位回填与探测封顶）。 */
    internal fun startReadAhead(
        openedLength: Long,
        initialCapBytes: Int = Int.MAX_VALUE,
        ownerKey: String? = null,
    ): Long {
        consumerPos = 0
        consumerLimit = 0
        ringBufferReadCount = 0
        upstreamClosed.set(false)
        val buf = bufferSlot.borrow(ownerKey = ownerKey)
        if (buf == null) {
            passThrough = true
            return openedLength
        }
        if (consumerCache == null) {
            consumerCache = ByteArray(READAHEAD_CONSUMER_CACHE_BYTES)
        }
        val releasedFlag = AtomicBoolean(false)
        passThrough = false
        ringBuffer = buf
        activeBufferReleased = releasedFlag
        lock.withLock {
            readPos = 0
            writePos = 0
            available = 0
            capacity = buf.capacity()
            initialFillCap = initialCapBytes.coerceIn(1, capacity)
            totalConsumedBytes = 0L
            waitingForDrain = false
            waitingConsumers = 0
            hasWaitingConsumer = false
            producerWaiting = false
            eof = false
            closed = false
            readerError = null
            bufferSlot.updateBufferedBytes(0)
        }
        val thread = Thread({ pumpUpstream(buf, releasedFlag) }, "CineArk-ReadAhead").apply {
            isDaemon = true
            start()
        }
        readerThread = thread
        return openedLength
    }

    private fun currentEffectiveCapLocked(): Int =
        if (totalConsumedBytes >= READAHEAD_PROBE_UNLOCK_BYTES) capacity else initialFillCap

    private fun commitBatchLocked(buf: ByteBuffer, staging: ByteArray, length: Int) {
        if (length <= 0 || closed) return
        val firstPart = minOf(length, capacity - writePos)
        buf.position(writePos)
        buf.put(staging, 0, firstPart)
        val remaining = length - firstPart
        if (remaining > 0) {
            buf.position(0)
            buf.put(staging, firstPart, remaining)
        }
        writePos = (writePos + length) % capacity
        available += length
        bufferSlot.updateBufferedBytes(available)
        if (waitingConsumers > 0) {
            notEmpty.signalAll()
        }
    }

    private fun pumpUpstream(buf: ByteBuffer, releasedFlag: AtomicBoolean) {
        val staging = ByteArray(chunkBytes.coerceIn(8 * 1024, 256 * 1024))
        try {
            while (true) {
                var maxWritable = 0
                var consumerStarving = false
                var initialProbePhase = false
                lock.withLock {
                    while (!closed) {
                        val effectiveCap = currentEffectiveCapLocked()
                        val freeInCap = effectiveCap - available
                        if (freeInCap <= 0) {
                            waitingForDrain = true
                            producerWaiting = true
                            try {
                                notFull.await()
                            } finally {
                                producerWaiting = false
                            }
                            continue
                        }
                        val resumeFreeBytes = computeReadAheadResumeFreeBytes(effectiveCap, chunkBytes)
                        if (waitingForDrain && freeInCap < resumeFreeBytes && available > 0) {
                            producerWaiting = true
                            try {
                                notFull.await()
                            } finally {
                                producerWaiting = false
                            }
                            continue
                        }
                        waitingForDrain = false
                        break
                    }
                    if (closed) return
                    val effectiveCap = currentEffectiveCapLocked()
                    maxWritable = minOf(staging.size, (effectiveCap - available).coerceAtLeast(1))
                    consumerStarving = available == 0 || waitingConsumers > 0
                    initialProbePhase = totalConsumedBytes == 0L
                }

                // 在锁外将 Okio 8 KiB 小块合并攒满一批（64–128 KiB），将加锁/堆外拷贝/unpark 频率降低 8–16 倍；
                // 首包探测或慢网（消费等待且累计耗时 >= 4ms）立刻交付，保证零首帧延迟。
                val batchLimit = if (consumerStarving) minOf(maxWritable, 64 * 1024) else maxWritable
                var filled = 0
                var hitEof = false
                var pendingError: Throwable? = null
                var batchStartNs = if (consumerStarving && !initialProbePhase) System.nanoTime() else 0L
                try {
                    while (filled < batchLimit && !closed) {
                        val n = upstream.read(staging, filled, batchLimit - filled)
                        if (n == C.RESULT_END_OF_INPUT) {
                            hitEof = true
                            break
                        }
                        if (n <= 0) break
                        filled += n
                        if (initialProbePhase) break
                        if ((consumerStarving || hasWaitingConsumer) && filled < batchLimit) {
                            val nowNs = System.nanoTime()
                            if (batchStartNs == 0L) {
                                batchStartNs = nowNs
                            } else if (nowNs - batchStartNs >= 4_000_000L) {
                                break
                            }
                        }
                    }
                } catch (t: Throwable) {
                    pendingError = t
                }

                if (filled > 0 || hitEof) {
                    lock.withLock {
                        if (closed) return
                        if (filled > 0) {
                            commitBatchLocked(buf, staging, filled)
                        }
                        if (hitEof) {
                            eof = true
                            if (waitingConsumers > 0) {
                                notEmpty.signalAll()
                            }
                        }
                    }
                }
                if (pendingError != null) {
                    throw pendingError
                }
                if (hitEof) return
            }
        } catch (e: IOException) {
            lock.withLock {
                if (!closed) {
                    readerError = e
                    notEmpty.signalAll()
                }
            }
        } catch (_: InterruptedException) {
            lock.withLock {
                notEmpty.signalAll()
            }
        } catch (e: Throwable) {
            if (e is Error && e !is OutOfMemoryError && e !is AssertionError) {
                throw e
            }
            lock.withLock {
                if (!closed) {
                    readerError = IOException("Read-ahead failed: ${e.javaClass.simpleName}: ${e.message}", e)
                }
                notEmpty.signalAll()
            }
        } finally {
            val shouldRelease = lock.withLock {
                if (closed) {
                    notEmpty.signalAll()
                    true
                } else {
                    false
                }
            }
            if (shouldRelease && releasedFlag.compareAndSet(false, true)) {
                bufferSlot.release(buf)
            }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (passThrough) return upstream.read(buffer, offset, length)
        val buf = ringBuffer ?: return upstream.read(buffer, offset, length)
        val cached = consumerLimit - consumerPos
        if (cached > 0) {
            val cache = consumerCache!!
            if (length == 1) {
                buffer[offset] = cache[consumerPos++]
                return 1
            }
            val toCopy = minOf(length, cached)
            System.arraycopy(cache, consumerPos, buffer, offset, toCopy)
            consumerPos += toCopy
            return toCopy
        }
        // 大块读（>= 16 KiB，如视频帧）直读堆外环零多余拷贝；小块读（EBML 标签/Cue/帧头）批量回填 16 KiB 本地缓存。
        val cache = consumerCache
        if (cache == null || length >= cache.size) {
            return readFromRingBuffer(buf, buffer, offset, length)
        }
        val filled = readFromRingBuffer(buf, cache, 0, cache.size)
        if (filled <= 0) return filled
        if (length == 1) {
            buffer[offset] = cache[0]
            consumerPos = 1
            consumerLimit = filled
            return 1
        }
        val toCopy = minOf(length, filled)
        System.arraycopy(cache, 0, buffer, offset, toCopy)
        consumerPos = toCopy
        consumerLimit = filled
        return toCopy
    }

    private fun readFromRingBuffer(buf: ByteBuffer, dst: ByteArray, dstOffset: Int, maxLen: Int): Int {
        lock.withLock {
            while (available == 0 && !eof && readerError == null && !closed) {
                waitingConsumers++
                hasWaitingConsumer = true
                try {
                    notEmpty.await()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Read-ahead wait interrupted", e)
                } finally {
                    waitingConsumers--
                    hasWaitingConsumer = waitingConsumers > 0
                }
            }
            if (available > 0) {
                ringBufferReadCount++
                val prevConsumed = totalConsumedBytes
                val toRead = minOf(maxLen, available)
                val firstPart = minOf(toRead, capacity - readPos)
                buf.position(readPos)
                buf.get(dst, dstOffset, firstPart)
                val remaining = toRead - firstPart
                if (remaining > 0) {
                    buf.position(0)
                    buf.get(dst, dstOffset + firstPart, remaining)
                }
                readPos = (readPos + toRead) % capacity
                available -= toRead
                totalConsumedBytes += toRead.toLong()
                bufferSlot.updateBufferedBytes(available)
                if (producerWaiting) {
                    val probeJustUnlocked = prevConsumed < READAHEAD_PROBE_UNLOCK_BYTES &&
                        totalConsumedBytes >= READAHEAD_PROBE_UNLOCK_BYTES &&
                        initialFillCap < capacity
                    val effectiveCap = currentEffectiveCapLocked()
                    val freeInCap = effectiveCap - available
                    val resumeFreeBytes = computeReadAheadResumeFreeBytes(effectiveCap, chunkBytes)
                    if (probeJustUnlocked || !waitingForDrain || freeInCap >= resumeFreeBytes || available == 0) {
                        waitingForDrain = false
                        notFull.signalAll()
                    }
                }
                return toRead
            }
            readerError?.let { throw it }
            return C.RESULT_END_OF_INPUT
        }
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        if (passThrough) {
            if (upstreamClosed.compareAndSet(false, true)) {
                upstream.close()
            }
            return
        }
        val buf = ringBuffer
        val thread = readerThread
        val releasedFlag = activeBufferReleased
        val wasEof = lock.withLock {
            closed = true
            waitingForDrain = false
            bufferSlot.updateBufferedBytes(0)
            notFull.signalAll()
            notEmpty.signalAll()
            eof
        }
        if (!wasEof) {
            onCancelUpstream?.invoke()
        }
        thread?.interrupt()
        if (upstreamClosed.compareAndSet(false, true)) {
            runCatching { upstream.close() }
        }
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(1_500L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        if (buf != null && (thread == null || !thread.isAlive) && (releasedFlag?.compareAndSet(false, true) != false)) {
            bufferSlot.release(buf)
        }
        ringBuffer = null
        readerThread = null
        activeBufferReleased = null
        passThrough = true
    }
}


