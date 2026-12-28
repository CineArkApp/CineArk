package app.cineark.tv.feature.metadata.providers

import app.cineark.tv.core.data.net.execute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

/**
 * IMDb 公开免登录评分提供器。
 * - 标题搜 ID：https://v3.sg.media-imdb.com/suggestion/x/{q}.json
 * - 详情评分：https://api.graphql.imdb.com/（携带 x-imdb-client-name: imdb-web-next，规避旧 caching 端点 403）
 * 统一使用 kotlinx.serialization 解析，确保纯 JVM 单元测试环境可靠运行。
 */
class ImdbProvider(private val http: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true }
    private val gql = "https://api.graphql.imdb.com/"
    private val suggestBase = "https://v3.sg.media-imdb.com/suggestion/x"

    private val query = """
        query TitleCompact(${'$'}id: ID!) {
          title(id: ${'$'}id) {
            id
            titleText { text }
            originalTitleText { text }
            ratingsSummary { aggregateRating voteCount }
            primaryImage { url }
            genres { genres { text } }
            releaseYear { year }
          }
        }
        """.trimIndent()

    data class ImdbTitle(
        val tt: String,
        val name: String,
        val rating: Double?,
        val posterUrl: String?,
        val genres: List<String>,
        val year: Int?,
        val originalTitle: String? = null,
    )

    /** 通过公开 suggestion 接口按片名查找最佳 IMDb ID（tt...）。 */
    suspend fun searchId(query: String, year: Int? = null, isTv: Boolean? = null): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val encoded = URLEncoder.encode(q, "UTF-8")
        val req = Request.Builder()
            .url("$suggestBase/$encoded.json")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute null
                val root = json.parseToJsonElement(raw).jsonObject
                val items = root["d"] as? JsonArray ?: return@execute null
                val candidates = items.mapNotNullIndexed { idx, elem ->
                    val o = elem as? JsonObject ?: return@mapNotNullIndexed null
                    val id = o.str("id").trim()
                    if (!IMDB_ID_REGEX.matches(id)) return@mapNotNullIndexed null
                    val title = o.str("l").trim()
                    val qid = o.str("qid").trim().lowercase()
                    val itemYear = o.int("y")
                    val rank = o.int("rank") ?: Int.MAX_VALUE
                    var score = (20 - idx.coerceAtMost(20)) * 2
                    if (isTv != null) {
                        val tvLike = qid == "tvseries" || qid == "tvminiseries" || qid == "tvspecial"
                        val movieLike = qid == "movie" || qid == "tvmovie" || qid == "video"
                        score += when {
                            isTv && tvLike -> 30
                            !isTv && movieLike -> 30
                            (isTv && movieLike) || (!isTv && tvLike) -> -25
                            else -> 0
                        }
                    }
                    if (year != null && itemYear != null) {
                        score += when {
                            itemYear == year -> 40
                            kotlin.math.abs(itemYear - year) == 1 -> 18
                            kotlin.math.abs(itemYear - year) >= 3 -> -20
                            else -> 0
                        }
                    }
                    if (title.equals(q, ignoreCase = true)) score += 25
                    if (rank < 10_000) score += 5
                    Triple(id, score, idx)
                }
                candidates.maxWithOrNull(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { -it.third })?.first
            }
        }.getOrNull()
    }

    suspend fun byId(tt: String): ImdbTitle? {
        val cleanId = tt.trim()
        if (!IMDB_ID_REGEX.matches(cleanId)) return null
        val body = buildJsonObject {
            put("query", query)
            put("variables", buildJsonObject { put("id", cleanId) })
        }.toString()
        val req = Request.Builder()
            .url(gql)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .header("x-imdb-client-name", "imdb-web-next")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute null
                val t = (json.parseToJsonElement(raw).jsonObject["data"] as? JsonObject)
                    ?.get("title") as? JsonObject
                    ?: return@execute null
                val name = (t["titleText"] as? JsonObject)?.str("text")?.takeIf { it.isNotBlank() } ?: ""
                val orig = (t["originalTitleText"] as? JsonObject)?.str("text")?.takeIf { it.isNotBlank() }
                val rating = (t["ratingsSummary"] as? JsonObject)?.double("aggregateRating")?.takeIf { it > 0.0 }
                val poster = (t["primaryImage"] as? JsonObject)?.str("url")?.takeIf { it.isNotBlank() }
                val genres = ((t["genres"] as? JsonObject)?.get("genres") as? JsonArray)
                    ?.mapNotNull { (it as? JsonObject)?.str("text")?.takeIf { g -> g.isNotBlank() } }
                    .orEmpty()
                val year = (t["releaseYear"] as? JsonObject)?.int("year")?.takeIf { it > 0 }
                ImdbTitle(
                    tt = t.str("id").ifBlank { cleanId },
                    name = name,
                    rating = rating,
                    posterUrl = poster,
                    genres = genres,
                    year = year,
                    originalTitle = orig,
                )
            }
        }.getOrNull()
    }

    private inline fun <T, R> List<T>.mapNotNullIndexed(transform: (Int, T) -> R?): List<R> {
        val out = ArrayList<R>(size)
        for (i in indices) {
            val v = transform(i, this[i])
            if (v != null) out.add(v)
        }
        return out
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

    companion object {
        private val IMDB_ID_REGEX = Regex("^tt\\d{5,}$")
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
