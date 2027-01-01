package app.cineark.tv.feature.metadata.providers

import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.net.execute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import kotlin.math.abs

/**
 * 豆瓣公开免登录元数据与评分提供器（m.douban.com rexxar API）。
 * - 搜索评分：GET /rexxar/api/v2/search/weixin?q={q}（单次请求返回 rating.value/count）
 * - 二级兜底：GET movie.douban.com/j/subject_suggest?q={q} → /rexxar/api/v2/{movie|tv}/{id}
 * - 公共榜单：GET /rexxar/api/v2/subject_collection/{id}/items?start=0&count=16
 */
class DoubanProvider(private val http: OkHttpClient) {

    private val base = "https://m.douban.com"
    private val json = Json { ignoreUnknownKeys = true }

    data class DoubanMovie(
        val id: String,
        val title: String,
        val rating: Double?,
        val year: Int?,
        val poster: String?,
        val genres: List<String>,
    )

    suspend fun searchByImdbId(
        imdbId: String,
        year: Int? = null,
        isTv: Boolean? = null,
    ): DoubanMovie? {
        val cleanImdb = imdbId.trim().lowercase()
        if (!IMDB_ID_REGEX.matches(cleanImdb)) return null
        val encoded = URLEncoder.encode(cleanImdb, "UTF-8")
        return runCatching {
            val req = Request.Builder()
                .url("$base/rexxar/api/v2/search/weixin?q=$encoded")
                .header("Referer", "https://m.douban.com/")
                .header("Accept", "application/json")
                .header("User-Agent", MOBILE_UA)
                .build()
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute null
                val items = json.parseToJsonElement(raw).jsonObject["items"] as? JsonArray
                    ?: return@execute null
                items.mapNotNull { elem ->
                    val wrapper = elem as? JsonObject ?: return@mapNotNull null
                    if (wrapper.str("layout") != "subject") return@mapNotNull null
                    val targetType = wrapper.str("target_type").lowercase()
                    if (targetType != "movie" && targetType != "tv") return@mapNotNull null
                    val target = wrapper["target"] as? JsonObject ?: return@mapNotNull null
                    val movie = mapItem(target) ?: return@mapNotNull null
                    val ratingCount = (target["rating"] as? JsonObject)?.int("count") ?: 0
                    val typeMatch = when (isTv) {
                        true -> if (targetType == "tv") 1 else 0
                        false -> if (targetType == "movie") 1 else 0
                        null -> 1
                    }
                    val yearPenalty = if (year != null && movie.year != null) -abs(movie.year - year) else 0
                    val score = typeMatch * 1000 + yearPenalty * 10 + (ratingCount / 10_000).coerceAtMost(50)
                    movie to score
                }
                    .filter { it.first.rating != null }
                    .maxByOrNull { it.second }
                    ?.first
            }
        }.getOrNull()
    }

    suspend fun search(query: String, year: Int? = null, isTv: Boolean? = null): DoubanMovie? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val encoded = URLEncoder.encode(q, "UTF-8")

        // 主路径：rexxar search/weixin 直接携带 rating.value / count / year / target_type
        val fromWeixin = runCatching {
            val req = Request.Builder()
                .url("$base/rexxar/api/v2/search/weixin?q=$encoded")
                .header("Referer", "https://m.douban.com/")
                .header("Accept", "application/json")
                .header("User-Agent", MOBILE_UA)
                .build()
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute null
                val items = json.parseToJsonElement(raw).jsonObject["items"] as? JsonArray
                    ?: return@execute null
                val candidates = items.mapNotNull { elem ->
                    val wrapper = elem as? JsonObject ?: return@mapNotNull null
                    if (wrapper.str("layout") != "subject") return@mapNotNull null
                    val targetType = wrapper.str("target_type").lowercase()
                    if (targetType != "movie" && targetType != "tv") return@mapNotNull null
                    val target = wrapper["target"] as? JsonObject ?: return@mapNotNull null
                    val movie = mapItem(target) ?: return@mapNotNull null
                    val ratingCount = (target["rating"] as? JsonObject)?.int("count") ?: 0
                    val score = scoreCandidate(
                        query = q,
                        queryYear = year,
                        queryIsTv = isTv,
                        title = movie.title,
                        year = movie.year,
                        targetType = targetType,
                        rating = movie.rating,
                        ratingCount = ratingCount,
                    )
                    movie to score
                }
                candidates
                    .filter { (movie, score) ->
                        if (movie.rating != null) score >= MIN_ACCEPT_SCORE
                        else score >= MIN_ACCEPT_UNRATED_SCORE
                    }
                    .maxByOrNull { it.second }
                    ?.first
            }
        }.getOrNull()
        if (fromWeixin != null) return fromWeixin

        // 二级兜底：movie.douban.com/j/subject_suggest + rexxar 详情（严控候选类型、标题相似度与年份防漂移）
        return runCatching {
            val suggestReq = Request.Builder()
                .url("https://movie.douban.com/j/subject_suggest?q=$encoded")
                .header("Referer", "https://movie.douban.com/")
                .header("Accept", "application/json")
                .header("User-Agent", DESKTOP_UA)
                .build()
            val pick = http.execute(suggestReq) { resp ->
                if (!resp.isSuccessful) return@execute null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute null
                val arr = json.parseToJsonElement(raw) as? JsonArray ?: return@execute null
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val rawType = o.str("type").lowercase()
                    if (rawType.isNotEmpty() && rawType != "movie" && rawType != "tv") return@mapNotNull null
                    val id = o.str("id").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val title = o.str("title").trim()
                    val subTitle = o.str("sub_title").trim()
                    val y = o.str("year").trim().toIntOrNull()
                    val episode = o.str("episode").trim()
                    val guessedTv = episode.isNotBlank() || rawType == "tv"
                    val score = scoreCandidate(
                        query = q,
                        queryYear = year,
                        queryIsTv = isTv,
                        title = title,
                        year = y,
                        targetType = if (guessedTv) "tv" else "movie",
                        rating = 1.0,
                        ratingCount = 1,
                        altTitle = subTitle,
                    )
                    Triple(id, isTv ?: guessedTv, score)
                }
                    .filter { it.third >= MIN_ACCEPT_SCORE }
                    .maxByOrNull { it.third }
            } ?: return@runCatching null
            detail(pick.first, isTv = pick.second)?.takeIf { d ->
                val ratingOk = d.rating != null && d.rating in 0.1..10.0
                val unratedHighConfidence = d.rating == null && pick.third >= MIN_ACCEPT_UNRATED_SCORE
                val yearOk = year == null || d.year == null || abs(d.year - year) <= 3
                (ratingOk || unratedHighConfidence) && yearOk
            }
        }.getOrNull()
    }

    suspend fun detail(id: String, isTv: Boolean = false): DoubanMovie? {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) return null
        val order = if (isTv) listOf("tv", "movie") else listOf("movie", "tv")
        for (kind in order) {
            val result = runCatching {
                val req = Request.Builder()
                    .url("$base/rexxar/api/v2/$kind/$cleanId")
                    .header("Referer", "https://m.douban.com/movie/subject/$cleanId/")
                    .header("Accept", "application/json")
                    .header("User-Agent", MOBILE_UA)
                    .build()
                http.execute(req) { resp ->
                    if (!resp.isSuccessful) return@execute null
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isBlank()) return@execute null
                    mapItem(json.parseToJsonElement(raw).jsonObject)
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    /** 拉取豆瓣公共榜单集合（如 tv_domestic / tv_animation / movie_real_time_hotest / movie_top250）。 */
    suspend fun fetchCollection(
        collectionId: String,
        mediaType: ChartMediaType,
        count: Int = 16,
    ): List<ChartWork> {
        val url = "$base/rexxar/api/v2/subject_collection/$collectionId/items?start=0&count=$count"
        val req = Request.Builder().url(url)
            .header("Referer", "https://m.douban.com/")
            .header("Accept", "application/json")
            .header("User-Agent", MOBILE_UA)
            .build()
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["subject_collection_items"] as? JsonArray ?: return@execute emptyList()
                val result = mutableListOf<ChartWork>()
                for (elem in arr) {
                    val o = elem as? JsonObject ?: continue
                    val id = o.str("id").trim().takeIf { it.isNotBlank() } ?: continue
                    val title = o.str("title").trim().takeIf { it.isNotBlank() } ?: continue
                    val picObj = o["pic"] as? JsonObject
                    val poster = picObj?.str("large")?.takeIf { it.startsWith("http") }
                        ?: picObj?.str("normal")?.takeIf { it.startsWith("http") }
                        ?: o.str("cover_url").takeIf { it.startsWith("http") }
                        ?: continue
                    val subtitle = o.str("card_subtitle")
                    val year = o.str("year").trim().toIntOrNull()
                        ?: YEAR_REGEX.find(subtitle)?.value?.toIntOrNull()
                    val ratingObj = o["rating"] as? JsonObject
                    val ratingCount = ratingObj?.int("count")
                    val ratingVal = ratingObj?.double("value") ?: 0.0
                    val rating = if (ratingVal > 0.0 && (ratingCount == null || ratingCount > 0)) {
                        ratingVal
                    } else null
                    val photos = o["photos"] as? JsonArray
                    val firstPhoto = photos?.firstOrNull()
                        ?.let { (it as? JsonPrimitive)?.contentOrNull }
                        ?.takeIf { it.startsWith("http") }
                    val overview = o.str("comment").trim()
                        .ifBlank { o.str("description").trim() }
                        .ifBlank { subtitle.trim() }
                        .takeIf { it.isNotBlank() }
                    val itemType = when (o.str("type").lowercase()) {
                        "movie" -> ChartMediaType.MOVIE
                        "tv" -> ChartMediaType.SERIES
                        else -> mediaType
                    }
                    result += ChartWork(
                        source = ChartSource.DOUBAN,
                        mediaType = itemType,
                        id = "douban:${itemType.name}:$id",
                        title = title,
                        year = year,
                        rating = rating,
                        posterUrl = poster,
                        backdropUrl = firstPhoto,
                        overview = overview,
                        doubanId = id,
                    )
                }
                result.distinctBy { it.doubanId }.take(count)
            }
        }.getOrDefault(emptyList())
    }

    internal fun scoreCandidate(
        query: String,
        queryYear: Int?,
        queryIsTv: Boolean?,
        title: String,
        year: Int?,
        targetType: String,
        rating: Double?,
        ratingCount: Int,
        altTitle: String = "",
    ): Int {
        val normQ = normalize(query)
        val normT = normalize(title)
        val normAlt = normalize(altTitle)
        val normQNoSeason = normalize(stripSeasonSuffix(query))
        val normTNoSeason = normalize(stripSeasonSuffix(title))
        if (normQ.isEmpty()) return Int.MIN_VALUE

        var score = when {
            normT == normQ || (normAlt.isNotBlank() && normAlt == normQ) -> 60
            normTNoSeason.isNotBlank() && (normTNoSeason == normQ || normTNoSeason == normQNoSeason) -> 55
            normT.startsWith(normQ) || (normQ.length >= 2 && normQ.startsWith(normT)) -> 28
            normQ.length >= 2 && (normT.contains(normQ) || (normAlt.isNotBlank() && normAlt.contains(normQ))) -> 12
            normQNoSeason.length >= 2 && normTNoSeason.contains(normQNoSeason) -> 10
            else -> return Int.MIN_VALUE
        }
        // 惩罚花絮/制作特辑/真人版/衍生条目（除非搜索词本身包含）
        for (kw in SPINOFF_KEYWORDS) {
            if (kw in title && kw !in query) score -= 30
        }
        if (queryIsTv != null) {
            score += if ((queryIsTv && targetType == "tv") || (!queryIsTv && targetType == "movie")) 25 else -20
        }
        if (queryYear != null && year != null) {
            val diff = abs(year - queryYear)
            score += when {
                diff == 0 -> 45
                diff == 1 -> 15
                diff == 2 -> -15
                diff in 3..5 -> -45
                else -> -75
            }
        }
        if (rating != null && rating in 0.1..10.0 && ratingCount > 0) {
            score += when {
                ratingCount >= 100_000 -> 24
                ratingCount >= 10_000 -> 16
                ratingCount >= 1_000 -> 8
                ratingCount < 100 -> -8
                else -> 0
            }
        } else {
            score -= 15
        }
        return score
    }

    private fun stripSeasonSuffix(s: String): String =
        SEASON_SUFFIX_REGEX.replace(s.trim(), "").trim()

    private fun normalize(s: String): String =
        s.lowercase().replace(NORMALIZE_REGEX, "")

    private fun mapItem(o: JsonObject): DoubanMovie? {
        val id = o.str("id").trim().takeIf { it.isNotBlank() } ?: return null
        val title = o.str("title").trim()
        val ratingObj = o["rating"] as? JsonObject
        val ratingCount = ratingObj?.int("count")
        val ratingVal = ratingObj?.double("value") ?: ratingObj?.double("average") ?: 0.0
        val rating = if (ratingVal in 0.1..10.0 && (ratingCount == null || ratingCount > 0)) ratingVal else null
        val picObj = o["pic"] as? JsonObject
        val poster = picObj?.str("large")?.takeIf { it.startsWith("http") }
            ?: picObj?.str("normal")?.takeIf { it.startsWith("http") }
            ?: o.str("cover_url").takeIf { it.startsWith("http") }
            ?: o.str("poster").takeIf { it.startsWith("http") }
        val genres = (o["genres"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { g -> g.isNotBlank() } }
            .orEmpty()
        val subtitle = o.str("card_subtitle")
        val year = o.str("year").trim().toIntOrNull()
            ?: YEAR_REGEX.find(subtitle)?.value?.toIntOrNull()
        return DoubanMovie(
            id = id,
            title = title,
            rating = rating,
            year = year,
            poster = poster,
            genres = genres,
        )
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

    companion object {
        internal const val MIN_ACCEPT_SCORE = 30
        internal const val MIN_ACCEPT_UNRATED_SCORE = 65
        private val IMDB_ID_REGEX = Regex("^tt\\d+$")
        private val SEASON_SUFFIX_REGEX = Regex("\\s*(?:第[一二三四五六七八九十百\\d]+[季部]|Season\\s*\\d+|S\\d{1,2})\\s*$", RegexOption.IGNORE_CASE)
        private val YEAR_REGEX = Regex("\\b(19|20)\\d{2}\\b")
        private val NORMALIZE_REGEX = Regex("[\\s:：·•\\-—_.,，。!！?？()（）\\[\\]【】]+")
        private val SPINOFF_KEYWORDS = listOf("幕后", "花絮", "特辑", "制作", "专场", "外传", "真人版", "记录", "纪录")
        private const val MOBILE_UA =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
