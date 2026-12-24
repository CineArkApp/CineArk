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
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.PlaySource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** 单次播放会话解析后的安全缓冲与堆外预读预算。 */
data class PlaybackBufferConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferMs: Int = 15_000,
    val targetBufferBytes: Int,
    val readAheadBytes: Int,
    val modeLabel: String,
)

internal fun queryLargeMemoryClassMb(context: Context): Int {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 256
    return am.largeMemoryClass.takeIf { it > 0 } ?: 256
}

internal fun queryTotalRamMb(context: Context): Long {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return if (info.totalMem > 0L) info.totalMem / (1024L * 1024L) else 0L
}

/**
 * 结合用户缓冲设置、片源码率与设备内存上限，计算安全的 Java Heap 缓冲与堆外 DirectByteBuffer 预读大小。
 * 保证纯内存、单连接、低内存电视防 OOM/LMK。
 */
internal fun resolvePlaybackBufferConfig(
    settings: AppSettingsStore.Settings,
    streamBitrateBps: Long?,
    largeMemoryClassMb: Int,
    totalRamMb: Long,
    isHls: Boolean = false,
): PlaybackBufferConfig {
    val safeHeapCapMb = (largeMemoryClassMb * 0.34f).toInt().coerceIn(28, 160)
    val safeOffHeapCapMb = when {
        totalRamMb in 1L..1600L -> 24
        totalRamMb in 1601L..2600L -> 48
        totalRamMb in 2601L..3600L -> 80
        totalRamMb <= 0L -> 64
        else -> 128
    }
    val highBitrate = streamBitrateBps != null && streamBitrateBps >= 25_000_000L
    val (durationSec, totalBudgetMb) = when (settings.playbackBufferMode) {
        "标准" -> 50 to 64
        "高码率大缓冲" -> 90 to 160
        "自定义" -> settings.customBufferDurationSec.coerceIn(15, 180) to settings.customBufferMemoryMb.coerceIn(32, 256)
        else -> if (highBitrate) 90 to 144 else 50 to 96
    }

    val maxBufferMs = durationSec * 1000
    val minBufferMs = (maxBufferMs * 0.45f).toInt().coerceIn(10_000, minOf(45_000, maxBufferMs))

    val (heapMb, offHeapMb) = if (!settings.readAheadEnabled || isHls || totalBudgetMb <= 32) {
        totalBudgetMb.coerceIn(24, safeHeapCapMb) to 0
    } else {
        val desiredOffHeapMb = (totalBudgetMb * 0.45f).toInt().coerceIn(16, safeOffHeapCapMb)
        val clampedHeapMb = (totalBudgetMb - desiredOffHeapMb).coerceIn(24, safeHeapCapMb)
        val rawOffHeapMb = (totalBudgetMb - clampedHeapMb).coerceIn(0, safeOffHeapCapMb)
        clampedHeapMb to if (rawOffHeapMb < 8) 0 else rawOffHeapMb
    }

    // 有堆外单连接预读托底时可适当收紧起播/恢复阈值，提升起播与 Seek 响应速度。
    val bufferForPlaybackMs = when {
        offHeapMb > 0 && highBitrate -> 1_500
        offHeapMb > 0 -> 1_000
        highBitrate -> 2_000
        else -> 1_250
    }
    val bufferForPlaybackAfterRebufferMs = when {
        highBitrate -> 4_000
        durationSec >= 90 -> 3_500
        else -> 2_500
    }.coerceAtMost(minBufferMs)
    // 低内存电视动态缩减回看缓冲，把宝贵堆空间留给前向缓冲。
    val backBufferMs = when {
        (totalRamMb in 1L..1600L) || heapMb <= 32 -> 6_000
        (totalRamMb in 1601L..2600L) || heapMb <= 48 -> 10_000
        else -> 15_000
    }

    return PlaybackBufferConfig(
        minBufferMs = minBufferMs,
        maxBufferMs = maxBufferMs,
        bufferForPlaybackMs = bufferForPlaybackMs,
        bufferForPlaybackAfterRebufferMs = bufferForPlaybackAfterRebufferMs,
        backBufferMs = backBufferMs,
        targetBufferBytes = heapMb * 1024 * 1024,
        readAheadBytes = offHeapMb * 1024 * 1024,
        modeLabel = settings.playbackBufferMode,
    )
}

