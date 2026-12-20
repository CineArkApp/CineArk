package app.cineark.tv.feature.server.emby

import app.cineark.tv.BuildConfig

import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.LibraryPage
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.LibraryItemParser
import app.cineark.tv.feature.server.apiName
import app.cineark.tv.feature.server.int
import app.cineark.tv.feature.server.str
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.PersonServerInfo
import app.cineark.tv.feature.server.RemoteAccountProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import app.cineark.tv.core.data.net.execute
import okhttp3.MediaType.Companion.toMediaType

/**
 * Emby 客户端，对接 Emby REST API：
 *   POST /Users/AuthenticateByName  {Username,Pw}  → AccessToken（header X-Emby-Token）
 *   GET  /emby/Items?Recursive&IncludeItemTypes=...
 *   GET  /emby/Items/{id}
 *   GET  /emby/Videos/{id}/stream
 */
class EmbyClient(private val server: MediaServer, private val http: OkHttpClient) {

    private val base = server.baseUrl.trim().trimEnd('/').replace(Regex("^(?i)(https?)://")) {
        it.groupValues[1].lowercase() + "://"
    }
    private val token = server.accessToken
    private val parser = LibraryItemParser(base, token, emby = true)
    private val json = Json

    private fun authHeader(): String {
        val baseAuth = """MediaBrowser Client="CineArk", Device="CineArk", DeviceId="cineark-tv", Version="${BuildConfig.VERSION_NAME}""""
        return if (!token.isNullOrBlank()) """$baseAuth, Token="$token"""" else baseAuth
    }

    private fun buildAuthRequest(url: String, body: String): Request =
        Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("X-Emby-Authorization", authHeader())
            .header("Authorization", authHeader())
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

    suspend fun authenticate(username: String, password: String): Pair<String, String> {
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val primaryUrl = "$base/emby/Users/AuthenticateByName"
        val fallbackUrl = "$base/Users/AuthenticateByName"
        val result = http.execute(buildAuthRequest(primaryUrl, body)) { first ->
            if (first.code == 404) null else parseAuthResponse(first)
        }
        return result ?: http.execute(buildAuthRequest(fallbackUrl, body), ::parseAuthResponse)
    }

