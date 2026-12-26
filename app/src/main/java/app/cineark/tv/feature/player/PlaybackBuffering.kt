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

/** 单次播放会话解析后的安全缓冲与堆外预读预算。 */
data class PlaybackBufferConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferMs: Int = 6_000,
    val targetBufferBytes: Int,
    val readAheadBytes: Int,
    val modeLabel: String,
    val streamBitrateBps: Long? = null,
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
    val unknownBitrate = streamBitrateBps == null
    val (durationSec, totalBudgetMb) = when (settings.playbackBufferMode) {
        "标准" -> 50 to 64
        "高码率大缓冲" -> 90 to 160
        "自定义" -> settings.customBufferDurationSec.coerceIn(15, 180) to settings.customBufferMemoryMb.coerceIn(32, 256)
        else -> when {
            highBitrate -> 90 to 144
            // .strm / 302 远端直链常缺少码率元数据，自动模式按高码率兜底预留充足前向缓冲（受设备安全上限兜底）。
            unknownBitrate -> 75 to 128
            else -> 50 to 96
        }
    }

    val maxBufferMs = durationSec * 1000
    val minBufferMs = (maxBufferMs * 0.45f).toInt().coerceIn(10_000, minOf(45_000, maxBufferMs))

    val (heapMb, offHeapMb) = if (!settings.readAheadEnabled || isHls || totalBudgetMb <= 32) {
        totalBudgetMb.coerceIn(24, safeHeapCapMb) to 0
    } else {
        val desiredOffHeapMb = (totalBudgetMb * 0.40f).toInt().coerceIn(16, safeOffHeapCapMb)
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
    // 精简回看缓冲（3–6s），避免 4K 高码率下 retainBackBufferFromKeyframe 吞噬掉 targetBufferBytes 饿死前向缓冲。
    val backBufferMs = when {
        (totalRamMb in 1L..1600L) || heapMb <= 32 -> 3_000
        (totalRamMb in 1601L..2600L) || heapMb <= 48 -> 4_000
        else -> 6_000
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
        streamBitrateBps = streamBitrateBps,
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

private val SERVER_STREAM_AUTH_HEADERS = listOf(
    "Authorization",
    "X-Emby-Token",
    "X-Emby-Authorization",
    "X-Emby-Client",
    "X-Emby-Device-Name",
    "X-Emby-Device-Id",
    "X-Emby-Client-Version",
)

/** 派生专用于流媒体播放的 OkHttpClient：默认复用全局流媒体专用 Dispatcher 与 ConnectionPool（与 API/图片队列隔离，同时供预取/播放/预告片复用暖连接且零线程泄漏），固定 HTTP/1.1 规避 TUN/反代 RST_STREAM 断流，并在同源补鉴权/跨域 302 剥离 Emby 认证头，同时透传 `.strm` 的 RequiredHttpHeaders。 */
internal fun createStreamingHttpClient(
    baseClient: OkHttpClient,
    primaryUrl: String?,
    primaryHostHeaders: Map<String, String> = emptyMap(),
    requiredHttpHeaders: Map<String, String> = emptyMap(),
    activePlayback: Boolean = false,
    streamingDispatcher: Dispatcher = AppGraph.sharedStreamingDispatcher,
    streamingConnectionPool: ConnectionPool = AppGraph.sharedStreamingConnectionPool,
): OkHttpClient {
    val primary = primaryUrl?.toHttpUrlOrNull()
    val sanitizedRequiredHeaders = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(requiredHttpHeaders)
    return baseClient.newBuilder()
        .dispatcher(streamingDispatcher)
        .connectionPool(streamingConnectionPool)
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
            if (!MediaBrowserApiClient.allowsOriginalMediaRequest(req.url)) {
                throw IOException("已拒绝服务器转码或动态封装地址")
            }
            val sameOrigin = primary != null && primary.scheme == req.url.scheme &&
                primary.host == req.url.host && primary.port == req.url.port
            val finalReq = req.newBuilder().apply {
                if (sameOrigin) {
                    primaryHostHeaders.forEach { (k, v) ->
                        if (MediaBrowserApiClient.isSafeHeaderName(k.trim()) &&
                            MediaBrowserApiClient.isSafeHeaderValue(v.trim()) && req.header(k.trim()) == null
                        ) header(k.trim(), v.trim())
                    }
                    sanitizedRequiredHeaders.forEach { (k, v) -> header(k, v) }
                } else {
                    // 包括预热请求携带的自定义头。跨源只保留无凭据的通用协商头。
                    (SERVER_STREAM_AUTH_HEADERS + primaryHostHeaders.keys + sanitizedRequiredHeaders.keys +
                        listOf("Cookie", "Cookie2", "Proxy-Authorization", "Referer", "Origin")).forEach {
                        removeHeader(it.trim())
                    }
                    sanitizedRequiredHeaders.forEach { (k, v) ->
                        if (k.lowercase() in setOf("user-agent", "accept", "accept-language")) header(k, v)
                    }
                }
            }.build()
            val response = chain.proceed(finalReq)
            if (response.isRedirect && req.url.isHttps) {
                val next = response.header("Location")?.let { req.url.resolve(it) }
                if (next != null && !next.isHttps) {
                    response.close()
                    throw IOException("拒绝不安全的播放重定向")
                }
            }
            response
        }
        .build()
}

/** 按精确毫秒跨度统计的 4 桶滑动窗口实时下行速率表（规避整秒边界与起播首秒 33%–95% 偏低失真）。 */
@OptIn(UnstableApi::class)
internal class RealtimeBandwidthMeter(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
) : TransferListener {
    private val bucketSeconds = LongArray(4) { Long.MIN_VALUE }
    private val bucketBytes = LongArray(4)
    private var burstStartMs: Long = 0L
    private var lastTransferMs: Long = 0L

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork || bytesTransferred <= 0) return
        recordTransfer(bytesTransferred)
    }

    internal fun recordTransfer(bytesTransferred: Int, nowMs: Long = clockMs()) {
        if (bytesTransferred <= 0) return
        val sec = nowMs / 1000L
        val idx = (sec and 3L).toInt()
        synchronized(this) {
            if (lastTransferMs == 0L || nowMs - lastTransferMs > IDLE_CUTOFF_MS) {
                burstStartMs = nowMs
                for (i in 0..3) {
                    bucketSeconds[i] = Long.MIN_VALUE
                    bucketBytes[i] = 0L
                }
            }
            if (bucketSeconds[idx] != sec) {
                bucketSeconds[idx] = sec
                bucketBytes[idx] = 0L
            }
            bucketBytes[idx] += bytesTransferred.toLong()
            lastTransferMs = nowMs
        }
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}

    fun currentBytesPerSec(nowMs: Long = clockMs()): Long {
        val curSec = nowMs / 1000L
        synchronized(this) {
            if (lastTransferMs == 0L || nowMs - lastTransferMs > IDLE_CUTOFF_MS) return 0L
            var total = 0L
            var oldestActiveSec = Long.MAX_VALUE
            for (i in 0..3) {
                val bSec = bucketSeconds[i]
                if (bSec == Long.MIN_VALUE) continue
                val age = curSec - bSec
                if (age in 0L..2L && bucketBytes[i] > 0L) {
                    total += bucketBytes[i]
                    if (bSec < oldestActiveSec) oldestActiveSec = bSec
                }
            }
            // 与 IDLE_CUTOFF_MS (2.5s) 对齐：若最后一次传输落在 10.999s 而在 13.000s 查询（仅过去 2.001s，age==3），回退读取 age==3 桶避免提前归零。
            if (total <= 0L) {
                for (i in 0..3) {
                    val bSec = bucketSeconds[i]
                    if (bSec != Long.MIN_VALUE && (curSec - bSec) == 3L && bucketBytes[i] > 0L) {
                        total += bucketBytes[i]
                        oldestActiveSec = bSec
                        break
                    }
                }
            }
            if (total <= 0L || oldestActiveSec == Long.MAX_VALUE) return 0L
            val minFloorSec = minOf(curSec - 2L, oldestActiveSec)
            val windowFloorMs = maxOf(minFloorSec * 1000L, oldestActiveSec * 1000L, burstStartMs)
            val elapsedMs = (nowMs - windowFloorMs).coerceAtLeast(MIN_WINDOW_MS)
            return (total * 1000L) / elapsedMs
        }
    }

    companion object {
        private const val IDLE_CUTOFF_MS = 2_500L
        private const val MIN_WINDOW_MS = 100L
    }
}

