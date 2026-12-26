package app.cineark.tv.feature.danmaku

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.danmaku.DanmakuXmlParser.int
import app.cineark.tv.feature.danmaku.DanmakuXmlParser.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

internal class DandanPlayClient(
    private val http: OkHttpClient,
    private val dandanAppIdProvider: () -> String,
    private val dandanAppSecretProvider: () -> String,
    private val dandanHost: String = "https://api.dandanplay.net",
) {
    private val base = "$dandanHost/api/v3"
    private val json = Json { ignoreUnknownKeys = true }
    private val MAX_V2_COMMENT_CANDIDATES = 4

    private fun resolvedDandanAppId(): String = dandanAppIdProvider().trim()
    private fun resolvedDandanAppSecret(): String = dandanAppSecretProvider().trim()

    private fun isTransientHttpStatus(code: Int): Boolean =
        code == 401 || code == 403 || code == 408 || code == 429 || code >= 500

    internal suspend fun searchAnimeInternal(keyword: String): Pair<List<DanmakuRepository.AnimeMatch>, Boolean> {
        val url = "$base/search/animetitle?keyword=${URLEncoder.encode(keyword, "UTF-8")}"
        return try {
            http.execute(get(url)) { resp ->
                if (!resp.isSuccessful) {
                    return@execute emptyList<DanmakuRepository.AnimeMatch>() to isTransientHttpStatus(resp.code)
                }
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                if (DanmakuXmlParser.isJsonErrorEnvelope(root, expectedKey = "animas")) {
                    return@execute emptyList<DanmakuRepository.AnimeMatch>() to true
                }
                val arr = root["animas"] as? JsonArray ?: return@execute emptyList<DanmakuRepository.AnimeMatch>() to false
                val matches = arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    DanmakuRepository.AnimeMatch(o.str("anid"), o.str("animeName"), o.int("episodeCount") ?: 0)
                }
                matches to false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            emptyList<DanmakuRepository.AnimeMatch>() to true
        }
    }

    /** 手动搜片：按已启用在线源优先级（自定义 > 弹弹play）检索候选作品及集数列表，不做硬门槛截断以便用户自主挑选。 */
    suspend fun searchCandidates(
        keyword: String,
        sourceSetting: String = "弹弹play,仅本地",
        customBaseUrl: String = "",
        episodeHint: Int = 1,
    ): List<DanmakuCandidateAnime> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val tokens = sourceSetting.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
        val useDandan = tokens.isEmpty() || tokens.any { it == "弹弹play" }
        val useCustom = tokens.any { it == "自定义" } && customBaseUrl.trim().startsWith("http", ignoreCase = true)
        if (!useCustom && !useDandan) return emptyList()

        if (useCustom) {
            val cleanRoot = DanmakuTitleMatcher.normalizeCustomApiRoot(customBaseUrl)
            val customList = searchCandidatesFromRoot(
                rootUrl = cleanRoot,
                keyword = q,
                sourceLabel = "自定义",
                appId = "",
                appSecret = "",
                preferV2First = true,
                episodeHint = episodeHint,
            )
            if (customList.isNotEmpty()) return customList
        }

        if (useDandan) {
            val appId = resolvedDandanAppId()
            val appSecret = resolvedDandanAppSecret()
            val hasCreds = appId.isNotBlank() && appSecret.isNotBlank()
            return searchCandidatesFromRoot(
                rootUrl = dandanHost,
                keyword = q,
                sourceLabel = "弹弹play",
                appId = if (hasCreds) appId else "",
                appSecret = if (hasCreds) appSecret else "",
                preferV2First = hasCreds,
                episodeHint = episodeHint,
            )
        }
        return emptyList()
    }

    /** 按用户手动选定的候选作品与具体集数直拉弹幕，跳过自动匹配直接精准返回该集。 */
    suspend fun fetchCandidateEpisode(
        candidate: DanmakuCandidateAnime,
        episode: DanmakuCandidateEpisode,
        durationMs: Long = 0L,
    ): DanmakuEpisode {
        val cleanRoot = candidate.apiRoot.trim().trimEnd('/')
        val epNum = episode.episodeNumber ?: 1
        val items = if (candidate.useV2) {
            val appId = resolvedDandanAppId()
            val appSecret = resolvedDandanAppSecret()
            val useCreds = candidate.sourceLabel == "弹弹play" && appId.isNotBlank() && appSecret.isNotBlank()
            val commentPath = "/api/v2/comment/${episode.episodeId}"
            val commentUrl = "$cleanRoot$commentPath?withRelated=true&chConvert=1"
            try {
                val req = buildDandanV2Request(
                    fullUrl = commentUrl,
                    apiPath = commentPath,
                    appId = if (useCreds) appId else "",
                    appSecret = if (useCreds) appSecret else "",
                )
                http.execute(req) { resp ->
                    if (!resp.isSuccessful) return@execute emptyList()
                    DanmakuXmlParser.parseDandanV2Comments(resp.body?.string().orEmpty())
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                emptyList()
            }
        } else {
            val epUrl = "$cleanRoot/api/v3/danmuInfo?aniname=${URLEncoder.encode(candidate.animeTitle, "UTF-8")}" +
                "&episodenums=$epNum&duration=$durationMs"
            try {
                http.execute(get(epUrl)) { resp ->
                    if (!resp.isSuccessful) return@execute emptyList()
                    val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                    if (DanmakuXmlParser.isJsonErrorEnvelope(root, expectedKey = "danmakuInfo")) return@execute emptyList()
                    val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { DanmakuXmlParser.mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                emptyList()
            }
        }
        return DanmakuEpisode(
            animeId = candidate.animeId,
            episode = epNum,
            items = items.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs },
            matchedTitle = candidate.animeTitle,
            matchedEpisodeTitle = episode.episodeTitle,
            sourceLabel = candidate.sourceLabel,
        )
    }

    private suspend fun searchCandidatesFromRoot(
        rootUrl: String,
        keyword: String,
        sourceLabel: String,
        appId: String,
        appSecret: String,
        preferV2First: Boolean,
        episodeHint: Int,
    ): List<DanmakuCandidateAnime> {
        suspend fun tryV2(): Pair<List<DanmakuCandidateAnime>, Boolean> {
            val searchPath = "/api/v2/search/episodes"
            val searchUrl = "$rootUrl$searchPath?anime=${URLEncoder.encode(keyword, "UTF-8")}"
            return try {
                val req = buildDandanV2Request(searchUrl, searchPath, appId, appSecret)
                http.execute(req) { resp ->
                    if (!resp.isSuccessful) {
                        return@execute emptyList<DanmakuCandidateAnime>() to isTransientHttpStatus(resp.code)
                    }
                    val animes = DanmakuXmlParser.parseDandanV2Search(resp.body?.string().orEmpty())
                    val mapped = animes.map { a ->
                        val typeLabel = a.typeDescription.ifBlank {
                            when (a.type.lowercase()) {
                                "tvseries" -> "剧集"
                                "movie" -> "电影"
                                "ova" -> "OVA"
                                "tvspecial" -> "特别篇"
                                "web" -> "网剧"
                                else -> ""
                            }
                        }.takeIf { it.isNotBlank() }
                        DanmakuCandidateAnime(
                            animeId = a.animeId,
                            animeTitle = a.animeTitle,
                            sourceLabel = sourceLabel,
                            apiRoot = rootUrl,
                            useV2 = true,
                            typeLabel = typeLabel,
                            episodes = a.episodes.map { ep ->
                                DanmakuCandidateEpisode(
                                    episodeId = ep.episodeId,
                                    episodeTitle = ep.episodeTitle.ifBlank { "第1集" },
                                    episodeNumber = DanmakuTitleMatcher.extractEpisodeNumber(ep.episodeTitle),
                                )
                            },
                        )
                    }.sortedByDescending { DanmakuTitleMatcher.scoreDanmakuTitle(keyword, it.animeTitle) }
                    mapped to false
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                emptyList<DanmakuCandidateAnime>() to true
            }
        }

        suspend fun tryV3(): Pair<List<DanmakuCandidateAnime>, Boolean> {
            val searchUrl = "$rootUrl/api/v3/search/animetitle?keyword=${URLEncoder.encode(keyword, "UTF-8")}"
            return try {
                http.execute(get(searchUrl)) { resp ->
                    if (!resp.isSuccessful) {
                        return@execute emptyList<DanmakuCandidateAnime>() to isTransientHttpStatus(resp.code)
                    }
                    val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                    if (DanmakuXmlParser.isJsonErrorEnvelope(root, expectedKey = "animas")) {
                        return@execute emptyList<DanmakuCandidateAnime>() to true
                    }
                    val arr = root["animas"] as? JsonArray ?: return@execute emptyList<DanmakuCandidateAnime>() to false
                    val mapped = arr.mapNotNull { elem ->
                        val o = elem as? JsonObject ?: return@mapNotNull null
                        val name = o.str("animeName").trim()
                        if (name.isEmpty()) return@mapNotNull null
                        val count = (o.int("episodeCount") ?: 0).coerceIn(0, 200)
                        val epCount = if (count > 0) count else maxOf(episodeHint.coerceIn(1, 200), 12)
                        val eps = (1..epCount).map { n ->
                            DanmakuCandidateEpisode(
                                episodeId = "v3_${o.str("anid")}_$n",
                                episodeTitle = "第${n}集",
                                episodeNumber = n,
                            )
                        }
                        DanmakuCandidateAnime(
                            animeId = o.str("anid"),
                            animeTitle = name,
                            sourceLabel = sourceLabel,
                            apiRoot = rootUrl,
                            useV2 = false,
                            typeLabel = null,
                            episodes = eps,
                        )
                    }.sortedByDescending { DanmakuTitleMatcher.scoreDanmakuTitle(keyword, it.animeTitle) }
                    mapped to false
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                emptyList<DanmakuCandidateAnime>() to true
            }
        }

        if (preferV2First) {
            val (v2, v2Transient) = tryV2()
            if (v2.isNotEmpty() || v2Transient) return v2
            return tryV3().first
        } else {
            val (v3, v3Transient) = tryV3()
            if (v3.isNotEmpty() || v3Transient) return v3
            return tryV2().first
        }
    }

    /** 拉取某集弹幕（旧版 v3 兼容入口）。[durationMs] 用于服务端裁剪。 */
    suspend fun fetchEpisode(animeName: String, episode: Int, durationMs: Long): DanmakuEpisode =
        fetchEpisodeInternal(animeName, episode, durationMs).first

    internal suspend fun fetchEpisodeInternal(
        animeName: String,
        episode: Int,
        durationMs: Long,
    ): Pair<DanmakuEpisode, Boolean> {
        val url = "$base/danmuInfo?aniname=${URLEncoder.encode(animeName, "UTF-8")}" +
            "&episodenums=$episode&duration=$durationMs"
        return try {
            http.execute(get(url)) { resp ->
                if (!resp.isSuccessful) {
                    return@execute DanmakuEpisode("", episode, emptyList()) to isTransientHttpStatus(resp.code)
                }
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                if (DanmakuXmlParser.isJsonErrorEnvelope(root, expectedKey = "danmakuInfo")) {
                    return@execute DanmakuEpisode("", episode, emptyList()) to true
                }
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                val items = arr.mapNotNull { DanmakuXmlParser.mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                DanmakuEpisode("", episode, items) to false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            DanmakuEpisode("", episode, emptyList()) to true
        }
    }


    /** 弹弹play 官方链路：有凭据优先 v2 签名，否则尝试兼容 v3 与无签名 v2，支持季名/原片名回退与严格匹配过滤。 */
    internal suspend fun fetchFromDandanWithCompat(
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): OnlineFetchResult {
        val queries = DanmakuTitleMatcher.buildOnlineQueryPlan(keyword, originalTitle, seasonNumber, seasonName).ifEmpty { listOf(keyword) }
        val appId = resolvedDandanAppId()
        val appSecret = resolvedDandanAppSecret()
        val hasCreds = appId.isNotBlank() && appSecret.isNotBlank()
        if (hasCreds) {
            for (q in queries) {
                val v2 = fetchFromDandanV2Internal(
                    rootUrl = dandanHost,
                    keyword = q,
                    episode = episode,
                    appId = appId,
                    appSecret = appSecret,
                    matchKeyword = keyword,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (v2.items.isNotEmpty()) return v2.copy(hadTransientFailure = false)
                if (v2.hadTransientFailure) {
                    return OnlineFetchResult(
                        emptyList(),
                        hadTransientFailure = true,
                        hadAuthFailure = v2.hadAuthFailure,
                    )
                }
            }
        }
        val v3Res = fetchV3WithMatching(
            keyword = keyword,
            episode = episode,
            durationMs = durationMs,
            seasonNumber = seasonNumber,
            releaseYear = releaseYear,
            isMovie = isMovie,
            originalTitle = originalTitle,
            seasonName = seasonName,
            searchFn = { q -> searchAnimeInternal(q) },
            fetchFn = { name ->
                val (ep, failed) = fetchEpisodeInternal(name, episode, durationMs)
                OnlineFetchResult(ep.items, hadTransientFailure = failed, matchedTitle = name)
            },
        )
        if (v3Res.items.isNotEmpty()) return v3Res.copy(hadTransientFailure = false)
        if (v3Res.hadTransientFailure) {
            return OnlineFetchResult(
                emptyList(),
                hadTransientFailure = true,
                hadAuthFailure = v3Res.hadAuthFailure,
            )
        }
        if (!hasCreds) {
            for (q in queries) {
                val v2 = fetchFromDandanV2Internal(
                    rootUrl = dandanHost,
                    keyword = q,
                    episode = episode,
                    appId = "",
                    appSecret = "",
                    matchKeyword = keyword,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (v2.items.isNotEmpty()) return v2.copy(hadTransientFailure = false)
                if (v2.hadTransientFailure) {
                    return OnlineFetchResult(
                        emptyList(),
                        hadTransientFailure = true,
                        hadAuthFailure = v2.hadAuthFailure,
                    )
                }
            }
        }
        return OnlineFetchResult(emptyList(), hadTransientFailure = false)
    }

    /** 自定义弹幕服务：优先按弹弹play v2 调用（支持季名/原片名变体与严格匹配过滤），404/空结果回退旧版 /api/v3。 */
    internal suspend fun fetchFromCustomBase(
        customBaseUrl: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): OnlineFetchResult {
        val cleanRoot = DanmakuTitleMatcher.normalizeCustomApiRoot(customBaseUrl)
        val queries = DanmakuTitleMatcher.buildOnlineQueryPlan(keyword, originalTitle, seasonNumber, seasonName).ifEmpty { listOf(keyword) }
        for (q in queries) {
            val v2 = fetchFromDandanV2Internal(
                rootUrl = cleanRoot,
                keyword = q,
                episode = episode,
                appId = "",
                appSecret = "",
                matchKeyword = keyword,
                seasonNumber = seasonNumber,
                releaseYear = releaseYear,
                isMovie = isMovie,
                originalTitle = originalTitle,
                seasonName = seasonName,
            )
            if (v2.items.isNotEmpty()) return v2.copy(hadTransientFailure = false)
            if (v2.hadTransientFailure) {
                return OnlineFetchResult(
                    emptyList(),
                    hadTransientFailure = true,
                    hadAuthFailure = v2.hadAuthFailure,
                )
            }
        }
        val v3Base = "$cleanRoot/api/v3"
        val v3 = fetchEpisodeFromBaseInternal(
            apiBase = v3Base,
            keyword = keyword,
            episode = episode,
            durationMs = durationMs,
            seasonNumber = seasonNumber,
            releaseYear = releaseYear,
            isMovie = isMovie,
            originalTitle = originalTitle,
            seasonName = seasonName,
        )
        if (v3.items.isNotEmpty()) return v3.copy(hadTransientFailure = false)
        return OnlineFetchResult(
            emptyList(),
            hadTransientFailure = v3.hadTransientFailure,
            hadAuthFailure = v3.hadAuthFailure,
        )
    }

    /** 标准弹弹play v2 拉取链路：/api/v2/search/episodes → /api/v2/comment/{episodeId}。 */
    internal suspend fun fetchFromDandanV2(
        rootUrl: String,
        keyword: String,
        episode: Int,
        appId: String = resolvedDandanAppId(),
        appSecret: String = resolvedDandanAppSecret(),
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): List<Danmaku> = fetchFromDandanV2Internal(
        rootUrl = rootUrl,
        keyword = keyword,
        episode = episode,
        appId = appId,
        appSecret = appSecret,
        matchKeyword = keyword,
        seasonNumber = seasonNumber,
        releaseYear = releaseYear,
        isMovie = isMovie,
        originalTitle = originalTitle,
        seasonName = seasonName,
    ).items

    internal suspend fun fetchFromDandanV2Internal(
        rootUrl: String,
        keyword: String,
        episode: Int,
        appId: String,
        appSecret: String,
        matchKeyword: String = keyword,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): OnlineFetchResult {
        val cleanRoot = rootUrl.trim().trimEnd('/')
        val searchPath = "/api/v2/search/episodes"
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val searchUrl = "$cleanRoot$searchPath?anime=$encoded"
        val (animes, searchFailed, searchAuthFailed) = try {
            val req = buildDandanV2Request(searchUrl, searchPath, appId, appSecret)
            http.execute(req) { resp ->
                if (!resp.isSuccessful) {
                    val authFail = resp.code == 401 || resp.code == 403
                    return@execute Triple(emptyList<DanmakuRepository.DandanV2Anime>(), isTransientHttpStatus(resp.code), authFail)
                }
                Triple(DanmakuXmlParser.parseDandanV2Search(resp.body?.string().orEmpty()), false, false)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            Triple(emptyList<DanmakuRepository.DandanV2Anime>(), true, false)
        }
        if (animes.isEmpty()) {
            return OnlineFetchResult(
                emptyList(),
                hadTransientFailure = searchFailed,
                hadAuthFailure = searchAuthFailed,
            )
        }

        val rankedAnimes = animes
            .map { anime ->
                val regularEpCount = anime.episodes.count { !DanmakuTitleMatcher.isSpecialOrExtraEpisode(it.episodeTitle) }
                val baseScore = DanmakuTitleMatcher.scoreDanmakuTitle(
                    query = matchKeyword,
                    candidateTitle = anime.animeTitle,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    candidateType = anime.type,
                    candidateTypeDescription = anime.typeDescription,
                    isMovie = isMovie,
                    candidateEpisodeCount = regularEpCount,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                val queryScore = if (keyword != matchKeyword) {
                    DanmakuTitleMatcher.scoreDanmakuTitle(
                        query = keyword,
                        candidateTitle = anime.animeTitle,
                        seasonNumber = seasonNumber,
                        releaseYear = releaseYear,
                        candidateType = anime.type,
                        candidateTypeDescription = anime.typeDescription,
                        isMovie = isMovie,
                        candidateEpisodeCount = regularEpCount,
                        originalTitle = originalTitle,
                        seasonName = seasonName,
                    )
                } else {
                    baseScore
                }
                anime to maxOf(baseScore, queryScore)
            }
            .filter { (_, score) -> score >= DanmakuTitleMatcher.MIN_ANIME_MATCH_SCORE }
            .sortedByDescending { (_, score) -> score }

        val matchedCandidates = rankedAnimes.mapNotNull { (anime, _) ->
            val standaloneSpecial = anime.type.equals("ova", ignoreCase = true) ||
                anime.type.equals("tvspecial", ignoreCase = true) ||
                DanmakuTitleMatcher.SPINOFF_PENALTY_TOKENS.any { anime.animeTitle.contains(it, ignoreCase = true) }
            DanmakuTitleMatcher.pickDandanV2Episode(
                episodes = anime.episodes,
                episode = episode,
                seasonNumber = seasonNumber,
                isMovie = isMovie == true,
                isStandaloneSpecialAnime = standaloneSpecial,
            )?.let { ep -> anime to ep }
        }.take(MAX_V2_COMMENT_CANDIDATES)
        if (matchedCandidates.isEmpty()) {
            return OnlineFetchResult(
                emptyList(),
                hadTransientFailure = searchFailed,
                hadAuthFailure = searchAuthFailed,
            )
        }
        var anyTransient = searchFailed
        var anyAuth = searchAuthFailed
        for ((pickedAnime, pickedEp) in matchedCandidates) {
            val commentPath = "/api/v2/comment/${pickedEp.episodeId}"
            val commentUrl = "$cleanRoot$commentPath?withRelated=true&chConvert=1"
            val res = try {
                val req = buildDandanV2Request(commentUrl, commentPath, appId, appSecret)
                http.execute(req) { resp ->
                    if (!resp.isSuccessful) {
                        val authFail = resp.code == 401 || resp.code == 403
                        return@execute OnlineFetchResult(
                            emptyList(),
                            hadTransientFailure = isTransientHttpStatus(resp.code),
                            hadAuthFailure = authFail,
                        )
                    }
                    val items = DanmakuXmlParser.parseDandanV2Comments(resp.body?.string().orEmpty())
                    OnlineFetchResult(
                        items = items,
                        hadTransientFailure = false,
                        animeId = pickedAnime.animeId,
                        matchedTitle = pickedAnime.animeTitle,
                        matchedEpisodeTitle = pickedEp.episodeTitle,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                OnlineFetchResult(emptyList(), hadTransientFailure = true)
            }
            if (res.items.isNotEmpty()) return res
            if (res.hadTransientFailure) {
                anyTransient = true
                if (res.hadAuthFailure) anyAuth = true
                break
            }
        }
        return OnlineFetchResult(emptyList(), hadTransientFailure = anyTransient, hadAuthFailure = anyAuth)
    }

    private fun buildDandanV2Request(
        fullUrl: String,
        apiPath: String,
        appId: String,
        appSecret: String,
    ): Request {
        val builder = Request.Builder()
            .url(fullUrl)
            .header("Accept", "application/json")
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
        if (appId.isNotBlank() && appSecret.isNotBlank()) {
            val ts = System.currentTimeMillis() / 1000L
            val headers = DanmakuXmlParser.buildDandanV2Headers(appId, appSecret, apiPath, ts)
            headers.forEach { (k, v) -> builder.header(k, v) }
        }
        return builder.build()
    }

    internal suspend fun fetchLocalUrl(url: String): List<Danmaku> = try {
        http.execute(get(url)) { resp ->
            if (!resp.isSuccessful) return@execute emptyList()
            val bytes = resp.body?.bytes() ?: return@execute emptyList()
            val body = DanmakuXmlParser.decodeXmlResponseBytes(bytes, resp.header("Content-Encoding")).trim()
            if (body.isEmpty()) return@execute emptyList()
            if (body.startsWith("{")) {
                val root = json.parseToJsonElement(body).jsonObject
                if (root["comments"] is JsonArray) {
                    DanmakuXmlParser.parseDandanV2Comments(body)
                } else {
                    val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { DanmakuXmlParser.mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                }
            } else {
                DanmakuXmlParser.parseDanmakuXml(body)
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        emptyList()
    }

    /** v3 通用搜索与匹配链路：支持季名/原片名补搜，按标题评分与集数范围选优；有候选全不达标时禁止盲选。 */
    private suspend fun fetchV3WithMatching(
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int?,
        releaseYear: Int?,
        isMovie: Boolean?,
        originalTitle: String? = null,
        seasonName: String? = null,
        searchFn: suspend (String) -> Pair<List<DanmakuRepository.AnimeMatch>, Boolean>,
        fetchFn: suspend (String) -> OnlineFetchResult,
    ): OnlineFetchResult {
        val searchQueries = buildList {
            val primaryVariants = DanmakuTitleMatcher.buildSeasonQueryVariants(keyword, seasonNumber, seasonName)
            val hasMeaningfulSeason = DanmakuTitleMatcher.extractSeasonSubtitle(DanmakuTitleMatcher.cleanSearchKeyword(keyword), seasonName) != null
            if (hasMeaningfulSeason || (seasonNumber != null && seasonNumber > 1)) {
                primaryVariants.firstOrNull()?.let(::add)
                keyword.trim().takeIf { it.isNotEmpty() }?.let(::add)
            } else {
                keyword.trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
            val orig = originalTitle?.trim().orEmpty()
            if (orig.isNotEmpty() && DanmakuTitleMatcher.normalizeTitleForCompare(orig) != DanmakuTitleMatcher.normalizeTitleForCompare(keyword)) {
                if (seasonNumber != null && seasonNumber > 1) {
                    DanmakuTitleMatcher.buildSeasonQueryVariants(orig, seasonNumber, seasonName?.takeIf { it.all { ch -> ch.code < 128 } })
                        .firstOrNull()?.let(::add)
                }
                add(orig)
            }
        }.distinct()
        var sawNonEmptyCandidates = false
        for (q in searchQueries) {
            val (matches, searchFailed) = searchFn(q)
            if (searchFailed) return OnlineFetchResult(emptyList(), hadTransientFailure = true)
            if (matches.isNotEmpty()) {
                sawNonEmptyCandidates = true
                val picked = DanmakuTitleMatcher.pickBestV3AnimeMatch(
                    matches = matches,
                    keyword = keyword,
                    episode = episode,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (picked != null) {
                    val res = fetchFn(picked.animeName)
                    if (res.items.isNotEmpty()) {
                        return res.copy(animeId = picked.animeId, matchedTitle = picked.animeName)
                    }
                    if (res.hadTransientFailure) return res
                }
            }
        }
        // 仅当搜索完全无结果且非多季/特别篇时，兼容直查原始剧名（防止无搜索接口的旧服务失效）
        if (!sawNonEmptyCandidates && (seasonNumber == null || seasonNumber == 1)) {
            return fetchFn(keyword)
        }
        return OnlineFetchResult(emptyList(), hadTransientFailure = false)
    }

    private suspend fun fetchEpisodeFromBaseInternal(
        apiBase: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): OnlineFetchResult {
        return fetchV3WithMatching(
            keyword = keyword,
            episode = episode,
            durationMs = durationMs,
            seasonNumber = seasonNumber,
            releaseYear = releaseYear,
            isMovie = isMovie,
            originalTitle = originalTitle,
            seasonName = seasonName,
            searchFn = { q ->
                val searchUrl = "$apiBase/search/animetitle?keyword=${URLEncoder.encode(q, "UTF-8")}"
                try {
                    http.execute(get(searchUrl)) { resp ->
                        if (!resp.isSuccessful) {
                            return@execute emptyList<DanmakuRepository.AnimeMatch>() to isTransientHttpStatus(resp.code)
                        }
                        val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                        if (DanmakuXmlParser.isJsonErrorEnvelope(root, expectedKey = "animas")) {
                            return@execute emptyList<DanmakuRepository.AnimeMatch>() to true
                        }
                        val arr = root["animas"] as? JsonArray ?: return@execute emptyList<DanmakuRepository.AnimeMatch>() to false
                        val list = arr.mapNotNull { elem ->
                            val o = elem as? JsonObject ?: return@mapNotNull null
                            val name = o.str("animeName").trim()
                            if (name.isEmpty()) null else DanmakuRepository.AnimeMatch(o.str("anid"), name, o.int("episodeCount") ?: 0)
                        }
                        list to false
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    emptyList<DanmakuRepository.AnimeMatch>() to true
                }
            },
            fetchFn = { matched ->
                val epUrl = "$apiBase/danmuInfo?aniname=${URLEncoder.encode(matched, "UTF-8")}" +
                    "&episodenums=$episode&duration=$durationMs"
                try {
                    http.execute(get(epUrl)) { resp ->
                        if (!resp.isSuccessful) {
                            return@execute OnlineFetchResult(emptyList(), hadTransientFailure = isTransientHttpStatus(resp.code))
                        }
                        val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                        if (DanmakuXmlParser.isJsonErrorEnvelope(root, expectedKey = "danmakuInfo")) {
                            return@execute OnlineFetchResult(emptyList(), hadTransientFailure = true)
                        }
                        val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                        val items = arr.mapNotNull { DanmakuXmlParser.mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                        OnlineFetchResult(items, hadTransientFailure = false, matchedTitle = matched)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    OnlineFetchResult(emptyList(), hadTransientFailure = true)
                }
            },
        )
    }


    private fun get(url: String) = Request.Builder().url(url)
        .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()
}