    private fun parseAuthResponse(resp: okhttp3.Response): Pair<String, String> {
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
            throw IllegalStateException("Emby 认证失败 HTTP ${resp.code}${raw.take(80).takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}")
        }
        val o = json.parseToJsonElement(raw).jsonObject
        val user = o["User"]?.jsonObject ?: throw IllegalStateException("响应缺少 User 字段")
        return user.str("Id") to o.str("AccessToken")
    }

    internal fun browseUrl(
        parentId: String? = null,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        startIndex: Int = 0,
        limit: Int = 50,
        sortBy: String = "DateCreated",
        sortOrder: String = "Descending",
        collapseBoxSetItems: Boolean = false,
        filters: String? = null,
        includeHeroFields: Boolean = false,
    ): String {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/emby/Users/$uid/Items?" else "$base/emby/Items?"
        val extraHero = if (includeHeroFields) ",Overview,Genres,ProviderIds,RemoteTrailers" else ""
        val useDirectChildren = types.isEmpty() && parentId != null
        val sb = StringBuilder(prefix)
            .append(if (useDirectChildren) "Recursive=false" else "Recursive=true")
        if (types.isNotEmpty()) {
            sb.append("&IncludeItemTypes=").append(types.joinToString(",") { it.apiName() })
        }
        sb.append("&StartIndex=").append(startIndex).append("&Limit=").append(limit)
            .append("&SortBy=").append(sortBy).append("&SortOrder=").append(sortOrder)
            // 列表仅拉轻量字段，补上剧集/父级图片 tag、评分与状态/完结年份字段以便卡片角标与年份区间展示。
            .append("&Fields=").append("PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData$extraHero")
        if (parentId != null) sb.append("&ParentId=").append(parentId)
        if (collapseBoxSetItems) sb.append("&CollapseBoxSetItems=true")
        if (!filters.isNullOrBlank()) sb.append("&Filters=").append(filters)
        return sb.toString()
    }

    suspend fun browseLibrary(
        parentId: String? = null,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        startIndex: Int = 0,
        limit: Int = 50,
        includeHeroFields: Boolean = false,
    ): List<LibraryItem> = browseLibraryPage(
        parentId = parentId,
        types = types,
        startIndex = startIndex,
        limit = limit,
        includeHeroFields = includeHeroFields,
    ).items

    /** 分页拉取媒体库条目 + 服务端真实 TotalRecordCount（支持排序、过滤与归组合集）。 */
    suspend fun browseLibraryPage(
        parentId: String? = null,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        startIndex: Int = 0,
        limit: Int = 100,
        sortBy: String = "DateCreated",
        sortOrder: String = "Descending",
        collapseBoxSetItems: Boolean = false,
        filters: String? = null,
        includeHeroFields: Boolean = false,
    ): LibraryPage {
        return http.execute(authed(browseUrl(parentId, types, startIndex, limit, sortBy, sortOrder, collapseBoxSetItems, filters, includeHeroFields))) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Emby 拉库失败 HTTP ${resp.code}")
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            val arr = root["Items"] as? JsonArray ?: JsonArray(emptyList())
            val list = arr.mapNotNull { parser.mapItem(it as? JsonObject ?: return@mapNotNull null, imageMaxWidth = 400) }
            val total = root.int("TotalRecordCount") ?: list.size
            LibraryPage(items = list, totalCount = total)
        }
    }

    /** 查询条目的服务器本地预告片（GET /emby/Users/{uid}/Items/{id}/LocalTrailers）。 */
    suspend fun localTrailers(itemId: String): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "$base/emby/Users/$uid/Items/$itemId/LocalTrailers?api_key=$token"
        return parser.list(http, authed(url))
    }

    /** 单条完整详情（按需拉取 Overview/OfficialRating/Studios/People/ProviderIds/MediaSources，避免列表接口膨胀）。 */
    suspend fun itemDetail(itemId: String): LibraryItem? {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val url = if (uid != null) {
            "$base/emby/Users/$uid/Items/$itemId?Fields=ProductionYear,EndDate,Status,Genres,CommunityRating,CriticRating,RunTimeTicks,BackdropImageTags,Overview,OfficialRating,Studios,People,ProviderIds,SeriesName,SeriesId,SeasonId,UserData,MediaSources,Chapters&api_key=$token"
        } else {
            "$base/emby/Items/$itemId?Fields=ProductionYear,EndDate,Status,Genres,CommunityRating,CriticRating,RunTimeTicks,BackdropImageTags,Overview,OfficialRating,Studios,People,ProviderIds,SeriesName,SeriesId,SeasonId,UserData,MediaSources,Chapters&api_key=$token"
        }
        return runCatching {
            http.execute(authed(url)) { resp ->
                if (!resp.isSuccessful) return@execute null
                parser.mapItem(json.parseToJsonElement(resp.body!!.string()).jsonObject, imageMaxWidth = null)
            }
        }.getOrNull()
    }

    /** 拉取服务器真实用户名、服务器名与头像 tag（供「谁在看」页展示）。 */
    suspend fun fetchAccountProfile(): RemoteAccountProfile? {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return null
        val userInfo = runCatching {
            http.execute(authed("$base/emby/Users/$uid?api_key=$token")) { resp ->
                if (!resp.isSuccessful) null else json.parseToJsonElement(resp.body!!.string()).jsonObject
            }
        }.getOrNull()
        val sysInfo = runCatching {
            http.execute(authed("$base/emby/System/Info/Public")) { resp ->
                if (!resp.isSuccessful) null else json.parseToJsonElement(resp.body!!.string()).jsonObject
            }
        }.getOrNull()
        if (userInfo == null && sysInfo == null) return null
        return RemoteAccountProfile(
            username = userInfo?.str("Name")?.takeIf { it.isNotBlank() },
            serverName = sysInfo?.str("ServerName")?.takeIf { it.isNotBlank() },
            avatarTag = userInfo?.str("PrimaryImageTag")?.takeIf { it.isNotBlank() },
        )
    }

    /** 专用继续观看接口（GET /emby/Users/{uid}/Items/Resume，轻量字段）。 */
    suspend fun resumeItems(limit: Int = 20): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "$base/emby/Users/$uid/Items/Resume?Limit=$limit&Recursive=true&MediaTypes=Video" +
            "&Fields=ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData&api_key=$token"
        return parser.list(http, authed(url), 480)
    }

    /** 指定媒体库分类的最新入库条目（GET /emby/Users/{uid}/Items/Latest?ParentId=...）。 */
    suspend fun latestItems(parentId: String? = null, limit: Int = 14): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val parentPart = parentId?.takeIf { it.isNotBlank() }?.let { "&ParentId=$it" }.orEmpty()
        val url = "$base/emby/Users/$uid/Items/Latest?Limit=$limit$parentPart" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData&api_key=$token"
        return parser.list(http, authed(url), 400)
    }

    /** 用户媒体库分类视图（GET /emby/Users/{uid}/Views，首页 2:1 媒体库横栏数据源）。 */
    suspend fun userViews(): List<MediaLibraryView> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "$base/emby/Users/$uid/Views?api_key=$token"
        return runCatching {
            http.execute(authed(url)) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val arr = json.parseToJsonElement(resp.body!!.string()).jsonObject["Items"] as? JsonArray ?: return@execute emptyList()
                arr.mapNotNull { elem ->
                    val o = elem as? JsonObject ?: return@mapNotNull null
                    val id = o.str("Id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val name = o.str("Name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    MediaLibraryView(
                        id = id,
                        name = name,
                        collectionType = o.str("CollectionType").takeIf { it.isNotBlank() },
                        imageUrl = parser.primaryImageUrl(o, maxWidth = 480),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /** 站内媒体库搜索（GET /emby/Users/{uid}/Items?SearchTerm=...&Recursive=true）。 */
    suspend fun searchItems(query: String, limit: Int = 30): List<LibraryItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val encoded = java.net.URLEncoder.encode(q, "UTF-8")
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/emby/Users/$uid/Items?" else "$base/emby/Items?"
        val url = "${prefix}SearchTerm=$encoded&Recursive=true&IncludeItemTypes=Movie,Series,Episode&Limit=$limit" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,UserData&api_key=$token"
        return parser.list(http, authed(url), 400)
    }

    /** 按外部 ProviderIds（AnyProviderIdEquals）精准匹配同源作品（跨服务器搜版本）。 */
    suspend fun itemsByProviderIds(
        providerIds: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        limit: Int = 20,
    ): List<LibraryItem> {
        if (providerIds.isEmpty()) return emptyList()
        val encoded = java.net.URLEncoder.encode(providerIds.joinToString(","), "UTF-8")
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/emby/Users/$uid/Items?" else "$base/emby/Items?"
        val typesParam = types.joinToString(",") { it.apiName() }
        val url = "${prefix}Recursive=true&AnyProviderIdEquals=$encoded&IncludeItemTypes=$typesParam&Limit=$limit" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeasonId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,MediaSources,UserData&api_key=$token"
        return parser.list(http, authed(url), 400)
    }

    /** 按演职员名称查找人物条目 ID（GET /emby/Persons?SearchTerm=...）。 */
    suspend fun findPersonId(personName: String): String? {
        val q = personName.trim()
        if (q.isEmpty()) return null
        val encoded = java.net.URLEncoder.encode(q, "UTF-8")
        val uidPart = server.userId?.takeIf { it.isNotBlank() }?.let { "&UserId=$it" }.orEmpty()
        val url = "$base/emby/Persons?SearchTerm=$encoded&Limit=5$uidPart&api_key=$token"
        return runCatching {
            http.execute(authed(url)) { resp ->
                if (!resp.isSuccessful) return@execute null
                val arr = json.parseToJsonElement(resp.body!!.string()).jsonObject["Items"] as? JsonArray
                    ?: return@execute null
                val items = arr.mapNotNull { it as? JsonObject }
                val exact = items.firstOrNull { it.str("Name").equals(q, ignoreCase = true) }
                (exact ?: items.firstOrNull())?.str("Id")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    /** 查询演职员详情（GET /emby/Users/{uid}/Items/{personId}）。 */
    suspend fun personInfo(personId: String): PersonServerInfo? {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val url = if (uid != null) {
            "$base/emby/Users/$uid/Items/$personId?Fields=Overview,PremiereDate,EndDate,ProductionLocations&api_key=$token"
        } else {
            "$base/emby/Items/$personId?Fields=Overview,PremiereDate,EndDate,ProductionLocations&api_key=$token"
        }
        return runCatching {
            http.execute(authed(url)) { resp ->
                if (!resp.isSuccessful) return@execute null
                parser.mapPersonInfo(json.parseToJsonElement(resp.body!!.string()).jsonObject)
            }
        }.getOrNull()
    }

    /** 查询演职员关联影视作品与单集（GET /emby/Users/{uid}/Items?PersonIds=...）。 */
    suspend fun personItems(personId: String?, personName: String, limit: Int = 80): List<LibraryItem> {
        val pid = personId?.takeIf { it.isNotBlank() } ?: findPersonId(personName) ?: return emptyList()
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/emby/Users/$uid/Items?" else "$base/emby/Items?"
        val url = "${prefix}Recursive=true&PersonIds=$pid&IncludeItemTypes=Movie,Series,Episode&Limit=$limit" +
            "&SortBy=PremiereDate,SortName&SortOrder=Descending" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,UserData&api_key=$token"
        return parser.list(http, authed(url), 400)
    }

    /** 相似影视推荐（GET /emby/Items/{id}/Similar，详情页「更多类似的」）。 */
    suspend fun similarItems(itemId: String, limit: Int = 12): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val uidPart = uid?.let { "&UserId=$it" }.orEmpty()
        val url = "$base/emby/Items/$itemId/Similar?Limit=$limit$uidPart&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData&api_key=$token"
        return parser.list(http, authed(url), 400)
    }

    /** 按类型或高分/最近入库兜底推荐（用于 /Similar 返回空或未入库条目详情）。 */
    suspend fun itemsByGenres(
        genres: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        excludeItemIds: Set<String> = emptySet(),
        limit: Int = 12,
    ): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/emby/Users/$uid/Items?" else "$base/emby/Items?"
        val cleanGenres = genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3)
        val requestLimit = limit + excludeItemIds.size.coerceAtMost(4)
        val sb = StringBuilder(prefix)
            .append("Recursive=true&SortBy=CommunityRating,DateCreated&SortOrder=Descending")
            .append("&Limit=").append(requestLimit)
        if (types.isNotEmpty()) {
            sb.append("&IncludeItemTypes=").append(types.joinToString(",") { it.apiName() })
        }
        if (cleanGenres.isNotEmpty()) {
            val encoded = java.net.URLEncoder.encode(cleanGenres.joinToString("|"), "UTF-8")
            sb.append("&Genres=").append(encoded)
        }
        if (excludeItemIds.isNotEmpty()) {
            val encoded = java.net.URLEncoder.encode(excludeItemIds.joinToString(","), "UTF-8")
            sb.append("&ExcludeItemIds=").append(encoded)
        }
        sb.append("&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData&api_key=$token")
        return parser.list(http, authed(sb.toString()), 400)
            .filterNot { it.id in excludeItemIds }
            .distinctBy { it.id }
            .take(limit)
    }

    suspend fun playSource(
        id: String,
        mediaSourceId: String? = null,
        externalSubtitles: List<ExternalSubtitle> = emptyList(),
    ): PlaySource {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val pbUrl = buildString {
            append("$base/emby/Items/$id/PlaybackInfo?api_key=${token ?: ""}")
            if (uid != null) append("&UserId=$uid")
        }
        val resolved = runCatching {
            val req = Request.Builder()
                .url(pbUrl)
                .header("Content-Type", "application/json")
                .header("X-Emby-Token", token ?: "")
                .header("X-Emby-Authorization", authHeader())
                .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .build()
            http.execute(req) { resp ->
                if (!resp.isSuccessful) return@execute null
                val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
                val sources = root["MediaSources"] as? JsonArray ?: return@execute null
                val src = sources.asSequence()
                    .mapNotNull { it as? JsonObject }
                    .firstOrNull { mediaSourceId.isNullOrBlank() || it.str("Id") == mediaSourceId }
                    ?: return@execute null
                val chosenId = src.str("Id").ifBlank { mediaSourceId }
                val container = src.str("Container").ifBlank { "mp4" }
                val protocol = src.str("Protocol")
                val path = src.str("Path")
                val directUrl = src.str("DirectStreamUrl")
                val transcodeUrl = src.str("TranscodingUrl")
                val streamUrl = when {
                    protocol.equals("Http", ignoreCase = true) && path.startsWith("http", ignoreCase = true) -> path
                    directUrl.startsWith("http", ignoreCase = true) -> directUrl
                    directUrl.isNotBlank() -> "$base${if (directUrl.startsWith("/")) "" else "/"}$directUrl"
                    transcodeUrl.startsWith("http", ignoreCase = true) -> transcodeUrl
                    transcodeUrl.isNotBlank() -> "$base${if (transcodeUrl.startsWith("/")) "" else "/"}$transcodeUrl"
                    else -> null
                }?.replace(Regex("^(?i)(https?)://")) { it.groupValues[1].lowercase() + "://" }
                if (streamUrl.isNullOrBlank()) return@execute null
                PlaySource(
                    itemId = id,
                    streamUrl = streamUrl,
                    container = container,
                    directPlay = directUrl.isNotBlank() || protocol.equals("Http", ignoreCase = true),
                    mediaSourceId = chosenId,
                    externalSubtitles = externalSubtitles,
                )
            }
        }.getOrNull()
        if (resolved != null) return resolved
        val srcPart = mediaSourceId?.takeIf { it.isNotBlank() }?.let { "&MediaSourceId=$it" }.orEmpty()
        return PlaySource(
            itemId = id,
            streamUrl = "$base/emby/Videos/$id/stream?api_key=$token&static=true$srcPart",
            container = "mp4",
            directPlay = true,
            mediaSourceId = mediaSourceId,
            externalSubtitles = externalSubtitles,
        )
    }

    /** 标记/取消已看（POST/DELETE /emby/Users/{uid}/PlayedItems/{id}）。 */
    suspend fun setPlayed(itemId: String, played: Boolean): Boolean {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return false
        val url = "$base/emby/Users/$uid/PlayedItems/$itemId?api_key=$token"
        val req = if (played) {
            Request.Builder().url(url).post(ByteArray(0).toRequestBody())
        } else {
            Request.Builder().url(url).delete()
        }.header("X-Emby-Token", token ?: "")
            .header("X-Emby-Authorization", authHeader())
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
            .build()
        return runCatching { http.execute(req) { it.isSuccessful } }.getOrDefault(false)
    }

    /** 上报开始播放（POST /emby/Sessions/Playing）。 */
    suspend fun reportPlaybackStart(itemId: String, mediaSourceId: String? = null, positionTicks: Long = 0L): Boolean =
        postPlaybackEvent("$base/emby/Sessions/Playing", itemId, mediaSourceId, positionTicks, isPaused = false)

    /** 上报播放进度（POST /emby/Sessions/Playing/Progress）。 */
    suspend fun reportPlaybackProgress(itemId: String, mediaSourceId: String? = null, positionTicks: Long, isPaused: Boolean): Boolean =
        postPlaybackEvent("$base/emby/Sessions/Playing/Progress", itemId, mediaSourceId, positionTicks, isPaused = isPaused)

    /** 上报停止播放（POST /emby/Sessions/Playing/Stopped）。 */
    suspend fun reportPlaybackStopped(itemId: String, mediaSourceId: String? = null, positionTicks: Long): Boolean =
        postPlaybackEvent("$base/emby/Sessions/Playing/Stopped", itemId, mediaSourceId, positionTicks, isPaused = true)

    private suspend fun postPlaybackEvent(
        url: String,
        itemId: String,
        mediaSourceId: String?,
        positionTicks: Long,
        isPaused: Boolean,
    ): Boolean {
        val body = buildJsonObject {
            put("ItemId", itemId)
            if (!mediaSourceId.isNullOrBlank()) put("MediaSourceId", mediaSourceId)
            put("PositionTicks", positionTicks.coerceAtLeast(0L))
            put("IsPaused", isPaused)
            put("PlayMethod", "DirectPlay")
            put("CanSeek", true)
        }.toString()
        val req = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("X-Emby-Token", token ?: "")
            .header("X-Emby-Authorization", authHeader())
            .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching { http.execute(req) { it.isSuccessful } }.getOrDefault(false)
    }

    /** 剧集的季列表（GET /emby/Shows/{seriesId}/Seasons）。 */
    suspend fun seasons(seriesId: String): List<LibraryItem> {
        val uidPart = server.userId?.takeIf { it.isNotBlank() }?.let { "&UserId=$it" }.orEmpty()
        val url = "$base/emby/Shows/$seriesId/Seasons?api_key=$token$uidPart"
        return parser.list(http, authed(url))
    }

    /** 某季的集列表：优先官方 /Shows/{seriesId}/Episodes，回退通用 /Items?ParentId={seasonId}&IncludeItemTypes=Episode。 */
    suspend fun episodes(seasonId: String, seriesId: String? = null): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val uidPart = uid?.let { "&UserId=$it" }.orEmpty()
        val fields = "Overview,CommunityRating,CriticRating,MediaSources,ProviderIds,UserData,RunTimeTicks,SeriesName,SeriesId,SeasonId,SeriesPrimaryImageTag,Chapters"
        if (!seriesId.isNullOrBlank()) {
            val showUrl = "$base/emby/Shows/$seriesId/Episodes?SeasonId=$seasonId$uidPart&Fields=$fields&api_key=$token"
            val list = parser.list(http, authed(showUrl), 400)
            if (list.isNotEmpty()) return list
        }
        val itemsPrefix = if (uid != null) "$base/emby/Users/$uid/Items" else "$base/emby/Items"
        val fallbackUrl = "$itemsPrefix?ParentId=$seasonId&IncludeItemTypes=Episode&SortBy=IndexNumber,SortName&SortOrder=Ascending&Fields=$fields&api_key=$token"
        return parser.list(http, authed(fallbackUrl), 400)
    }

    /** 收藏列表（GET /emby/Users/{uid}/Items?Filters=IsFavorite&Recursive=true）。 */
    suspend fun favorites(limit: Int = 100): List<LibraryItem> {
        val uid = server.userId ?: return emptyList()
        val url = "$base/emby/Users/$uid/Items?Recursive=true&IncludeItemTypes=Movie,Episode,Series&Limit=$limit&SortBy=SortName&Filters=IsFavorite&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeasonId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData&api_key=$token"
        return parser.list(http, authed(url), 400)
    }

    /** 标记/取消收藏（POST/DELETE /emby/Users/{uid}/FavoriteItems/{id}）。 */
    suspend fun setFavorite(itemId: String, favorite: Boolean): Boolean {
        val uid = server.userId ?: return false
        val url = "$base/emby/Users/$uid/FavoriteItems/$itemId?api_key=$token"
        val b = if (favorite) {
            Request.Builder().url(url).post(ByteArray(0).toRequestBody())
        } else {
            Request.Builder().url(url).delete()
        }
        return runCatching {
            http.execute(
                b.header("X-Emby-Token", token ?: "")
                    .header("X-Emby-Authorization", authHeader())
                    .header("Authorization", authHeader())
                    .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
                    .build(),
            ) { it.isSuccessful }
        }.getOrDefault(false)
    }

    private fun authed(url: String) = Request.Builder().url(url)
        .header("X-Emby-Token", token ?: "")
        .header("X-Emby-Authorization", authHeader())
        .header("Authorization", authHeader())
        .header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}")
        .build()
}
