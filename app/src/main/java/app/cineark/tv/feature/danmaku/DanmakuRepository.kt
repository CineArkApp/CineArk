package app.cineark.tv.feature.danmaku

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CoalescingTtlCache
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.core.data.net.withRequestBackoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater

/**
 * 弹幕仓库（仅保留官方开放协议与本地源，避免非授权第三方站点抓取风险）：
 * - 弹弹play v2 标准协议：/api/v2/search/episodes + /api/v2/comment/{episodeId}（支持 AppId/AppSecret SHA256-Base64 签名头，兼容旧版 /api/v3）
 * - 自定义兼容源：优先弹弹play v2（如用户自建兼容服务），404 或为空时自动回退旧版 /api/v3
 * - 仅本地：影片同目录 XML、应用 danmaku 目录 XML、服务端外挂 XML URL
 */
class DanmakuRepository(
    http: OkHttpClient = defaultHttp(),
    private val dandanAppId: String = "",
    private val dandanAppSecret: String = "",
    private val diskCache: DiskLruFileCache? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val dandanAppIdProvider: (() -> String)? = null,
    private val dandanAppSecretProvider: (() -> String)? = null,
) {

    private fun resolvedDandanAppId(): String =
        (dandanAppIdProvider?.invoke() ?: dandanAppId).trim()

    private fun resolvedDandanAppSecret(): String =
        (dandanAppSecretProvider?.invoke() ?: dandanAppSecret).trim()

    fun hasDandanCredentials(): Boolean =
        resolvedDandanAppId().isNotBlank() && resolvedDandanAppSecret().isNotBlank()

    @Serializable
    private data class CachedDanmakuPayload(
        val items: List<Danmaku>,
        val animeId: String = "",
        val matchedTitle: String? = null,
        val matchedEpisodeTitle: String? = null,
        val sourceLabel: String? = null,
    )

    private data class OnlineFetchResult(
        val items: List<Danmaku>,
        val hadTransientFailure: Boolean = false,
        val hadAuthFailure: Boolean = false,
        val statusMessage: String? = null,
        val animeId: String = "",
        val matchedTitle: String? = null,
        val matchedEpisodeTitle: String? = null,
        val sourceLabel: String? = null,
    )


    private val http = http.withRequestBackoff(clockMs)
    private val dandanHost = "https://api.dandanplay.net"
    private val base = "$dandanHost/api/v3"
    private val json = Json { ignoreUnknownKeys = true }
    private val onlineNegativeCache = BoundedLruMap<String, Long>(ONLINE_NEGATIVE_CACHE_MAX_ENTRIES)
    private val onlineInFlight = CoalescingTtlCache.inFlightOnly<OnlineFetchResult>()
    private val cacheLock = Any()

    /** 清空在线弹幕短周期内存负缓存与在途合并表（如用户清除缓存或切换源配置时调用）。 */
    fun clearMemoryCache() {
        synchronized(cacheLock) {
            onlineInFlight.clear()
            onlineNegativeCache.clear()
        }
    }

    data class AnimeMatch(val animeId: String, val animeName: String, val episodeCount: Int)

    internal data class DandanV2Episode(
        val episodeId: String,
        val episodeTitle: String,
    )

    internal data class DandanV2Anime(
        val animeId: String,
        val animeTitle: String,
        val episodes: List<DandanV2Episode>,
        val type: String = "",
        val typeDescription: String = "",
    )

    suspend fun searchAnime(keyword: String): List<AnimeMatch> =
        searchAnimeInternal(keyword).first

    private suspend fun searchAnimeInternal(keyword: String): Pair<List<AnimeMatch>, Boolean> {
        val url = "$base/search/animetitle?keyword=${URLEncoder.encode(keyword, "UTF-8")}"
        return try {
            http.execute(get(url)) { resp ->
                if (!resp.isSuccessful) {
                    return@execute emptyList<AnimeMatch>() to isTransientHttpStatus(resp.code)
                }
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                if (isJsonErrorEnvelope(root, expectedKey = "animas")) {
                    return@execute emptyList<AnimeMatch>() to true
                }
                val arr = root["animas"] as? JsonArray ?: return@execute emptyList<AnimeMatch>() to false
                val matches = arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    AnimeMatch(o.str("anid"), o.str("animeName"), o.int("episodeCount") ?: 0)
                }
                matches to false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            emptyList<AnimeMatch>() to true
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
            val cleanRoot = normalizeCustomApiRoot(customBaseUrl)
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
                    parseDandanV2Comments(resp.body?.string().orEmpty())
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
                    if (isJsonErrorEnvelope(root, expectedKey = "danmakuInfo")) return@execute emptyList()
                    val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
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
                    val animes = parseDandanV2Search(resp.body?.string().orEmpty())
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
                                    episodeNumber = extractEpisodeNumber(ep.episodeTitle),
                                )
                            },
                        )
                    }.sortedByDescending { scoreDanmakuTitle(keyword, it.animeTitle) }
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
                    if (isJsonErrorEnvelope(root, expectedKey = "animas")) {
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
                    }.sortedByDescending { scoreDanmakuTitle(keyword, it.animeTitle) }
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

    private suspend fun fetchEpisodeInternal(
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
                if (isJsonErrorEnvelope(root, expectedKey = "danmakuInfo")) {
                    return@execute DanmakuEpisode("", episode, emptyList()) to true
                }
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                val items = arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                DanmakuEpisode("", episode, items) to false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            DanmakuEpisode("", episode, emptyList()) to true
        }
    }

    /**
     * 高层入口：仅支持「仅本地」、「自定义」（优先弹弹play v2、回退 v3）与「弹弹play」。
     * 多源遵循严格优先级短路：`仅本地` > `自定义` > `弹弹play`，前序源命中有效弹幕时直接采用，
     * 避免多源混拼造成时间轴错位或错剧污染；历史已移除的第三方抓取源标识会被静默忽略。
     */
    suspend fun fetchForTitle(
        keyword: String,
        episode: Int,
        durationMs: Long,
        sourceSetting: String = "弹弹play,仅本地",
        customBaseUrl: String = "",
        localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = null,
        localDanmakuDir: File? = null,
        itemId: String? = null,
        seasonNumber: Int? = null,
        forceRefresh: Boolean = false,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): DanmakuEpisode {
        val tokens = sourceSetting.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
        val useLocal = tokens.any { it == "仅本地" }
        val useDandan = tokens.isEmpty() || tokens.any { it == "弹弹play" }
        val useCustom = tokens.any { it == "自定义" } && customBaseUrl.trim().startsWith("http", ignoreCase = true)
        if (!useLocal && !useDandan && !useCustom) {
            return DanmakuEpisode("", episode, emptyList())
        }

        // 第一优先级：本地/服务端外挂 XML，命中即短路返回，零在线请求且不混入在线弹幕
        if (useLocal) {
            val localItems = kotlinx.coroutines.withContext(Dispatchers.IO) {
                val localFiles = runCatching {
                    findLocalXmlFiles(streamUrl, localDanmakuDir, itemId, keyword, episode, seasonNumber)
                }.getOrDefault(emptyList())
                val fileItems = localFiles
                    .flatMap { file ->
                        runCatching { parseDanmakuXml(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
                    }
                val remoteLocalItems = localDanmakuUrls
                    .map { it.trim() }
                    .filter { it.startsWith("http", ignoreCase = true) }
                    .distinct()
                    .flatMap { url -> fetchLocalUrl(url) }
                fileItems + remoteLocalItems
            }
            if (localItems.isNotEmpty()) {
                return DanmakuEpisode(
                    animeId = "",
                    episode = episode,
                    items = localItems.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs },
                    sourceLabel = "本地",
                )
            }
        }

        if (!useDandan && !useCustom) {
            return DanmakuEpisode("", episode, emptyList())
        }

        val ddTag = when {
            !useDandan -> ""
            hasDandanCredentials() -> "dd2"
            else -> "dd"
        }
        // 自定义源路径区分大小写，v3 返回结果还取决于服务端裁剪时长；升级 dm_v4 纳入原名/季名并隔离旧版多源混拼缓存。
        val customTag = if (useCustom) customBaseUrl.trim().trimEnd('/') else ""
        val movieTag = when (isMovie) {
            true -> "m1"
            false -> "m0"
            null -> "mu"
        }
        val normKw = keyword.trim().lowercase()
        val origTag = originalTitle?.trim()?.lowercase().orEmpty()
        val seasonNameTag = seasonName?.trim()?.lowercase().orEmpty()
        val onlineKey = "dm_v4|$ddTag|${customTag.length}:$customTag|${normKw.length}:$normKw|o:${origTag.length}:$origTag|sn:${seasonNameTag.length}:$seasonNameTag|s${seasonNumber ?: -1}|e$episode|y${releaseYear ?: 0}|$movieTag|d$durationMs"

        val online = fetchOnlineDanmaku(
            onlineKey = onlineKey,
            useDandan = useDandan,
            useCustom = useCustom,
            customBaseUrl = customBaseUrl,
            keyword = keyword,
            episode = episode,
            durationMs = durationMs,
            seasonNumber = seasonNumber,
            forceRefresh = forceRefresh,
            releaseYear = releaseYear,
            isMovie = isMovie,
            originalTitle = originalTitle,
            seasonName = seasonName,
        )
        return DanmakuEpisode(
            animeId = online.animeId,
            episode = episode,
            items = online.items.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs },
            matchedTitle = online.matchedTitle,
            matchedEpisodeTitle = online.matchedEpisodeTitle,
            sourceLabel = online.sourceLabel,
            statusMessage = online.statusMessage,
        )
    }

    private suspend fun fetchOnlineDanmaku(
        onlineKey: String,
        useDandan: Boolean,
        useCustom: Boolean,
        customBaseUrl: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int?,
        forceRefresh: Boolean,
        releaseYear: Int?,
        isMovie: Boolean?,
        originalTitle: String?,
        seasonName: String?,
    ): OnlineFetchResult {
        return onlineInFlight.getOrLoad(onlineKey, forceRefresh = forceRefresh) { isStale ->
            if (forceRefresh) {
                onlineNegativeCache.remove(onlineKey)
            } else {
                if (isNegativeCached(onlineKey)) return@getOrLoad OnlineFetchResult(emptyList())
                readOnlineCache(onlineKey)?.let { return@getOrLoad it }
            }
            // 在线源严格按优先级短路：自定义 > 弹弹play；前序命中直接采纳，未命中/出错时回退下一源
            var anyTransientFailure = false
            var anyAuthFailure = false
            var dandanAuthFailed = false
            var winner: OnlineFetchResult? = null
            if (useCustom) {
                val customRes = fetchFromCustomBase(
                    customBaseUrl = customBaseUrl,
                    keyword = keyword,
                    episode = episode,
                    durationMs = durationMs,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (customRes.items.isNotEmpty()) {
                    winner = customRes.copy(sourceLabel = "自定义")
                } else {
                    if (customRes.hadTransientFailure) anyTransientFailure = true
                    if (customRes.hadAuthFailure) anyAuthFailure = true
                }
            }
            if (winner == null && useDandan) {
                val dandanRes = fetchFromDandanWithCompat(
                    keyword = keyword,
                    episode = episode,
                    durationMs = durationMs,
                    seasonNumber = seasonNumber,
                    releaseYear = releaseYear,
                    isMovie = isMovie,
                    originalTitle = originalTitle,
                    seasonName = seasonName,
                )
                if (dandanRes.items.isNotEmpty()) {
                    winner = dandanRes.copy(sourceLabel = "弹弹play")
                } else {
                    if (dandanRes.hadTransientFailure) anyTransientFailure = true
                    if (dandanRes.hadAuthFailure) {
                        anyAuthFailure = true
                        dandanAuthFailed = true
                    }
                }
            }
            val statusMessage = if (winner == null) {
                when {
                    dandanAuthFailed && !hasDandanCredentials() ->
                        "弹弹play 需配置 AppId/Secret 或启用自定义源"
                    anyAuthFailure ->
                        "弹幕源鉴权失败（401/403），请检查配置"
                    else -> null
                }
            } else {
                null
            }
            val result = winner ?: OnlineFetchResult(
                items = emptyList(),
                hadTransientFailure = anyTransientFailure,
                hadAuthFailure = anyAuthFailure,
                statusMessage = statusMessage,
            )
            if (result.items.isNotEmpty()) {
                if (!isStale()) {
                    val ttlMs = if (CachePolicy.isRecentOrOngoing(releaseYear, nowMs = clockMs())) {
                        CachePolicy.DANMAKU_RECENT_TTL_MS
                    } else {
                        CachePolicy.DANMAKU_OLD_TTL_MS
                    }
                    // 高优先级源（如自定义源）出现瞬态故障而降级到次级源时，仅服务本次播放，不把降级结果固化到 1–10 天磁盘缓存。
                    val gzBytes = if (!anyTransientFailure && diskCache != null) encodeOnlineCacheBytes(result) else null
                    synchronized(cacheLock) {
                        if (!isStale()) {
                            onlineNegativeCache.remove(onlineKey)
                            if (gzBytes != null) {
                                runCatching { diskCache?.put(onlineKey, gzBytes, ttlMs) }
                            }
                        }
                    }
                }
            } else if (!anyTransientFailure && !isStale()) {
                synchronized(cacheLock) {
                    if (!isStale()) {
                        diskCache?.remove(onlineKey)
                        onlineNegativeCache[onlineKey] = clockMs()
                    }
                }
            }
            result
        }
    }

    private fun isNegativeCached(key: String): Boolean {
        val storedAt = onlineNegativeCache[key] ?: return false
        val age = clockMs() - storedAt
        return if (age in 0L until ONLINE_NEGATIVE_CACHE_TTL_MS) {
            true
        } else {
            onlineNegativeCache.remove(key)
            false
        }
    }

    private fun readOnlineCache(key: String): OnlineFetchResult? {
        val gzBytes = diskCache?.get(key) ?: return null
        return runCatching {
            val raw = GZIPInputStream(ByteArrayInputStream(gzBytes)).use { it.readBytes().toString(Charsets.UTF_8) }
            val payload = json.decodeFromString(CachedDanmakuPayload.serializer(), raw)
            payload.items.takeIf { it.isNotEmpty() }?.let { items ->
                OnlineFetchResult(
                    items = items,
                    animeId = payload.animeId,
                    matchedTitle = payload.matchedTitle,
                    matchedEpisodeTitle = payload.matchedEpisodeTitle,
                    sourceLabel = payload.sourceLabel,
                )
            }
        }.getOrNull()
    }

    private fun encodeOnlineCacheBytes(result: OnlineFetchResult): ByteArray? = runCatching {
        val payload = CachedDanmakuPayload(
            items = result.items,
            animeId = result.animeId,
            matchedTitle = result.matchedTitle,
            matchedEpisodeTitle = result.matchedEpisodeTitle,
            sourceLabel = result.sourceLabel,
        )
        val raw = json.encodeToString(CachedDanmakuPayload.serializer(), payload)
            .toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(raw) }
        bos.toByteArray()
    }.getOrNull()

    /** 弹弹play 官方链路：有凭据优先 v2 签名，否则尝试兼容 v3 与无签名 v2，支持季名/原片名回退与严格匹配过滤。 */
    private suspend fun fetchFromDandanWithCompat(
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ): OnlineFetchResult {
        val queries = buildOnlineQueryPlan(keyword, originalTitle, seasonNumber, seasonName).ifEmpty { listOf(keyword) }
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
    private suspend fun fetchFromCustomBase(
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
        val cleanRoot = normalizeCustomApiRoot(customBaseUrl)
        val queries = buildOnlineQueryPlan(keyword, originalTitle, seasonNumber, seasonName).ifEmpty { listOf(keyword) }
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

    private suspend fun fetchFromDandanV2Internal(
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
                    return@execute Triple(emptyList<DandanV2Anime>(), isTransientHttpStatus(resp.code), authFail)
                }
                Triple(parseDandanV2Search(resp.body?.string().orEmpty()), false, false)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            Triple(emptyList<DandanV2Anime>(), true, false)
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
                val regularEpCount = anime.episodes.count { !isSpecialOrExtraEpisode(it.episodeTitle) }
                val baseScore = scoreDanmakuTitle(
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
                    scoreDanmakuTitle(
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
            .filter { (_, score) -> score >= MIN_ANIME_MATCH_SCORE }
            .sortedByDescending { (_, score) -> score }

        val matchedCandidates = rankedAnimes.mapNotNull { (anime, _) ->
            val standaloneSpecial = anime.type.equals("ova", ignoreCase = true) ||
                anime.type.equals("tvspecial", ignoreCase = true) ||
                SPINOFF_PENALTY_TOKENS.any { anime.animeTitle.contains(it, ignoreCase = true) }
            pickDandanV2Episode(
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
                    val items = parseDandanV2Comments(resp.body?.string().orEmpty())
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
            val headers = buildDandanV2Headers(appId, appSecret, apiPath, ts)
            headers.forEach { (k, v) -> builder.header(k, v) }
        }
        return builder.build()
    }

    private suspend fun fetchLocalUrl(url: String): List<Danmaku> = try {
        http.execute(get(url)) { resp ->
            if (!resp.isSuccessful) return@execute emptyList()
            val bytes = resp.body?.bytes() ?: return@execute emptyList()
            val body = decodeXmlResponseBytes(bytes, resp.header("Content-Encoding")).trim()
            if (body.isEmpty()) return@execute emptyList()
            if (body.startsWith("{")) {
                val root = json.parseToJsonElement(body).jsonObject
                if (root["comments"] is JsonArray) {
                    parseDandanV2Comments(body)
                } else {
                    val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                }
            } else {
                parseDanmakuXml(body)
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
        searchFn: suspend (String) -> Pair<List<AnimeMatch>, Boolean>,
        fetchFn: suspend (String) -> OnlineFetchResult,
    ): OnlineFetchResult {
        val searchQueries = buildList {
            val primaryVariants = buildSeasonQueryVariants(keyword, seasonNumber, seasonName)
            val hasMeaningfulSeason = extractSeasonSubtitle(cleanSearchKeyword(keyword), seasonName) != null
            if (hasMeaningfulSeason || (seasonNumber != null && seasonNumber > 1)) {
                primaryVariants.firstOrNull()?.let(::add)
                keyword.trim().takeIf { it.isNotEmpty() }?.let(::add)
            } else {
                keyword.trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
            val orig = originalTitle?.trim().orEmpty()
            if (orig.isNotEmpty() && normalizeTitleForCompare(orig) != normalizeTitleForCompare(keyword)) {
                if (seasonNumber != null && seasonNumber > 1) {
                    buildSeasonQueryVariants(orig, seasonNumber, seasonName?.takeIf { it.all { ch -> ch.code < 128 } })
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
                val picked = pickBestV3AnimeMatch(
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
                            return@execute emptyList<AnimeMatch>() to isTransientHttpStatus(resp.code)
                        }
                        val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                        if (isJsonErrorEnvelope(root, expectedKey = "animas")) {
                            return@execute emptyList<AnimeMatch>() to true
                        }
                        val arr = root["animas"] as? JsonArray ?: return@execute emptyList<AnimeMatch>() to false
                        val list = arr.mapNotNull { elem ->
                            val o = elem as? JsonObject ?: return@mapNotNull null
                            val name = o.str("animeName").trim()
                            if (name.isEmpty()) null else AnimeMatch(o.str("anid"), name, o.int("episodeCount") ?: 0)
                        }
                        list to false
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    emptyList<AnimeMatch>() to true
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
                        if (isJsonErrorEnvelope(root, expectedKey = "danmakuInfo")) {
                            return@execute OnlineFetchResult(emptyList(), hadTransientFailure = true)
                        }
                        val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                        val items = arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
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

    private fun parseDandanV2Search(rawJson: String): List<DandanV2Anime> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        if (isJsonErrorEnvelope(root, expectedKey = "animes")) {
            error("Danmaku v2 search error payload")
        }
        val arr = root["animes"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val animeId = o.str("animeId").trim()
            val animeTitle = o.str("animeTitle").trim()
            val type = o.str("type").trim()
            val typeDescription = o.str("typeDescription").trim()
            val eps = (o["episodes"] as? JsonArray)?.mapNotNull { epElem ->
                val epObj = epElem as? JsonObject ?: return@mapNotNull null
                val epId = epObj.str("episodeId").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DandanV2Episode(epId, epObj.str("episodeTitle").trim())
            }.orEmpty()
            if (animeTitle.isEmpty() || eps.isEmpty()) null else DandanV2Anime(animeId, animeTitle, eps, type, typeDescription)
        }
    }

    private fun mapDanmaku(o: JsonObject): Danmaku? {
        val text = o.str("text").ifBlank { o.str("custom") }
        if (text.isBlank()) return null
        val id = o.str("mid").ifBlank { o.str("id") }
        val color = o.int("color")?.toLong() ?: 0xFFFFFFFFL
        return Danmaku(
            id = id,
            text = text,
            timeMs = o.long("time") ?: 0L,
            durationMs = o.long("duration") ?: 5000L,
            mode = DanmakuMode.of(o.int("mode") ?: 0),
            color = color.toInt(),
            author = o.str("author").takeIf { it.isNotBlank() },
        )
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    private fun get(url: String) = Request.Builder().url(url)
        .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()

    companion object {
        private const val ONLINE_NEGATIVE_CACHE_MAX_ENTRIES = 64
        private const val ONLINE_NEGATIVE_CACHE_TTL_MS = 15L * CachePolicy.MINUTE_MS
        private fun isTransientHttpStatus(code: Int): Boolean =
            code == 401 || code == 403 || code == 408 || code == 429 || code >= 500

        private fun isJsonErrorEnvelope(root: JsonObject, expectedKey: String): Boolean {
            if (root[expectedKey] is JsonArray) return false
            val successFalse = (root["success"] as? JsonPrimitive)?.contentOrNull?.equals("false", ignoreCase = true) == true
            val errorCode = (root["errorCode"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            return successFalse || (errorCode != null && errorCode != 0) || root.containsKey("error")
        }
        internal const val MIN_ANIME_MATCH_SCORE = 25
        private const val MAX_V2_COMMENT_CANDIDATES = 4
        private val CUSTOM_API_SUFFIXES = listOf(
            "/api/v2/search/episodes",
            "/api/v2/search/anime",
            "/api/v2/match",
            "/api/v2",
            "/api/v3/search/animetitle",
            "/api/v3/danmuinfo",
            "/api/v3",
        )
        private const val PLATFORM_TOKEN_PATTERN =
            "(?:tencent|qqvideo|qq|bilibili|bili|b站|iqiyi|qiyi|爱奇艺|youku|优酷|mgtv|mango|芒果(?:tv)?|腾讯(?:视频)?|acfun|a站|dandanplay|dandan|弹弹play|bahamut|巴哈姆特|巴哈|netflix|disney\\+?)"
        private val PLATFORM_FROM_TAIL_REGEX = Regex(
            """\s+from\s+$PLATFORM_TOKEN_PATTERN\s*$""",
            RegexOption.IGNORE_CASE,
        )
        private val PLATFORM_BRACKET_HEAD_REGEX = Regex(
            """^\s*(?:\[$PLATFORM_TOKEN_PATTERN\]|【$PLATFORM_TOKEN_PATTERN】|\($PLATFORM_TOKEN_PATTERN\)|（$PLATFORM_TOKEN_PATTERN）)\s*""",
            RegexOption.IGNORE_CASE,
        )
        private val PLATFORM_BRACKET_TAIL_REGEX = Regex(
            """\s*(?:\[$PLATFORM_TOKEN_PATTERN\]|【$PLATFORM_TOKEN_PATTERN】|\($PLATFORM_TOKEN_PATTERN\)|（$PLATFORM_TOKEN_PATTERN）)\s*$""",
            RegexOption.IGNORE_CASE,
        )
        private val PLATFORM_DASH_TAIL_REGEX = Regex(
            """\s*[-—–]\s*$PLATFORM_TOKEN_PATTERN\s*$""",
            RegexOption.IGNORE_CASE,
        )
        private val XML_D_REGEX = Regex(
            pattern = """<d\s+[^>]*p="([^"]+)"[^>]*>(.*?)</d>""",
            options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private val INVALID_FILE_CHARS = Regex("""[\\/:*?"<>|]""")
        private val YEAR_PAREN_REGEX = Regex("""\s*[(\[（【](?:19|20)\d{2}[)\]）】]\s*""")
        private val YEAR_EXTRACT_PAREN_REGEX = Regex("""[(\[（【]((?:19|20)\d{2})[)\]）】]""")
        private val YEAR_EXTRACT_TRAILING_REGEX = Regex("""(?<=\s)((?:19|20)\d{2})\s*$""")
        private val SEASON_SUFFIX_REGEX = Regex(
            """\s*(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|Season\s*\d+|\d+(?:st|nd|rd|th)\s+Season|S\d{1,2})\s*$""",
            RegexOption.IGNORE_CASE,
        )
        private val SEASON_CN_REGEX = Regex("""第\s*([一二三四五六七八九十百零两\d]+)\s*[季部]""")
        private val SEASON_EN_REGEX = Regex("""(?<![a-zA-Z])Season\s*0*(\d{1,2})(?!\d)""", RegexOption.IGNORE_CASE)
        private val SEASON_ORD_REGEX = Regex("""(?<![a-zA-Z])0*(\d{1,2})(?:st|nd|rd|th)\s+Season(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
        private val SEASON_S_REGEX = Regex("""(?<![a-zA-Z0-9])S0*(\d{1,2})(?!\d)(?=\s*E\d+|[^a-zA-Z]|$)""", RegexOption.IGNORE_CASE)
        private val FINAL_SEASON_REGEX = Regex("""最终季|最終季|完结篇|完結篇|(?<![a-zA-Z])Final\s+Season(?![a-zA-Z])""", RegexOption.IGNORE_CASE)
        private val TRAILING_ROMAN_SEASON_REGEX = Regex("""^[\s:：·•\-—]*(II|III|IV|V|VI|Ⅱ|Ⅲ|Ⅳ|Ⅴ|Ⅵ)$""", RegexOption.IGNORE_CASE)
        private val TRAILING_ARABIC_SEASON_REGEX = Regex("""^[\s:：·•\-—]*0*([2-9]|1\d|20)$""")
        private val TITLE_NOISE_REGEX = Regex("""[\s:：·•\-—_.,，。!！?？()（）\[\]【】]+""")
        private val VARIANT_PENALTY_TOKENS = listOf("中配", "粤配", "英配", "预告", "花絮", "特辑", "PV", "CM", "总集篇", "reaction")
        private val SPINOFF_PENALTY_TOKENS = listOf(
            "剧场版", "劇場版", "电影版", "電影版", "OVA", "OAD", "番外", "特别篇", "特別篇",
            "真人版", "动态漫", "動態漫", "小剧场", "小劇場", "迷你剧场",
        )
        private val PROMO_EXTRA_EN_REGEX = Regex(
            """(?<![a-zA-Z0-9])(?:PV\d*|CM\d*|OP\d*|ED\d*|NCOP\d*|NCED\d*|TRAILER\d*|TEASER\d*)(?![a-zA-Z])|(?<![a-zA-Z])(?:BD|DVD|DISC)[\s._-]*MENU(?![a-zA-Z])|^[\s\[\(【（]*(?:MENU|PREVIEW)\d*[\s\]\)】）]*$""",
            RegexOption.IGNORE_CASE,
        )
        private val PROMO_EXTRA_CN_REGEX = Regex(
            """预告片|預告片|花絮|片花|宣传片|宣傳片|先导|先導|总集篇|總集篇|精华版|精華版|幕后花絮|幕後花絮|幕后制作|幕後製作|片尾彩蛋|主创访谈|主創訪談|(?:^|[\s\[\(【（\-—·:：])(?:预告|預告|幕后|幕後|彩蛋|访谈|訪談)(?:$|[\s\]\)】）\-—·:：\d])""",
        )
        private val SPECIAL_EP_EN_REGEX = Regex(
            """(?<![a-zA-Z0-9])(?:SP\d*|OVA\d*|OAD\d*|S00\s*E\d+)(?![a-zA-Z])|[\[\(【（]\s*(?:BONUS|SPECIAL|EXTRA|PREVIEW)\s*\d*\s*[\]\)】）]|^\s*(?:BONUS|SPECIAL|EXTRA|PREVIEW)(?:\s*#?\d+|\s*$)""",
            RegexOption.IGNORE_CASE,
        )
        private val SPECIAL_EP_CN_REGEX = Regex(
            """特别篇|特別篇|番外|特辑|特輯|特典|小剧场|小劇場""",
        )
        private val LOCAL_LEADING_GROUP_REGEX = Regex("""^(?:(?:\[[^\]]*\]|【[^】]*】|\([^)]*\))[\s._-]*)+""")
        private val LOCAL_LEADING_YEAR_REGEX = Regex("""^(?:[(\[（【](?:19|20)\d{2}[)\]）】]|(?:19|20)\d{2})[\s._\-:：·]*""")
        private val LOCAL_LEADING_SEASON_REGEX = Regex(
            """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|season\s*0*\d+(?!\d)|\d+(?:st|nd|rd|th)\s+season|s0*\d+(?!\d|\s*e\d+))[\s._\-:：·]*""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCAL_DIRECT_MARKER_REGEX = Regex(
            """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部集话話期回幕]|season\s*0*\d+|\d+(?:st|nd|rd|th)\s+season|s0*\d+(?:\s*e0*\d+)?|(?:ep|episode)[\s._-]*0*\d+|e0*\d+(?![\da-z])|#0*\d+|(?:sp|ova|oad|special)\s*#?\d*|特别篇|特別篇|番外|特典)""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCAL_VALID_EP_START_REGEX = Regex(
            """^(?:s\d{1,2}\s*e0*\d+|第\s*(?:0*\d+|[一二三四五六七八九十百零两]+)\s*[集话話期回幕]|(?:ep|episode)[\s._-]*0*\d+|e0*\d+(?![\da-z])|#0*\d+|\d{1,4}(?:$|[\s.\-\[\(【（])|(?:sp|ova|oad|special)\s*#?\d*|特别篇|特別篇|番外|特典)""",
            RegexOption.IGNORE_CASE,
        )
        private val FRACTIONAL_EP_REGEX = Regex(
            """(?:第\s*\d+\.\d+\s*[集话話期回幕]|(?<![a-zA-Z])(?:S\d{1,2}\s*E|EP|Episode|E)[\s._-]*\d+\.\d+|^\s*#?\s*\d+\.\d+(?=\s|$|[-–—.:：]))""",
            RegexOption.IGNORE_CASE,
        )
        private val EP_SE_REGEX = Regex("""(?<![a-zA-Z])S\d{1,2}\s*E0*(\d{1,4})(?!\.\d)(?!\d)""", RegexOption.IGNORE_CASE)
        private val EP_CN_NUM_REGEX = Regex("""第\s*0*(\d{1,4})\s*[集话話期回幕]""")
        private val EP_BARE_CN_UNIT_REGEX = Regex("""(?<![\d.全共总總])0*(\d{1,4})\s*[集话話期回幕](?!\d)""")
        private val EP_CN_CHAR_REGEX = Regex("""第\s*([一二三四五六七八九十百零两]+)\s*[集话話期回幕]""")
        private val EP_EN_PREFIX_REGEX = Regex("""(?<![a-zA-Z])(?:EP|Episode)[\s._-]*0*(\d{1,4})(?!\.\d)(?!\d)""", RegexOption.IGNORE_CASE)
        private val EP_SHORT_E_REGEX = Regex("""(?<![a-zA-Z0-9])E0*(\d{1,4})(?!\.\d)(?![\da-zA-Z])""", RegexOption.IGNORE_CASE)
        private val EP_HASH_REGEX = Regex("""#0*(\d{1,4})(?!\.\d)(?!\d)""")
        private val EP_LEADING_NUM_REGEX = Regex("""^\s*0*(\d{1,4})(?!\.\d)(?![\d季部年月日pPkK%％万亿倍岁])(?:\s|$|[-–—_.:：、)）\]】])""")
        private val SPECIAL_EP_NUM_REGEX = Regex(
            """(?:(?<![a-zA-Z])(?:SP|OVA|OAD|Special)|特别篇|特別篇|番外|特典)[\s#._-]*第?\s*0*(\d{1,3})(?!\.\d)(?!\d)""",
            RegexOption.IGNORE_CASE,
        )
        private val LOCAL_TAIL_EP_REGEX = Regex("""^[\s._-]+0*(\d{1,4})$""")
        private val GENERIC_SEASON_NAME_REGEX = Regex(
            """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|Season\s*0*\d+|\d+(?:st|nd|rd|th)\s+Season|S0*\d+|Specials?|特别篇|特別篇|番外篇?|特典|剧场版|正片|未知季?)$""",
            RegexOption.IGNORE_CASE,
        )
        private val LEADING_SEASON_PREFIX_REGEX = Regex(
            """^(?:第\s*[一二三四五六七八九十百零两\d]+\s*[季部]|Season\s*0*\d+|\d+(?:st|nd|rd|th)\s+Season|S0*\d+)[\s:：·•\-—/]+""",
            RegexOption.IGNORE_CASE,
        )
        private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        private val jsonCompanion = Json { ignoreUnknownKeys = true }

        private fun normalizeTitleForCompare(raw: String): String =
            cleanSearchKeyword(raw).lowercase().replace(TITLE_NOISE_REGEX, "")

        /**
         * 从服务端 `SeasonName` 中提取有区分度的季副标题（如「游郭篇」「最终季」「Alicization」）。
         * 若仅是通用季名（如「第 2 季」「Season 2」「Specials」）或与主标题重复，则返回 null。
         */
        internal fun extractSeasonSubtitle(baseTitle: String, seasonName: String?): String? {
            val raw = seasonName?.trim().orEmpty()
            if (raw.isEmpty()) return null
            val strippedPrefix = LEADING_SEASON_PREFIX_REGEX.replace(raw, "").trim()
            if (strippedPrefix.isEmpty() || GENERIC_SEASON_NAME_REGEX.matches(strippedPrefix)) return null
            val cleanBase = cleanSearchKeyword(baseTitle)
            val nb = cleanBase.lowercase().replace(TITLE_NOISE_REGEX, "")
            val ns = strippedPrefix.lowercase().replace(TITLE_NOISE_REGEX, "")
            if (ns.isEmpty() || (nb.isNotEmpty() && ns == nb)) return null
            if (cleanBase.isNotEmpty() && strippedPrefix.startsWith(cleanBase, ignoreCase = true)) {
                val tail = strippedPrefix.substring(cleanBase.length)
                    .trimStart(' ', ':', '：', '-', '—', '·', '•', '/', '　')
                if (tail.isEmpty() || GENERIC_SEASON_NAME_REGEX.matches(tail)) return null
                return tail
            }
            return strippedPrefix
        }

        private fun chineseSeasonNum(n: Int): String? = when (n) {
            1 -> "一"
            2 -> "二"
            3 -> "三"
            4 -> "四"
            5 -> "五"
            6 -> "六"
            7 -> "七"
            8 -> "八"
            9 -> "九"
            10 -> "十"
            else -> null
        }

        internal fun parseChineseNumber(raw: String): Int? {
            val s = raw.trim()
            if (s.isEmpty()) return null
            s.toIntOrNull()?.let { return it }
            var total = 0
            var current = 0
            for (ch in s) {
                val digit = when (ch) {
                    '零', '〇' -> 0
                    '一' -> 1
                    '二', '两', '兩' -> 2
                    '三' -> 3
                    '四' -> 4
                    '五' -> 5
                    '六' -> 6
                    '七' -> 7
                    '八' -> 8
                    '九' -> 9
                    else -> -1
                }
                if (digit >= 0) {
                    current = digit
                } else {
                    val unit = when (ch) {
                        '十' -> 10
                        '百' -> 100
                        else -> return null
                    }
                    total += (if (current == 0) 1 else current) * unit
                    current = 0
                }
            }
            val result = total + current
            return if (result > 0) result else null
        }

        /** 生成多季/季副标题/去后缀检索词列表，提升独立篇章名及第 2 季及以上剧集的命中率。 */
        internal fun buildSeasonQueryVariants(
            rawKeyword: String,
            seasonNumber: Int?,
            seasonName: String? = null,
        ): List<String> {
            val rawKw = rawKeyword.trim()
            if (rawKw.isEmpty()) return emptyList()
            val cleaned = cleanSearchKeyword(rawKw)
            val hasSeasonInRaw = SEASON_SUFFIX_REGEX.containsMatchIn(rawKw)
            val subtitle = extractSeasonSubtitle(cleaned, seasonName)
            return buildList {
                if (!subtitle.isNullOrBlank() && cleaned.isNotBlank()) {
                    add("$cleaned $subtitle")
                    val splitFirst = subtitle.split('/', '／').firstOrNull()?.trim()
                    if (!splitFirst.isNullOrBlank() && splitFirst != subtitle && splitFirst.length >= 2) {
                        add("$cleaned $splitFirst")
                    }
                }
                if (seasonNumber != null && seasonNumber > 1 && !hasSeasonInRaw && cleaned.isNotBlank()) {
                    chineseSeasonNum(seasonNumber)?.let { add("${cleaned}第${it}季") }
                    add("$cleaned 第${seasonNumber}季")
                    add("$cleaned Season $seasonNumber")
                }
                add(rawKw)
                if (cleaned.isNotBlank() && cleaned != rawKw) add(cleaned)
            }.distinct()
        }

        /** 组合主标题与服务端 OriginalTitle 的有序检索队列（主标题优先，未命中再回退原片名）。 */
        internal fun buildOnlineQueryPlan(
            keyword: String,
            originalTitle: String? = null,
            seasonNumber: Int? = null,
            seasonName: String? = null,
        ): List<String> {
            val primary = buildSeasonQueryVariants(keyword, seasonNumber, seasonName)
            val orig = originalTitle?.trim().orEmpty()
            if (orig.isEmpty() || normalizeTitleForCompare(orig) == normalizeTitleForCompare(keyword)) {
                return primary
            }
            // 原片名若为外文，仅拼接 ASCII 季副标题（如 Alicization），避免中西文混拼降低命中率
            val origSeasonName = seasonName?.takeIf { sn ->
                sn.all { it.code < 128 } || orig.any { it.code in 0x4E00..0x9FFF }
            }
            val fallback = buildSeasonQueryVariants(orig, seasonNumber, origSeasonName)
            return (primary + fallback).distinct()
        }

        /** 纯 Kotlin RFC 4648 Base64 编码（兼容 minSdk=24 与纯 JVM 单测）。 */
        internal fun encodeBase64(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val out = StringBuilder(((bytes.size + 2) / 3) * 4)
            var i = 0
            while (i < bytes.size) {
                val b0 = bytes[i].toInt() and 0xFF
                val hasB1 = i + 1 < bytes.size
                val hasB2 = i + 2 < bytes.size
                val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
                val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
                val n = (b0 shl 16) or (b1 shl 8) or b2
                out.append(BASE64_ALPHABET[(n ushr 18) and 0x3F])
                out.append(BASE64_ALPHABET[(n ushr 12) and 0x3F])
                out.append(if (hasB1) BASE64_ALPHABET[(n ushr 6) and 0x3F] else '=')
                out.append(if (hasB2) BASE64_ALPHABET[n and 0x3F] else '=')
                i += 3
            }
            return out.toString()
        }

        /** 计算弹弹play API v2 标准签名头：`Base64(SHA256(AppId + Timestamp + Path + AppSecret))`。 */
        internal fun buildDandanV2Headers(
            appId: String,
            appSecret: String,
            apiPath: String,
            timestampSec: Long,
        ): Map<String, String> {
            val tsStr = timestampSec.toString()
            val raw = "$appId$tsStr$apiPath$appSecret"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return linkedMapOf(
                "X-AppId" to appId,
                "X-Timestamp" to tsStr,
                "X-Signature" to encodeBase64(digest),
            )
        }

        /** 解析弹弹play v2 `/api/v2/comment/{episodeId}` JSON 响应。 */
        internal fun parseDandanV2Comments(rawJson: String): List<Danmaku> {
            val root = jsonCompanion.parseToJsonElement(rawJson).jsonObject
            if (isJsonErrorEnvelope(root, expectedKey = "comments")) {
                error("Danmaku v2 comments error payload")
            }
            val arr = root["comments"] as? JsonArray ?: return emptyList()
            val result = ArrayList<Danmaku>(arr.size)
            for ((idx, elem) in arr.withIndex()) {
                val o = elem as? JsonObject ?: continue
                val text = (o["m"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (text.isEmpty()) continue
                val p = (o["p"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val parts = p.split(',')
                val sec = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: continue
                val timeMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
                val mode = when (parts.getOrNull(1)?.trim()?.toIntOrNull()) {
                    4 -> DanmakuMode.BOTTOM
                    5 -> DanmakuMode.TOP
                    6 -> DanmakuMode.REVERSE
                    7 -> DanmakuMode.ADVANCED
                    else -> DanmakuMode.ROLLING
                }
                val rgb = parts.getOrNull(2)?.trim()?.toLongOrNull() ?: 0xFFFFFFL
                val color = (0xFF000000L or (rgb and 0xFFFFFFL)).toInt()
                val author = parts.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
                val id = (o["cid"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "dd_$idx"
                result += Danmaku(
                    id = id,
                    text = text,
                    timeMs = timeMs,
                    durationMs = 5000L,
                    mode = mode,
                    color = color,
                    author = author,
                )
            }
            return result.sortedBy { it.timeMs }
        }

        /** 自动解压本地或服务端外挂弹幕 XML 的 gzip / deflate / zlib 响应字节。 */
        internal fun decodeXmlResponseBytes(bytes: ByteArray, contentEncoding: String?): String {
            if (bytes.isEmpty()) return ""
            val enc = contentEncoding?.lowercase().orEmpty()
            val looksGzip = "gzip" in enc ||
                (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte())
            if (looksGzip) {
                gunzipBytes(bytes)?.let { return it }
            }
            val looksPlainText = bytes[0] == '<'.code.toByte() ||
                bytes[0] == '{'.code.toByte() ||
                (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            if ("deflate" in enc || !looksPlainText) {
                inflateBytes(bytes, nowrap = true)?.let { return it }
                inflateBytes(bytes, nowrap = false)?.let { return it }
            }
            return bytes.toString(Charsets.UTF_8)
        }

        private fun gunzipBytes(bytes: ByteArray): String? = runCatching {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { gis ->
                gis.readBytes().toString(Charsets.UTF_8)
            }
        }.getOrNull()

        private fun inflateBytes(bytes: ByteArray, nowrap: Boolean): String? = runCatching {
            val inflater = Inflater(nowrap)
            try {
                inflater.setInput(bytes)
                val out = ByteArrayOutputStream(bytes.size * 3)
                val buf = ByteArray(4096)
                while (!inflater.finished()) {
                    val count = inflater.inflate(buf)
                    if (count == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                    } else {
                        out.write(buf, 0, count)
                    }
                }
                if (out.size() == 0) null else out.toByteArray().toString(Charsets.UTF_8)
            } finally {
                inflater.end()
            }
        }.getOrNull()

        /** 归一化自建弹幕服务根地址，剥离尾部斜杠与常见误粘贴的完整 API 路径后缀。 */
        internal fun normalizeCustomApiRoot(raw: String): String {
            var s = raw.trim().trimEnd('/')
            if (s.isEmpty()) return s
            val lower = s.lowercase()
            for (suffix in CUSTOM_API_SUFFIXES) {
                if (lower.endsWith(suffix)) {
                    s = s.substring(0, s.length - suffix.length).trimEnd('/')
                    break
                }
            }
            return s
        }

        /** 剥离聚合弹幕源常见的首尾平台标签（如 `【腾讯】`、`from tencent`、`[B站]`），保留年份与季号。 */
        internal fun stripPlatformSourceTags(title: String): String {
            var s = title.trim()
            if (s.isEmpty()) return s
            repeat(4) {
                val prev = s
                s = PLATFORM_FROM_TAIL_REGEX.replace(s, "")
                s = PLATFORM_BRACKET_HEAD_REGEX.replace(s, "")
                s = PLATFORM_BRACKET_TAIL_REGEX.replace(s, "")
                s = PLATFORM_DASH_TAIL_REGEX.replace(s, "")
                s = s.trim()
                if (s == prev) return s
            }
            return s
        }

        internal fun cleanSearchKeyword(raw: String): String =
            SEASON_SUFFIX_REGEX.replace(YEAR_PAREN_REGEX.replace(raw.trim(), " "), "").trim()

        internal fun extractYear(title: String): Int? {
            YEAR_EXTRACT_PAREN_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            val trailing = YEAR_EXTRACT_TRAILING_REGEX.find(title)
            if (trailing != null && title.substring(0, trailing.range.first).isNotBlank()) {
                return trailing.groupValues[1].toIntOrNull()
            }
            return null
        }

        internal fun extractSeasonNumber(title: String, baseTitleHint: String? = null): Int? {
            SEASON_CN_REGEX.find(title)?.groupValues?.getOrNull(1)?.let(::parseChineseNumber)
                ?.takeIf { it in 1..50 }?.let { return it }
            SEASON_EN_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 1..50 }?.let { return it }
            SEASON_ORD_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 1..50 }?.let { return it }
            SEASON_S_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 0..50 }?.let { return it }
            if (!baseTitleHint.isNullOrBlank()) {
                val strippedTitle = stripPlatformSourceTags(title).ifBlank { title }
                val cleanCand = YEAR_PAREN_REGEX.replace(strippedTitle.trim(), " ").trim()
                val cleanBase = cleanSearchKeyword(baseTitleHint)
                if (cleanBase.isNotEmpty() && cleanCand.length > cleanBase.length &&
                    cleanCand.startsWith(cleanBase, ignoreCase = true)
                ) {
                    val tail = cleanCand.substring(cleanBase.length)
                    TRAILING_ROMAN_SEASON_REGEX.find(tail)?.groupValues?.getOrNull(1)?.uppercase()?.let { roman ->
                        return when (roman) {
                            "II", "Ⅱ" -> 2
                            "III", "Ⅲ" -> 3
                            "IV", "Ⅳ" -> 4
                            "V", "Ⅴ" -> 5
                            "VI", "Ⅵ" -> 6
                            else -> null
                        }
                    }
                    TRAILING_ARABIC_SEASON_REGEX.find(tail)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
                }
            }
            return null
        }

        internal fun isPromoExtraEpisode(title: String): Boolean {
            if (title.isBlank()) return false
            return PROMO_EXTRA_EN_REGEX.containsMatchIn(title) ||
                PROMO_EXTRA_CN_REGEX.containsMatchIn(title)
        }

        internal fun isSpecialOrExtraEpisode(title: String): Boolean {
            if (title.isBlank()) return false
            return isPromoExtraEpisode(title) ||
                SPECIAL_EP_EN_REGEX.containsMatchIn(title) ||
                SPECIAL_EP_CN_REGEX.containsMatchIn(title) ||
                FRACTIONAL_EP_REGEX.containsMatchIn(title)
        }

        /** 提取带有明确集数标记（S01E05 / 第N话 / EP05 / #05）的正片集号，不含行首裸数字（用于区分数字开头电影名）。 */
        internal fun extractExplicitEpisodeNumber(title: String): Int? {
            if (title.isBlank() || FRACTIONAL_EP_REGEX.containsMatchIn(title)) return null
            EP_SE_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            EP_CN_NUM_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            EP_BARE_CN_UNIT_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            EP_EN_PREFIX_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            EP_SHORT_E_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            EP_HASH_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            EP_CN_CHAR_REGEX.find(title)?.groupValues?.getOrNull(1)?.let(::parseChineseNumber)?.let { return it }
            return null
        }

        /**
         * 严格提取正片集号：优先识别 S01E05、第N集/话、EP/Episode、#N、行首编号，
         * 明确忽略季号、年份、小数半集（如 12.5）以及标题正文中的无关数字。
         */
        internal fun extractEpisodeNumber(title: String): Int? {
            extractExplicitEpisodeNumber(title)?.let { return it }
            if (title.isBlank() || FRACTIONAL_EP_REGEX.containsMatchIn(title)) return null
            EP_LEADING_NUM_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { n ->
                if (n !in 1900..2099) return n
            }
            return null
        }

        internal fun extractSpecialEpisodeNumber(title: String): Int? {
            if (title.isBlank() || FRACTIONAL_EP_REGEX.containsMatchIn(title)) return null
            SPECIAL_EP_NUM_REGEX.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            return extractEpisodeNumber(title)
        }

        /**
         * 严格选集：过滤 SP/OVA/预告/总集篇/小数半集，优先精确集号匹配；
         * 禁止越界或未命中时回退到 `episodes.firstOrNull()` 或盲目数组下标。
         */
        internal fun pickDandanV2Episode(
            episodes: List<DandanV2Episode>,
            episode: Int,
            seasonNumber: Int? = null,
            isMovie: Boolean = false,
            isStandaloneSpecialAnime: Boolean = false,
        ): DandanV2Episode? {
            if (episodes.isEmpty() || episode < 0) return null

            if (seasonNumber == 0) {
                val specials = if (isStandaloneSpecialAnime) {
                    episodes.filterNot { isPromoExtraEpisode(it.episodeTitle) }
                } else {
                    episodes.filter { isSpecialOrExtraEpisode(it.episodeTitle) && !isPromoExtraEpisode(it.episodeTitle) }
                }
                if (specials.isEmpty()) return null
                specials.firstOrNull { extractSpecialEpisodeNumber(it.episodeTitle) == episode }?.let { return it }
                if (episode == 1 && specials.size == 1 && extractExplicitEpisodeNumber(specials[0].episodeTitle) == null) {
                    return specials[0]
                }
                return null
            }

            val regularEpisodes = episodes.filterNot { isSpecialOrExtraEpisode(it.episodeTitle) }
            if (regularEpisodes.isEmpty()) return null

            val annotated = regularEpisodes.map { ep -> ep to extractEpisodeNumber(ep.episodeTitle) }
            annotated.firstOrNull { (_, num) -> num == episode }?.let { (ep, _) -> return ep }

            if (episode == 1 && regularEpisodes.size == 1) {
                if (isMovie) {
                    // 电影单集常以片名作为集名（如「007：大破天幕杀机」「12 Angry Men」「300」），只要无显式第N集/EP/S01E01 编号即可命中。
                    if (extractExplicitEpisodeNumber(regularEpisodes[0].episodeTitle) == null) {
                        return regularEpisodes[0]
                    }
                } else if (annotated[0].second == null) {
                    return regularEpisodes[0]
                }
            }
            if (isMovie && episode == 1 && regularEpisodes.size in 2..3 &&
                regularEpisodes.all { extractExplicitEpisodeNumber(it.episodeTitle) == null }
            ) {
                val nonVariant = regularEpisodes.filter { ep ->
                    VARIANT_PENALTY_TOKENS.none { ep.episodeTitle.contains(it, ignoreCase = true) }
                }
                return nonVariant.firstOrNull { "正片" in it.episodeTitle }
                    ?: nonVariant.firstOrNull()
                    ?: regularEpisodes.first()
            }
            if (isMovie) {
                return null
            }

            val numbered = annotated.mapNotNull { (ep, num) -> num?.let { ep to it } }
            if (numbered.isEmpty()) {
                return if (episode in 1..regularEpisodes.size) regularEpisodes[episode - 1] else null
            }

            // 续季采用连续高起始绝对集号（如第 2 季 13~24 话）时，按季内相对偏移精确换算。
            if (seasonNumber != null && seasonNumber > 1 && numbered.size == regularEpisodes.size) {
                val sorted = numbered.sortedBy { it.second }
                val minNum = sorted.first().second
                val isContiguous = sorted.zipWithNext().all { (a, b) -> b.second == a.second + 1 }
                if (minNum >= 6 && isContiguous && episode in 1..sorted.size) {
                    return sorted[episode - 1].first
                }
            }
            return null
        }

        internal fun pickBestV3AnimeMatch(
            matches: List<AnimeMatch>,
            keyword: String,
            episode: Int,
            seasonNumber: Int? = null,
            releaseYear: Int? = null,
            isMovie: Boolean? = null,
            originalTitle: String? = null,
            seasonName: String? = null,
        ): AnimeMatch? {
            if (matches.isEmpty()) return null
            return matches
                .filter { it.animeName.isNotBlank() }
                .mapNotNull { m ->
                    if (m.episodeCount > 0 && episode > m.episodeCount) return@mapNotNull null
                    val score = scoreDanmakuTitle(
                        query = keyword,
                        candidateTitle = m.animeName,
                        seasonNumber = seasonNumber,
                        releaseYear = releaseYear,
                        isMovie = isMovie,
                        candidateEpisodeCount = m.episodeCount.takeIf { it > 0 },
                        originalTitle = originalTitle,
                        seasonName = seasonName,
                    )
                    if (score < MIN_ANIME_MATCH_SCORE) null else (m to score)
                }
                .maxByOrNull { (_, score) -> score }
                ?.first
        }

        internal fun scoreDanmakuTitle(query: String, candidateTitle: String): Int =
            scoreDanmakuTitle(
                query = query,
                candidateTitle = candidateTitle,
                seasonNumber = null,
                releaseYear = null,
                candidateType = "",
                candidateTypeDescription = "",
                isMovie = null,
                candidateEpisodeCount = null,
                originalTitle = null,
                seasonName = null,
            )

        internal fun scoreDanmakuTitle(
            query: String,
            candidateTitle: String,
            seasonNumber: Int? = null,
            releaseYear: Int? = null,
            candidateType: String = "",
            candidateTypeDescription: String = "",
            isMovie: Boolean? = null,
            candidateEpisodeCount: Int? = null,
            originalTitle: String? = null,
            seasonName: String? = null,
        ): Int {
            val primaryScore = scoreDanmakuTitleSingle(
                query = query,
                candidateTitle = candidateTitle,
                seasonNumber = seasonNumber,
                releaseYear = releaseYear,
                candidateType = candidateType,
                candidateTypeDescription = candidateTypeDescription,
                isMovie = isMovie,
                candidateEpisodeCount = candidateEpisodeCount,
                seasonName = seasonName,
            )
            val orig = originalTitle?.trim().orEmpty()
            if (orig.isEmpty() || normalizeTitleForCompare(orig) == normalizeTitleForCompare(query)) {
                return primaryScore
            }
            val origScore = scoreDanmakuTitleSingle(
                query = orig,
                candidateTitle = candidateTitle,
                seasonNumber = seasonNumber,
                releaseYear = releaseYear,
                candidateType = candidateType,
                candidateTypeDescription = candidateTypeDescription,
                isMovie = isMovie,
                candidateEpisodeCount = candidateEpisodeCount,
                seasonName = seasonName,
            )
            return maxOf(primaryScore, origScore)
        }

        private fun scoreDanmakuTitleSingle(
            query: String,
            candidateTitle: String,
            seasonNumber: Int?,
            releaseYear: Int?,
            candidateType: String,
            candidateTypeDescription: String,
            isMovie: Boolean?,
            candidateEpisodeCount: Int?,
            seasonName: String?,
        ): Int {
            val candYear = extractYear(candidateTitle)
            val cleanedCandidate = stripPlatformSourceTags(candidateTitle).ifBlank { candidateTitle }
            val nq = query.lowercase().replace(TITLE_NOISE_REGEX, "")
            val nt = cleanedCandidate.lowercase().replace(TITLE_NOISE_REGEX, "")
            if (nq.isEmpty() || nt.isEmpty()) return -100

            val baseQuery = cleanSearchKeyword(query)
            val candSeason = extractSeasonNumber(cleanedCandidate, baseTitleHint = baseQuery)
            val baseCandRaw = cleanSearchKeyword(cleanedCandidate).let { cleaned ->
                if (candSeason != null && baseQuery.isNotEmpty() && cleaned.length > baseQuery.length &&
                    cleaned.startsWith(baseQuery, ignoreCase = true)
                ) {
                    val tail = cleaned.substring(baseQuery.length)
                    if (TRAILING_ROMAN_SEASON_REGEX.matches(tail) || TRAILING_ARABIC_SEASON_REGEX.matches(tail)) {
                        baseQuery
                    } else {
                        cleaned
                    }
                } else {
                    cleaned
                }
            }
            val nbq = baseQuery.lowercase().replace(TITLE_NOISE_REGEX, "")
            val nbt = baseCandRaw.lowercase().replace(TITLE_NOISE_REGEX, "")

            var score = when {
                nt == nq -> 100
                nbq.isNotEmpty() && nbt == nbq -> 85
                nt.startsWith(nq) -> 55 - minOf((nt.length - nq.length) * 3, 25)
                nbq.length >= 2 && nbt.startsWith(nbq) -> 45 - minOf((nbt.length - nbq.length) * 3, 20)
                nq.length >= 2 && nq.startsWith(nt) -> {
                    val remainder = nq.removePrefix(nt)
                    if (remainder.all { it.isDigit() }) {
                        // 查询词带明确续集数字（如「流浪地球2」）而候选是无数字首部，禁止错配
                        -40
                    } else if (nt.length >= 2 && nt.length * 2 >= nq.length) {
                        20
                    } else {
                        -20
                    }
                }
                nq.length >= 2 && nt.contains(nq) -> 25 - minOf((nt.length - nq.length) * 2, 20)
                else -> -60
            }

            val seasonSub = extractSeasonSubtitle(baseQuery, seasonName)
            val normSubParts = seasonSub
                ?.split('/', '／')
                ?.map { it.lowercase().replace(TITLE_NOISE_REGEX, "") }
                ?.filter { it.length >= 2 }
                .orEmpty()
            val candMatchesSeasonSub = normSubParts.any { part -> nt.contains(part) }

            val querySeason = seasonNumber ?: extractSeasonNumber(query)
            val queryHasFinal = FINAL_SEASON_REGEX.containsMatchIn(query) ||
                (!seasonName.isNullOrBlank() && FINAL_SEASON_REGEX.containsMatchIn(seasonName))
            val candHasFinal = FINAL_SEASON_REGEX.containsMatchIn(cleanedCandidate)
            when {
                querySeason != null && querySeason > 1 -> {
                    when {
                        candMatchesSeasonSub -> score += 35
                        candSeason == querySeason -> score += 30
                        candSeason != null && candSeason != querySeason -> score -= 110
                        candSeason == null && nbt == nbq && !candHasFinal -> score -= 110
                        normSubParts.isNotEmpty() -> score -= 60
                    }
                }
                querySeason == 1 -> {
                    when {
                        candMatchesSeasonSub -> score += 35
                        candSeason == 1 -> score += 20
                        candSeason != null && candSeason > 1 -> score -= 110
                        candHasFinal && !queryHasFinal -> score -= 85
                        candSeason == null -> score += 10
                    }
                }
                querySeason == 0 -> {
                    if (candMatchesSeasonSub) score += 20
                    if (candidateType.equals("ova", ignoreCase = true) ||
                        candidateType.equals("tvspecial", ignoreCase = true) ||
                        SPINOFF_PENALTY_TOKENS.any { candidateTitle.contains(it, ignoreCase = true) }
                    ) {
                        score += 25
                    }
                }
                else -> {
                    if (candMatchesSeasonSub) score += 35
                    if (candSeason != null && candSeason > 1) score -= 110
                    if (candHasFinal && !queryHasFinal) score -= 85
                }
            }

            for (tok in VARIANT_PENALTY_TOKENS) {
                if (cleanedCandidate.contains(tok, ignoreCase = true) && !query.contains(tok, ignoreCase = true)) {
                    score -= 40
                }
            }
            if (isMovie != true && querySeason != 0) {
                for (tok in SPINOFF_PENALTY_TOKENS) {
                    if (cleanedCandidate.contains(tok, ignoreCase = true) && !query.contains(tok, ignoreCase = true)) {
                        score -= 45
                    }
                }
            }

            val normType = candidateType.trim().lowercase()
            val descMovie = candidateTypeDescription.contains("电影") ||
                candidateTypeDescription.contains("剧场版") ||
                candidateTypeDescription.contains("movie", ignoreCase = true) ||
                candidateTypeDescription.contains("film", ignoreCase = true)
            val descSeries = candidateTypeDescription.contains("TV", ignoreCase = true) ||
                candidateTypeDescription.contains("电视剧") ||
                candidateTypeDescription.contains("网剧") ||
                candidateTypeDescription.contains("番剧") ||
                candidateTypeDescription.contains("动漫") ||
                candidateTypeDescription.contains("剧集") ||
                candidateTypeDescription.contains("动画") ||
                candidateTypeDescription.contains("series", ignoreCase = true) ||
                candidateTypeDescription.contains("drama", ignoreCase = true) ||
                candidateTypeDescription.contains("anime", ignoreCase = true)
            val isMovieType = normType == "movie" || normType == "film" || descMovie
            val isSeriesType = normType == "tvseries" || normType == "web" ||
                normType == "tv" || normType == "series" || normType == "drama" || normType == "anime" ||
                descSeries
            when (isMovie) {
                true -> {
                    if (isMovieType || cleanedCandidate.contains("剧场版") || cleanedCandidate.contains("电影版")) {
                        score += 25
                    }
                    if (isSeriesType) {
                        score -= 45
                    }
                    if (candidateEpisodeCount != null) {
                        when {
                            candidateEpisodeCount >= 4 -> score -= 105
                            candidateEpisodeCount == 3 -> score -= 20
                        }
                    }
                }
                false -> {
                    if (querySeason != 0 && isMovieType) {
                        score -= 105
                    } else if (isSeriesType) {
                        score += 10
                    }
                }
                null -> {
                    if (querySeason != null && querySeason >= 1 && (normType == "movie" || normType == "film" || normType == "ova" || normType == "musicvideo")) {
                        score -= 45
                    }
                }
            }

            if (releaseYear != null && candYear != null) {
                val diff = kotlin.math.abs(candYear - releaseYear)
                when {
                    diff <= 1 -> score += 15
                    isMovie == true && diff >= 5 -> score -= 110
                    diff >= 3 -> score -= 35
                }
            }
            return score
        }

        /** 解析标准 XML 弹幕文件（`<d p="秒,模式,字号,颜色,...">文本</d>`）。 */
        internal fun parseDanmakuXml(xml: String): List<Danmaku> {
            if (xml.isBlank()) return emptyList()
            val result = mutableListOf<Danmaku>()
            var idx = 0
            for (match in XML_D_REGEX.findAll(xml)) {
                val attr = match.groupValues[1]
                val rawText = unescapeXmlEntities(match.groupValues[2]).trim()
                if (rawText.isEmpty()) continue
                val parts = attr.split(',')
                val sec = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: continue
                val timeMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
                val mode = when (parts.getOrNull(1)?.trim()?.toIntOrNull()) {
                    4 -> DanmakuMode.BOTTOM
                    5 -> DanmakuMode.TOP
                    6 -> DanmakuMode.REVERSE
                    7 -> DanmakuMode.ADVANCED
                    else -> DanmakuMode.ROLLING
                }
                val rgb = parts.getOrNull(3)?.trim()?.toLongOrNull() ?: 0xFFFFFFL
                val color = (0xFF000000L or (rgb and 0xFFFFFFL)).toInt()
                val author = parts.getOrNull(6)?.trim()?.takeIf { it.isNotEmpty() }
                val id = parts.getOrNull(7)?.trim()?.takeIf { it.isNotEmpty() } ?: "xml_${idx++}"
                result += Danmaku(
                    id = id,
                    text = rawText,
                    timeMs = timeMs,
                    durationMs = 5000L,
                    mode = mode,
                    color = color,
                    author = author,
                )
            }
            return result.sortedBy { it.timeMs }
        }

        private fun unescapeXmlEntities(raw: String): String = raw
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&amp;", "&")

        /** 在视频同目录及应用 `danmaku/` 目录中定位本地 XML 弹幕文件。 */
        internal fun findLocalXmlFiles(
            streamUrl: String?,
            localDanmakuDir: File?,
            itemId: String?,
            keyword: String,
            episode: Int,
            seasonNumber: Int? = null,
        ): List<File> {
            val found = linkedSetOf<File>()
            if (!streamUrl.isNullOrBlank()) {
                val mediaFile = when {
                    streamUrl.startsWith("file:", ignoreCase = true) ->
                        runCatching { File(URI(streamUrl)) }.getOrNull()
                            ?: runCatching { URI(streamUrl).path?.let(::File) }.getOrNull()
                    streamUrl.startsWith("/") -> File(streamUrl)
                    else -> null
                }
                if (mediaFile != null) {
                    val parent = mediaFile.parentFile
                    val stem = mediaFile.nameWithoutExtension
                    if (parent != null && stem.isNotBlank()) {
                        listOf(
                            File(parent, "$stem.xml"),
                            File(parent, "$stem.danmaku.xml"),
                        ).filter { it.isFile && it.canRead() }.forEach { found += it }
                    }
                }
            }
            if (localDanmakuDir != null && localDanmakuDir.isDirectory) {
                val safeKeyword = keyword.trim().replace(INVALID_FILE_CHARS, "_")
                val sPad = seasonNumber?.toString()?.padStart(2, '0')
                val ePad = episode.toString().padStart(2, '0')
                val exactCandidates = buildList {
                    itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$it.xml") }
                    if (safeKeyword.isNotEmpty()) {
                        when {
                            seasonNumber != null && seasonNumber > 1 -> {
                                add("${safeKeyword}_S${sPad}E${ePad}.xml")
                                add("${safeKeyword}_S${seasonNumber}E${episode}.xml")
                                add("${safeKeyword}_第${seasonNumber}季_$episode.xml")
                            }
                            seasonNumber == 0 -> {
                                add("${safeKeyword}_S00E${ePad}.xml")
                                add("${safeKeyword}_SP$episode.xml")
                            }
                            else -> {
                                add("${safeKeyword}_$episode.xml")
                                add("$safeKeyword - $episode.xml")
                                if (episode == 1) add("$safeKeyword.xml")
                            }
                        }
                    }
                }
                exactCandidates.map { File(localDanmakuDir, it) }
                    .filter { it.isFile && it.canRead() }
                    .forEach { found += it }

                val normKw = safeKeyword.lowercase()
                if (normKw.isNotEmpty()) {
                    localDanmakuDir.listFiles { f -> f.isFile && f.canRead() && f.extension.equals("xml", true) }
                        ?.filter { f ->
                            val lowerStem = f.nameWithoutExtension.lowercase()
                            val strippedLower = LOCAL_LEADING_GROUP_REGEX.replace(lowerStem, "")
                            if (!strippedLower.startsWith(normKw)) return@filter false
                            val tail = strippedLower.substring(normKw.length)
                            if (tail.isNotEmpty()) {
                                val firstChar = tail[0]
                                val isDelim = firstChar in " _-.([（【·:："
                                val kwEndsCjk = normKw.last().code >= 0x2E80
                                val directMarker = kwEndsCjk && LOCAL_DIRECT_MARKER_REGEX.containsMatchIn(tail)
                                if (!isDelim && !directMarker) return@filter false
                            }
                            // 剥离分隔符、可选年份与显式季标识后，剩余部分必须是合法集号/特别篇或空串，禁止续集/外传串片。
                            var epPart = tail.trimStart(' ', '_', '-', '.', '·', ':', '：', '　')
                            epPart = LOCAL_LEADING_YEAR_REGEX.replace(epPart, "")
                            epPart = LOCAL_LEADING_SEASON_REGEX.replace(epPart, "")
                            if (epPart.isNotEmpty() && !LOCAL_VALID_EP_START_REGEX.containsMatchIn(epPart)) {
                                return@filter false
                            }
                            if (epPart.firstOrNull()?.isDigit() == true &&
                                (extractExplicitEpisodeNumber(epPart) != null || extractSeasonNumber(epPart) != null)
                            ) {
                                return@filter false
                            }
                            // 文件名末尾单独数字通常是集号而非季号，此处仅识别显式季标识（第X季/Season/S02）
                            val fileSeason = extractSeasonNumber(strippedLower, baseTitleHint = null)
                            when {
                                seasonNumber != null && seasonNumber > 1 -> {
                                    if (fileSeason != seasonNumber) return@filter false
                                }
                                seasonNumber == 1 -> {
                                    if (fileSeason != null && fileSeason != 1) return@filter false
                                }
                                seasonNumber == 0 -> {
                                    if (fileSeason != 0 && !isSpecialOrExtraEpisode(tail)) return@filter false
                                }
                                else -> {
                                    if (fileSeason != null && fileSeason > 1) return@filter false
                                }
                            }
                            if (seasonNumber == 0) {
                                val spEp = extractSpecialEpisodeNumber(epPart) ?: extractEpisodeNumber(epPart)
                                spEp == episode
                            } else {
                                if (isSpecialOrExtraEpisode(tail)) return@filter false
                                val extractedEp = extractEpisodeNumber(epPart)
                                    ?: LOCAL_TAIL_EP_REGEX.find(tail)?.groupValues?.getOrNull(1)?.toIntOrNull()
                                        ?.takeIf { it !in 1900..2099 }
                                if (extractedEp != null) {
                                    extractedEp == episode
                                } else {
                                    epPart.isEmpty() && episode == 1 && (seasonNumber == null || seasonNumber == 1)
                                }
                            }
                        }
                        ?.forEach { found += it }
                }
            }
            return found.toList()
        }

        fun defaultHttp() = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }
}