/** 若 `requiredHttpHeaders` 指定了 `User-Agent`（忽略大小写），优先覆盖默认 CineArk UA。 */
internal fun resolveEffectiveUserAgent(requiredHttpHeaders: Map<String, String>): String {
    val sanitized = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(requiredHttpHeaders)
    return sanitized.entries
        .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
        ?.value
        ?: "CineArk/${BuildConfig.VERSION_NAME}"
}

/** 派生专用于流媒体播放的 OkHttpClient：共享连接池与调度器、固定 HTTP/1.1 规避 TUN/反代 RST_STREAM 断流，并在同源补鉴权/跨域 302 剥离 Emby 认证头，同时透传 `.strm` 的 RequiredHttpHeaders。 */
internal fun createStreamingHttpClient(
    baseClient: OkHttpClient,
    primaryHost: String?,
    primaryHostHeaders: Map<String, String> = emptyMap(),
    requiredHttpHeaders: Map<String, String> = emptyMap(),
    activePlayback: Boolean = false,
): OkHttpClient {
    val sanitizedRequiredHeaders = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(requiredHttpHeaders)
    return baseClient.newBuilder()
        // 正在播放的媒体分段不应被海报或目录的请求冷却打断。
        .apply { if (activePlayback) interceptors().removeAll { it is app.cineark.tv.core.data.net.RequestBackoff } }
        .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .addNetworkInterceptor { chain ->
            val req = chain.request()
            val isPrimaryHost = primaryHost != null && req.url.host.equals(primaryHost, ignoreCase = true)
            val shouldAttachPrimary = isPrimaryHost && primaryHostHeaders.isNotEmpty()
            val shouldStripServerAuth = !isPrimaryHost && primaryHost != null && (
                req.header("Authorization") != null ||
                    req.header("X-Emby-Token") != null ||
                    req.header("X-Emby-Authorization") != null
                )
            val finalReq = if (shouldAttachPrimary || shouldStripServerAuth || sanitizedRequiredHeaders.isNotEmpty()) {
                req.newBuilder().apply {
                    if (shouldAttachPrimary) {
                        primaryHostHeaders.forEach { (k, v) ->
                            val cleanKey = k.trim()
                            val cleanValue = v.trim()
                            if (MediaBrowserApiClient.isSafeHeaderName(cleanKey) &&
                                MediaBrowserApiClient.isSafeHeaderValue(cleanValue) &&
                                req.header(cleanKey) == null
                            ) {
                                header(cleanKey, cleanValue)
                            }
                        }
                    } else if (shouldStripServerAuth) {
                        removeHeader("Authorization")
                        removeHeader("X-Emby-Token")
                        removeHeader("X-Emby-Authorization")
                    }
                    sanitizedRequiredHeaders.forEach { (k, v) ->
                        header(k, v)
                    }
                }.build()
            } else {
                req
            }
            chain.proceed(finalReq)
        }
        .build()
}

/** 4 桶 × 1 秒滑动窗口实时下行速率统计（供左上角播放信息 HUD 展示）。 */
@OptIn(UnstableApi::class)
internal class RealtimeBandwidthMeter(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
) : TransferListener {
    private val bucketSeconds = LongArray(4)
    private val bucketBytes = LongArray(4)
    private var lastTransferMs: Long = 0L

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork || bytesTransferred <= 0) return
        val now = clockMs()
        val sec = now / 1000L
        val idx = (sec and 3L).toInt()
        synchronized(this) {
            if (bucketSeconds[idx] != sec) {
                bucketSeconds[idx] = sec
                bucketBytes[idx] = 0L
            }
            bucketBytes[idx] += bytesTransferred.toLong()
            lastTransferMs = now
        }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    fun currentBytesPerSec(nowMs: Long = clockMs()): Long {
        val curSec = nowMs / 1000L
        synchronized(this) {
            if (lastTransferMs == 0L || nowMs - lastTransferMs > 2_500L) return 0L
            var total = 0L
            var activeBuckets = 0
            for (i in 0..3) {
                val age = curSec - bucketSeconds[i]
                if (age in 0L..2L && bucketBytes[i] > 0L) {
                    total += bucketBytes[i]
                    activeBuckets++
                }
            }
            return if (activeBuckets == 0) 0L else total / activeBuckets.toLong()
        }
    }
}

