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
class SessionCallRegistry {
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
    private val clockMs: (() -> Long)? = null,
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
    @Volatile
    private var slowMonitoringActive: Boolean = false
    private val bucketSeconds = LongArray(SLOW_REDIRECT_WINDOW_SECONDS) { Long.MIN_VALUE }
    private val bucketActiveMs = LongArray(SLOW_REDIRECT_WINDOW_SECONDS)
    private val bucketBytes = LongArray(SLOW_REDIRECT_WINDOW_SECONDS)

    private fun refreshSlowMonitoringLocked() {
        slowMonitoringActive = activeCachedTarget != null &&
            eligibleForSlowFailover &&
            slowDetectWindowMs > 0L &&
            sessionFailoverCount.get() < maxFailoversPerSession
    }

    fun isSlowMonitoringActive(): Boolean = slowMonitoringActive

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
        refreshSlowMonitoringLocked()
        redirectCache[key]
    }

    fun updateOpenedContentLength(contentLength: Long, expectedBitrateBps: Long? = null) = synchronized(lock) {
        updateEligibilityLocked(contentLength, expectedBitrateBps)
        refreshSlowMonitoringLocked()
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
        refreshSlowMonitoringLocked()
    }

    fun onCachedOpenFailed(key: String, cached: T) = synchronized(lock) {
        redirectCache.remove(key, cached)
        activeCacheKey = null
        activeCachedTarget = null
        refreshSlowMonitoringLocked()
    }

    fun recordResolvedRedirect(key: String, resolved: T) = synchronized(lock) {
        if (redirectCache.size >= MAX_SESSION_REDIRECT_CACHE_ENTRIES) {
            redirectCache.clear()
        }
        redirectCache[key] = resolved
        activeCacheKey = key
        activeCachedTarget = resolved
        refreshSlowMonitoringLocked()
    }

    fun onReadSucceeded(
        bytesRead: Int,
        readElapsedMs: Long,
        nowMs: Long = nowMs(),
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
            refreshSlowMonitoringLocked()
            return@synchronized false
        }
        if (sessionFailoverCount.get() >= maxFailoversPerSession) {
            refreshSlowMonitoringLocked()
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
        refreshSlowMonitoringLocked()
    }

    fun nowMs(): Long = clockMs?.invoke() ?: (System.nanoTime() / 1_000_000L)
}

internal const val REDIRECT_SAMPLE_BATCH_BYTES: Int = 256 * 1024
internal const val REDIRECT_SAMPLE_FLUSH_ELAPSED_MS: Long = 200L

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
    private val customClockMs: (() -> Long)? = null,
    slowDetectWindowMs: Long = SLOW_REDIRECT_DETECT_WINDOW_MS,
    slowMinBytesPerSec: Long = SLOW_REDIRECT_MIN_BYTES_PER_SEC,
) : DataSource {

    private val state = SessionRedirectState(
        redirectCache = redirectCache,
        clockMs = customClockMs,
        slowDetectWindowMs = slowDetectWindowMs,
        slowMinBytesPerSec = slowMinBytesPerSec,
        sessionFailoverCount = sessionFailoverCount,
    )

    @Volatile
    private var closed: Boolean = false

    @Volatile
    private var reachedEof: Boolean = false

    private var pendingSampleBytes: Int = 0
    private var pendingSampleElapsedMs: Long = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        closed = false
        reachedEof = false
        pendingSampleBytes = 0
        pendingSampleElapsedMs = 0L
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
        val monitoring = state.isSlowMonitoringActive()
        val beforeMs = if (monitoring) state.nowMs() else 0L
        val n = try {
            upstream.read(buffer, offset, length)
        } catch (e: IOException) {
            if (!isCancellationIoError(e, closed = closed, upstreamCancelled = isUpstreamCancelled?.invoke() == true)) {
                state.onReadFailed()
            }
            throw e
        }
        if (n == C.RESULT_END_OF_INPUT) {
            reachedEof = true
        } else if (n > 0 && monitoring) {
            val afterMs = state.nowMs()
            val elapsedMs = (afterMs - beforeMs).coerceAtLeast(0L)
            pendingSampleBytes += n
            pendingSampleElapsedMs += elapsedMs
            if (customClockMs != null ||
                pendingSampleBytes >= REDIRECT_SAMPLE_BATCH_BYTES ||
                pendingSampleElapsedMs >= REDIRECT_SAMPLE_FLUSH_ELAPSED_MS
            ) {
                val sampleBytes = pendingSampleBytes
                val sampleElapsed = pendingSampleElapsedMs
                pendingSampleBytes = 0
                pendingSampleElapsedMs = 0L
                val shouldFailover = state.onReadSucceeded(sampleBytes, sampleElapsed, afterMs)
                if (shouldFailover && !closed && isUpstreamCancelled?.invoke() != true) {
                    onCancelUpstream?.invoke()
                    throw SlowRedirectStreamException("302 CDN node sustained low throughput; failing over")
                }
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


