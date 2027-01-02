package app.cineark.tv.feature.player

import app.cineark.tv.core.data.net.allowStreamingCleartext
import app.cineark.tv.core.data.net.restrictCleartextToLan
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
import app.cineark.tv.core.data.net.StreamingHttpPool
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
    val retainBackBufferFromKeyframe: Boolean = true,
    val targetBufferBytes: Int,
    val readAheadBytes: Int,
    val modeLabel: String,
    val streamBitrateBps: Long? = null,
)

fun queryLargeMemoryClassMb(context: Context): Int {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 256
    return am.largeMemoryClass.takeIf { it > 0 } ?: 256
}

fun queryTotalRamMb(context: Context): Long {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return if (info.totalMem > 0L) info.totalMem / (1024L * 1024L) else 0L
}

/**
 * 结合用户缓冲设置、片源码率与设备内存上限，计算安全的 Java Heap 缓冲与堆外 DirectByteBuffer 预读大小。
 * 保证纯内存、单连接、低内存电视防 OOM/LMK。
 */
fun resolvePlaybackBufferConfig(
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
    val ultraHighBitrate = streamBitrateBps != null && streamBitrateBps >= 50_000_000L
    val unknownBitrate = streamBitrateBps == null
    val (durationSec, totalBudgetMb) = when (settings.playbackBufferMode) {
        "标准" -> 50 to 64
        "高码率大缓冲" -> 90 to 160
        "自定义" -> settings.customBufferDurationSec.coerceIn(15, 180) to settings.customBufferMemoryMb.coerceIn(32, 256)
        else -> when {
            ultraHighBitrate -> 90 to 160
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
    // 高码率 / 未知码率下严格收缩回看缓冲并关闭 retainBackBufferFromKeyframe，
    // 防止 4K Remux 长 GOP 回看吞掉 80–120 MB 配额导致 DefaultLoadControl 假满饿死前向缓冲。
    val ramBackBufferMs = when {
        (totalRamMb in 1L..1600L) || heapMb <= 32 -> 3_000
        (totalRamMb in 1601L..2600L) || heapMb <= 48 -> 4_000
        else -> 6_000
    }
    val backBufferMs = when {
        ultraHighBitrate -> minOf(ramBackBufferMs, 2_000)
        highBitrate || unknownBitrate -> minOf(ramBackBufferMs, 3_000)
        else -> ramBackBufferMs
    }
    val retainBackBufferFromKeyframe = !highBitrate && !unknownBitrate

    return PlaybackBufferConfig(
        minBufferMs = minBufferMs,
        maxBufferMs = maxBufferMs,
        bufferForPlaybackMs = bufferForPlaybackMs,
        bufferForPlaybackAfterRebufferMs = bufferForPlaybackAfterRebufferMs,
        backBufferMs = backBufferMs,
        retainBackBufferFromKeyframe = retainBackBufferFromKeyframe,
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
        ?: "CineArk/${clientPlatform.versionName}"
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

private val MEDIA_BROWSER_HEADER_TOKEN_REGEX = Regex("""(?i)\bToken\s*=\s*"([^"]+)"""")
private val LEAKED_TOKEN_PARAM_KEYS = setOf(
    "api_key",
    "apikey",
    "x-emby-token",
    "x-mediabrowser-token",
    "access_token",
    "token",
)

internal fun extractKnownServerTokens(headers: Map<String, String>): Set<String> {
    if (headers.isEmpty()) return emptySet()
    val tokens = LinkedHashSet<String>(4)
    headers.forEach { (rawKey, rawValue) ->
        val k = rawKey.trim()
        val v = rawValue.trim()
        if (v.isEmpty()) return@forEach
        if (k.equals("X-Emby-Token", ignoreCase = true) ||
            k.equals("X-MediaBrowser-Token", ignoreCase = true)
        ) {
            tokens += v
            runCatching { java.net.URLEncoder.encode(v, "UTF-8") }.getOrNull()?.let { tokens += it }
        } else if (k.equals("X-Emby-Authorization", ignoreCase = true) ||
            k.equals("Authorization", ignoreCase = true)
        ) {
            MEDIA_BROWSER_HEADER_TOKEN_REGEX.find(v)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { tok ->
                    tokens += tok
                    runCatching { java.net.URLEncoder.encode(tok, "UTF-8") }.getOrNull()?.let { tokens += it }
                }
        }
    }
    return tokens
}

internal fun extractServerTokensFromRawUrl(rawUrl: String?): Set<String> {
    if (rawUrl.isNullOrBlank()) return emptySet()
    val qIdx = rawUrl.indexOf('?')
    if (qIdx < 0) return emptySet()
    val hashIdx = rawUrl.indexOf('#', startIndex = qIdx + 1)
    val rawQuery = if (hashIdx >= 0) rawUrl.substring(qIdx + 1, hashIdx) else rawUrl.substring(qIdx + 1)
    val tokens = LinkedHashSet<String>(4)
    for (seg in rawQuery.split('&')) {
        val eq = seg.indexOf('=')
        if (eq <= 0) continue
        val key = seg.substring(0, eq).lowercase()
        if (key !in LEAKED_TOKEN_PARAM_KEYS) continue
        val rawVal = seg.substring(eq + 1).trim()
        if (rawVal.isEmpty()) continue
        tokens += rawVal
        runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { decoded ->
                tokens += decoded
                runCatching { java.net.URLEncoder.encode(decoded, "UTF-8") }.getOrNull()?.let { tokens += it }
            }
    }
    return tokens
}

/**
 * 仅当跨源重定向 URL 原始查询串中字面包含了 Emby 服务器令牌时，精确剔除该泄露参数段；
 * 不含服务器令牌时返回 `null`，保证 99.99% 网盘 302 签名直链（如 `?token=网盘凭证&sign=a%2Bb%3Dc`）零重编码原字节透传。
 */
internal fun stripLeakedServerTokensFromRawUrl(rawUrl: String, serverTokens: Set<String>): String? {
    if (serverTokens.isEmpty()) return null
    val qIdx = rawUrl.indexOf('?')
    if (qIdx < 0) return null
    if (serverTokens.none { it.isNotEmpty() && rawUrl.contains(it) }) return null

    val hashIdx = rawUrl.indexOf('#', startIndex = qIdx + 1)
    val basePart = rawUrl.substring(0, qIdx)
    val rawQuery = if (hashIdx >= 0) rawUrl.substring(qIdx + 1, hashIdx) else rawUrl.substring(qIdx + 1)
    val fragmentPart = if (hashIdx >= 0) rawUrl.substring(hashIdx) else ""

    var removed = false
    val keptSegments = ArrayList<String>()
    for (seg in rawQuery.split('&')) {
        if (seg.isEmpty()) continue
        val eq = seg.indexOf('=')
        if (eq > 0) {
            val rawName = seg.substring(0, eq).lowercase()
            val rawVal = seg.substring(eq + 1)
            val decodedVal = runCatching { java.net.URLDecoder.decode(rawVal, "UTF-8") }.getOrNull()
            if (rawName in LEAKED_TOKEN_PARAM_KEYS &&
                (rawVal in serverTokens || (decodedVal != null && decodedVal in serverTokens))
            ) {
                removed = true
                continue
            }
        }
        keptSegments += seg
    }
    if (!removed) return null
    return if (keptSegments.isEmpty()) {
        "$basePart$fragmentPart"
    } else {
        "$basePart?${keptSegments.joinToString("&")}$fragmentPart"
    }
}

/**
 * 对长流式 2xx 响应体清掉 Okio `AsyncTimeout`（仅作用于本次流响应，`RealConnection.newCodec`
 * 已将底层 TCP `rawSocket.soTimeout` 设为 45s 内核读超时，且 keep-alive 下次请求会重新赋值），
 * 避免每 8 KiB 读都加锁并唤醒 `Okio Watchdog` 线程。
 */
internal fun disableStreamingResponseAsyncTimeout(response: okhttp3.Response): Boolean {
    if (response.code !in 200..299) return false
    val body = response.body ?: return false
    return runCatching {
        val timeout = body.source().timeout()
        timeout.clearTimeout()
        timeout.clearDeadline()
        true
    }.getOrDefault(false)
}

/** 派生专用于流媒体播放的 OkHttpClient：默认复用全局流媒体专用 Dispatcher 与 ConnectionPool（与 API/图片队列隔离，同时供预取/播放/预告片复用暖连接且零线程泄漏），固定 HTTP/1.1 规避 TUN/反代 RST_STREAM 断流，并在同源补鉴权/跨域 302 剥离 Emby 认证头，同时透传 `.strm` 的 RequiredHttpHeaders。 */
fun createStreamingHttpClient(
    baseClient: OkHttpClient,
    primaryUrl: String?,
    primaryHostHeaders: Map<String, String> = emptyMap(),
    requiredHttpHeaders: Map<String, String> = emptyMap(),
    activePlayback: Boolean = false,
    serverOriginUrl: String? = null,
    serverAuthHeaders: Map<String, String> = emptyMap(),
    allowInsecureHttp: Boolean = true,
    streamingDispatcher: Dispatcher = StreamingHttpPool.sharedStreamingDispatcher,
    streamingConnectionPool: ConnectionPool = StreamingHttpPool.sharedStreamingConnectionPool,
): OkHttpClient {
    val primary = primaryUrl?.toHttpUrlOrNull()
    val serverOrigin = serverOriginUrl?.toHttpUrlOrNull()
    val primaryMatchesServer = primary != null && serverOrigin != null &&
        primary.scheme == serverOrigin.scheme && primary.host == serverOrigin.host && primary.port == serverOrigin.port
    val tokenHeaders = if (serverOrigin == null || primaryMatchesServer) {
        serverAuthHeaders + primaryHostHeaders
    } else {
        serverAuthHeaders
    }
    val knownServerTokens = buildSet {
        addAll(extractKnownServerTokens(tokenHeaders))
        if (serverOrigin == null || primaryMatchesServer) {
            addAll(extractServerTokensFromRawUrl(primaryUrl))
        }
    }
    val sanitizedRequiredHeaders = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(requiredHttpHeaders)
    val conscryptFdSsl = StreamingHttpPool.resolveConscryptFdSslSocketFactory(baseClient) { msg ->
        PlayerDiagnosticLogger.i("CineArkHttp", msg)
    }
    return baseClient.newBuilder()
        .dispatcher(streamingDispatcher)
        .connectionPool(streamingConnectionPool)
        // 正在播放的媒体分段不应被海报或目录的请求冷却打断。
        .apply {
            if (conscryptFdSsl != null) {
                sslSocketFactory(conscryptFdSsl.first, conscryptFdSsl.second)
            }
            if (activePlayback) interceptors().removeAll { it is app.cineark.tv.core.data.net.RequestBackoff }
            // 主流媒体播放器按 allowInsecureHttp 独立放行媒体流与跨协议 302 跳转（与控制面标签隔离，安全边界由跨源剥离鉴权头与固定域名强制 HTTPS 保障）。
            if (allowInsecureHttp) {
                addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().allowStreamingCleartext(true).build())
                }
            }
        }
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
            val samePrimaryOrigin = primary != null && primary.scheme == req.url.scheme &&
                primary.host == req.url.host && primary.port == req.url.port
            val sameServerOrigin = serverOrigin != null && serverOrigin.scheme == req.url.scheme &&
                serverOrigin.host == req.url.host && serverOrigin.port == req.url.port
            val finalReq = req.newBuilder().apply {
                when {
                    samePrimaryOrigin -> {
                        primaryHostHeaders.forEach { (k, v) ->
                            if (MediaBrowserApiClient.isSafeHeaderName(k.trim()) &&
                                MediaBrowserApiClient.isSafeHeaderValue(v.trim()) && req.header(k.trim()) == null
                            ) header(k.trim(), v.trim())
                        }
                        if (sameServerOrigin) {
                            serverAuthHeaders.forEach { (k, v) ->
                                if (MediaBrowserApiClient.isSafeHeaderName(k.trim()) &&
                                    MediaBrowserApiClient.isSafeHeaderValue(v.trim()) && req.header(k.trim()) == null
                                ) header(k.trim(), v.trim())
                            }
                        }
                        sanitizedRequiredHeaders.forEach { (k, v) -> header(k, v) }
                    }
                    sameServerOrigin -> {
                        // 视频流指向异源 .strm / CDN 时，播放器回 Emby/Jellyfin 主站拉取外挂字幕仍需携带主站鉴权头。
                        (primaryHostHeaders.keys + sanitizedRequiredHeaders.keys +
                            listOf("Cookie", "Cookie2", "Proxy-Authorization", "Referer", "Origin")).forEach {
                            removeHeader(it.trim())
                        }
                        serverAuthHeaders.forEach { (k, v) ->
                            if (MediaBrowserApiClient.isSafeHeaderName(k.trim()) &&
                                MediaBrowserApiClient.isSafeHeaderValue(v.trim()) && req.header(k.trim()) == null
                            ) header(k.trim(), v.trim())
                        }
                    }
                    else -> {
                        // 包括预热请求携带的自定义头。跨源只保留无凭据的通用协商头，并在极端反代误透传 Emby Token 参数时精确剥离（不重编码网盘签名）。
                        stripLeakedServerTokensFromRawUrl(req.url.toString(), knownServerTokens)?.let { cleanedUrl ->
                            url(cleanedUrl)
                        }
                        (SERVER_STREAM_AUTH_HEADERS + primaryHostHeaders.keys + serverAuthHeaders.keys +
                            sanitizedRequiredHeaders.keys +
                            listOf("Cookie", "Cookie2", "Proxy-Authorization", "Referer", "Origin")).forEach {
                            removeHeader(it.trim())
                        }
                        sanitizedRequiredHeaders.forEach { (k, v) ->
                            if (k.lowercase() in setOf("user-agent", "accept", "accept-language")) header(k, v)
                        }
                    }
                }
            }.build()
            val response = chain.proceed(finalReq)
            if (activePlayback) {
                disableStreamingResponseAsyncTimeout(response)
            }
            response
        }
        .restrictCleartextToLan()
        .build()
}