/** 格式化 HUD 中的缓冲时长、实时下载速率与堆外预读占用。 */
internal fun formatBufferHudText(
    bufferedAheadMs: Long,
    downloadBytesPerSec: Long,
    readAheadMb: Int,
): String {
    val bufferedSec = (bufferedAheadMs.coerceAtLeast(0L) / 1000L)
    val speedText = when {
        downloadBytesPerSec >= 1024L * 1024L -> "%.1f MB/s".format(downloadBytesPerSec / (1024.0 * 1024.0))
        downloadBytesPerSec >= 1024L -> "%d KB/s".format(downloadBytesPerSec / 1024L)
        else -> "空闲"
    }
    return buildString {
        append("已缓冲 ${bufferedSec}s · $speedText")
        if (readAheadMb > 0) append(" · 堆外预读 ${readAheadMb}M")
    }
}

/** 针对流媒体网络抖动的温和退避重试策略；永久鉴权/失效错误立即失败，避免干等。 */
@OptIn(UnstableApi::class)
internal class ResilientLoadErrorHandlingPolicy(
    private val maxRetries: Int = 6,
) : DefaultLoadErrorHandlingPolicy(maxRetries) {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val code = (loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return resolveRetryDelayMs(code, loadErrorInfo.errorCount, maxRetries)
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = maxRetries

    companion object {
        private val PERMANENT_HTTP_CODES = setOf(401, 403, 404, 410)

        internal fun resolveRetryDelayMs(
            responseCode: Int?,
            errorCount: Int,
            maxRetries: Int = 6,
        ): Long {
            if (responseCode != null && responseCode in PERMANENT_HTTP_CODES) {
                return C.TIME_UNSET
            }
            if (errorCount > maxRetries) {
                return C.TIME_UNSET
            }
            val shift = (errorCount - 1).coerceIn(0, 3)
            return (1_000L * (1L shl shift)).coerceAtMost(8_000L)
        }
    }
}

/** 会话级纯内存 302 重定向 URL 复用数据源：Seek 时直连 CDN，签名过期时自动回退原地址重解析。 */
@OptIn(UnstableApi::class)
internal class SessionRedirectDataSource(
    private val upstream: DataSource,
    private val redirectCache: ConcurrentHashMap<String, Uri>,
) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val key = dataSpec.uri.toString()
        val cached = redirectCache[key]
        if (cached != null) {
            try {
                return upstream.open(dataSpec.withUri(cached))
            } catch (_: Exception) {
                redirectCache.remove(key, cached)
                runCatching { upstream.close() }
            }
        }
        val len = upstream.open(dataSpec)
        val resolved = upstream.uri
        if (resolved != null && resolved != dataSpec.uri && isHttpScheme(resolved.scheme)) {
            redirectCache[key] = resolved
        }
        return len
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        upstream.close()
    }

    private fun isHttpScheme(scheme: String?): Boolean =
        scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)
}

/** 播放会话内复用的单个堆外 DirectByteBuffer 槽位，避免 Seek 频繁申请/释放大块原生内存。 */
internal class SessionDirectBufferSlot(val capacityBytes: Int) {
    private var buffer: ByteBuffer? = null
    private var inUse: Boolean = false
    private var disposed: Boolean = false

    fun borrow(): ByteBuffer? = synchronized(this) {
        if (disposed || inUse || capacityBytes <= 0) return null
        val existing = buffer ?: try {
            ByteBuffer.allocateDirect(capacityBytes).also { buffer = it }
        } catch (_: OutOfMemoryError) {
            return null
        }
        existing.clear()
        inUse = true
        existing
    }

    fun release(buf: ByteBuffer) = synchronized(this) {
        if (buffer === buf) {
            inUse = false
            if (disposed) {
                buffer = null
            }
        }
    }

    fun dispose() = synchronized(this) {
        disposed = true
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

/**
 * 严格单连接、纯内存、有界背压堆外环形预读数据源：
 * - 与常规播放共用唯一一条 HTTP/TCP 连接，绝不并发拉流、绝不落盘；
 * - 环形缓冲填满即阻塞读线程（利用 TCP 滑动窗口自然降速），绝不触发整片下载；
 * - Seek 或关闭时立即取消并安全归还缓冲槽位，避免任何 use-after-release。
 */
@OptIn(UnstableApi::class)
internal class SingleStreamReadAheadDataSource(
    private val upstream: DataSource,
    private val bufferSlot: SessionDirectBufferSlot,
    private val chunkBytes: Int = 64 * 1024,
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
        return startReadAhead(openedLength)
    }

    /** 启动单连接堆外预读线程（独立抽离以便 JVM 单测直接覆盖并发 read/close 竞态）。 */
    internal fun startReadAhead(openedLength: Long): Long {
        upstreamClosed.set(false)
        val buf = bufferSlot.borrow()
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
            eof = false
            closed = false
            readerError = null
        }
        val thread = Thread({ pumpUpstream(buf, releasedFlag) }, "CineArk-ReadAhead").apply {
            isDaemon = true
            start()
        }
        readerThread = thread
        return openedLength
    }

