package app.cineark.tv.feature.metadata.providers

import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.net.RequestBackoffException
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.ExternalIds
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.feature.metadata.Trailer
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request

enum class TmdbSearchFailureReason {
    UNAUTHORIZED,
    RATE_LIMITED,
    SERVICE_UNAVAILABLE,
    NETWORK_ERROR,
    INVALID_RESPONSE,
    HTTP_ERROR,
}

/** TMDB 列表搜索业务异常：仅承载面向用户的安全错误文案，不附带底层异常原文、URL、令牌或响应正文。 */
class TmdbSearchException(
    val reason: TmdbSearchFailureReason,
    val statusCode: Int? = null,
    override val message: String,
) : IOException(message)

/**
 * TMDB 元数据提供器，端点：
 *   搜索  api.themoviedb.org/3/search/{movie|tv}?query=&year=/first_air_date_year=&language=&api_key=
 *   详情  api.themoviedb.org/3/movie/{id}?append_to_response=credits,videos,external_ids
 *   图片  image.tmdb.org/t/p/{size}/{path}
 * 无 Key 时兜底：搜索走 Wikipedia API（zh + en），详情同样走 Wikipedia 摘要，
 * 保证未配置 TMDB Key 的设备搜索/详情页仍有基本内容。
 */
class TmdbProvider(
    private val http: OkHttpClient,
    private val apiKeyProvider: () -> String,
) {
    constructor(http: OkHttpClient, apiKey: String) : this(http, { apiKey })

    private val json = Json { ignoreUnknownKeys = true }
    private val base = "https://api.themoviedb.org/3"
    private val img = "https://image.tmdb.org/t/p"

    private fun currentKey(): String = apiKeyProvider().trim()

    private fun buildTmdbRequest(pathAndQuery: String, apiKey: String): Request {
        val isBearer = apiKey.length > 40 && '.' in apiKey
        val url = if (isBearer) "$base/$pathAndQuery" else {
            val sep = if ('?' in pathAndQuery) "&" else "?"
            "$base/$pathAndQuery${sep}api_key=$apiKey"
        }
        return Request.Builder().url(url).apply {
            header("Accept", "application/json")
            if (isBearer) header("Authorization", "Bearer $apiKey")
        }.build()
    }

    suspend fun search(
        query: String,
        year: Int?,
        isTv: Boolean = false,
        language: String = "zh-CN",
    ): Long? {
        val apiKey = currentKey()
        val cleanQuery = query.trim()
        if (apiKey.isEmpty() || cleanQuery.isEmpty()) return null
        val kind = if (isTv) "tv" else "movie"
        val sb = StringBuilder("search/$kind?query=")
            .append(java.net.URLEncoder.encode(cleanQuery, "UTF-8"))
            .append("&language=").append(language)
        if (year != null) {
            sb.append(if (isTv) "&first_air_date_year=" else "&year=").append(year)
        }
        val req = buildTmdbRequest(sb.toString(), apiKey)
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val results = (json.parseToJsonElement(resp.body!!.string()).jsonObject["results"] as? JsonArray)
                    ?: return@execute null
                val objects = results.mapNotNull { it as? JsonObject }
                if (objects.isEmpty()) return@execute null
                val hasAnyTitle = objects.any { o ->
                    o.str("title").isNotBlank() || o.str("name").isNotBlank() ||
                        o.str("original_title").isNotBlank() || o.str("original_name").isNotBlank()
                }
                if (!hasAnyTitle) {
                    return@execute objects.firstOrNull()?.long("id")
                }
                val scored = objects.mapIndexedNotNull { idx, o ->
                    val id = o.long("id") ?: return@mapIndexedNotNull null
                    val primary = if (isTv) o.str("name").ifBlank { o.str("title") } else o.str("title").ifBlank { o.str("name") }
                    val original = if (isTv) o.str("original_name").ifBlank { o.str("original_title") } else o.str("original_title").ifBlank { o.str("original_name") }
                    val dateRaw = if (isTv) o.str("first_air_date").ifBlank { o.str("release_date") } else o.str("release_date").ifBlank { o.str("first_air_date") }
                    val itemYear = dateRaw.take(4).toIntOrNull()
                    val score = scoreTmdbCandidate(
                        query = cleanQuery,
                        queryYear = year,
                        primaryTitle = primary,
                        originalTitle = original,
                        itemYear = itemYear,
                        index = idx,
                    )
                    if (score == Int.MIN_VALUE) return@mapIndexedNotNull null
                    Triple(id, score, idx)
                }
                scored
                    .filter { it.second >= MIN_ACCEPT_TMDB_SCORE }
                    .maxWithOrNull(compareBy<Triple<Long, Int, Int>> { it.second }.thenByDescending { -it.third })
                    ?.first
            }
        }.getOrNull()
    }

    internal fun scoreTmdbCandidate(
        query: String,
        queryYear: Int?,
        primaryTitle: String,
        originalTitle: String,
        itemYear: Int?,
        index: Int,
    ): Int {
        val normQ = normalizeTmdbTitle(query)
        val normQNoSeason = normalizeTmdbTitle(stripTmdbSeasonSuffix(query))
        if (normQ.isEmpty()) return Int.MIN_VALUE
        val titles = listOf(primaryTitle, originalTitle).filter { it.isNotBlank() }
        if (titles.isEmpty()) return Int.MIN_VALUE

        var bestTitleScore = Int.MIN_VALUE
        for (t in titles) {
            val normT = normalizeTmdbTitle(t)
            val normTNoSeason = normalizeTmdbTitle(stripTmdbSeasonSuffix(t))
            val ts = when {
                normT == normQ -> 60
                normQNoSeason.isNotEmpty() && (normTNoSeason == normQ || normTNoSeason == normQNoSeason) -> 55
                minOf(normQ.length, normT.length) >= 2 &&
                    (normT.startsWith(normQ) || normQ.startsWith(normT)) &&
                    minOf(normQ.length, normT.length) * 2 >= maxOf(normQ.length, normT.length) -> 34
                minOf(normQ.length, normT.length) >= 3 &&
                    (normT.contains(normQ) || normQ.contains(normT)) &&
                    minOf(normQ.length, normT.length) * 10 >= maxOf(normQ.length, normT.length) * 4 -> 22
                else -> Int.MIN_VALUE
            }
            if (ts > bestTitleScore) bestTitleScore = ts
        }
        val crossScriptFallback = bestTitleScore == Int.MIN_VALUE &&
            index <= 1 &&
            query.any { it.code >= 0x2E80 } &&
            titles.all { t -> t.none { it.code >= 0x2E80 } } &&
            queryYear != null &&
            itemYear != null &&
            kotlin.math.abs(itemYear - queryYear) <= 1
        if (bestTitleScore == Int.MIN_VALUE) {
            if (!crossScriptFallback) return Int.MIN_VALUE
            bestTitleScore = 24
        }

        var score = bestTitleScore + (8 - index.coerceAtMost(8))
        if (queryYear != null && itemYear != null) {
            val diff = kotlin.math.abs(itemYear - queryYear)
            score += when {
                diff == 0 -> 35
                diff == 1 -> 15
                diff == 2 -> -15
                else -> -45
            }
            if (diff >= 4 && bestTitleScore < 55) return Int.MIN_VALUE
        }
        return score
    }

    private fun stripTmdbSeasonSuffix(s: String): String =
        TMDB_SEASON_SUFFIX_REGEX.replace(s.trim(), "").trim()

    private fun normalizeTmdbTitle(s: String): String =
        s.lowercase().replace(TMDB_NORMALIZE_REGEX, "")

    /** 搜索候选列表（供搜索页使用）：movie + tv 双源合并，按 mediaType 分组标记。 */
    suspend fun searchMovies(query: String): List<SearchHit> {
        val apiKey = currentKey()
        if (apiKey.isEmpty()) return wikipediaSearch(query)
        if (query.isBlank()) return emptyList()
        return coroutineScope {
            val movies = async { searchType(query, "movie", apiKey) }
            val tv = async { searchType(query, "tv", apiKey) }
            val movieResult = movies.await()
            val tvResult = tv.await()
            when {
                movieResult is SearchBranchResult.Success && tvResult is SearchBranchResult.Success ->
                    // 同类型内部去重，保留电影优先的展示顺序。
                    movieResult.hits.distinctBy { it.id } + tvResult.hits.distinctBy { it.id }
                movieResult is SearchBranchResult.Success -> movieResult.hits.distinctBy { it.id }
                tvResult is SearchBranchResult.Success -> tvResult.hits.distinctBy { it.id }
                else -> throw selectPrimaryFailure(
                    (movieResult as SearchBranchResult.Failure).failure,
                    (tvResult as SearchBranchResult.Failure).failure,
                ).toException()
            }
        }
    }

    /** Wikipedia 兜底搜索（无 TMDB Key 时）：zh 优先，miss 再 en；标题/摘要/缩略图。 */
    private suspend fun wikipediaSearch(query: String): List<SearchHit> {
        if (query.isBlank()) return emptyList()
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val zh = wikipediaSearchLang(q, "zh")
        if (zh.isNotEmpty()) return zh
        return wikipediaSearchLang(q, "en")
    }

    private suspend fun wikipediaSearchLang(q: String, lang: String): List<SearchHit> = runCatching {
        val url = "https://${lang}.wikipedia.org/w/api.php?action=query&list=search&srsearch=$q&srlimit=12&format=json&utf8=1"
        val req = Request.Builder().url(url)
            .header("User-Agent", "CineArk/0.1.0")
            .build()
        http.execute(req) { resp ->
            if (!resp.isSuccessful) return@execute emptyList()
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            val pages = (root["query"]?.jsonObject?.get("search") as? JsonArray) ?: return@execute emptyList()
            pages.mapNotNull { elem ->
                val o = elem as? JsonObject ?: return@mapNotNull null
                val title = o.str("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                // mediawiki 摘要有 HTML 标签，粗剥。
                val snippet = o.str("snippet").replace(Regex("<[^>]+>"), "").takeIf { it.isNotBlank() }
                SearchHit(
                    id = title.hashCode().toLong(),
                    title = title,
                    year = null,
                    tmdbRating = null,
                    posterUrl = null,
                    overview = snippet,
                    mediaType = "wiki",
                )
            }
        }
    }.getOrDefault(emptyList())

    /** Wikipedia 摘要兜底详情（无 TMDB Key 时）：标题/摘要/缩略图/年份。 */
    suspend fun wikipediaSummary(title: String): AggregatedMetadata? {
        if (title.isBlank()) return null
        val q = java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
        for (lang in listOf("zh", "en")) {
            val md = runCatching {
                val url = "https://${lang}.wikipedia.org/api/rest_v1/page/summary/$q"
                val req = Request.Builder().url(url)
                    .header("User-Agent", "CineArk/0.1.0")
                    .build()
                http.execute(req) { resp ->
                    if (!resp.isSuccessful) return@execute null
                    val o = json.parseToJsonElement(resp.body!!.string()).jsonObject
                    val pageType = o.str("type")
                    val extract = o.str("extract").takeIf { it.isNotBlank() } ?: return@execute null
                    if (app.cineark.tv.feature.metadata.isWikipediaDisambiguation(pageType, extract)) {
                        return@execute null
                    }
                    val thumb = (o["thumbnail"] as? JsonObject)?.str("source")?.takeIf { it.isNotBlank() }
                    val pageUrl = o.str("content_url").takeIf { it.isNotBlank() }
                    val year = o.str("extract").let { ex ->
                        Regex("(19|20)\\d{2}").find(ex)?.value?.toIntOrNull()
                    }
                    AggregatedMetadata(
                        title = o.str("title").ifBlank { title },
                        year = year,
                        overview = extract,
                        posterUrl = thumb,
                        backdropUrl = thumb,
                        externalIds = ExternalIds(tmdb = pageUrl),
                    )
                }
            }.getOrNull()
            if (md != null) return md
        }
        return null
    }

    private data class TmdbSearchFailure(
        val reason: TmdbSearchFailureReason,
        val statusCode: Int? = null,
        val message: String,
    ) {
        fun toException(): TmdbSearchException = TmdbSearchException(
            reason = reason,
            statusCode = statusCode,
            message = message,
        )
    }

    private sealed interface SearchBranchResult {
        data class Success(val hits: List<SearchHit>) : SearchBranchResult
        data class Failure(val failure: TmdbSearchFailure) : SearchBranchResult
    }

    private fun httpSearchFailure(code: Int): TmdbSearchFailure = when (code) {
        401, 403 -> TmdbSearchFailure(
            reason = TmdbSearchFailureReason.UNAUTHORIZED,
            statusCode = code,
            message = "TMDB 认证失败，请检查 API Key 或令牌 (HTTP $code)",
        )
        408 -> TmdbSearchFailure(
            reason = TmdbSearchFailureReason.NETWORK_ERROR,
            statusCode = code,
            message = "TMDB 请求超时，请检查网络后重试 (HTTP $code)",
        )
        429 -> TmdbSearchFailure(
            reason = TmdbSearchFailureReason.RATE_LIMITED,
            statusCode = code,
            message = "TMDB 请求过于频繁，请稍后重试 (HTTP $code)",
        )
        in 500..599 -> TmdbSearchFailure(
            reason = TmdbSearchFailureReason.SERVICE_UNAVAILABLE,
            statusCode = code,
            message = "TMDB 服务暂时不可用，请稍后重试 (HTTP $code)",
        )
        else -> TmdbSearchFailure(
            reason = TmdbSearchFailureReason.HTTP_ERROR,
            statusCode = code,
            message = "TMDB 请求异常，请稍后重试 (HTTP $code)",
        )
    }

    private fun backoffSearchFailure(e: RequestBackoffException): TmdbSearchFailure {
        val msg = e.message.orEmpty()
        return when {
            "429" in msg || "限流" in msg -> httpSearchFailure(429)
            "401" in msg || "认证" in msg -> httpSearchFailure(401)
            "无权限" in msg -> httpSearchFailure(403)
            else -> TmdbSearchFailure(
                reason = TmdbSearchFailureReason.SERVICE_UNAVAILABLE,
                statusCode = null,
                message = "TMDB 服务暂时不可用，请稍后重试",
            )
        }
    }

    private fun networkSearchFailure(e: IOException): TmdbSearchFailure = TmdbSearchFailure(
        reason = TmdbSearchFailureReason.NETWORK_ERROR,
        statusCode = null,
        message = if (e is SocketTimeoutException) {
            "TMDB 请求超时，请检查网络后重试"
        } else {
            "TMDB 网络错误，请检查网络后重试"
        },
    )

    private fun invalidResponseSearchFailure(): TmdbSearchFailure = TmdbSearchFailure(
        reason = TmdbSearchFailureReason.INVALID_RESPONSE,
        statusCode = null,
        message = "TMDB 响应数据异常，请稍后重试",
    )

    private fun invalidKeyFormatSearchFailure(): TmdbSearchFailure = TmdbSearchFailure(
        reason = TmdbSearchFailureReason.UNAUTHORIZED,
        statusCode = null,
        message = "TMDB 密钥格式无效，请检查 API Key 或令牌",
    )

    private fun failurePriority(reason: TmdbSearchFailureReason): Int = when (reason) {
        TmdbSearchFailureReason.UNAUTHORIZED -> 0
        TmdbSearchFailureReason.RATE_LIMITED -> 1
        TmdbSearchFailureReason.SERVICE_UNAVAILABLE -> 2
        TmdbSearchFailureReason.NETWORK_ERROR -> 3
        TmdbSearchFailureReason.INVALID_RESPONSE -> 4
        TmdbSearchFailureReason.HTTP_ERROR -> 5
    }

    private fun selectPrimaryFailure(
        movieFailure: TmdbSearchFailure,
        tvFailure: TmdbSearchFailure,
    ): TmdbSearchFailure {
        val moviePrio = failurePriority(movieFailure.reason)
        val tvPrio = failurePriority(tvFailure.reason)
        return when {
            tvPrio < moviePrio -> tvFailure
            moviePrio < tvPrio -> movieFailure
            movieFailure.statusCode == null && tvFailure.statusCode != null -> tvFailure
            else -> movieFailure
        }
    }

    /** 单类型搜索（movie / tv）。 */
    private suspend fun searchType(query: String, type: String, apiKey: String = currentKey()): SearchBranchResult {
        if (apiKey.isEmpty() || query.isBlank()) return SearchBranchResult.Success(emptyList())
        val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
        val req = try {
            buildTmdbRequest("search/$type?query=$encodedQuery", apiKey)
        } catch (_: IllegalArgumentException) {
            return SearchBranchResult.Failure(invalidKeyFormatSearchFailure())
        }
        return try {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) {
                    return@execute SearchBranchResult.Failure(httpSearchFailure(resp.code))
                }
                val rawBody = resp.body?.string()?.takeIf { it.isNotBlank() }
                    ?: return@execute SearchBranchResult.Failure(invalidResponseSearchFailure())
                val root = json.parseToJsonElement(rawBody) as? JsonObject
                    ?: return@execute SearchBranchResult.Failure(invalidResponseSearchFailure())
                val arr = root["results"] as? JsonArray
                    ?: return@execute SearchBranchResult.Failure(invalidResponseSearchFailure())
                var hasObjectElement = false
                val hits = arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    hasObjectElement = true
                    val title = o.str("title").ifBlank { o.str("name") }.ifBlank { o.str("original_title") }
                    if (title.isBlank()) return@mapNotNull null
                    val year = o.str("release_date").take(4).toIntOrNull()
                        ?: o.str("first_air_date").take(4).toIntOrNull()
                    SearchHit(
                        id = o.long("id") ?: 0L,
                        title = title,
                        year = year,
                        tmdbRating = o.double("vote_average")?.takeIf { it > 0 },
                        posterUrl = o.str("poster_path").takeIf { it.isNotBlank() }?.let { "$img/w185$it" },
                        overview = o.str("overview").takeIf { it.isNotBlank() },
                        mediaType = if (type == "tv") "tv" else "movie",
                    )
                }
                if (arr.isNotEmpty() && !hasObjectElement) {
                    return@execute SearchBranchResult.Failure(invalidResponseSearchFailure())
                }
                SearchBranchResult.Success(hits)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: RequestBackoffException) {
            currentCoroutineContext().ensureActive()
            SearchBranchResult.Failure(backoffSearchFailure(e))
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            SearchBranchResult.Failure(networkSearchFailure(e))
        } catch (_: SerializationException) {
            currentCoroutineContext().ensureActive()
            SearchBranchResult.Failure(invalidResponseSearchFailure())
        } catch (_: IllegalArgumentException) {
            currentCoroutineContext().ensureActive()
            SearchBranchResult.Failure(invalidResponseSearchFailure())
        }
    }

    /** 搜索命中摘要。 */
    data class SearchHit(
        val id: Long,
        val title: String,
        val year: Int?,
        val tmdbRating: Double?,
        val posterUrl: String?,
        val overview: String?,
        val mediaType: String = "movie",
    )

    suspend fun detail(id: Long): AggregatedMetadata? = detail(id, isTv = false)

    suspend fun detail(id: Long, isTv: Boolean, language: String = "zh-CN"): AggregatedMetadata? {
        val apiKey = currentKey()
        if (apiKey.isEmpty()) return null
        val kind = if (isTv) "tv" else "movie"
        val req = buildTmdbRequest("$kind/$id?append_to_response=external_ids,credits,videos&language=$language", apiKey)
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) return@execute null
            val o = json.parseToJsonElement(resp.body!!.string()).jsonObject
            val ext = o["external_ids"] as? JsonObject
            val genres = (o["genres"] as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.str("name")?.takeIf { n -> n.isNotBlank() } }
                ?: emptyList()
            // 演职员（credits.cast 前 12 位）。
            val castMembers = ((o["credits"] as? JsonObject)?.get("cast") as? JsonArray)
                ?.mapNotNull { elem ->
                    val c = elem as? JsonObject ?: return@mapNotNull null
                    val name = c.str("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    CastMember(
                        name = name,
                        character = c.str("character").takeIf { it.isNotBlank() },
                        profileUrl = c.str("profile_path").takeIf { it.isNotBlank() }?.let { "$img/w185$it" },
                        tmdbPersonId = c.long("id"),
                    )
                }
                ?.take(12)
                ?: emptyList()
            // 预告片（videos.results 中 YouTube Trailer/Teaser/Clip，最多 6 条）。
            val trailers = ((o["videos"] as? JsonObject)?.get("results") as? JsonArray)
                ?.mapNotNull { elem ->
                    val v = elem as? JsonObject ?: return@mapNotNull null
                    val site = v.str("site").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val key = v.str("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    Trailer(
                        name = v.str("name").ifBlank { "预告片" },
                        site = site,
                        key = key,
                        publishedAt = v.str("published_at").takeIf { it.isNotBlank() },
                    )
                }
                ?.filter { it.site.equals("YouTube", true) }
                ?.take(6)
                ?: emptyList()
            val title = o.str("title").ifBlank { o.str("name") }
            val originalTitle = o.str("original_title").ifBlank { o.str("original_name") }.takeIf { it.isNotBlank() }
            val originalLanguage = o.str("original_language").takeIf { it.isNotBlank() }
            val year = o.str("release_date").take(4).toIntOrNull()
                ?: o.str("first_air_date").take(4).toIntOrNull()
            AggregatedMetadata(
                title = title,
                originalTitle = originalTitle,
                originalLanguage = originalLanguage,
                year = year,
                overview = o.str("overview").takeIf { it.isNotBlank() },
                posterUrl = o.str("poster_path").takeIf { it.isNotBlank() }?.let { "$img/w500$it" },
                backdropUrl = o.str("backdrop_path").takeIf { it.isNotBlank() }?.let { "$img/w1280$it" },
                genres = genres,
                ratings = Ratings(tmdb = o.double("vote_average")?.takeIf { it > 0 }),
                externalIds = ExternalIds(
                    tmdb = id.toString(),
                    imdb = ext?.str("imdb_id")?.takeIf { it.isNotBlank() },
                ),
                cast = castMembers,
                trailers = trailers,
            )
        }
    }

    /** 拉取 TMDB 公共影视榜单（今日热门电影/剧集、高分电影/剧集）。 */
    suspend fun fetchChart(chart: HomeChart, language: String = "zh-CN"): List<ChartWork> {
        val apiKey = currentKey()
        if (apiKey.isEmpty() || chart.source != ChartSource.TMDB) return emptyList()
        val path = when (chart) {
            HomeChart.TRENDING_MOVIES -> "trending/movie/day?language=$language"
            HomeChart.TRENDING_SERIES -> "trending/tv/day?language=$language"
            HomeChart.TOP_RATED_MOVIES ->
                "discover/movie?sort_by=vote_average.desc&vote_count.gte=10000&without_genres=99&language=$language"
            HomeChart.TOP_RATED_SERIES ->
                "discover/tv?sort_by=vote_average.desc&vote_count.gte=2000&without_genres=16,10762,10763,10764,10767&language=$language"
            HomeChart.DOMESTIC_SERIES, HomeChart.ANIMATION -> return emptyList()
        }
        val req = buildTmdbRequest(path, apiKey)
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val arr = (json.parseToJsonElement(resp.body!!.string()).jsonObject["results"] as? JsonArray)
                    ?: return@execute emptyList()
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val id = o.long("id") ?: return@mapNotNull null
                    val title = o.str("title").ifBlank { o.str("name") }.ifBlank { o.str("original_title") }
                    if (title.isBlank()) return@mapNotNull null
                    val posterPath = o.str("poster_path").takeIf { it.startsWith("/") }
                    val backdropPath = o.str("backdrop_path").takeIf { it.startsWith("/") }
                    if (posterPath == null && backdropPath == null) return@mapNotNull null
                    val year = o.str("release_date").take(4).toIntOrNull()
                        ?: o.str("first_air_date").take(4).toIntOrNull()
                    val rating = o.double("vote_average")?.takeIf { it > 0.0 }
                    ChartWork(
                        source = ChartSource.TMDB,
                        mediaType = chart.mediaType,
                        id = "tmdb:${chart.mediaType.name}:$id",
                        title = title,
                        year = year,
                        rating = rating,
                        posterUrl = posterPath?.let { "$img/w342$it" },
                        backdropUrl = backdropPath?.let { "$img/w780$it" },
                        overview = o.str("overview").takeIf { it.isNotBlank() },
                        tmdbId = id,
                    )
                }.distinctBy { it.tmdbId }.take(16)
            }
        }.getOrDefault(emptyList())
    }

    @Serializable
    data class PersonTmdbDetail(
        val id: Long,
        val name: String,
        val biography: String? = null,
        val birthday: String? = null,
        val deathday: String? = null,
        val placeOfBirth: String? = null,
        val profileUrl: String? = null,
        val credits: List<ChartWork> = emptyList(),
    )

    suspend fun searchPersonId(name: String, language: String = "zh-CN"): Long? {
        val apiKey = currentKey()
        val q = name.trim()
        if (apiKey.isEmpty() || q.isEmpty()) return null
        val encoded = java.net.URLEncoder.encode(q, "UTF-8")
        val req = buildTmdbRequest("search/person?query=$encoded&language=$language", apiKey)
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val arr = (json.parseToJsonElement(resp.body!!.string()).jsonObject["results"] as? JsonArray)
                    ?: return@execute null
                (arr.firstOrNull() as? JsonObject)?.long("id")
            }
        }.getOrNull()
    }

    suspend fun personDetail(personId: Long, language: String = "zh-CN"): PersonTmdbDetail? {
        val apiKey = currentKey()
        if (apiKey.isEmpty() || personId <= 0L) return null
        val req = buildTmdbRequest("person/$personId?append_to_response=combined_credits&language=$language", apiKey)
        return runCatching {
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val o = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val name = o.str("name").takeIf { it.isNotBlank() } ?: return@execute null
                val castArr = ((o["combined_credits"] as? JsonObject)?.get("cast") as? JsonArray).orEmpty()
                val credits = castArr.mapNotNull { elem ->
                    val c = elem as? JsonObject ?: return@mapNotNull null
                    val cid = c.long("id") ?: return@mapNotNull null
                    val mediaType = c.str("media_type").lowercase()
                    if (mediaType != "movie" && mediaType != "tv") return@mapNotNull null
                    val title = c.str("title").ifBlank { c.str("name") }.ifBlank { c.str("original_title") }
                    if (title.isBlank()) return@mapNotNull null
                    val posterPath = c.str("poster_path").takeIf { it.startsWith("/") }
                    val backdropPath = c.str("backdrop_path").takeIf { it.startsWith("/") }
                    val year = c.str("release_date").take(4).toIntOrNull()
                        ?: c.str("first_air_date").take(4).toIntOrNull()
                    ChartWork(
                        source = ChartSource.TMDB,
                        mediaType = if (mediaType == "tv") ChartMediaType.SERIES else ChartMediaType.MOVIE,
                        id = "tmdb:$mediaType:$cid",
                        title = title,
                        year = year,
                        rating = c.double("vote_average")?.takeIf { it > 0.0 },
                        posterUrl = posterPath?.let { "$img/w342$it" },
                        backdropUrl = backdropPath?.let { "$img/w780$it" } ?: posterPath?.let { "$img/w500$it" },
                        overview = c.str("overview").takeIf { it.isNotBlank() },
                        tmdbId = cid,
                    )
                }.distinctBy { it.tmdbId to it.mediaType }.take(24)
                PersonTmdbDetail(
                    id = personId,
                    name = name,
                    biography = o.str("biography").takeIf { it.isNotBlank() },
                    birthday = o.str("birthday").takeIf { it.isNotBlank() },
                    deathday = o.str("deathday").takeIf { it.isNotBlank() },
                    placeOfBirth = o.str("place_of_birth").takeIf { it.isNotBlank() },
                    profileUrl = o.str("profile_path").takeIf { it.startsWith("/") }?.let { "$img/w342$it" },
                    credits = credits,
                )
            }
        }.getOrNull()
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

    private companion object {
        const val MIN_ACCEPT_TMDB_SCORE = 40
        val TMDB_SEASON_SUFFIX_REGEX = Regex("\\s*(?:第[一二三四五六七八九十百\\d]+[季部]|Season\\s*\\d+|S\\d{1,2})\\s*$", RegexOption.IGNORE_CASE)
        val TMDB_NORMALIZE_REGEX = Regex("[\\s:：·•\\-—_.,，。!！?？()（）\\[\\]【】'\"`]+")
    }
}
