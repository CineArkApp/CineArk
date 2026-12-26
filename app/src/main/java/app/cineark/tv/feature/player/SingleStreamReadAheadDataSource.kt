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
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.di.AppGraph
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
    private val chunkBytes: Int = 64 * 1024,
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
    private var eof = false
    private var closed = false
    private var readerError: IOException? = null

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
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
        upstreamClosed.set(false)
        val buf = bufferSlot.borrow(ownerKey = ownerKey)
        if (buf == null) {
            passThrough = true
            return openedLength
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

    private fun pumpUpstream(buf: ByteBuffer, releasedFlag: AtomicBoolean) {
        val staging = ByteArray(chunkBytes.coerceIn(8 * 1024, 256 * 1024))
        try {
            while (true) {
                val maxWritable = lock.withLock {
                    while (!closed) {
                        val effectiveCap = currentEffectiveCapLocked()
                        val freeInCap = effectiveCap - available
                        if (freeInCap <= 0) {
                            waitingForDrain = true
                            notFull.await()
                            continue
                        }
                        val resumeFreeBytes = computeReadAheadResumeFreeBytes(effectiveCap, chunkBytes)
                        if (waitingForDrain && freeInCap < resumeFreeBytes && available > 0) {
                            notFull.await()
                            continue
                        }
                        waitingForDrain = false
                        break
                    }
                    if (closed) return
                    val effectiveCap = currentEffectiveCapLocked()
                    minOf(staging.size, (effectiveCap - available).coerceAtLeast(1))
                }
                val n = upstream.read(staging, 0, maxWritable)
                if (n == C.RESULT_END_OF_INPUT) {
                    lock.withLock {
                        eof = true
                        notEmpty.signalAll()
                    }
                    return
                }
                if (n <= 0) continue
                lock.withLock {
                    if (closed) return
                    val firstPart = minOf(n, capacity - writePos)
                    buf.position(writePos)
                    buf.put(staging, 0, firstPart)
                    val remaining = n - firstPart
                    if (remaining > 0) {
                        buf.position(0)
                        buf.put(staging, firstPart, remaining)
                    }
                    writePos = (writePos + n) % capacity
                    available += n
                    bufferSlot.updateBufferedBytes(available)
                    notEmpty.signalAll()
                }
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
        lock.withLock {
            while (available == 0 && !eof && readerError == null && !closed) {
                try {
                    notEmpty.await()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Read-ahead wait interrupted", e)
                }
            }
            if (available > 0) {
                val prevConsumed = totalConsumedBytes
                val toRead = minOf(length, available)
                val firstPart = minOf(toRead, capacity - readPos)
                buf.position(readPos)
                buf.get(buffer, offset, firstPart)
                val remaining = toRead - firstPart
                if (remaining > 0) {
                    buf.position(0)
                    buf.get(buffer, offset + firstPart, remaining)
                }
                readPos = (readPos + toRead) % capacity
                available -= toRead
                totalConsumedBytes += toRead.toLong()
                bufferSlot.updateBufferedBytes(available)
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


