package app.cineark.tv.feature.metadata.providers

import app.cineark.tv.core.data.net.execute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.abs

/**
 * Bangumi（bgm.tv）公开免登录番剧评分提供器。
 * POST https://api.bgm.tv/v0/search/subjects?limit=5（filter.type = [2] 仅动画）。
 */
class BangumiProvider(private val http: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true }

    data class BangumiSubject(
        val id: String,
        val title: String,
        val rating: Double,
        val year: Int?,
    )

    suspend fun search(title: String, year: Int? = null): BangumiSubject? {
        val q = title.trim()
        if (q.isEmpty()) return null
        val body = buildJsonObject {
            put("keyword", q)
            putJsonObject("filter") {
                putJsonArray("type") { add(JsonPrimitive(2)) }
            }
        }.toString()
        val req = Request.Builder()
            .url("https://api.bgm.tv/v0/search/subjects?limit=5")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json")
            .header("User-Agent", "CineArk/0.1.0")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute null
                val arr = json.parseToJsonElement(raw).jsonObject["data"] as? JsonArray
                    ?: return@execute null
                val normQ = normalize(q)
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val id = o.str("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val nameCn = o.str("name_cn").trim()
                    val nameOrig = o.str("name").trim()
                    val score = (o["rating"] as? JsonObject)?.double("score")?.takeIf { it > 0.0 }
                        ?: return@mapNotNull null
                    val subjectYear = o.str("date").take(4).toIntOrNull()
                    if (year != null && subjectYear != null && abs(subjectYear - year) > 1) {
                        return@mapNotNull null
                    }
                    val normCn = normalize(nameCn)
                    val normOrig = normalize(nameOrig)
                    val exact = normCn == normQ || normOrig == normQ
                    val prefix = normQ.length >= 2 && (normCn.startsWith(normQ) || normOrig.startsWith(normQ))
                    if (!exact && !prefix) return@mapNotNull null
                    val matchScore = (if (exact) 50 else 20) +
                        (if (year != null && subjectYear == year) 20 else 0)
                    BangumiSubject(
                        id = id,
                        title = nameCn.ifBlank { nameOrig },
                        rating = score,
                        year = subjectYear,
                    ) to matchScore
                }.maxByOrNull { it.second }?.first
            }
        }.getOrNull()
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

    companion object {
        private val NORMALIZE_REGEX = Regex("[\\s:：·•\\-—_.,，。!！?？()（）\\[\\]【】]+")
        private val ANIME_GENRE_TOKENS = listOf("动画", "animation", "anime", "番剧", "国漫", "日番", "动漫")
        private val JAPANESE_KANA_REGEX = Regex("[\\u3040-\\u30FF]")

        private fun normalize(s: String): String = s.lowercase().replace(NORMALIZE_REGEX, "")

        internal fun isLikelyAnime(genres: List<String>, title: String, originalTitle: String?): Boolean {
            if (genres.any { g -> ANIME_GENRE_TOKENS.any { tok -> g.contains(tok, ignoreCase = true) } }) {
                return true
            }
            if (JAPANESE_KANA_REGEX.containsMatchIn(title)) return true
            if (!originalTitle.isNullOrBlank() && JAPANESE_KANA_REGEX.containsMatchIn(originalTitle)) return true
            return false
        }
    }
}