    private fun pumpUpstream(buf: ByteBuffer, releasedFlag: AtomicBoolean) {
        val staging = ByteArray(chunkBytes.coerceIn(8 * 1024, 256 * 1024))
        try {
            while (true) {
                val maxWritable = lock.withLock {
                    while (!closed && available >= capacity) {
                        notFull.await()
                    }
                    if (closed) return
                    minOf(staging.size, capacity - available)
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
                notFull.signalAll()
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
        lock.withLock {
            closed = true
            notFull.signalAll()
            notEmpty.signalAll()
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

@OptIn(UnstableApi::class)
internal fun buildBufferingDataSourceFactory(
    streamingClient: OkHttpClient,
    bandwidthMeter: RealtimeBandwidthMeter,
    redirectCache: ConcurrentHashMap<String, Uri>,
    bufferSlot: SessionDirectBufferSlot?,
    requiredHttpHeaders: Map<String, String> = emptyMap(),
): DataSource.Factory {
    val okHttpFactory = OkHttpDataSource.Factory(streamingClient)
        .setUserAgent(resolveEffectiveUserAgent(requiredHttpHeaders))
        .setTransferListener(bandwidthMeter)
    return DataSource.Factory {
        val withRedirect = SessionRedirectDataSource(okHttpFactory.createDataSource(), redirectCache)
        if (bufferSlot != null && bufferSlot.capacityBytes > 0) {
            SingleStreamReadAheadDataSource(withRedirect, bufferSlot)
        } else {
            withRedirect
        }
    }
}

internal const val DEFAULT_MIN_FREE_HEAP_BYTES: Long = 64L * 1024L * 1024L
internal const val HEAP_GUARD_MIN_BUFFERED_US: Long = 10_000_000L
internal const val NEXT_EPISODE_PRELOAD_TARGET_US: Long = 30_000_000L

/** 查询当前进程实时剩余可用 JVM 堆字节数（maxMemory - usedMemory）。 */
internal fun queryRemainingJvmHeapBytes(): Long {
    val rt = Runtime.getRuntime()
    val used = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    return (rt.maxMemory() - used).coerceAtLeast(0L)
}

/** 纯函数：当已缓冲不少于 10s 且实时剩余堆低于 64MB 安全红线时暂停继续拉流，防止低内存设备 OOM。 */
internal fun shouldAllowBufferedLoadByHeap(
    bufferedDurationUs: Long,
    freeHeapBytes: Long,
    minBufferedUs: Long = HEAP_GUARD_MIN_BUFFERED_US,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
): Boolean {
    if (bufferedDurationUs < minBufferedUs) return true
    return freeHeapBytes >= minFreeHeapBytes
}

/** 纯函数：下一集预加载必须同时满足堆预算未超限且剩余可用 JVM 堆不低于安全红线。 */
internal fun shouldAllowPreloadByBudgetAndHeap(
    allocatedBytes: Int,
    targetBufferBytes: Int,
    freeHeapBytes: Long,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
): Boolean = (targetBufferBytes <= 0 || allocatedBytes < targetBufferBytes) &&
    freeHeapBytes >= minFreeHeapBytes

/** 判断当前播放进度是否达到触发下一集无缝预加载的条件（达到触发百分比，或当前集缓冲已至文件尾且进度 ≥ 70%）。 */
internal fun shouldTriggerNextEpisodePreload(
    positionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    triggerPercent: Int,
): Boolean {
    if (durationMs < 60_000L || positionMs <= 0L) return false
    val progressPct = (positionMs * 100.0) / durationMs.toDouble()
    val clampedTrigger = triggerPercent.coerceIn(75, 95)
    if (progressPct >= clampedTrigger) return true
    val reachedTailEof = bufferedPositionMs >= (durationMs - 2_000L) && progressPct >= 70.0
    return reachedTailEof
}

internal fun isHlsPlaySource(source: PlaySource): Boolean =
    source.container.equals("ts", ignoreCase = true) ||
        source.container.equals("m3u8", ignoreCase = true) ||
        source.streamUrl.contains(".m3u8", ignoreCase = true)

internal fun isSourceAssLikely(
    externalSubtitles: List<ExternalSubtitle>,
    isAssActive: Boolean = false,
    hasAssTrack: Boolean = false,
): Boolean = isAssActive || hasAssTrack || externalSubtitles.any {
    it.codec.equals("ass", ignoreCase = true) || it.codec.equals("ssa", ignoreCase = true)
}

/**
 * 判定两集之间能否安全复用同一个 ExoPlayer 进行原生 Playlist 下一集预加载：
 * - 任一集涉及 ASS/SSA 特效字幕时保守回退标准重载，避免 libass 跨 MediaItem 残留状态；
 * - 仅限直连流且同源主机、请求头与透传头一致时复用，其余情况静默回退常规切集。
 */
internal fun canReusePlayerForPreloadedNextEpisode(
    currentSource: PlaySource,
    nextSource: PlaySource,
    currentAssLikely: Boolean,
    nextAssLikely: Boolean,
): Boolean {
    if (currentAssLikely || nextAssLikely) return false
    if (isHlsPlaySource(currentSource) || isHlsPlaySource(nextSource)) return false
    val curHost = currentSource.streamUrl.toHttpUrlOrNull()?.host?.takeIf { it.isNotBlank() }
        ?: return false
    val nextHost = nextSource.streamUrl.toHttpUrlOrNull()?.host?.takeIf { it.isNotBlank() }
        ?: return false
    if (!curHost.equals(nextHost, ignoreCase = true)) return false
    if (currentSource.requestHeaders != nextSource.requestHeaders) return false
    val curReq = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(currentSource.requiredHttpHeaders)
    val nextReq = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(nextSource.requiredHttpHeaders)
    return curReq == nextReq
}

/**
 * 带 JVM 实时剩余堆 64 MB 熔断保护的自适应 LoadControl：
 * - 已缓冲 ≥ 10s 且剩余可用堆 < 64 MB 时立刻停拉，避免海报/字幕/图片解码与大缓冲叠加触发 OOM；
 * - 下一集 Playlist 预加载共享同一套内存上限与剩余堆红线，不与当前集争抢关键内存。
 */
@OptIn(UnstableApi::class)
internal class HeapGuardedLoadControl(
    private val delegate: DefaultLoadControl,
    private val targetBufferBytes: Int,
    private val minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
    private val minBufferedUsForGuard: Long = HEAP_GUARD_MIN_BUFFERED_US,
    private val freeHeapBytesProvider: () -> Long = ::queryRemainingJvmHeapBytes,
) : LoadControl {

    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (!delegate.shouldContinueLoading(parameters)) return false
        return shouldAllowBufferedLoadByHeap(
            bufferedDurationUs = parameters.bufferedDurationUs,
            freeHeapBytes = freeHeapBytesProvider(),
            minBufferedUs = minBufferedUsForGuard,
            minFreeHeapBytes = minFreeHeapBytes,
        )
    }

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean {
        if (!delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)) {
            return false
        }
        val allocatedBytes = runCatching { delegate.getAllocator(playerId).totalBytesAllocated }.getOrDefault(0)
        return shouldAllowPreloadByBudgetAndHeap(
            allocatedBytes = allocatedBytes,
            targetBufferBytes = targetBufferBytes,
            freeHeapBytes = freeHeapBytesProvider(),
            minFreeHeapBytes = minFreeHeapBytes,
        )
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldStartPlayback(parameters)
}

@OptIn(UnstableApi::class)
internal fun buildAdaptiveLoadControl(
    config: PlaybackBufferConfig,
    freeHeapBytesProvider: () -> Long = ::queryRemainingJvmHeapBytes,
): LoadControl {
    val delegate = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            config.minBufferMs,
            config.maxBufferMs,
            config.bufferForPlaybackMs,
            config.bufferForPlaybackAfterRebufferMs,
        )
        .setTargetBufferBytes(config.targetBufferBytes)
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(config.backBufferMs, true)
        .build()
    return HeapGuardedLoadControl(
        delegate = delegate,
        targetBufferBytes = config.targetBufferBytes,
        freeHeapBytesProvider = freeHeapBytesProvider,
    )
}
