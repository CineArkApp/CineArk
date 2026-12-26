package app.cineark.tv.feature.danmaku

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
import java.net.URLEncoder

internal class DandanCandidateClient(
    private val client: DandanPlayClient,
    private val http: OkHttpClient,
    private val json: Json,
    private val dandanHost: String,
) {
    private fun resolvedDandanAppId(): String = client.resolvedDandanAppId()
    private fun resolvedDandanAppSecret(): String = client.resolvedDandanAppSecret()
    private fun isTransientHttpStatus(code: Int): Boolean = client.isTransientHttpStatus(code)
    private fun buildDandanV2Request(fullUrl: String, apiPath: String, appId: String, appSecret: String) =
        client.buildDandanV2Request(fullUrl, apiPath, appId, appSecret)
    private fun get(url: String) = client.get(url)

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

}
