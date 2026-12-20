package app.cineark.tv.feature.danmaku

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.data.net.execute
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

/**
 * 多源弹幕仓库：
 * - B站公开弹幕（免鉴权）：真实 spi buvid3/buvid4 + WBI 签名检索（防 412）→ season_id 拿 cid（过滤预告）→ comment.bilibili.com/{cid}.xml（gzip/deflate 解压）+ list.so 兜底
 * - 腾讯视频公开弹幕（免鉴权兜底）：MbSearch → vid → dm.video.qq.com 分段弹幕 JSON
 * - 爱奇艺公开弹幕（免鉴权兜底）：search.video.iqiyi.com → tvId → cmts.iqiyi.com bullet zlib XML
 * - 弹弹play v2 标准协议：/api/v2/search/episodes + /api/v2/comment/{episodeId}（支持 AppId/AppSecret SHA256-Base64 签名头）
 * - 自定义兼容源：优先弹弹play v2（兼容 danmu_api / AniLinkProxy），404 或为空时自动回退旧版 /api/v3
 * - 仅本地：影片同目录 XML、应用 danmaku 目录 XML、服务端外挂 XML URL
 */
class DanmakuRepository(
    private val http: OkHttpClient = defaultHttp(),
    private val dandanAppId: String = "",
    private val dandanAppSecret: String = "",
) {

    private val dandanHost = "https://api.dandanplay.net"
    private val base = "$dandanHost/api/v3"
    private val json = Json { ignoreUnknownKeys = true }
    private val fallbackBuvid3 = "${UUID.randomUUID().toString().replace("-", "").uppercase().take(12)}infoc"

    private data class BiliWbiSession(
        val buvid3: String,
        val buvid4: String,
        val mixinKey: String,
        val fetchedAtMs: Long,
    ) {
        fun cookieHeader(): String =
            if (buvid4.isNotBlank()) "buvid3=$buvid3; buvid4=$buvid4" else "buvid3=$buvid3"
    }

    @Volatile
    private var biliSession: BiliWbiSession? = null

    data class AnimeMatch(val animeId: String, val animeName: String, val episodeCount: Int)

    internal data class BiliSeasonCandidate(
        val seasonId: String,
        val title: String,
        val epSize: Int,
        val isFt: Boolean,
    )

    internal data class DandanV2Episode(
        val episodeId: String,
        val episodeTitle: String,
    )

    internal data class DandanV2Anime(
        val animeId: String,
        val animeTitle: String,
        val episodes: List<DandanV2Episode>,
    )

    suspend fun searchAnime(keyword: String): List<AnimeMatch> {
        val url = "$base/search/animetitle?keyword=${URLEncoder.encode(keyword, "UTF-8")}"
        return runCatching {
            http.execute(get(url)) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["animas"] as? JsonArray ?: return@execute emptyList()
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    AnimeMatch(o.str("anid"), o.str("animeName"), o.int("episodeCount") ?: 0)
                }
            }
        }.getOrNull() ?: emptyList()
    }

    /** 拉取某集弹幕（旧版 v3 兼容入口）。[durationMs] 用于服务端裁剪。 */
    suspend fun fetchEpisode(animeName: String, episode: Int, durationMs: Long): DanmakuEpisode {
        val url = "$base/danmuInfo?aniname=${URLEncoder.encode(animeName, "UTF-8")}" +
            "&episodenums=$episode&duration=$durationMs"
        return runCatching {
            http.execute(get(url)) { resp ->
                if (!resp.isSuccessful) return@execute DanmakuEpisode("", episode, emptyList())
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                val items = arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                DanmakuEpisode("", episode, items)
            }
        }.getOrNull() ?: DanmakuEpisode("", episode, emptyList())
    }

    /**
     * 高层入口：按设置的弹幕源并发拉取合并去重。
     * 支持「B站弹幕」、「弹弹play」、「自定义」（优先弹弹play v2、回退 v3）与「仅本地」。
     * 当在线源均未命中时，自动按 B站（WBI）→ 腾讯视频 & 爱奇艺 并发免鉴权兜底。
     */
    suspend fun fetchForTitle(
        keyword: String,
        episode: Int,
        durationMs: Long,
        sourceSetting: String = "B站弹幕,弹弹play",
        customBaseUrl: String = "",
        localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = null,
        localDanmakuDir: File? = null,
        itemId: String? = null,
        seasonNumber: Int? = null,
    ): DanmakuEpisode {
        val tokens = sourceSetting.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
        val useLocal = tokens.any { it == "仅本地" }
        val useBiliExplicit = tokens.any { it == "B站弹幕" }
        val useDandan = tokens.isEmpty() || tokens.any { it == "弹弹play" }
        val useCustom = tokens.any { it == "自定义" } && customBaseUrl.trim().startsWith("http", ignoreCase = true)
        if (!useLocal && !useBiliExplicit && !useDandan && !useCustom) {
            return DanmakuEpisode("", episode, emptyList())
        }

        val (localItems, biliItems, dandanItems, customItems) = coroutineScope {
            val localDef = if (useLocal) {
                async {
                    val fileItems = findLocalXmlFiles(streamUrl, localDanmakuDir, itemId, keyword, episode)
                        .flatMap { file ->
                            runCatching { parseBilibiliXml(file.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
                        }
                    val remoteLocalItems = localDanmakuUrls
                        .map { it.trim() }
                        .filter { it.startsWith("http", ignoreCase = true) }
                        .distinct()
                        .flatMap { url -> fetchLocalUrl(url) }
                    fileItems + remoteLocalItems
                }
            } else null
            val biliDef = if (useBiliExplicit) {
                async { fetchFromBilibili(keyword, episode, seasonNumber) }
            } else null
            val dandanDef = if (useDandan) {
                async { fetchFromDandanWithCompat(keyword, episode, durationMs) }
            } else null
            val customDef = if (useCustom) {
                async { fetchFromCustomBase(customBaseUrl, keyword, episode, durationMs) }
            } else null
            Quadruple(
                localDef?.await().orEmpty(),
                biliDef?.await().orEmpty(),
                dandanDef?.await().orEmpty(),
                customDef?.await().orEmpty(),
            )
        }

        val autoBiliFallback = if (
            !useBiliExplicit &&
            useDandan &&
            dandanItems.isEmpty() &&
            customItems.isEmpty()
        ) {
            fetchFromBilibili(keyword, episode, seasonNumber)
        } else {
            emptyList()
        }

        val cnFallback = if (
            (useBiliExplicit || useDandan) &&
            biliItems.isEmpty() &&
            dandanItems.isEmpty() &&
            customItems.isEmpty() &&
            autoBiliFallback.isEmpty()
        ) {
            coroutineScope {
                val qqDef = async { fetchFromTencent(keyword, episode, durationMs, seasonNumber) }
                val iqyDef = async { fetchFromIqiyi(keyword, episode, durationMs, seasonNumber) }
                qqDef.await() + iqyDef.await()
            }
        } else {
            emptyList()
        }

        val combined = localItems + biliItems + dandanItems + customItems + autoBiliFallback + cnFallback
        return DanmakuEpisode("", episode, combined.distinctBy { "${it.timeMs}:${it.text}" }.sortedBy { it.timeMs })
    }

    private data class Quadruple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    /** 弹弹play 官方链路：有凭据优先 v2 签名，否则尝试兼容 v3（单测 mock）与无签名 v2。 */
    private suspend fun fetchFromDandanWithCompat(
        keyword: String,
        episode: Int,
        durationMs: Long,
    ): List<Danmaku> {
        if (dandanAppId.isNotBlank() && dandanAppSecret.isNotBlank()) {
            val v2 = fetchFromDandanV2(dandanHost, keyword, episode, dandanAppId, dandanAppSecret)
            if (v2.isNotEmpty()) return v2
        }
        val match = searchAnime(keyword).firstOrNull()
        val name = match?.animeName?.ifBlank { null } ?: keyword
        val v3 = fetchEpisode(name, episode, durationMs).items
        if (v3.isNotEmpty()) return v3
        if (dandanAppId.isBlank() || dandanAppSecret.isBlank()) {
            return fetchFromDandanV2(dandanHost, keyword, episode, "", "")
        }
        return emptyList()
    }

    /** 自定义弹幕服务：优先按弹弹play v2（如 danmu_api）调用，404/空结果回退旧版 /api/v3。 */
    private suspend fun fetchFromCustomBase(
        customBaseUrl: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
    ): List<Danmaku> {
        val cleanRoot = customBaseUrl.trim().trimEnd('/')
            .removeSuffix("/api/v3")
            .removeSuffix("/api/v2")
            .trimEnd('/')
        val v2 = fetchFromDandanV2(cleanRoot, keyword, episode, "", "")
        if (v2.isNotEmpty()) return v2
        val v3Base = "$cleanRoot/api/v3"
        return fetchEpisodeFromBase(v3Base, keyword, episode, durationMs).items
    }

    /** 标准弹弹play v2 拉取链路：/api/v2/search/episodes → /api/v2/comment/{episodeId}。 */
    internal suspend fun fetchFromDandanV2(
        rootUrl: String,
        keyword: String,
        episode: Int,
        appId: String = dandanAppId,
        appSecret: String = dandanAppSecret,
    ): List<Danmaku> {
        val cleanRoot = rootUrl.trim().trimEnd('/')
        val searchPath = "/api/v2/search/episodes"
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val searchUrl = "$cleanRoot$searchPath?anime=$encoded"
        val animes = runCatching {
            val req = buildDandanV2Request(searchUrl, searchPath, appId, appSecret)
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                parseDandanV2Search(resp.body?.string().orEmpty())
            }
        }.getOrDefault(emptyList())
        if (animes.isEmpty()) return emptyList()

        val bestAnime = animes.maxByOrNull { scoreDanmakuTitle(keyword, it.animeTitle, isFt = false) } ?: return emptyList()
        val pickedEp = pickDandanV2Episode(bestAnime.episodes, episode) ?: return emptyList()
        val commentPath = "/api/v2/comment/${pickedEp.episodeId}"
        val commentUrl = "$cleanRoot$commentPath?withRelated=true&chConvert=1"
        return runCatching {
            val req = buildDandanV2Request(commentUrl, commentPath, appId, appSecret)
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                parseDandanV2Comments(resp.body?.string().orEmpty())
            }
        }.getOrDefault(emptyList())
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

    /** B站免鉴权公开弹幕源（真实 spi + WBI 签名防 412 → season → cid 过滤预告 → XML / list.so）。 */
    internal suspend fun fetchFromBilibili(
        keyword: String,
        episode: Int,
        seasonNumber: Int? = null,
    ): List<Danmaku> {
        val queries = buildSeasonQueryVariants(keyword, seasonNumber)
        if (queries.isEmpty()) return emptyList()
        for (q in queries) {
            val list = fetchBilibiliForKeyword(q, episode)
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private suspend fun getOrRefreshBiliSession(forceRefresh: Boolean = false): BiliWbiSession {
        val now = System.currentTimeMillis()
        val cached = biliSession
        if (!forceRefresh && cached != null && (now - cached.fetchedAtMs) < BILI_SESSION_TTL_MS) {
            return cached
        }
        var b3 = fallbackBuvid3
        var b4 = ""
        runCatching {
            val spiReq = Request.Builder()
                .url("https://api.bilibili.com/x/frontend/finger/spi")
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://www.bilibili.com/")
                .build()
            http.execute(spiReq) { resp ->
                if (!resp.isSuccessful) return@execute
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val data = root["data"] as? JsonObject ?: return@execute
                data.str("b_3").takeIf { it.isNotBlank() }?.let { b3 = it }
                data.str("b_4").takeIf { it.isNotBlank() }?.let { b4 = it }
            }
        }
        var mixinKey = ""
        runCatching {
            val navReq = Request.Builder()
                .url("https://api.bilibili.com/x/web-interface/nav")
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://www.bilibili.com/")
                .header("Cookie", if (b4.isNotBlank()) "buvid3=$b3; buvid4=$b4" else "buvid3=$b3")
                .build()
            http.execute(navReq) { resp ->
                if (!resp.isSuccessful) return@execute
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val wbiImg = (root["data"] as? JsonObject)?.get("wbi_img") as? JsonObject ?: return@execute
                val imgKey = wbiImg.str("img_url").substringAfterLast('/').substringBefore('.')
                val subKey = wbiImg.str("sub_url").substringAfterLast('/').substringBefore('.')
                if (imgKey.isNotBlank() && subKey.isNotBlank()) {
                    mixinKey = computeBilibiliWbiMixinKey(imgKey, subKey)
                }
            }
        }
        val next = BiliWbiSession(buvid3 = b3, buvid4 = b4, mixinKey = mixinKey, fetchedAtMs = now)
        biliSession = next
        return next
    }

    private suspend fun fetchBilibiliForKeyword(keyword: String, episode: Int): List<Danmaku> {
        val bangumiHits = searchBilibiliSeason(keyword, "media_bangumi", isFt = false)
        val rankedBangumi = bangumiHits
            .distinctBy { it.seasonId }
            .map { it to scoreDanmakuTitle(keyword, it.title, it.isFt) }
            .filter { it.second > -20 }
            .sortedByDescending { it.second }
        val topBangumi = rankedBangumi.firstOrNull()
        if (topBangumi != null && topBangumi.second >= 90) {
            val cid = fetchBilibiliEpisodeCid(topBangumi.first.seasonId, episode)
            if (cid != null) {
                val items = fetchBilibiliXmlByCid(cid)
                if (items.isNotEmpty()) return items
            }
        }

        val ftHits = searchBilibiliSeason(keyword, "media_ft", isFt = true)
        val candidates = (bangumiHits + ftHits)
            .distinctBy { it.seasonId }
            .map { it to scoreDanmakuTitle(keyword, it.title, it.isFt) }
            .filter { it.second > -20 }
            .sortedByDescending { it.second }
            .take(3)
        if (candidates.isEmpty()) return emptyList()

        for ((cand, _) in candidates) {
            val cid = fetchBilibiliEpisodeCid(cand.seasonId, episode) ?: continue
            val items = fetchBilibiliXmlByCid(cid)
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    private suspend fun searchBilibiliSeason(
        keyword: String,
        searchType: String,
        isFt: Boolean,
        retried: Boolean = false,
    ): List<BiliSeasonCandidate> {
        val session = getOrRefreshBiliSession(forceRefresh = retried)
        val url = if (session.mixinKey.isNotBlank()) {
            val signed = signBilibiliWbiQuery(
                params = mapOf("keyword" to keyword, "search_type" to searchType),
                mixinKey = session.mixinKey,
                wtsSec = System.currentTimeMillis() / 1000L,
            )
            "https://api.bilibili.com/x/web-interface/wbi/search/type?$signed"
        } else {
            val encodedKeyword = URLEncoder.encode(keyword, "UTF-8")
            "https://api.bilibili.com/x/web-interface/search/type?search_type=$searchType&keyword=$encodedKeyword"
        }
        var shouldRetry = false
        val parsed = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://www.bilibili.com/")
                .header("Accept", "application/json")
                .header("Cookie", session.cookieHeader())
                .build()
            http.execute(req) { resp ->
                if (resp.code == 412 && !retried) {
                    shouldRetry = true
                    return@execute emptyList()
                }
                if (!resp.isSuccessful) return@execute emptyList()
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute emptyList()
                val root = json.parseToJsonElement(raw).jsonObject
                val code = root.int("code") ?: -1
                if (code == -352 && !retried) {
                    shouldRetry = true
                    return@execute emptyList()
                }
                if (code != 0) return@execute emptyList()
                val data = root["data"] as? JsonObject ?: return@execute emptyList()
                val arr = data["result"] as? JsonArray ?: return@execute emptyList()
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val sid = o.str("season_id").trim().takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
                    val title = stripHtmlTags(o.str("title")).trim()
                    if (title.isEmpty()) return@mapNotNull null
                    val epSize = o.int("ep_size") ?: 0
                    BiliSeasonCandidate(sid, title, epSize, isFt)
                }
            }
        }.getOrDefault(emptyList())
        return if (shouldRetry && !retried) {
            searchBilibiliSeason(keyword, searchType, isFt, retried = true)
        } else {
            parsed
        }
    }

    private suspend fun fetchBilibiliEpisodeCid(seasonId: String, episode: Int): String? {
        val url = "https://api.bilibili.com/pgc/view/web/season?season_id=$seasonId"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://www.bilibili.com/")
                .header("Accept", "application/json")
                .build()
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute null
                val root = json.parseToJsonElement(raw).jsonObject
                if ((root.int("code") ?: -1) != 0) return@execute null
                val eps = (root["result"] as? JsonObject)?.get("episodes") as? JsonArray ?: return@execute null
                val allParsed = eps.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val cid = o.str("cid").trim().takeIf { it.isNotBlank() && it != "0" } ?: return@mapNotNull null
                    Triple(o.str("title").trim(), o.str("badge").trim(), cid)
                }
                if (allParsed.isEmpty()) return@execute null
                val regular = allParsed.filterNot { (title, badge, _) ->
                    isTrailerOrExtraTitle(title) || isTrailerOrExtraTitle(badge)
                }
                val parsed = regular.ifEmpty { allParsed }
                val exact = parsed.firstOrNull { (epTitle, _, _) ->
                    epTitle == episode.toString() ||
                        epTitle.trimStart('0').toIntOrNull() == episode ||
                        (episode == 1 && epTitle == "正片") ||
                        Regex("\\d+").find(epTitle)?.value?.toIntOrNull() == episode
                }
                (exact ?: parsed.getOrNull((episode - 1).coerceAtLeast(0)) ?: parsed.firstOrNull())?.third
            }
        }.getOrNull()
    }

    private suspend fun fetchBilibiliXmlByCid(cid: String): List<Danmaku> {
        val urls = listOf(
            "https://comment.bilibili.com/$cid.xml",
            "https://api.bilibili.com/x/v1/dm/list.so?oid=$cid",
        )
        for (url in urls) {
            val items = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept-Encoding", "deflate, gzip")
                    .build()
                http.execute(req) { resp ->
                    if (!resp.isSuccessful) return@execute emptyList()
                    val bytes = resp.body?.bytes() ?: return@execute emptyList()
                    if (bytes.isEmpty()) return@execute emptyList()
                    val xml = decodeXmlResponseBytes(bytes, resp.header("Content-Encoding"))
                    parseBilibiliXml(xml)
                }
            }.getOrDefault(emptyList())
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    /** 腾讯视频免鉴权公开弹幕兜底源：MbSearch → vid → dm.video.qq.com 分段弹幕。 */
    internal suspend fun fetchFromTencent(
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
    ): List<Danmaku> {
        val queries = buildSeasonQueryVariants(keyword, seasonNumber)
        for (q in queries) {
            val vid = searchTencentEpisodeVid(q, episode) ?: continue
            val items = fetchTencentBarrageByVid(vid)
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    private suspend fun searchTencentEpisodeVid(query: String, episode: Int): String? = runCatching {
        val escapedQuery = query.replace("\\", "\\\\").replace("\"", "\\\"")
        val bodyJson = """{"version":"25042201","clientType":1,"filterValue":"","uuid":"123456","retry":0,"query":"$escapedQuery","pagenum":0,"isPrefetch":true,"pagesize":6,"queryFrom":0,"searchDatakey":"","transInfo":"","isneedQc":true,"preQid":"","adClientInfo":"","extraInfo":{"isNewMarkLabel":"1","multi_terminal_pc":"1"}}"""
        val req = Request.Builder()
            .url("https://pbaccess.video.qq.com/trpc.videosearch.mobile_search.MultiTerminalSearch/MbSearch?vplatform=2")
            .header("User-Agent", DESKTOP_UA)
            .header("Origin", "https://v.qq.com")
            .header("Referer", "https://v.qq.com/")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.execute(req) { resp ->
            if (!resp.isSuccessful) return@execute null
            val raw = resp.body?.string().orEmpty()
            if (raw.isBlank()) return@execute null
            val root = json.parseToJsonElement(raw).jsonObject
            val itemList = ((root["data"] as? JsonObject)?.get("normalList") as? JsonObject)
                ?.get("itemList") as? JsonArray ?: return@execute null
            data class QqCandidate(val title: String, val score: Int, val eps: List<Pair<String, String>>)
            val candidates = itemList.mapNotNull { elem ->
                val vInfo = (elem as? JsonObject)?.get("videoInfo") as? JsonObject ?: return@mapNotNull null
                val title = stripHtmlTags(vInfo.str("title")).trim()
                if (title.isEmpty()) return@mapNotNull null
                val sites = vInfo["episodeSites"] as? JsonArray ?: return@mapNotNull null
                val eps = sites.asSequence()
                    .mapNotNull { (it as? JsonObject)?.get("episodeInfoList") as? JsonArray }
                    .flatMap { arr ->
                        arr.asSequence().mapNotNull { epEl ->
                            val epObj = epEl as? JsonObject ?: return@mapNotNull null
                            val id = epObj.str("id").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
                            epObj.str("title").trim() to id
                        }
                    }
                    .toList()
                if (eps.isEmpty()) return@mapNotNull null
                QqCandidate(title, scoreDanmakuTitle(query, title, isFt = false), eps)
            }.filter { it.score > -20 }.sortedByDescending { it.score }

            val best = candidates.firstOrNull() ?: return@execute null
            val regular = best.eps.filterNot { isTrailerOrExtraTitle(it.first) }.ifEmpty { best.eps }
            val exact = regular.firstOrNull { (epTitle, _) ->
                epTitle == episode.toString() ||
                    epTitle.trimStart('0').toIntOrNull() == episode ||
                    Regex("""(?<!\d)0*(\d+)(?!\d)""").find(epTitle)?.groupValues?.getOrNull(1)?.toIntOrNull() == episode
            }
            (exact ?: regular.getOrNull((episode - 1).coerceAtLeast(0)) ?: regular.firstOrNull())?.second
        }
    }.getOrNull()

    private suspend fun fetchTencentBarrageByVid(vid: String): List<Danmaku> {
        val segNames = runCatching {
            val req = Request.Builder()
                .url("https://dm.video.qq.com/barrage/base/$vid")
                .header("User-Agent", DESKTOP_UA)
                .build()
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@execute emptyList()
                val root = json.parseToJsonElement(raw).jsonObject
                val segIndex = root["segment_index"] as? JsonObject ?: return@execute emptyList()
                segIndex.values.mapNotNull { elem ->
                    (elem as? JsonObject)?.str("segment_name")?.trim()?.takeIf { it.isNotBlank() }
                }
            }
        }.getOrDefault(emptyList())
        if (segNames.isEmpty()) return emptyList()

        val sampled = if (segNames.size <= 24) {
            segNames
        } else {
            val step = (segNames.size - 1).toDouble() / 23.0
            (0 until 24).map { idx -> segNames[(idx * step).toInt().coerceIn(0, segNames.lastIndex)] }.distinct()
        }
        val out = ArrayList<Danmaku>()
        for (chunk in sampled.chunked(4)) {
            val chunkItems = coroutineScope {
                chunk.map { segName ->
                    async {
                        runCatching {
                            val req = Request.Builder()
                                .url("https://dm.video.qq.com/barrage/segment/$vid/$segName")
                                .header("User-Agent", DESKTOP_UA)
                                .build()
                            http.execute(req) { resp ->
                                if (!resp.isSuccessful) return@execute emptyList()
                                parseTencentBarrageSegment(resp.body?.string().orEmpty(), maxItems = 80)
                            }
                        }.getOrDefault(emptyList())
                    }
                }.flatMap { it.await() }
            }
            out += chunkItems
        }
        return out
    }

    /** 爱奇艺免鉴权公开弹幕兜底源：search.video.iqiyi.com → tvId → cmts.iqiyi.com bullet .z XML。 */
    internal suspend fun fetchFromIqiyi(
        keyword: String,
        episode: Int,
        durationMs: Long,
        seasonNumber: Int? = null,
    ): List<Danmaku> {
        val queries = buildSeasonQueryVariants(keyword, seasonNumber)
        for (q in queries) {
            val tvId = searchIqiyiEpisodeTvId(q, episode) ?: continue
            val items = fetchIqiyiBulletsByTvId(tvId, durationMs)
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    private suspend fun searchIqiyiEpisodeTvId(query: String, episode: Int): String? = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://search.video.iqiyi.com/o?if=html5&key=$encoded&pageNum=1&pos=1&pageSize=6&site=iqiyi")
            .header("User-Agent", DESKTOP_UA)
            .build()
        http.execute(req) { resp ->
            if (!resp.isSuccessful) return@execute null
            val raw = resp.body?.string().orEmpty()
            if (raw.isBlank()) return@execute null
            val root = json.parseToJsonElement(raw).jsonObject
            val docs = (root["data"] as? JsonObject)?.get("docinfos") as? JsonArray ?: return@execute null
            data class IqyEp(val order: Int?, val title: String, val tvId: String)
            data class IqyCandidate(val score: Int, val eps: List<IqyEp>)
            val candidates = docs.mapNotNull { docEl ->
                val info = (docEl as? JsonObject)?.get("albumDocInfo") as? JsonObject ?: return@mapNotNull null
                val title = stripHtmlTags(info.str("albumTitle")).trim()
                if (title.isEmpty()) return@mapNotNull null
                val videos = info["videoinfos"] as? JsonArray ?: return@mapNotNull null
                val eps = videos.mapNotNull { vEl ->
                    val vObj = vEl as? JsonObject ?: return@mapNotNull null
                    val tvId = vObj.str("tvId").trim().takeIf { it.length >= 4 && it.all(Char::isDigit) }
                        ?: return@mapNotNull null
                    IqyEp(
                        order = vObj.int("order"),
                        title = stripHtmlTags(vObj.str("itemTitle")).trim(),
                        tvId = tvId,
                    )
                }
                if (eps.isEmpty()) return@mapNotNull null
                IqyCandidate(scoreDanmakuTitle(query, title, isFt = false), eps)
            }.filter { it.score > -20 }.sortedByDescending { it.score }

            val best = candidates.firstOrNull() ?: return@execute null
            val regular = best.eps.filterNot { isTrailerOrExtraTitle(it.title) }.ifEmpty { best.eps }
            val epRegex = Regex("""第\s*0*$episode\s*[集话]""")
            val exact = regular.firstOrNull { ep -> ep.order == episode || epRegex.containsMatchIn(ep.title) }
            (exact ?: regular.getOrNull((episode - 1).coerceAtLeast(0)) ?: regular.firstOrNull())?.tvId
        }
    }.getOrNull()

    private suspend fun fetchIqiyiBulletsByTvId(tvIdStr: String, durationMs: Long): List<Danmaku> {
        if (tvIdStr.length < 4) return emptyList()
        val p1 = tvIdStr.substring(tvIdStr.length - 4, tvIdStr.length - 2)
        val p2 = tvIdStr.substring(tvIdStr.length - 2)
        val segCount = if (durationMs > 0L) ((durationMs / 300_000L).toInt() + 1).coerceIn(3, 12) else 6
        val out = ArrayList<Danmaku>()
        for (chunk in (1..segCount).toList().chunked(4)) {
            val chunkItems = coroutineScope {
                chunk.map { segIdx ->
                    async {
                        runCatching {
                            val req = Request.Builder()
                                .url("https://cmts.iqiyi.com/bullet/$p1/$p2/${tvIdStr}_300_$segIdx.z")
                                .header("User-Agent", DESKTOP_UA)
                                .build()
                            http.execute(req) { resp ->
                                if (!resp.isSuccessful) return@execute emptyList()
                                val bytes = resp.body?.bytes() ?: return@execute emptyList()
                                val xml = decodeXmlResponseBytes(bytes, resp.header("Content-Encoding"))
                                parseIqiyiBulletXml(xml, maxItems = 250)
                            }
                        }.getOrDefault(emptyList())
                    }
                }.flatMap { it.await() }
            }
            out += chunkItems
        }
        return out
    }

    private suspend fun fetchLocalUrl(url: String): List<Danmaku> = runCatching {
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
                parseBilibiliXml(body)
            }
        }
    }.getOrDefault(emptyList())

    private suspend fun fetchEpisodeFromBase(
        apiBase: String,
        keyword: String,
        episode: Int,
        durationMs: Long,
    ): DanmakuEpisode {
        val searchUrl = "$apiBase/search/animetitle?keyword=${URLEncoder.encode(keyword, "UTF-8")}"
        val matched = runCatching {
            http.execute(get(searchUrl)) { resp ->
                if (!resp.isSuccessful) return@execute null
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["animas"] as? JsonArray ?: return@execute null
                (arr.firstOrNull() as? JsonObject)?.str("animeName")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull() ?: keyword
        val epUrl = "$apiBase/danmuInfo?aniname=${URLEncoder.encode(matched, "UTF-8")}" +
            "&episodenums=$episode&duration=$durationMs"
        return runCatching {
            http.execute(get(epUrl)) { resp ->
                if (!resp.isSuccessful) return@execute DanmakuEpisode("", episode, emptyList())
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val arr = root["danmakuInfo"] as? JsonArray ?: JsonArray(emptyList())
                val items = arr.mapNotNull { mapDanmaku(it as? JsonObject ?: return@mapNotNull null) }
                DanmakuEpisode("", episode, items)
            }
        }.getOrNull() ?: DanmakuEpisode("", episode, emptyList())
    }

    private fun parseDandanV2Search(rawJson: String): List<DandanV2Anime> {
        if (rawJson.isBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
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
        private val XML_D_REGEX = Regex(
            pattern = """<d\s+[^>]*p="([^"]+)"[^>]*>(.*?)</d>""",
            options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private val INVALID_FILE_CHARS = Regex("""[\\/:*?"<>|]""")
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
        private val YEAR_PAREN_REGEX = Regex("""\s*[(\[（【](?:19|20)\d{2}[)\]）】]\s*""")
        private val SEASON_SUFFIX_REGEX = Regex("""\s*(?:第[一二三四五六七八九十百\d]+[季部]|Season\s*\d+|S\d{1,2})\s*$""", RegexOption.IGNORE_CASE)
        private val TITLE_NOISE_REGEX = Regex("""[\s:：·•\-—_.,，。!！?？()（）\[\]【】]+""")
        private val VARIANT_PENALTY_TOKENS = listOf("中配", "粤配", "英配", "预告", "花絮", "特辑", "PV", "CM", "总集篇", "reaction")
        private val TRAILER_TOKENS = listOf("预告", "花絮", "特辑", "pv", "cm", "先导", "片花", "海报", "纯享", "reaction")
        private val WBI_MIXIN_KEY_ENC_TAB = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
        )
        private val IQIYI_BULLET_REGEX = Regex(
            pattern = """<bulletInfo>(.*?)</bulletInfo>""",
            options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private const val BILI_SESSION_TTL_MS = 30 * 60_000L
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        private val jsonCompanion = Json { ignoreUnknownKeys = true }

        /** 计算 B站 WBI 32 位 mixinKey（来自 /x/web-interface/nav 返回的 img_url / sub_url 文件名）。 */
        internal fun computeBilibiliWbiMixinKey(imgKey: String, subKey: String): String {
            val raw = imgKey + subKey
            if (raw.length < 64) return ""
            val sb = StringBuilder(32)
            for (i in 0 until 32) {
                sb.append(raw[WBI_MIXIN_KEY_ENC_TAB[i]])
            }
            return sb.toString()
        }

        /** 按 B站 WBI 规范签名查询参数并输出完整 query string（含 wts 与 w_rid）。 */
        internal fun signBilibiliWbiQuery(
            params: Map<String, String>,
            mixinKey: String,
            wtsSec: Long,
        ): String {
            val sorted = params.toMutableMap().apply { put("wts", wtsSec.toString()) }.toSortedMap()
            val query = sorted.entries.joinToString("&") { (k, v) ->
                val cleanV = v.filterNot { it in "!'()*" }
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(cleanV, "UTF-8")}".replace("+", "%20")
            }
            val md5 = MessageDigest.getInstance("MD5").digest((query + mixinKey).toByteArray(Charsets.UTF_8))
            val wRid = buildString(md5.size * 2) {
                for (b in md5) {
                    val v = b.toInt() and 0xFF
                    append("0123456789abcdef"[v ushr 4])
                    append("0123456789abcdef"[v and 0x0F])
                }
            }
            return "$query&w_rid=$wRid"
        }

        private fun isTrailerOrExtraTitle(raw: String): Boolean {
            val lower = raw.lowercase()
            return TRAILER_TOKENS.any { it in lower }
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

        /** 生成多季/去后缀检索词列表，提升第 2 季及以上剧集跨平台命中率。 */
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

        /** 解析腾讯视频 `dm.video.qq.com/barrage/segment/{vid}/{seg}` JSON 弹幕片段。 */
        internal fun parseTencentBarrageSegment(rawJson: String, maxItems: Int = 80): List<Danmaku> {
            if (rawJson.isBlank()) return emptyList()
            val root = runCatching { jsonCompanion.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return emptyList()
            val arr = root["barrage_list"] as? JsonArray ?: return emptyList()
            val result = ArrayList<Danmaku>(minOf(arr.size, maxItems))
            for ((idx, elem) in arr.withIndex()) {
                if (result.size >= maxItems) break
                val o = elem as? JsonObject ?: continue
                val text = (o["content"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (text.isEmpty()) continue
                val timeMs = (o["time_offset"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.coerceAtLeast(0L)
                    ?: continue
                var color = 0xFFFFFFFF.toInt()
                var mode = DanmakuMode.ROLLING
                val styleRaw = (o["content_style"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (styleRaw.startsWith("{")) {
                    val styleObj = runCatching { jsonCompanion.parseToJsonElement(styleRaw).jsonObject }.getOrNull()
                    val hex = (styleObj?.get("color") as? JsonPrimitive)?.contentOrNull?.trim()?.removePrefix("#")
                    if (!hex.isNullOrBlank()) {
                        hex.toLongOrNull(16)?.let { rgb -> color = (0xFF000000L or (rgb and 0xFFFFFFL)).toInt() }
                    }
                    when ((styleObj?.get("position") as? JsonPrimitive)?.contentOrNull?.toIntOrNull()) {
                        2 -> mode = DanmakuMode.TOP
                        3 -> mode = DanmakuMode.BOTTOM
                    }
                }
                val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "qq_$idx"
                result += Danmaku(
                    id = id,
                    text = text,
                    timeMs = timeMs,
                    durationMs = 5000L,
                    mode = mode,
                    color = color,
                    author = null,
                )
            }
            return result
        }

        private fun extractXmlTagValue(block: String, tag: String): String {
            val open = "<$tag>"
            val close = "</$tag>"
            val s = block.indexOf(open)
            if (s < 0) return ""
            val e = block.indexOf(close, s + open.length)
            if (e < 0) return ""
            return block.substring(s + open.length, e).trim()
        }

        /** 解析爱奇艺 `cmts.iqiyi.com/bullet/...z` 解压后的 `<bulletInfo>` XML 弹幕。 */
        internal fun parseIqiyiBulletXml(xml: String, maxItems: Int = 250): List<Danmaku> {
            if (xml.isBlank()) return emptyList()
            val result = ArrayList<Danmaku>()
            var idx = 0
            for (match in IQIYI_BULLET_REGEX.findAll(xml)) {
                if (result.size >= maxItems) break
                val block = match.groupValues[1]
                val text = unescapeXmlEntities(extractXmlTagValue(block, "content")).trim()
                if (text.isEmpty()) continue
                val sec = extractXmlTagValue(block, "showTime").toDoubleOrNull() ?: continue
                val timeMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
                val hex = extractXmlTagValue(block, "color").removePrefix("#")
                val rgb = hex.toLongOrNull(16) ?: 0xFFFFFFL
                val color = (0xFF000000L or (rgb and 0xFFFFFFL)).toInt()
                val mode = when (extractXmlTagValue(block, "position").toIntOrNull()) {
                    1 -> DanmakuMode.TOP
                    2 -> DanmakuMode.BOTTOM
                    else -> DanmakuMode.ROLLING
                }
                val id = extractXmlTagValue(block, "contentId").takeIf { it.isNotBlank() } ?: "iqy_${idx++}"
                result += Danmaku(
                    id = id,
                    text = text,
                    timeMs = timeMs,
                    durationMs = 5000L,
                    mode = mode,
                    color = color,
                    author = null,
                )
            }
            return result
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
            if (rawJson.isBlank()) return emptyList()
            val root = runCatching { jsonCompanion.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return emptyList()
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

        /** 自动解压 B站/爱奇艺弹幕 XML 的 gzip / raw deflate / zlib 响应字节（OkHttp 默认不自动解压 deflate）。 */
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

        internal fun stripHtmlTags(raw: String): String =
            HTML_TAG_REGEX.replace(raw, "")

        internal fun cleanSearchKeyword(raw: String): String =
            SEASON_SUFFIX_REGEX.replace(YEAR_PAREN_REGEX.replace(raw.trim(), " "), "").trim()

        internal fun scoreDanmakuTitle(query: String, candidateTitle: String, isFt: Boolean): Int {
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
            if (!isFt) score += 2
            return score
        }

        /** 解析标准 B站 / 弹弹play XML 弹幕文件（`<d p="秒,模式,字号,颜色,...">文本</d>`）。 */
        internal fun parseBilibiliXml(xml: String): List<Danmaku> {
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
