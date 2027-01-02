package app.cineark.tv.feature.player

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * 媒体预取器（对应设置项「媒体预取」）：
 * - 缓存详情页/下集已解析的 PlaySource（60 秒有效期），减少点播等待 PlaybackInfo 往返并避免签名直链过期。
 * - 使用有界 HTTP Range（最多 256 KiB）预热视频流首段与 TLS/CDN 连接，协程取消或服务端忽略 Range 返回大文件 200 时立刻 cancel 底层请求。
 */
class MediaPrefetcher(
    private val http: OkHttpClient,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class CachedSource(val source: PlaySource, val storedAtMs: Long)

    private val sourceCache = ConcurrentHashMap<String, CachedSource>()
    // Jellyfin 等服务按请求头鉴权，两个账户的原片 URL 可以完全相同。
    private data class HeadKey(val accountScope: String, val url: String)
    private val headCache = BoundedLruMap<HeadKey, PrefetchedHeadChunk>(MAX_HEAD_CHUNKS)
    private val warmedUrls = BoundedLruMap<HeadKey, Long>(MAX_WARMED_URLS)
    private val prefetchAttempts = AtomicInteger(0)
    private val prefetchHits = AtomicInteger(0)

    fun hitRate(): Double {
        val attempts = prefetchAttempts.get()
        return if (attempts <= 0) 0.0 else prefetchHits.get().toDouble() / attempts.toDouble()
    }

    internal fun getPrefetchedHead(url: String, accountScope: String = ""): PrefetchedHeadChunk? {
        val key = HeadKey(accountScope, url.trim())
        val hit = headCache[key] ?: return null
        return if (nowMs() - hit.storedAtMs <= SOURCE_TTL_MS) {
            hit
        } else {
            headCache.remove(key)
            null
        }
    }

    fun consumePrefetchedHead(url: String, accountScope: String = ""): PrefetchedHeadChunk? {
        val key = HeadKey(accountScope, url.trim())
        val hit = headCache.remove(key) ?: return null
        return if (nowMs() - hit.storedAtMs <= SOURCE_TTL_MS) {
            prefetchHits.incrementAndGet()
            hit
        } else {
            null
        }
    }

    fun cacheKey(serverId: String, itemId: String, mediaSourceId: String?): String =
        "$serverId|$itemId|${mediaSourceId.orEmpty()}"

    fun getCachedSource(serverId: String, itemId: String, mediaSourceId: String?): PlaySource? {
        val key = cacheKey(serverId, itemId, mediaSourceId)
        val hit = sourceCache[key] ?: return null
        return if (nowMs() - hit.storedAtMs <= SOURCE_TTL_MS) {
            hit.source
        } else {
            sourceCache.remove(key)
            null
        }
    }

    /** 消费并移除缓存播放源，确保 PlaybackInfo 返回的 PlaySessionId 不跨次复用。 */
    fun consumeSource(serverId: String, itemId: String, mediaSourceId: String?): PlaySource? {
        val key = cacheKey(serverId, itemId, mediaSourceId)
        val hit = sourceCache.remove(key) ?: return null
        return if (nowMs() - hit.storedAtMs <= SOURCE_TTL_MS) hit.source else null
    }

    fun putSource(serverId: String, itemId: String, mediaSourceId: String?, source: PlaySource) {
        if (sourceCache.size >= MAX_CACHED_SOURCES) {
            sourceCache.clear()
        }
        sourceCache[cacheKey(serverId, itemId, mediaSourceId)] = CachedSource(source, nowMs())
    }

    suspend fun warmStreamHead(source: PlaySource, accountScope: String = ""): Boolean {
        val url = source.streamUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        if (!source.directPlay || url.toHttpUrlOrNull()?.let(MediaBrowserApiClient::allowsOriginalMediaRequest) != true) return false
        val ts = nowMs()
        val key = HeadKey(accountScope, url)
        val lastWarm = warmedUrls[key]
        if (lastWarm != null && ts - lastWarm < WARM_DEDUP_MS) {
            return false
        }
        warmedUrls[key] = ts
        prefetchAttempts.incrementAndGet()

        val isHls = source.container.equals("m3u8", ignoreCase = true) ||
            source.container.equals("ts", ignoreCase = true) ||
            url.contains(".m3u8", ignoreCase = true)
        val requiredHeaders = MediaBrowserApiClient.sanitizeRequiredHttpHeaders(source.requiredHttpHeaders)
        val effectiveUa = resolveEffectiveUserAgent(requiredHeaders)
        val req = Request.Builder().url(url).apply {
            source.requestHeaders.forEach { (k, v) ->
                val cleanKey = k.trim()
                val cleanValue = v.trim()
                if (MediaBrowserApiClient.isSafeHeaderName(cleanKey) &&
                    MediaBrowserApiClient.isSafeHeaderValue(cleanValue)
                ) {
                    header(cleanKey, cleanValue)
                }
            }
            header("User-Agent", effectiveUa)
            requiredHeaders.forEach { (k, v) ->
                header(k, v)
            }
            if (!isHls) header("Range", "bytes=0-${MAX_HEAD_BYTES - 1}")
        }.build()
        // 预取通道与正式播放一致：允许媒体流跨协议 302 跳转至 HTTP 网盘/反代节点（跨源凭据由流媒体拦截器剥离）。
        val prefetchClient = createStreamingHttpClient(
            baseClient = http,
            primaryUrl = url,
            primaryHostHeaders = source.requestHeaders,
            requiredHttpHeaders = requiredHeaders,
            activePlayback = true,
            serverOriginUrl = source.serverOriginUrl,
            serverAuthHeaders = source.serverAuthHeaders,
            allowInsecureHttp = true,
        )

        return try {
            suspendCancellableCoroutine { cont ->
                if (!cont.isActive) return@suspendCancellableCoroutine
                val call = prefetchClient.newCall(req)
                cont.invokeOnCancellation { runCatching { call.cancel() } }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resume(false)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (!cont.isActive) {
                            runCatching { call.cancel() }
                            response.close()
                            return
                        }
                        try {
                            val ok = response.use { resp ->
                                if (!resp.isSuccessful && resp.code != 206) return@use false
                                val body = resp.body ?: return@use false
                                val contentLength = body.contentLength()
                                val stream = body.byteStream()
                                val buf = ByteArray(8192)
                                val headBuffer = if (!isHls) ByteArrayOutputStream(minOf(MAX_HEAD_BYTES, 64 * 1024)) else null
                                var remaining = MAX_HEAD_BYTES
                                while (remaining > 0 && cont.isActive && !call.isCanceled()) {
                                    val n = stream.read(buf, 0, minOf(buf.size, remaining))
                                    if (n <= 0) break
                                    headBuffer?.write(buf, 0, n)
                                    remaining -= n
                                }
                                if (!cont.isActive || call.isCanceled()) {
                                    runCatching { call.cancel() }
                                    return@use false
                                }
                                if (headBuffer != null && headBuffer.size() > 0) {
                                    val received = headBuffer.size()
                                    val totalLength = when {
                                        contentLength >= 0L && contentLength != received.toLong() -> -1L
                                        resp.code == 206 -> parseContentRangeTotalLength(
                                            resp.headers("Content-Range").singleOrNull(), received,
                                        )
                                        resp.code == 200 && resp.header("Content-Range") == null -> contentLength
                                        else -> -1L
                                    }
                                    if (totalLength > 0L) {
                                        val finalRequestUrl = resp.request.url.toString()
                                        val resolvedRedirectUrl = finalRequestUrl.takeIf {
                                            it != url && (it.startsWith("http://", ignoreCase = true) ||
                                                it.startsWith("https://", ignoreCase = true))
                                        }
                                        headCache[key] = PrefetchedHeadChunk(
                                            url = url,
                                            bytes = headBuffer.toByteArray(),
                                            totalLength = totalLength,
                                            responseHeaders = resp.headers.toMultimap(),
                                            storedAtMs = nowMs(),
                                            resolvedUrl = resolvedRedirectUrl,
                                        )
                                    }
                                }
                                // 服务端忽略 Range 返回完整 200 大体时立刻 cancel，避免 close() 额外丢弃未读数据。
                                if (remaining == 0 && (contentLength < 0L || contentLength > MAX_HEAD_BYTES.toLong())) {
                                    runCatching { call.cancel() }
                                }
                                true
                            }
                            if (cont.isActive) cont.resume(ok)
                        } catch (t: Throwable) {
                            runCatching { call.cancel() }
                            if (t is Error) throw t
                            if (cont.isActive) cont.resume(false)
                        }
                    }
                })
            }
        } catch (ce: CancellationException) {
            throw ce
        }
    }

    fun clear() {
        sourceCache.clear()
        headCache.clear()
        warmedUrls.clear()
    }

    companion object {
        const val SOURCE_TTL_MS = 60L * 1000L
        const val WARM_DEDUP_MS = 2L * 60L * 1000L
        const val MAX_HEAD_BYTES = 256 * 1024
        private const val MAX_CACHED_SOURCES = 24
        private const val MAX_HEAD_CHUNKS = 8
        private const val MAX_WARMED_URLS = 64
    }
}
