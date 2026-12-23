package app.cineark.tv.feature.player

import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.MediaBrowserApiClient
import app.cineark.tv.feature.server.PlaySource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * 媒体预取器（对应设置项「媒体预取」）：
 * - 缓存详情页/下集已解析的 PlaySource（5 分钟有效期），减少点播等待 PlaybackInfo 往返。
 * - 使用有界 HTTP Range（最多 256 KiB）预热视频流首段与 TLS/CDN 连接，即使服务端忽略 Range 返回 200 也不会多读。
 */
class MediaPrefetcher(
    private val http: OkHttpClient,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class CachedSource(val source: PlaySource, val storedAtMs: Long)

    private val sourceCache = ConcurrentHashMap<String, CachedSource>()
    private val warmedUrls = BoundedLruMap<String, Long>(MAX_WARMED_URLS)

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

    suspend fun warmStreamHead(source: PlaySource): Boolean {
        val url = source.streamUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val ts = nowMs()
        val lastWarm = warmedUrls[url]
        if (lastWarm != null && ts - lastWarm < WARM_DEDUP_MS) {
            return false
        }
        warmedUrls[url] = ts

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
        val prefetchClient = createStreamingHttpClient(
            baseClient = http,
            primaryHost = url.toHttpUrlOrNull()?.host,
            primaryHostHeaders = source.requestHeaders,
            requiredHttpHeaders = requiredHeaders,
        )

        return runCatching {
            prefetchClient.execute(req) { resp ->
                if (!resp.isSuccessful && resp.code != 206) return@execute false
                val body = resp.body ?: return@execute false
                val stream = body.byteStream()
                val buf = ByteArray(8192)
                var remaining = MAX_HEAD_BYTES
                while (remaining > 0) {
                    val n = stream.read(buf, 0, minOf(buf.size, remaining))
                    if (n <= 0) break
                    remaining -= n
                }
                true
            }
        }.getOrDefault(false)
    }

    fun clear() {
        sourceCache.clear()
        warmedUrls.clear()
    }

    companion object {
        const val SOURCE_TTL_MS = 5L * 60L * 1000L
        const val WARM_DEDUP_MS = 2L * 60L * 1000L
        const val MAX_HEAD_BYTES = 256 * 1024
        private const val MAX_CACHED_SOURCES = 24
        private const val MAX_WARMED_URLS = 64
    }
}
