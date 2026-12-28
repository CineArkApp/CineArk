package app.cineark.tv.feature.metadata.providers

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.net.execute
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.roundToInt

/**
 * Rotten Tomatoes 公开免登录评分提供器。
 * 解析页面 JSON-LD aggregateRating.ratingValue（已为 0..100 百分制，避免重复乘 10）。
 */
class RottenTomatoesProvider(private val http: OkHttpClient) {

    /** 兼容旧调用：若传入 IMDb tt ID 直接返回 null（RT 路径仅接受英文片名 slug）。 */
    suspend fun criticScore(imdbOrSlug: String): Int? {
        val clean = imdbOrSlug.trim()
        if (clean.isEmpty() || IMDB_ID_REGEX.matches(clean)) return null
        return fetchPathScore("/m/$clean")
    }

    /** 按英文片名 slug + 年份/类型拉取番茄新鲜度（1..100%）。 */
    suspend fun fetchScore(englishTitle: String?, year: Int?, isTv: Boolean = false): Int? {
        val slug = englishTitle?.let(::toSlug) ?: return null
        val candidates = if (isTv) {
            listOf("/tv/$slug")
        } else {
            buildList {
                add("/m/$slug")
                if (year != null && year > 1900) add("/m/${slug}_$year")
            }
        }
        for (path in candidates) {
            val score = fetchPathScore(path)
            if (score != null) return score
        }
        return null
    }

    private suspend fun fetchPathScore(path: String): Int? {
        val url = "https://www.rottentomatoes.com$path"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36 CineArk/${clientPlatform.versionName}")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val html = resp.body?.string().orEmpty()
                parseCriticScorePercent(html)
            }
        }.getOrNull()
    }

    companion object {
        private val IMDB_ID_REGEX = Regex("^tt\\d+$", RegexOption.IGNORE_CASE)
        private val RATING_VALUE_REGEX = Regex(""""ratingValue"\s*:\s*"?([\d.]+)"?""")
        private val NON_ASCII_WORD_REGEX = Regex("[^a-z0-9]+")

        internal fun toSlug(title: String): String? {
            val cleaned = title
                .lowercase()
                .replace("&", " and ")
                .replace("'", "")
                .trim()
            if (cleaned.isEmpty()) return null
            // 纯非 ASCII（如纯中文标题）不生成无效 slug。
            if (cleaned.none { it in 'a'..'z' || it in '0'..'9' }) return null
            // 混排仅当 ASCII 字母数字占主导时使用。
            val asciiChars = cleaned.count { it in 'a'..'z' || it in '0'..'9' }
            val nonAsciiChars = cleaned.count { it.code > 127 }
            if (nonAsciiChars > asciiChars) return null
            val slug = cleaned.replace(NON_ASCII_WORD_REGEX, "_").trim('_')
            return slug.takeIf { it.isNotBlank() }
        }

        internal fun parseCriticScorePercent(html: String): Int? {
            val m = RATING_VALUE_REGEX.find(html) ?: return null
            val raw = m.groupValues[1].toDoubleOrNull() ?: return null
            if (raw <= 0.0) return null
            val pct = if (raw <= 10.0) (raw * 10.0).roundToInt() else raw.roundToInt()
            return pct.takeIf { it in 1..100 }
        }
    }
}
