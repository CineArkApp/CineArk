package app.cineark.tv.core.data.cache

import coil3.Uri
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 稳定的 MediaBrowser（Emby / Jellyfin）图片缓存键归一化工具。
 *
 * 解决问题：
 * - Emby 图片 URL 默认带 `api_key` 且依赖当前线路域名，重新登录或切换内外网线路会导致 Coil 磁盘缓存全部穿透。
 * - 当 URL 含 `tag` 内容指纹时，生成与线路域名和 token 无关的稳定键（Emby 更新图片时 tag 会变化，自动换新）。
 * - 无 `tag` 的图片保留 `host:port`，避免跨服务器冲突，但仍剥离 `api_key`。
 * - `paletteKey` 额外剥离尺寸与画质参数，使同一张海报/剧照在不同宽度下共享同一份主色取色缓存。
 */
object MediaImageCacheKey {

    private val VOLATILE_QUERY_KEYS = setOf("api_key", "token", "x-emby-token")
    private val PALETTE_STRIPPED_QUERY_KEYS = VOLATILE_QUERY_KEYS + setOf(
        "maxwidth",
        "maxheight",
        "width",
        "height",
        "quality",
        "fillwidth",
        "fillheight",
    )

    fun isMediaBrowserImageUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        return parseMediaBrowserImageUrl(rawUrl) != null
    }

    fun normalize(rawUrl: String): String? =
        normalizeInternal(rawUrl, VOLATILE_QUERY_KEYS)

    /**
     * 封面主色取色缓存键归一化：
     * - MediaBrowser 图片剥离鉴权参数与尺寸/画质参数（`maxWidth`/`maxHeight`/`width`/`height`/`quality`/`fillWidth`/`fillHeight`），
     *   使 400/640/1920 或原图共享同一份光晕主色。
     * - 非 MediaBrowser URL（TMDB / 豆瓣 / Emoji URI）返回去首尾空白后的原串；空或空白返回 `null`。
     */
    fun paletteKey(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return normalizeInternal(trimmed, PALETTE_STRIPPED_QUERY_KEYS) ?: trimmed
    }

    private fun parseMediaBrowserImageUrl(rawUrl: String): Pair<HttpUrl, List<String>>? {
        val url = rawUrl.trim().toHttpUrlOrNull() ?: return null
        if (!url.scheme.equals("http", ignoreCase = true) && !url.scheme.equals("https", ignoreCase = true)) {
            return null
        }
        val rawSegs = url.pathSegments
        val segs = if (rawSegs.isNotEmpty() && rawSegs[0].equals("emby", ignoreCase = true)) {
            rawSegs.drop(1)
        } else {
            rawSegs
        }
        val isMediaBrowserImage = segs.size >= 4 &&
            (segs[0].equals("Items", ignoreCase = true) || segs[0].equals("Users", ignoreCase = true)) &&
            segs[1].isNotBlank() &&
            segs[2].equals("Images", ignoreCase = true) &&
            segs[3].isNotBlank()
        return if (isMediaBrowserImage) url to segs else null
    }

    private fun normalizeInternal(rawUrl: String, strippedQueryKeys: Set<String>): String? {
        val (url, segs) = parseMediaBrowserImageUrl(rawUrl) ?: return null

        val keptParams = ArrayList<Pair<String, String>>(url.querySize)
        var tagValue: String? = null
        for (i in 0 until url.querySize) {
            val name = url.queryParameterName(i)
            val lower = name.lowercase()
            if (lower in strippedQueryKeys) continue
            val value = url.queryParameterValue(i).orEmpty()
            if (lower == "tag" && value.isNotBlank()) {
                tagValue = value.trim()
            }
            keptParams += name to value
        }
        keptParams.sortWith(compareBy<Pair<String, String>> { it.first.lowercase() }.thenBy { it.first }.thenBy { it.second })
        val sortedQuery = keptParams.joinToString("&") { (k, v) -> "$k=$v" }
        val canonicalPath = "/" + segs.joinToString("/")

        return if (!tagValue.isNullOrBlank()) {
            "mbimg:$canonicalPath?$sortedQuery"
        } else {
            val querySuffix = if (sortedQuery.isNotEmpty()) "?$sortedQuery" else ""
            "mbimg:${url.host.lowercase()}:${url.port}$canonicalPath$querySuffix"
        }
    }
}

/** Coil 3 全局拦截器：自动为 Emby/Jellyfin 图片请求注入去域名、去 token 的稳定缓存键。 */
class MediaImageCacheKeyInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val req = chain.request
        if (req.diskCacheKey != null && req.memoryCacheKey != null) return chain.proceed()
        val rawUrl = when (val d = req.data) {
            is String -> d
            is Uri -> d.toString()
            else -> return chain.proceed()
        }
        val stableKey = MediaImageCacheKey.normalize(rawUrl) ?: return chain.proceed()
        val updated = req.newBuilder().apply {
            if (req.diskCacheKey == null) diskCacheKey(stableKey)
            if (req.memoryCacheKey == null) memoryCacheKey(stableKey)
        }.build()
        return chain.withRequest(updated).proceed()
    }
}
