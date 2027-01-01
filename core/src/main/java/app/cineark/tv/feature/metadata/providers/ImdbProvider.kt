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
                    val score = scoreSuggestionCandidate(
                        query = q,
                        queryYear = year,
                        queryIsTv = isTv,
                        title = title,
                        qid = qid,
                        itemYear = itemYear,
                        rank = rank,
                        index = idx,
                    )
                    if (score == Int.MIN_VALUE) return@mapNotNullIndexed null
                    Triple(id, score, idx)
                }
                candidates
                    .filter { it.second >= MIN_ACCEPT_SCORE }
                    .maxWithOrNull(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { -it.third })
                    ?.first
            }
        }.getOrNull()
    }

    internal fun scoreSuggestionCandidate(
        query: String,
        queryYear: Int?,
        queryIsTv: Boolean?,
        title: String,
        qid: String,
        itemYear: Int?,
        rank: Int,
        index: Int,
    ): Int {
        val cleanQ = query.trim()
        val cleanT = title.trim()
        if (cleanQ.isEmpty() || cleanT.isEmpty()) return Int.MIN_VALUE
        val normQid = qid.trim().lowercase()
        if (normQid in REJECTED_QIDS) return Int.MIN_VALUE

        val tvLike = normQid in TV_QIDS
        val movieLike = normQid in MOVIE_QIDS
        // 严格类型隔离：剧集/综艺绝不允许在模糊搜索里跨类匹配为电影，电影也不匹配为剧集。
        if (queryIsTv == true && movieLike) return Int.MIN_VALUE
        if (queryIsTv == false && tvLike) return Int.MIN_VALUE

        val queryHasCjk = CJK_REGEX.containsMatchIn(cleanQ)
        val titleHasCjk = CJK_REGEX.containsMatchIn(cleanT)
        val crossScriptCjkToLatin = queryHasCjk && !titleHasCjk

        var score = (10 - index.coerceAtMost(10))
        if (crossScriptCjkToLatin) {
            // IMDb suggestion 支持中文别名反查英文主标题：仅允许前排且类型与年份高置信匹配，严防无关外片串入。
            if (index > 2) return Int.MIN_VALUE
            if (queryIsTv != null && !tvLike && !movieLike) return Int.MIN_VALUE
            if (queryYear != null) {
                if (itemYear == null || kotlin.math.abs(itemYear - queryYear) > 1) return Int.MIN_VALUE
            } else if (rank > 50_000) {
                return Int.MIN_VALUE
            }
            score += 18
        } else {
            val titleScore = computeTitleMatchScore(cleanQ, cleanT)
            if (titleScore == Int.MIN_VALUE) return Int.MIN_VALUE
            score += titleScore
        }

        if (queryIsTv != null) {
            score += when {
                queryIsTv && tvLike -> 30
                !queryIsTv && movieLike -> 30
                else -> -10
            }
        }
        if (queryYear != null && itemYear != null) {
            val diff = kotlin.math.abs(itemYear - queryYear)
            score += when {
                diff == 0 -> 40
                diff == 1 -> 18
                diff == 2 -> -15
                else -> -45
            }
            if (diff >= 4 && !cleanT.equals(cleanQ, ignoreCase = true)) return Int.MIN_VALUE
        }
        if (rank < 10_000) score += 5
        return score
    }

    private fun computeTitleMatchScore(query: String, title: String): Int {
        val normQ = normalize(query)
        val normT = normalize(title)
        if (normQ.isEmpty() || normT.isEmpty()) return Int.MIN_VALUE
        val normQNoSeason = normalize(stripSeasonSuffix(query))
        val normTNoSeason = normalize(stripSeasonSuffix(title))
        if (normT == normQ) return 60
        if (normQNoSeason.isNotEmpty() && normTNoSeason == normQNoSeason) return 55
        val shorter = minOf(normQ.length, normT.length)
        val longer = maxOf(normQ.length, normT.length)
        if (shorter >= 2 && (normT.startsWith(normQ) || normQ.startsWith(normT)) && shorter * 2 >= longer) {
            return 34
        }
        if (shorter >= 3 && (normT.contains(normQ) || normQ.contains(normT)) && shorter * 10 >= longer * 4) {
            return 22
        }
        val qTokens = tokenize(stripSeasonSuffix(query))
        val tTokens = tokenize(stripSeasonSuffix(title))
        if (qTokens.isNotEmpty() && tTokens.isNotEmpty()) {
            val overlap = qTokens.intersect(tTokens).size
            val ratio = overlap.toDouble() / maxOf(qTokens.size, tTokens.size)
            if (overlap >= 2 && ratio >= 0.6) return 26
        }
        return Int.MIN_VALUE
    }

    private fun stripSeasonSuffix(s: String): String =
        SEASON_SUFFIX_REGEX.replace(s.trim(), "").trim()

    private fun normalize(s: String): String =
        s.lowercase().replace(NORMALIZE_REGEX, "")

    private fun tokenize(s: String): Set<String> =
        s.lowercase()
            .split(TOKEN_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .toSet()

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
        internal const val MIN_ACCEPT_SCORE = 55
        private val IMDB_ID_REGEX = Regex("^tt\\d{5,}$")
        private val TV_QIDS = setOf("tvseries", "tvminiseries", "tvspecial", "tvshort")
        private val MOVIE_QIDS = setOf("movie", "tvmovie", "video")
        private val REJECTED_QIDS = setOf("videogame", "podcastseries", "podcastepisode", "musicvideo", "tvepisode")
        private val CJK_REGEX = Regex("[\\u4E00-\\u9FFF\\u3040-\\u30FF\\uAC00-\\uD7AF]")
        private val SEASON_SUFFIX_REGEX = Regex("\\s*(?:第[一二三四五六七八九十百\\d]+[季部]|Season\\s*\\d+|S\\d{1,2})\\s*$", RegexOption.IGNORE_CASE)
        private val NORMALIZE_REGEX = Regex("[\\s:：·•\\-—_.,，。!！?？()（）\\[\\]【】'\"`]+")
        private val TOKEN_SPLIT_REGEX = Regex("[^\\p{L}\\p{Nd}]+")
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