/** 根据已选音视频轨计算用于 HUD 预读换算的合并码率；存在视频轨但视频码率未知时返回 null（绝不用纯音频码率虚报 10×–30× 缓冲时长）。 */
internal fun resolveDetectedCombinedBitrateBps(
    hasVideoTrack: Boolean,
    videoBitrate: Int,
    audioBitrate: Int,
): Long? {
    val vBps = videoBitrate.takeIf { it > 0 }?.toLong()
    val aBps = audioBitrate.takeIf { it > 0 }?.toLong()
    return if (hasVideoTrack) {
        vBps?.let { it + (aBps ?: 0L) }
    } else {
        aBps
    }
}

/** 将堆外预读环形缓冲中的已缓存字节换算为额外前向缓冲时长（ms），用于在 HUD 中真实反映总前向缓冲。 */
internal fun estimateReadAheadBufferedMs(
    readAheadBufferedBytes: Int,
    streamBitrateBps: Long?,
): Long {
    if (readAheadBufferedBytes <= 0) return 0L
    val effectiveBps = streamBitrateBps?.takeIf { it > 0L } ?: 16_000_000L
    val bytesPerSec = (effectiveBps / 8L).coerceAtLeast(128L * 1024L)
    return ((readAheadBufferedBytes.toLong() * 1000L) / bytesPerSec).coerceAtMost(600_000L)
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

/** 检测到 302 边缘节点持续低吞吐时主动抛出的可重试异常，驱动 ExoPlayer 原地重连并重新解析 302。 */
internal class SlowRedirectStreamException(message: String) : IOException(message)

/** 针对流媒体网络抖动的温和退避重试策略；永久鉴权/失效错误立即失败，慢 302 节点切换快速重连。 */
@OptIn(UnstableApi::class)
internal class ResilientLoadErrorHandlingPolicy(
    private val maxRetries: Int = 6,
) : DefaultLoadErrorHandlingPolicy(maxRetries) {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val ex = loadErrorInfo.exception
        val code = (ex as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        return resolveRetryDelayMs(
            responseCode = code,
            errorCount = loadErrorInfo.errorCount,
            maxRetries = maxRetries,
            isSlowRedirect = ex is SlowRedirectStreamException,
        )
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = maxRetries

    companion object {
        private val PERMANENT_HTTP_CODES = setOf(401, 403, 404, 410)

        internal fun resolveRetryDelayMs(
            responseCode: Int?,
            errorCount: Int,
            maxRetries: Int = 6,
            isSlowRedirect: Boolean = false,
        ): Long {
            if (isSlowRedirect) {
                return if (errorCount <= maxRetries) 200L else C.TIME_UNSET
            }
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

/** 追踪单次播放/预告片会话内所有活跃 OkHttp Call，仅精准取消自身请求，绝不波及共享流媒体池中的其他会话。 */
internal class SessionCallRegistry {
    private val activeCalls = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())

    fun register(call: Call) {
        activeCalls.add(call)
    }

    fun unregister(call: Call) {
        activeCalls.remove(call)
    }

    fun activeCount(): Int = activeCalls.size

    fun cancelAll() {
        val snapshot = activeCalls.toList()
        activeCalls.clear()
        snapshot.forEach { runCatching { it.cancel() } }
    }
}

/** 追踪单个 DataSource 实例当前活跃的 OkHttp Call，使中止/Seek 时可在毫秒内打断阻塞中的 socket/TLS 读取并区分主动取消与真实网络故障。 */
internal class CancellableCallFactory(
    private val delegate: Call.Factory,
    private val sessionRegistry: SessionCallRegistry? = null,
) : Call.Factory {
    private val activeCall = AtomicReference<Call?>(null)
    private val activeCancelled = AtomicBoolean(false)

    override fun newCall(request: Request): Call {
        val call = delegate.newCall(request)
        activeCancelled.set(false)
        val prev = activeCall.getAndSet(call)
        if (prev != null) {
            sessionRegistry?.unregister(prev)
        }
        sessionRegistry?.register(call)
        return call
    }

    fun resetCancelledForOpen() {
        activeCancelled.set(false)
    }

    fun isActiveCallCancelled(): Boolean =
        activeCancelled.get() || activeCall.get()?.isCanceled() == true

    fun releaseCompletedCall() {
        val prev = activeCall.getAndSet(null)
        if (prev != null) {
            sessionRegistry?.unregister(prev)
        }
    }

    fun cancelActiveCall() {
        activeCancelled.set(true)
        val prev = activeCall.getAndSet(null)
        if (prev != null) {
            sessionRegistry?.unregister(prev)
            runCatching { prev.cancel() }
        }
    }
}

/** 区分主动 Seek/关闭/取消与真实网络超时或断流（注意保留 SocketTimeoutException 视为真实网络超时而非取消）。 */
internal fun isCancellationIoError(
    error: Throwable,
    closed: Boolean,
    upstreamCancelled: Boolean,
): Boolean {
    if (closed || upstreamCancelled) return true
    var cur: Throwable? = error
    var depth = 0
    while (cur != null && depth++ < 8) {
        if (cur is CancellationException || cur is InterruptedException) return true
        if (cur is InterruptedIOException && cur !is SocketTimeoutException) return true
        val msg = cur.message
        if (msg != null && (msg.equals("Canceled", ignoreCase = true) || msg.equals("Socket closed", ignoreCase = true))) {
            return true
        }
        cur = cur.cause
    }
    return false
}

private const val MAX_SESSION_REDIRECT_CACHE_ENTRIES = 64
internal const val SLOW_REDIRECT_WINDOW_SECONDS = 8
internal const val SLOW_REDIRECT_DETECT_WINDOW_MS = 6_000L
internal const val SLOW_REDIRECT_MIN_BYTES_PER_SEC = 128L * 1024L
internal const val SLOW_REDIRECT_MIN_CONTENT_BYTES = 4L * 1024L * 1024L
internal const val SLOW_REDIRECT_MIN_EXPECTED_BITRATE_BPS = 512_000L
internal const val MAX_SLOW_REDIRECT_FAILOVERS_PER_SESSION = 2

/**
 * 线程安全的会话级 302 节点路由状态机（纯 JVM 可直接单测）：
 * - 采用 8 秒滑动活跃读窗口（仅统计实际阻塞在 `upstream.read()` 中的耗时与字节，不受暂停/背压影响，也不被开播 10 秒突发速率掩盖）；
 * - 小文件（<4 MiB）或低码率（<512 kbps）跳过慢速判定防误杀，并按会话封顶最多 2 次自动换边防慢网死循环。
 */
internal class SessionRedirectState<T : Any>(
    private val redirectCache: ConcurrentHashMap<String, T>,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val slowDetectWindowMs: Long = SLOW_REDIRECT_DETECT_WINDOW_MS,
    private val slowMinBytesPerSec: Long = SLOW_REDIRECT_MIN_BYTES_PER_SEC,
    private val sessionFailoverCount: AtomicInteger = AtomicInteger(0),
    private val maxFailoversPerSession: Int = MAX_SLOW_REDIRECT_FAILOVERS_PER_SESSION,
) {
    private val lock = Any()
    private var activeCacheKey: String? = null
    private var activeCachedTarget: T? = null
    private var eligibleForSlowFailover: Boolean = true
    private var effectiveMinBytesPerSec: Long = slowMinBytesPerSec
    private val bucketSeconds = LongArray(SLOW_REDIRECT_WINDOW_SECONDS) { Long.MIN_VALUE }
    private val bucketActiveMs = LongArray(SLOW_REDIRECT_WINDOW_SECONDS)
    private val bucketBytes = LongArray(SLOW_REDIRECT_WINDOW_SECONDS)

    private fun resetWindowLocked() {
        for (i in 0 until SLOW_REDIRECT_WINDOW_SECONDS) {
            bucketSeconds[i] = Long.MIN_VALUE
            bucketActiveMs[i] = 0L
            bucketBytes[i] = 0L
        }
    }

    fun beginOpen(
        key: String,
        contentLength: Long = C.LENGTH_UNSET.toLong(),
        expectedBitrateBps: Long? = null,
    ): T? = synchronized(lock) {
        activeCacheKey = null
        activeCachedTarget = null
        resetWindowLocked()
        updateEligibilityLocked(contentLength, expectedBitrateBps)
        redirectCache[key]
    }

    fun updateOpenedContentLength(contentLength: Long, expectedBitrateBps: Long? = null) = synchronized(lock) {
        updateEligibilityLocked(contentLength, expectedBitrateBps)
    }

    private fun updateEligibilityLocked(contentLength: Long, expectedBitrateBps: Long?) {
        val smallContent = contentLength in 1L until SLOW_REDIRECT_MIN_CONTENT_BYTES
        val lowBitrate = expectedBitrateBps != null && expectedBitrateBps in 1L until SLOW_REDIRECT_MIN_EXPECTED_BITRATE_BPS
        eligibleForSlowFailover = !smallContent && !lowBitrate
        effectiveMinBytesPerSec = if (expectedBitrateBps != null && expectedBitrateBps > 0L) {
            minOf(slowMinBytesPerSec, (expectedBitrateBps / 16L).coerceAtLeast(32L * 1024L))
        } else {
            slowMinBytesPerSec
        }
    }

    fun markOpenedViaCache(key: String, cached: T) = synchronized(lock) {
        activeCacheKey = key
        activeCachedTarget = cached
    }

    fun onCachedOpenFailed(key: String, cached: T) = synchronized(lock) {
        redirectCache.remove(key, cached)
        activeCacheKey = null
        activeCachedTarget = null
    }

    fun recordResolvedRedirect(key: String, resolved: T) = synchronized(lock) {
        if (redirectCache.size >= MAX_SESSION_REDIRECT_CACHE_ENTRIES) {
            redirectCache.clear()
        }
        redirectCache[key] = resolved
        activeCacheKey = key
        activeCachedTarget = resolved
    }

    fun onReadSucceeded(
        bytesRead: Int,
        readElapsedMs: Long,
        nowMs: Long = clockMs(),
    ): Boolean = synchronized(lock) {
        if (bytesRead <= 0) return@synchronized false
        val clampedElapsed = readElapsedMs.coerceAtLeast(0L)
        val curSec = nowMs / 1000L
        val idx = ((curSec % SLOW_REDIRECT_WINDOW_SECONDS).toInt() + SLOW_REDIRECT_WINDOW_SECONDS) % SLOW_REDIRECT_WINDOW_SECONDS
        if (bucketSeconds[idx] != curSec) {
            bucketSeconds[idx] = curSec
            bucketActiveMs[idx] = 0L
            bucketBytes[idx] = 0L
        }
        bucketActiveMs[idx] += clampedElapsed
        bucketBytes[idx] += bytesRead.toLong()

        if (activeCachedTarget == null || !eligibleForSlowFailover || slowDetectWindowMs <= 0L) {
            return@synchronized false
        }
        if (sessionFailoverCount.get() >= maxFailoversPerSession) {
            return@synchronized false
        }
        var windowActiveMs = 0L
        var windowBytes = 0L
        for (i in 0 until SLOW_REDIRECT_WINDOW_SECONDS) {
            val bSec = bucketSeconds[i]
            if (bSec == Long.MIN_VALUE) continue
            val age = curSec - bSec
            if (age in 0L until SLOW_REDIRECT_WINDOW_SECONDS.toLong()) {
                windowActiveMs += bucketActiveMs[i]
                windowBytes += bucketBytes[i]
            }
        }
        if (windowActiveMs >= slowDetectWindowMs &&
            (windowBytes * 1000L) / windowActiveMs < effectiveMinBytesPerSec
        ) {
            if (sessionFailoverCount.incrementAndGet() <= maxFailoversPerSession) {
                evictActiveLocked()
                resetWindowLocked()
                return@synchronized true
            }
        }
        false
    }

    fun onReadFailed() = synchronized(lock) {
        evictActiveLocked()
    }

    fun evictActive() = synchronized(lock) {
        evictActiveLocked()
    }

    private fun evictActiveLocked() {
        val key = activeCacheKey
        val cached = activeCachedTarget
        if (key != null && cached != null) {
            redirectCache.remove(key, cached)
        }
        activeCacheKey = null
        activeCachedTarget = null
    }

    fun nowMs(): Long = clockMs()
}

/** 会话级纯内存 302 重定向 URL 复用数据源：Seek/主动关闭保留健康缓存，真实断流/超时或滑动窗口持续极低吞吐时主动驱逐并触发中段重连换边。 */
@OptIn(UnstableApi::class)
internal class SessionRedirectDataSource(
    private val upstream: DataSource,
    redirectCache: ConcurrentHashMap<String, Uri>,
    private val onCancelUpstream: (() -> Unit)? = null,
    private val onCompletedUpstream: (() -> Unit)? = null,
    private val onResetOpen: (() -> Unit)? = null,
    private val isUpstreamCancelled: (() -> Boolean)? = null,
    private val expectedBitrateBpsProvider: () -> Long? = { null },
    sessionFailoverCount: AtomicInteger = AtomicInteger(0),
    clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    slowDetectWindowMs: Long = SLOW_REDIRECT_DETECT_WINDOW_MS,
    slowMinBytesPerSec: Long = SLOW_REDIRECT_MIN_BYTES_PER_SEC,
) : DataSource {

    private val state = SessionRedirectState(
        redirectCache = redirectCache,
        clockMs = clockMs,
        slowDetectWindowMs = slowDetectWindowMs,
        slowMinBytesPerSec = slowMinBytesPerSec,
        sessionFailoverCount = sessionFailoverCount,
    )

    @Volatile
    private var closed: Boolean = false

    @Volatile
    private var reachedEof: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        closed = false
        reachedEof = false
        onResetOpen?.invoke()
        val key = dataSpec.uri.toString()
        val expectedBitrate = expectedBitrateBpsProvider()
        val cached = state.beginOpen(key, contentLength = dataSpec.length, expectedBitrateBps = expectedBitrate)
        if (cached != null) {
            try {
                val len = upstream.open(dataSpec.withUri(cached))
                state.markOpenedViaCache(key, cached)
                if (len > 0L) {
                    state.updateOpenedContentLength(len, expectedBitrate)
                }
                return len
            } catch (e: Exception) {
                if (isCancellationIoError(e, closed = closed, upstreamCancelled = isUpstreamCancelled?.invoke() == true)) {
                    throw e
                }
                state.onCachedOpenFailed(key, cached)
                onCancelUpstream?.invoke()
                runCatching { upstream.close() }
            }
        }
        val len = upstream.open(dataSpec)
        val resolved = upstream.uri
        if (resolved != null && resolved != dataSpec.uri && isHttpScheme(resolved.scheme)) {
            state.recordResolvedRedirect(key, resolved)
        }
        if (len > 0L) {
            state.updateOpenedContentLength(len, expectedBitrate)
        }
        return len
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val beforeMs = state.nowMs()
        val n = try {
            upstream.read(buffer, offset, length)
        } catch (e: IOException) {
            if (!isCancellationIoError(e, closed = closed, upstreamCancelled = isUpstreamCancelled?.invoke() == true)) {
                state.onReadFailed()
            }
            throw e
        }
        val afterMs = state.nowMs()
        val elapsedMs = (afterMs - beforeMs).coerceAtLeast(0L)
        if (n == C.RESULT_END_OF_INPUT) {
            reachedEof = true
        } else if (n > 0) {
            val shouldFailover = state.onReadSucceeded(n, elapsedMs, afterMs)
            if (shouldFailover && !closed && isUpstreamCancelled?.invoke() != true) {
                onCancelUpstream?.invoke()
                throw SlowRedirectStreamException("302 CDN node sustained low throughput; failing over")
            }
        }
        return n
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        closed = true
        if (reachedEof) {
            onCompletedUpstream?.invoke()
        } else {
            onCancelUpstream?.invoke()
        }
        upstream.close()
    }

    private fun isHttpScheme(scheme: String?): Boolean =
        scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)
}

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

/** 为 Hero 预告片等轻播放场景构建按 DataSource 独立追踪与释放 Call 的工厂，绝不污染或泄漏共享流媒体连接池。 */
@OptIn(UnstableApi::class)
internal fun buildSessionTrackedHttpDataSourceFactory(
    streamingClient: OkHttpClient,
    userAgent: String,
    sessionCallRegistry: SessionCallRegistry,
): DataSource.Factory = DataSource.Factory {
    val callTracker = CancellableCallFactory(streamingClient, sessionCallRegistry)
    val upstream = OkHttpDataSource.Factory(callTracker)
        .setUserAgent(userAgent)
        .createDataSource()
    object : DataSource by upstream {
        override fun close() {
            try {
                upstream.close()
            } finally {
                callTracker.releaseCompletedCall()
            }
        }
    }
}

@OptIn(UnstableApi::class)
internal fun buildBufferingDataSourceFactory(
    streamingClient: OkHttpClient,
    bandwidthMeter: RealtimeBandwidthMeter,
    redirectCache: ConcurrentHashMap<String, Uri>,
    bufferSlot: SessionDirectBufferSlot?,
    requiredHttpHeaders: Map<String, String> = emptyMap(),
    sessionCallRegistry: SessionCallRegistry? = null,
    sessionFailoverCount: AtomicInteger = AtomicInteger(0),
    expectedBitrateBpsProvider: () -> Long? = { null },
    prefetchedHead: PrefetchedHeadChunk? = null,
): DataSource.Factory {
    val userAgent = resolveEffectiveUserAgent(requiredHttpHeaders)
    return DataSource.Factory {
        val callTracker = CancellableCallFactory(streamingClient, sessionCallRegistry)
        val okHttpSource = OkHttpDataSource.Factory(callTracker)
            .setUserAgent(userAgent)
            .setTransferListener(bandwidthMeter)
            .createDataSource()
        val withRedirect = SessionRedirectDataSource(
            upstream = okHttpSource,
            redirectCache = redirectCache,
            onCancelUpstream = callTracker::cancelActiveCall,
            onCompletedUpstream = callTracker::releaseCompletedCall,
            onResetOpen = callTracker::resetCancelledForOpen,
            isUpstreamCancelled = callTracker::isActiveCallCancelled,
            expectedBitrateBpsProvider = expectedBitrateBpsProvider,
            sessionFailoverCount = sessionFailoverCount,
        )
        val withHeadReuse = if (prefetchedHead != null) {
            PrefetchedHeadDataSource(withRedirect, prefetchedHead)
        } else {
            withRedirect
        }
        if (bufferSlot != null && bufferSlot.capacityBytes > 0) {
            SingleStreamReadAheadDataSource(
                upstream = withHeadReuse,
                bufferSlot = bufferSlot,
                onCancelUpstream = callTracker::cancelActiveCall,
            )
        } else {
            withHeadReuse
        }
    }
}

internal const val DEFAULT_MIN_FREE_HEAP_BYTES: Long = 32L * 1024L * 1024L
internal const val DEFAULT_HARD_MIN_FREE_HEAP_BYTES: Long = 16L * 1024L * 1024L
internal const val DEFAULT_RESUME_FREE_HEAP_BYTES: Long = 48L * 1024L * 1024L
internal const val DEFAULT_CRITICAL_HEAP_USED_PERCENT: Int = 85
internal const val DEFAULT_RESUME_HEAP_USED_PERCENT: Int = 78
internal const val HEAP_GUARD_MIN_BUFFERED_US: Long = 10_000_000L
internal const val HEAP_GUARD_HYSTERESIS_RESUME_US: Long = 5_000_000L
internal const val EMERGENCY_FORWARD_BUFFER_US: Long = 4_000_000L
internal const val EMERGENCY_FORWARD_BUFFER_EXIT_US: Long = 6_000_000L
internal const val NEXT_EPISODE_PRELOAD_TARGET_US: Long = 30_000_000L

/** 查询当前进程实时剩余可用 JVM 堆字节数（maxMemory - usedMemory）。 */
internal fun queryRemainingJvmHeapBytes(): Long {
    val rt = Runtime.getRuntime()
    val used = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    return (rt.maxMemory() - used).coerceAtLeast(0L)
}

internal fun queryMaxJvmHeapBytes(): Long = Runtime.getRuntime().maxMemory().coerceAtLeast(0L)

/** 纯函数：判定 JVM 堆是否真正进入危急低水位（剩余 < 32MB 且占用 ≥ 85%，或低于 16MB 硬底线），避免 ART 未 GC 垃圾误触发限速。 */
internal fun isJvmHeapCriticallyLow(
    freeHeapBytes: Long,
    maxHeapBytes: Long = 0L,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
): Boolean {
    val hardFloor = DEFAULT_HARD_MIN_FREE_HEAP_BYTES.coerceAtMost(minFreeHeapBytes)
    if (freeHeapBytes < hardFloor) return true
    if (freeHeapBytes >= minFreeHeapBytes) return false
    if (maxHeapBytes <= 0L) return true
    val usedBytes = (maxHeapBytes - freeHeapBytes).coerceAtLeast(0L)
    return usedBytes * 100L >= maxHeapBytes * DEFAULT_CRITICAL_HEAP_USED_PERCENT
}

/** 纯函数：判定 JVM 堆是否已回落至安全恢复水位（剩余 ≥ 48MB 且占用 ≤ 78%）。 */
internal fun isJvmHeapRecovered(
    freeHeapBytes: Long,
    maxHeapBytes: Long = 0L,
    resumeFreeHeapBytes: Long = DEFAULT_RESUME_FREE_HEAP_BYTES,
): Boolean {
    if (freeHeapBytes < resumeFreeHeapBytes) return false
    if (maxHeapBytes <= 0L) return true
    val usedBytes = (maxHeapBytes - freeHeapBytes).coerceAtLeast(0L)
    return usedBytes * 100L <= maxHeapBytes * DEFAULT_RESUME_HEAP_USED_PERCENT
}

/** 纯函数：当已缓冲不少于 10s 且实时剩余堆跌破危急红线时暂停继续拉流，防止低内存设备 OOM。 */
internal fun shouldAllowBufferedLoadByHeap(
    bufferedDurationUs: Long,
    freeHeapBytes: Long,
    minBufferedUs: Long = HEAP_GUARD_MIN_BUFFERED_US,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
    maxHeapBytes: Long = 0L,
): Boolean {
    if (bufferedDurationUs < minBufferedUs) return true
    return !isJvmHeapCriticallyLow(freeHeapBytes, maxHeapBytes, minFreeHeapBytes)
}

/** 纯函数：下一集预加载必须同时满足堆预算未超限且剩余可用 JVM 堆未处于低水位。 */
internal fun shouldAllowPreloadByBudgetAndHeap(
    allocatedBytes: Int,
    targetBufferBytes: Int,
    freeHeapBytes: Long,
    minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
    maxHeapBytes: Long = 0L,
): Boolean = (targetBufferBytes <= 0 || allocatedBytes < targetBufferBytes) &&
    !isJvmHeapCriticallyLow(freeHeapBytes, maxHeapBytes, minFreeHeapBytes)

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
    if (!currentSource.directPlay || !nextSource.directPlay ||
        !MediaBrowserApiClient.sameUrlHost(currentSource.streamUrl, nextSource.streamUrl)
    ) return false
    if (currentSource.requestHeaders != nextSource.requestHeaders) return false
    val curReq = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(currentSource.requiredHttpHeaders)
    val nextReq = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(nextSource.requiredHttpHeaders)
    return curReq == nextReq
}

/**
 * 带 JVM 危急堆水位迟滞熔断保护的自适应 LoadControl：
 * - 仅当已缓冲 ≥ 10s 且剩余可用堆真正跌破危急水位（< 32MB 且占用 ≥ 85%，或 < 16MB 硬底线）时进入暂停态；
 * - 进入暂停态后保持迟滞窗口（缓冲回落至 ≤ 5s 或堆恢复至 ≥ 48MB 且占用 ≤ 78% 才恢复），杜绝 10s 边界高频启停与 TCP Zero-Window；
 * - 若 4K 高码率因 backBuffer 叠加顶到 targetBufferBytes 导致前向缓冲不足 4s 且堆充裕，允许短时应急补齐防卡顿；
 * - 下一集 Playlist 预加载共享同一套内存上限与恢复水位红线，绝不与当前集争抢关键内存。
 */
@OptIn(UnstableApi::class)
internal class HeapGuardedLoadControl(
    private val delegate: DefaultLoadControl,
    private val targetBufferBytes: Int,
    private val minFreeHeapBytes: Long = DEFAULT_MIN_FREE_HEAP_BYTES,
    private val resumeFreeHeapBytes: Long = DEFAULT_RESUME_FREE_HEAP_BYTES,
    private val minBufferedUsForGuard: Long = HEAP_GUARD_MIN_BUFFERED_US,
    private val freeHeapBytesProvider: () -> Long = ::queryRemainingJvmHeapBytes,
    private val maxHeapBytesProvider: () -> Long = ::queryMaxJvmHeapBytes,
) : LoadControl {

    @Volatile
    private var heapThrottled: Boolean = false

    @Volatile
    private var emergencyFilling: Boolean = false

    override fun onPrepared(playerId: PlayerId) {
        heapThrottled = false
        emergencyFilling = false
        delegate.onPrepared(playerId)
    }

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) {
        heapThrottled = false
        emergencyFilling = false
        delegate.onStopped(playerId)
    }

    override fun onReleased(playerId: PlayerId) {
        heapThrottled = false
        emergencyFilling = false
        delegate.onReleased(playerId)
    }

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val freeHeap = freeHeapBytesProvider()
        val maxHeap = maxHeapBytesProvider()
        if (!delegate.shouldContinueLoading(parameters)) {
            val allocatedBytes = runCatching { delegate.getAllocator(parameters.playerId).totalBytesAllocated }.getOrDefault(0)
            val emergencyCeiling = if (targetBufferBytes > 0) (targetBufferBytes.toLong() * 135L) / 100L else Long.MAX_VALUE
            val heapSafe = !isJvmHeapCriticallyLow(freeHeap, maxHeap, minFreeHeapBytes)
            if (!heapSafe || allocatedBytes.toLong() >= emergencyCeiling) {
                emergencyFilling = false
                return false
            }
            if (emergencyFilling) {
                if (parameters.bufferedDurationUs >= EMERGENCY_FORWARD_BUFFER_EXIT_US) {
                    emergencyFilling = false
                    return false
                }
                heapThrottled = false
                return true
            }
            if (parameters.bufferedDurationUs < EMERGENCY_FORWARD_BUFFER_US) {
                emergencyFilling = true
                heapThrottled = false
                return true
            }
            return false
        }
        emergencyFilling = false
        if (heapThrottled) {
            val resumeByDrain = parameters.bufferedDurationUs <= HEAP_GUARD_HYSTERESIS_RESUME_US
            val resumeByHeap = isJvmHeapRecovered(freeHeap, maxHeap, resumeFreeHeapBytes)
            if (!resumeByDrain && !resumeByHeap) return false
            heapThrottled = false
        }
        if (parameters.bufferedDurationUs >= minBufferedUsForGuard &&
            isJvmHeapCriticallyLow(freeHeap, maxHeap, minFreeHeapBytes)
        ) {
            heapThrottled = true
            return false
        }
        return true
    }

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean {
        if (heapThrottled || emergencyFilling) return false
        if (!delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)) {
            return false
        }
        val allocatedBytes = runCatching { delegate.getAllocator(playerId).totalBytesAllocated }.getOrDefault(0)
        return shouldAllowPreloadByBudgetAndHeap(
            allocatedBytes = allocatedBytes,
            targetBufferBytes = targetBufferBytes,
            freeHeapBytes = freeHeapBytesProvider(),
            minFreeHeapBytes = resumeFreeHeapBytes,
            maxHeapBytes = maxHeapBytesProvider(),
        )
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldStartPlayback(parameters)
}

@OptIn(UnstableApi::class)
internal fun buildAdaptiveLoadControl(
    config: PlaybackBufferConfig,
    freeHeapBytesProvider: () -> Long = ::queryRemainingJvmHeapBytes,
    maxHeapBytesProvider: () -> Long = ::queryMaxJvmHeapBytes,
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
        maxHeapBytesProvider = maxHeapBytesProvider,
    )
}
