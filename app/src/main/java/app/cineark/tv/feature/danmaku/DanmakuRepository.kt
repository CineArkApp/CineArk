package app.cineark.tv.feature.danmaku

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.DiskLruFileCache
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.core.data.net.withRequestBackoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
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
) {

    @Serializable
    private data class CachedDanmakuPayload(val items: List<Danmaku>)

    private data class OnlineFetchResult(
        val items: List<Danmaku>,
        val hadTransientFailure: Boolean = false,
    )

    private class InFlightCoalescer {
        private class Entry(
            val deferred: CompletableDeferred<List<Danmaku>>,
            val job: Job,
            var waiters: Int = 1,
            @Volatile var stale: Boolean = false,
        )

        private val lock = Any()
        private val entries = HashMap<String, Entry>()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        suspend fun coalesce(
            key: String,
            forceRefresh: Boolean = false,
            loader: suspend (isStale: () -> Boolean) -> List<Danmaku>,
        ): List<Danmaku> {
            currentCoroutineContext().ensureActive()
            var jobToStart: Job? = null
            val entry = synchronized(lock) {
                if (forceRefresh) {
                    entries.remove(key)?.stale = true
                    startLocked(key, loader).also { jobToStart = it.job }
                } else {
                    val existing = entries[key]
                    if (existing != null && !existing.stale && existing.waiters > 0) {
                        existing.waiters++
                        existing
                    } else {
                        startLocked(key, loader).also { jobToStart = it.job }
                    }
                }
            }
            return try {
                jobToStart?.start()
                entry.deferred.await()
            } finally {
                val jobToCancel = synchronized(lock) {
                    entry.waiters--
                    if (entry.waiters == 0) {
                        if (entries[key] === entry) {
                            entries.remove(key)
                        }
                        entry.stale = true
                        entry.job
                    } else {
                        null
                    }
                }
                jobToCancel?.cancel()
            }
        }

        private fun startLocked(
            key: String,
            loader: suspend (isStale: () -> Boolean) -> List<Danmaku>,
        ): Entry {
            val deferred = CompletableDeferred<List<Danmaku>>()
            lateinit var created: Entry
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val result = loader { created.stale }
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                    deferred.complete(result)
                } catch (ce: CancellationException) {
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                    deferred.cancel(ce)
                } catch (t: Throwable) {
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                    deferred.completeExceptionally(t)
                } finally {
                    synchronized(lock) {
                        if (entries[key] === created) {
                            entries.remove(key)
                        }
                    }
                }
            }
            created = Entry(deferred, job)
            entries[key] = created
            return created
        }

        fun clear() {
            synchronized(lock) {
                entries.values.forEach { it.stale = true }
                entries.clear()
            }
        }
    }

    private val http = http.withRequestBackoff(clockMs)
    private val dandanHost = "https://api.dandanplay.net"
    private val base = "$dandanHost/api/v3"
    private val json = Json { ignoreUnknownKeys = true }
    private val onlineNegativeCache = BoundedLruMap<String, Long>(ONLINE_NEGATIVE_CACHE_MAX_ENTRIES)
    private val onlineInFlight = InFlightCoalescer()

    /** 清空在线弹幕短周期内存负缓存与在途合并表（如用户清除缓存或切换源配置时调用）。 */
    fun clearMemoryCache() {
        onlineNegativeCache.clear()
        onlineInFlight.clear()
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
     * 高层入口：仅支持「弹弹play」、「自定义」（优先弹弹play v2、回退 v3）与「仅本地」。
     * 历史已移除的第三方抓取源标识会被静默忽略，绝不发起任何外部非授权请求。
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
    ): DanmakuEpisode {
        val tokens = sourceSetting.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
        val useLocal = tokens.any { it == "仅本地" }
        val useDandan = tokens.isEmpty() || tokens.any { it == "弹弹play" }
        val useCustom = tokens.any { it == "自定义" } && customBaseUrl.trim().startsWith("http", ignoreCase = true)
        if (!useLocal && !useDandan && !useCustom) {
            return DanmakuEpisode("", episode, emptyList())
        }

        val onlineKey = if (useDandan || useCustom) {
            val ddTag = if (useDandan) "dd" else ""
            val customTag = if (useCustom) customBaseUrl.trim().trimEnd('/').lowercase() else ""
            "dm_v1|$ddTag|$customTag|${keyword.trim().lowercase()}|s${seasonNumber ?: 0}|e$episode"
        } else null

        val (localItems, remoteItems) = coroutineScope {
            val localDef = if (useLocal) {
                async {
                    val fileItems = findLocalXmlFiles(streamUrl, localDanmakuDir, itemId, keyword, episode)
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
            } else null
            val onlineDef = if (onlineKey != null) {
                async {
                    fetchOnlineDanmaku(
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
                    )
                }
            } else null
            localDef?.await().orEmpty() to onlineDef?.await().orEmpty()
        }

        val combined = localItems + remoteItems
        return DanmakuEpisode("", episode, combined.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs })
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
    ): List<Danmaku> {
        if (forceRefresh) {
            onlineNegativeCache.remove(onlineKey)
        } else {
            readOnlineCache(onlineKey)?.let { return it }
            if (isNegativeCached(onlineKey)) return emptyList()
        }
        return onlineInFlight.coalesce(onlineKey, forceRefresh = forceRefresh) { isStale ->
            if (!forceRefresh) {
                readOnlineCache(onlineKey)?.let { return@coalesce it }
                if (isNegativeCached(onlineKey)) return@coalesce emptyList()
            }
            val (dandanRes, customRes) = coroutineScope {
                val dandanDef = if (useDandan) {
                    async { fetchFromDandanWithCompat(keyword, episode, durationMs, seasonNumber) }
                } else null
                val customDef = if (useCustom) {
                    async { fetchFromCustomBase(customBaseUrl, keyword, episode, durationMs, seasonNumber) }
                } else null
                dandanDef?.await() to customDef?.await()
            }
            val fetched = dandanRes?.items.orEmpty() + customRes?.items.orEmpty()
            val anyTransientFailure =
                (dandanRes?.hadTransientFailure == true) || (customRes?.hadTransientFailure == true)
            if (fetched.isNotEmpty()) {
                if (!isStale()) {
                    onlineNegativeCache.remove(onlineKey)
                    if (diskCache != null) {
                        val ttlMs = if (CachePolicy.isRecentOrOngoing(releaseYear, nowMs = clockMs())) {
                            CachePolicy.DANMAKU_RECENT_TTL_MS
                        } else {
                            CachePolicy.DANMAKU_OLD_TTL_MS
                        }
                        writeOnlineCache(onlineKey, fetched, ttlMs)
                    }
                }
            } else if (!anyTransientFailure && !isStale()) {
                diskCache?.remove(onlineKey)
                onlineNegativeCache[onlineKey] = clockMs()
            }
            fetched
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

    private fun readOnlineCache(key: String): List<Danmaku>? {
        val gzBytes = diskCache?.get(key) ?: return null
        return runCatching {
            val raw = GZIPInputStream(ByteArrayInputStream(gzBytes)).use { it.readBytes().toString(Charsets.UTF_8) }
            json.decodeFromString(CachedDanmakuPayload.serializer(), raw).items.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun writeOnlineCache(key: String, items: List<Danmaku>, ttlMs: Long) {
        val cache = diskCache ?: return
        runCatching {
            val raw = json.encodeToString(CachedDanmakuPayload.serializer(), CachedDanmakuPayload(items))
                .toByteArray(Charsets.UTF_8)
            val bos = ByteArrayOutputStream()
            GZIPOutputStream(bos).use { it.write(raw) }
            cache.put(key, bos.toByteArray(), ttlMs)
        }
    }

    /** 弹弹play 官方链路：有凭据优先 v2 签名，否则尝试兼容 v3 与无签名 v2，均支持多季变体。 */
    private suspend fun fetchFromDandanWithCompat(
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
    ): OnlineFetchResult {
        val queries = buildSeasonQueryVariants(keyword, seasonNumber).ifEmpty { listOf(keyword) }
        if (dandanAppId.isNotBlank() && dandanAppSecret.isNotBlank()) {
            for (q in queries) {
                val v2 = fetchFromDandanV2Internal(dandanHost, q, episode, dandanAppId, dandanAppSecret)
                if (v2.items.isNotEmpty()) return OnlineFetchResult(v2.items, hadTransientFailure = false)
                if (v2.hadTransientFailure) return OnlineFetchResult(emptyList(), hadTransientFailure = true)
            }
        }
        val (matches, searchFailed) = searchAnimeInternal(keyword)
        if (searchFailed) return OnlineFetchResult(emptyList(), hadTransientFailure = true)
        val name = matches.firstOrNull()?.animeName?.ifBlank { null } ?: keyword
        val (v3Ep, epFailed) = fetchEpisodeInternal(name, episode, durationMs)
        if (v3Ep.items.isNotEmpty()) return OnlineFetchResult(v3Ep.items, hadTransientFailure = false)
        if (epFailed) return OnlineFetchResult(emptyList(), hadTransientFailure = true)
        if (dandanAppId.isBlank() || dandanAppSecret.isBlank()) {
            for (q in queries) {
                val v2 = fetchFromDandanV2Internal(dandanHost, q, episode, "", "")
                if (v2.items.isNotEmpty()) return OnlineFetchResult(v2.items, hadTransientFailure = false)
                if (v2.hadTransientFailure) return OnlineFetchResult(emptyList(), hadTransientFailure = true)
            }
        }
        return OnlineFetchResult(emptyList(), hadTransientFailure = false)
    }

    /** 自定义弹幕服务：优先按弹弹play v2 调用（支持多季变体），404/空结果回退旧版 /api/v3。 */
    private suspend fun fetchFromCustomBase(
        customBaseUrl: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
    ): OnlineFetchResult {
        val cleanRoot = customBaseUrl.trim().trimEnd('/')
            .removeSuffix("/api/v3")
            .removeSuffix("/api/v2")
            .trimEnd('/')
        val queries = buildSeasonQueryVariants(keyword, seasonNumber).ifEmpty { listOf(keyword) }
        for (q in queries) {
            val v2 = fetchFromDandanV2Internal(cleanRoot, q, episode, "", "")
            if (v2.items.isNotEmpty()) return OnlineFetchResult(v2.items, hadTransientFailure = false)
            if (v2.hadTransientFailure) return OnlineFetchResult(emptyList(), hadTransientFailure = true)
        }
        val v3Base = "$cleanRoot/api/v3"
        val v3 = fetchEpisodeFromBaseInternal(v3Base, keyword, episode, durationMs)
        if (v3.items.isNotEmpty()) return OnlineFetchResult(v3.items, hadTransientFailure = false)
        return OnlineFetchResult(emptyList(), hadTransientFailure = v3.hadTransientFailure)
    }

    /** 标准弹弹play v2 拉取链路：/api/v2/search/episodes → /api/v2/comment/{episodeId}。 */
    internal suspend fun fetchFromDandanV2(
        rootUrl: String,
        keyword: String,
        episode: Int,
        appId: String = dandanAppId,
        appSecret: String = dandanAppSecret,
    ): List<Danmaku> = fetchFromDandanV2Internal(rootUrl, keyword, episode, appId, appSecret).items

    private suspend fun fetchFromDandanV2Internal(
        rootUrl: String,
        keyword: String,
        episode: Int,
        appId: String,
        appSecret: String,
    ): OnlineFetchResult {
        val cleanRoot = rootUrl.trim().trimEnd('/')
        val searchPath = "/api/v2/search/episodes"
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val searchUrl = "$cleanRoot$searchPath?anime=$encoded"
        val (animes, searchFailed) = try {
            val req = buildDandanV2Request(searchUrl, searchPath, appId, appSecret)
            http.execute(req) { resp ->
                if (!resp.isSuccessful) {
                    return@execute emptyList<DandanV2Anime>() to isTransientHttpStatus(resp.code)
                }
                parseDandanV2Search(resp.body?.string().orEmpty()) to false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            emptyList<DandanV2Anime>() to true
        }
        if (animes.isEmpty()) return OnlineFetchResult(emptyList(), hadTransientFailure = searchFailed)

        val bestAnime = animes.maxByOrNull { scoreDanmakuTitle(keyword, it.animeTitle) }
            ?: return OnlineFetchResult(emptyList(), hadTransientFailure = searchFailed)
        val pickedEp = pickDandanV2Episode(bestAnime.episodes, episode)
            ?: return OnlineFetchResult(emptyList(), hadTransientFailure = searchFailed)
        val commentPath = "/api/v2/comment/${pickedEp.episodeId}"
        val commentUrl = "$cleanRoot$commentPath?withRelated=true&chConvert=1"
        return try {
            val req = buildDandanV2Request(commentUrl, commentPath, appId, appSecret)
            http.execute(req) { resp ->
                if (!resp.isSuccessful) {
                    return@execute OnlineFetchResult(
                        emptyList(),
                        hadTransientFailure = searchFailed || isTransientHttpStatus(resp.code),
                    )
                }
                val items = parseDandanV2Comments(resp.body?.string().orEmpty())
                OnlineFetchResult(items, hadTransientFailure = searchFailed && items.isEmpty())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            OnlineFetchResult(emptyList(), hadTransientFailure = true)
        }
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

    private suspend fun fetchEpisodeFromBaseInternal(
        apiBase: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
    ): OnlineFetchResult {
        var hadTransientFailure = false
        val searchUrl = "$apiBase/search/animetitle?keyword=${URLEncoder.encode(keyword, "UTF-8")}"
        val matched = try {
            http.execute(get(searchUrl)) { resp ->
                if (!resp.isSuccessful) {
                    if (isTransientHttpStatus(resp.code)) hadTransientFailure = true
                    return@execute null
                }
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                if (isJsonErrorEnvelope(root, expectedKey = "animas")) {
                    hadTransientFailure = true
                    return@execute null
                }
                val arr = root["animas"] as? JsonArray ?: return@execute null
                (arr.firstOrNull() as? JsonObject)?.str("animeName")?.takeIf { it.isNotBlank() }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            hadTransientFailure = true
            null
        } ?: keyword
        if (hadTransientFailure) {
            return OnlineFetchResult(emptyList(), hadTransientFailure = true)
        }
        val epUrl = "$apiBase/danmuInfo?aniname=${URLEncoder.encode(matched, "UTF-8")}" +
            "&episodenums=$episode&duration=$durationMs"
        return try {
            http.execute(get(epUrl)) { resp ->
                if (!resp.isSuccessful) {
                    if (isTransientHttpStatus(resp.code)) hadTransientFailure = true
                    return@execute OnlineFetchResult(emptyList(), hadTransientFailure = hadTransientFailure)
                }
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                if (isJsonErrorEnvelope(root, expectedKey = "danmakuInfo")) {
                    return@execute OnlineFetchResult(emptyList(), hadTransientFailure = true)
                }
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                val items = arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                OnlineFetchResult(items, hadTransientFailure = hadTransientFailure && items.isEmpty())
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            OnlineFetchResult(emptyList(), hadTransientFailure = true)
        }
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
            val eps = (o["episodes"] as? JsonArray)?.mapNotNull { epElem ->
                val epObj = epElem as? JsonObject ?: return@mapNotNull null
                val epId = epObj.str("episodeId").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DandanV2Episode(epId, epObj.str("episodeTitle").trim())
            }.orEmpty()
            if (animeTitle.isEmpty() || eps.isEmpty()) null else DandanV2Anime(animeId, animeTitle, eps)
        }
    }

    private fun pickDandanV2Episode(episodes: List<DandanV2Episode>, episode: Int): DandanV2Episode? {
        if (episodes.isEmpty()) return null
        val exact = episodes.firstOrNull { ep ->
            val num = Regex("""(?<!\d)0*(\d+)(?!\d)""").find(ep.episodeTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()
            num == episode
        }
        return exact ?: episodes.getOrNull((episode - 1).coerceAtLeast(0)) ?: episodes.firstOrNull()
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
        private val XML_D_REGEX = Regex(
            pattern = """<d\s+[^>]*p="([^"]+)"[^>]*>(.*?)</d>""",
            options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private val INVALID_FILE_CHARS = Regex("""[\\/:*?"<>|]""")
        private val YEAR_PAREN_REGEX = Regex("""\s*[(\[（【](?:19|20)\d{2}[)\]）】]\s*""")
        private val SEASON_SUFFIX_REGEX = Regex("""\s*(?:第[一二三四五六七八九十百\d]+[季部]|Season\s*\d+|S\d{1,2})\s*$""", RegexOption.IGNORE_CASE)
        private val TITLE_NOISE_REGEX = Regex("""[\s:：·•\-—_.,，。!！?？()（）\[\]【】]+""")
        private val VARIANT_PENALTY_TOKENS = listOf("中配", "粤配", "英配", "预告", "花絮", "特辑", "PV", "CM", "总集篇", "reaction")
        private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        private val jsonCompanion = Json { ignoreUnknownKeys = true }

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

        /** 生成多季/去后缀检索词列表，提升第 2 季及以上剧集在弹弹play/自定义源中的命中率。 */
        internal fun buildSeasonQueryVariants(rawKeyword: String, seasonNumber: Int?): List<String> {
            val rawKw = rawKeyword.trim()
            if (rawKw.isEmpty()) return emptyList()
            val cleaned = cleanSearchKeyword(rawKw)
            val hasSeasonInRaw = SEASON_SUFFIX_REGEX.containsMatchIn(rawKw)
            return buildList {
                if (seasonNumber != null && seasonNumber > 1 && !hasSeasonInRaw && cleaned.isNotBlank()) {
                    chineseSeasonNum(seasonNumber)?.let { add("${cleaned}第${it}季") }
                    add("$cleaned 第${seasonNumber}季")
                }
                add(rawKw)
                if (cleaned.isNotBlank() && cleaned != rawKw) add(cleaned)
            }.distinct()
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

        internal fun cleanSearchKeyword(raw: String): String =
            SEASON_SUFFIX_REGEX.replace(YEAR_PAREN_REGEX.replace(raw.trim(), " "), "").trim()

        internal fun scoreDanmakuTitle(query: String, candidateTitle: String): Int {
            val nq = query.lowercase().replace(TITLE_NOISE_REGEX, "")
            val nt = candidateTitle.lowercase().replace(TITLE_NOISE_REGEX, "")
            if (nq.isEmpty() || nt.isEmpty()) return -100
            var score = when {
                nt == nq -> 100
                nt.startsWith(nq) || (nq.length >= 2 && nq.startsWith(nt)) -> 55
                nq.length >= 2 && nt.contains(nq) -> 25
                else -> -40
            }
            for (tok in VARIANT_PENALTY_TOKENS) {
                if (candidateTitle.contains(tok, ignoreCase = true) && !query.contains(tok, ignoreCase = true)) {
                    score -= 35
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
                val exactCandidates = buildList {
                    itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$it.xml") }
                    if (safeKeyword.isNotEmpty()) {
                        add("${safeKeyword}_$episode.xml")
                        add("$safeKeyword - $episode.xml")
                        add("$safeKeyword.xml")
                    }
                }
                exactCandidates.map { File(localDanmakuDir, it) }
                    .filter { it.isFile && it.canRead() }
                    .forEach { found += it }

                val normKw = safeKeyword.lowercase()
                if (normKw.isNotEmpty()) {
                    val epRegex = Regex("""(?<!\d)0*$episode(?!\d)""")
                    val anyDigitRegex = Regex("""\d+""")
                    localDanmakuDir.listFiles { f -> f.isFile && f.canRead() && f.extension.equals("xml", true) }
                        ?.filter { f ->
                            val stem = f.nameWithoutExtension.lowercase()
                            stem.contains(normKw) && (!anyDigitRegex.containsMatchIn(stem.removePrefix(normKw)) || epRegex.containsMatchIn(stem))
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
