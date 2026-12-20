package app.cineark.tv.feature.server.jellyfin

import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.LibraryPage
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Jellyfin 客户端，对接 Jellyfin REST API：
 * 用户鉴权、媒体库查询、条目详情、播放流与进度上报。
 *
 * 鉴权：POST /Users/AuthenticateByName {Username,Pw} → AuthenticationResult.AccessToken。
 * 后续请求带 header `X-Emby-Token` 或 `?api_key=`。
 */
class JellyfinClient(private val server: MediaServer, http: OkHttpClient) {

    private val http = http.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json
    private val base = server.baseUrl.trim().trimEnd('/').replace(Regex("^(?i)(https?)://")) {
        it.groupValues[1].lowercase() + "://"
    }
    private val token = server.accessToken
    private val parser = LibraryItemParser(base, token, emby = false)

    data class AuthResult(val userId: String, val accessToken: String, val serverId: String)

    suspend fun authenticate(username: String, password: String): AuthResult {
        val body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val req = Request.Builder()
            .url("$base/Users/AuthenticateByName")
            .header("Content-Type", "application/json")
            .post(body.toRequestBodyJson())
            .build()
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("认证失败 ${resp.code}")
            val o = json.parseToJsonElement(resp.body!!.string()).jsonObject
            val user = o["User"]?.jsonObject ?: throw IllegalStateException("响应缺少 User 字段")
            AuthResult(
                userId = user.str("Id"),
                accessToken = o.str("AccessToken"),
                serverId = o.str("ServerId").ifBlank { server.id },
            )
        }
    }

    /** 库目录（轻量字段 + 缩略图尺寸 + 按添加日期降序）。 */
    suspend fun browseLibrary(
        parentId: String? = null,
        includeItemTypes: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        startIndex: Int = 0,
        limit: Int = 50,
        sortBy: String = "DateCreated",
        includeHeroFields: Boolean = false,
    ): List<LibraryItem> = browseLibraryPage(
        parentId = parentId,
        includeItemTypes = includeItemTypes,
        startIndex = startIndex,
        limit = limit,
        sortBy = sortBy,
        includeHeroFields = includeHeroFields,
    ).items

    /** 分页拉取媒体库条目 + 服务端真实 TotalRecordCount（支持排序、过滤与归组合集）。 */
    suspend fun browseLibraryPage(
        parentId: String? = null,
        includeItemTypes: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        startIndex: Int = 0,
        limit: Int = 100,
        sortBy: String = "DateCreated",
        sortOrder: String = "Descending",
        collapseBoxSetItems: Boolean = false,
        filters: String? = null,
        includeHeroFields: Boolean = false,
    ): LibraryPage {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/Users/$uid/Items?" else "$base/Items?"
        val useDirectChildren = includeItemTypes.isEmpty() && parentId != null
        val extraHero = if (includeHeroFields) ",Overview,Genres,ProviderIds,RemoteTrailers" else ""
        val sb = StringBuilder(prefix)
            .append(if (useDirectChildren) "Recursive=false" else "Recursive=true")
        if (includeItemTypes.isNotEmpty()) {
            sb.append("&IncludeItemTypes=").append(includeItemTypes.joinToString(",") { it.apiName() })
        }
        sb.append("&StartIndex=").append(startIndex)
            .append("&Limit=").append(limit)
            .append("&SortBy=").append(sortBy)
            .append("&SortOrder=").append(sortOrder)
            .append("&Fields=").append("PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData$extraHero")
        if (parentId != null) sb.append("&ParentId=").append(parentId)
        if (collapseBoxSetItems) sb.append("&CollapseBoxSetItems=true")
        if (!filters.isNullOrBlank()) sb.append("&Filters=").append(filters)
        val req = authed(sb.toString())
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("拉取媒体库失败 ${resp.code}")
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            val arr = (root["Items"] as? JsonArray) ?: return@execute LibraryPage(emptyList(), 0)
            val list = arr.mapNotNull { (it as? JsonObject)?.let { o -> parser.mapItem(o, imageMaxWidth = 400) } }
            val total = root.int("TotalRecordCount") ?: list.size
            LibraryPage(items = list, totalCount = total)
        }
    }

    /** 查询条目的服务器本地预告片（GET /Users/{uid}/Items/{id}/LocalTrailers）。 */
    suspend fun localTrailers(itemId: String): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "$base/Users/$uid/Items/$itemId/LocalTrailers?api_key=$token"
        return parser.list(http, authed(url))
    }

    /** 拉取服务器真实用户名、服务器名与头像 tag（供「谁在看」页展示）。 */
    suspend fun fetchAccountProfile(): RemoteAccountProfile? {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return null
        val userInfo = runCatching {
            http.execute(authed("$base/Users/$uid")) { resp ->
                if (!resp.isSuccessful) null else json.parseToJsonElement(resp.body!!.string()).jsonObject
            }
        }.getOrNull()
        val sysInfo = runCatching {
            http.execute(authed("$base/System/Info/Public")) { resp ->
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

    /** 单条完整详情（按需拉取 Overview/OfficialRating/Studios/People/ProviderIds/MediaSources）。 */
    suspend fun itemDetail(id: String): LibraryItem? {
        val url = "${itemUrl(id)}?Fields=ProductionYear,EndDate,Status,Genres,CommunityRating,CriticRating,RunTimeTicks,BackdropImageTags,Overview,OfficialRating,Studios,People,ProviderIds,SeriesName,SeriesId,SeasonId,UserData,MediaSources,Chapters,Trickplay"
        return runCatching {
            http.execute(authed(url)) { resp ->
                if (!resp.isSuccessful) return@execute null
                parser.mapItem(json.parseToJsonElement(resp.body!!.string()).jsonObject, imageMaxWidth = null)
            }
        }.getOrNull()
    }

    /** 专用继续观看接口（GET /Users/{uid}/Items/Resume，轻量字段）。 */
    suspend fun resumeItems(limit: Int = 20): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "$base/Users/$uid/Items/Resume?Limit=$limit&Recursive=true&MediaTypes=Video" +
            "&Fields=ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData"
        return parser.list(http, authed(url), 480)
    }

    /** 指定媒体库分类的最新入库条目（GET /Users/{uid}/Items/Latest?ParentId=...）。 */
    suspend fun latestItems(parentId: String? = null, limit: Int = 14): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val parentPart = parentId?.takeIf { it.isNotBlank() }?.let { "&ParentId=$it" }.orEmpty()
        val url = "$base/Users/$uid/Items/Latest?Limit=$limit$parentPart" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData"
        return parser.list(http, authed(url), 400)
    }

    /** 用户媒体库分类视图（GET /Users/{uid}/Views）。 */
    suspend fun userViews(): List<MediaLibraryView> {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        val url = "$base/Users/$uid/Views"
        return runCatching {
            http.execute(authed(url)) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                val arr = (json.parseToJsonElement(resp.body!!.string()).jsonObject["Items"] as? JsonArray) ?: return@execute emptyList()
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

    /** 站内媒体库搜索（GET /Users/{uid}/Items?SearchTerm=...&Recursive=true）。 */
    suspend fun searchItems(query: String, limit: Int = 30): List<LibraryItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val encoded = java.net.URLEncoder.encode(q, "UTF-8")
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/Users/$uid/Items?" else "$base/Items?"
        val url = "${prefix}SearchTerm=$encoded&Recursive=true&IncludeItemTypes=Movie,Series,Episode&Limit=$limit" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,UserData"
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
        val prefix = if (uid != null) "$base/Users/$uid/Items?" else "$base/Items?"
        val typesParam = types.joinToString(",") { it.apiName() }
        val url = "${prefix}Recursive=true&AnyProviderIdEquals=$encoded&IncludeItemTypes=$typesParam&Limit=$limit" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeasonId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,MediaSources,UserData"
        return parser.list(http, authed(url), 400)
    }

    /** 按演职员名称查找人物条目 ID（GET /Persons?searchTerm=...）。 */
    suspend fun findPersonId(personName: String): String? {
        val q = personName.trim()
        if (q.isEmpty()) return null
        val encoded = java.net.URLEncoder.encode(q, "UTF-8")
        val uidPart = server.userId?.takeIf { it.isNotBlank() }?.let { "&userId=$it" }.orEmpty()
        val url = "$base/Persons?searchTerm=$encoded&limit=5$uidPart"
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

    /** 查询演职员详情（GET /Users/{uid}/Items/{personId}）。 */
    suspend fun personInfo(personId: String): PersonServerInfo? {
        val url = "${itemUrl(personId)}?Fields=Overview,PremiereDate,EndDate,ProductionLocations"
        return runCatching {
            http.execute(authed(url)) { resp ->
                if (!resp.isSuccessful) return@execute null
                parser.mapPersonInfo(json.parseToJsonElement(resp.body!!.string()).jsonObject)
            }
        }.getOrNull()
    }

    /** 查询演职员关联影视作品与单集（GET /Users/{uid}/Items?PersonIds=...）。 */
    suspend fun personItems(personId: String?, personName: String, limit: Int = 80): List<LibraryItem> {
        val pid = personId?.takeIf { it.isNotBlank() } ?: findPersonId(personName) ?: return emptyList()
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val prefix = if (uid != null) "$base/Users/$uid/Items?" else "$base/Items?"
        val url = "${prefix}Recursive=true&PersonIds=$pid&IncludeItemTypes=Movie,Series,Episode&Limit=$limit" +
            "&SortBy=PremiereDate,SortName&SortOrder=Descending" +
            "&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,UserData"
        return parser.list(http, authed(url), 400)
    }

    /** 相似影视推荐（GET /Items/{id}/Similar）。 */
    suspend fun similarItems(itemId: String, limit: Int = 12): List<LibraryItem> {
        val uidPart = server.userId?.takeIf { it.isNotBlank() }?.let { "&UserId=$it" }.orEmpty()
        val url = "$base/Items/$itemId/Similar?Limit=$limit$uidPart&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData"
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
        val prefix = if (uid != null) "$base/Users/$uid/Items?" else "$base/Items?"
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
        sb.append("&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData")
        return parser.list(http, authed(sb.toString()), 400)
            .filterNot { it.id in excludeItemIds }
            .distinctBy { it.id }
            .take(limit)
    }

    internal fun itemUrl(id: String): String {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        return if (uid != null) "$base/Users/$uid/Items/$id" else "$base/Items/$id"
    }

    /** 剧集的季列表（GET /Shows/{seriesId}/Seasons）。 */
    suspend fun seasons(seriesId: String): List<LibraryItem> {
        val uidPart = server.userId?.takeIf { it.isNotBlank() }?.let { "&UserId=$it" }.orEmpty()
        val url = "$base/Shows/$seriesId/Seasons?api_key=$token$uidPart"
        return parser.list(http, authed(url))
    }

    /** 某季的集列表：优先官方 /Shows/{seriesId}/Episodes，回退通用 /Items?ParentId={seasonId}&IncludeItemTypes=Episode。 */
    suspend fun episodes(seasonId: String, seriesId: String? = null): List<LibraryItem> {
        val uid = server.userId?.takeIf { it.isNotBlank() }
        val uidPart = uid?.let { "&UserId=$it" }.orEmpty()
        val fields = "Overview,CommunityRating,CriticRating,MediaSources,ProviderIds,UserData,RunTimeTicks,SeriesName,SeriesId,SeasonId,SeriesPrimaryImageTag,Chapters"
        if (!seriesId.isNullOrBlank()) {
            val showUrl = "$base/Shows/$seriesId/Episodes?SeasonId=$seasonId$uidPart&Fields=$fields"
            val list = parser.list(http, authed(showUrl), 400)
            if (list.isNotEmpty()) return list
        }
        val itemsPrefix = if (uid != null) "$base/Users/$uid/Items" else "$base/Items"
        val fallbackUrl = "$itemsPrefix?ParentId=$seasonId&IncludeItemTypes=Episode&SortBy=IndexNumber,SortName&SortOrder=Ascending&Fields=$fields"
        return parser.list(http, authed(fallbackUrl), 400)
    }

    /** 合集内条目（GET /Users/{uid}/Items?ParentId= 已走 browseLibrary(parentId)）。 */

    /** 收藏列表（GET /Users/{uid}/Items/Filters 或 IncludeItemTypes + Filters=Favorites? 现行：/Items?Filters=IsFavorite? 使用 UserViews 收藏接口）。 */
    suspend fun favorites(limit: Int = 100): List<LibraryItem> {
        val uid = server.userId ?: return emptyList()
        val url = "$base/Users/$uid/Items?Recursive=true&IncludeItemTypes=Movie,Episode,Series&Limit=$limit&SortBy=SortName&Filters=IsFavorite&Fields=PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,SeriesName,SeriesId,SeasonId,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData"
        return parser.list(http, authed(url), 400)
    }

    /** 标记/取消收藏（POST/DELETE /Users/{uid}/FavoriteItems/{id}）。 */
    suspend fun setFavorite(itemId: String, favorite: Boolean): Boolean {
        val uid = server.userId ?: return false
        val url = "$base/Users/$uid/FavoriteItems/$itemId?api_key=$token"
        val b = if (favorite) {
            Request.Builder().url(url).post(ByteArray(0).toRequestBody())
        } else {
            Request.Builder().url(url).delete()
        }
        return runCatching {
            http.execute(
                b.header("X-Emby-Token", token ?: "")
                    .header("Authorization", jellyfinAuthHeader())
                    .header("X-Emby-Client", "CineArk")
                    .header("X-Emby-Device-Name", "CineArk")
                    .build(),
            ) { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun item(id: String): LibraryItem {
        val req = authed(itemUrl(id))
        return http.execute(req) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("获取条目失败 ${resp.code}")
            parser.mapItem(json.parseToJsonElement(resp.body!!.string()).jsonObject)
        }
    }

    /** 解析播放源：优先直连，支持指定 MediaSourceId 与附带外挂字幕。 */
    suspend fun playSource(
        id: String,
        deviceProfile: String = "auto",
        mediaSourceId: String? = null,
        externalSubtitles: List<ExternalSubtitle> = emptyList(),
    ): PlaySource {
        val srcPart = mediaSourceId?.takeIf { it.isNotBlank() }?.let { "&MediaSourceId=$it" }.orEmpty()
        val stream = "$base/Videos/$id/stream?api_key=$token&static=true$srcPart"
        val hls = "$base/videos/$id/master.m3u8?api_key=$token$srcPart"
        return if (deviceProfile == "auto") {
            PlaySource(id, stream, "mp4", directPlay = true, listOf("deviceProfile=$deviceProfile"), mediaSourceId, externalSubtitles)
        } else {
            PlaySource(id, hls, "ts", directPlay = false, mediaSourceId = mediaSourceId, externalSubtitles = externalSubtitles)
        }
    }

    /** 标记/取消已看（POST/DELETE /Users/{uid}/PlayedItems/{id}）。 */
    suspend fun setPlayed(itemId: String, played: Boolean): Boolean {
        val uid = server.userId?.takeIf { it.isNotBlank() } ?: return false
        val url = "$base/Users/$uid/PlayedItems/$itemId?api_key=$token"
        val b = if (played) {
            Request.Builder().url(url).post(ByteArray(0).toRequestBody())
        } else {
            Request.Builder().url(url).delete()
        }
        return runCatching {
            http.execute(
                b.header("X-Emby-Token", token ?: "")
                    .header("Authorization", jellyfinAuthHeader())
                    .header("X-Emby-Client", "CineArk")
                    .header("X-Emby-Device-Name", "CineArk")
                    .build(),
            ) { it.isSuccessful }
        }.getOrDefault(false)
    }

    /** 上报开始播放（POST /Sessions/Playing）。 */
    suspend fun reportPlaybackStart(itemId: String, mediaSourceId: String? = null, positionTicks: Long = 0L): Boolean =
        postPlaybackEvent("$base/Sessions/Playing", itemId, mediaSourceId, positionTicks, isPaused = false)

    /** 上报播放进度（POST /Sessions/Playing/Progress）。 */
    suspend fun reportPlaybackProgress(itemId: String, mediaSourceId: String? = null, positionTicks: Long, isPaused: Boolean): Boolean =
        postPlaybackEvent("$base/Sessions/Playing/Progress", itemId, mediaSourceId, positionTicks, isPaused = isPaused)

    /** 上报停止播放（POST /Sessions/Playing/Stopped）。 */
    suspend fun reportPlaybackStopped(itemId: String, mediaSourceId: String? = null, positionTicks: Long): Boolean =
        postPlaybackEvent("$base/Sessions/Playing/Stopped", itemId, mediaSourceId, positionTicks, isPaused = true)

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
            .header("X-Emby-Client", "CineArk")
            .header("X-Emby-Device-Name", "CineArk")
            .post(body.toRequestBodyJson())
            .build()
        return runCatching { http.execute(req) { it.isSuccessful } }.getOrDefault(false)
    }

    /** 拉取 Jellyfin 原生 MediaSegments (10.10+) 或兼容旧版 Intro-Skipper 插件接口。 */
    suspend fun mediaSegments(itemId: String, durationMs: Long = 0L): List<IntroSegment> {
        val native = runCatching {
            http.execute(authed("$base/MediaSegments/$itemId")) { resp ->
                if (!resp.isSuccessful) return@execute emptyList()
                parseJellyfinMediaSegments(resp.body!!.string(), durationMs)
            }
        }.getOrNull().orEmpty()
        if (native.isNotEmpty()) return native

        // 兼容 Jellyfin 10.9 及更早的 Intro-Skipper 插件接口
        for (legacyPath in listOf("Episode/$itemId/IntroTimestamps", "Episode/$itemId/IntroSkipperSegments")) {
            val legacy = runCatching {
                http.execute(authed("$base/$legacyPath")) { resp ->
                    if (!resp.isSuccessful) return@execute emptyList()
                    parseLegacyIntroSkipper(resp.body!!.string(), durationMs)
                }
            }.getOrNull().orEmpty()
            if (legacy.isNotEmpty()) return legacy
        }
        return emptyList()
    }

    private fun jellyfinAuthHeader(): String =
        "MediaBrowser Client=\"CineArk\", Device=\"Android TV\", DeviceId=\"cineark-tv\", Token=\"${token.orEmpty()}\""

    private fun authed(url: String) = Request.Builder().url(url)
        .header("X-Emby-Token", token ?: "")
        .header("X-Emby-Client", "CineArk")
        .header("X-Emby-Device-Name", "CineArk")
        .build()
}

private fun String.toRequestBodyJson(): okhttp3.RequestBody =
    toRequestBody("application/json".toMediaType())

/** 解析 Jellyfin 10.10+ 原生 GET /MediaSegments/{itemId} 响应。 */
internal fun parseJellyfinMediaSegments(rawJson: String, durationMs: Long = 0L): List<IntroSegment> {
    val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return emptyList()
    val items = root["Items"] as? JsonArray ?: return emptyList()
    return items.mapNotNull { elem ->
        val o = elem as? JsonObject ?: return@mapNotNull null
        val type = o.str("Type").lowercase()
        val (kind, label, conf) = when (type) {
            "intro" -> Triple(IntroKind.OP, "片头", 0.98f)
            "recap" -> Triple(IntroKind.OP, "前情提要", 0.90f)
            "outro", "credits" -> Triple(IntroKind.ED, "片尾", 0.98f)
            "preview" -> Triple(IntroKind.ED, "下集预告", 0.90f)
            else -> return@mapNotNull null
        }
        val startTicks = (o["StartTicks"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
        val endTicks = (o["EndTicks"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
        val startMs = (startTicks / 10_000L).coerceAtLeast(0L)
        val endMs = if (endTicks != null && endTicks > startTicks) {
            endTicks / 10_000L
        } else if (kind == IntroKind.ED && durationMs > startMs) {
            durationMs
        } else return@mapNotNull null
        IntroSegment(kind, startMs, endMs, label, source = "server", confidence = conf)
    }
}

/** 解析 Jellyfin 10.9 及更早版本 Intro-Skipper 插件响应（秒级浮点时间戳）。 */
internal fun parseLegacyIntroSkipper(rawJson: String, durationMs: Long = 0L): List<IntroSegment> {
    val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return emptyList()
    val out = mutableListOf<IntroSegment>()
    fun parseObj(obj: JsonObject?, kind: IntroKind, label: String) {
        if (obj == null) return
        val sSec = ((obj["IntroStart"] ?: obj["Start"] ?: obj["start"]) as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.toDoubleOrNull() ?: return
        val eSec = ((obj["IntroEnd"] ?: obj["End"] ?: obj["end"]) as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.toDoubleOrNull()
        val startMs = (sSec * 1000.0).toLong().coerceAtLeast(0L)
        val endMs = if (eSec != null && eSec > sSec) {
            (eSec * 1000.0).toLong()
        } else if (kind == IntroKind.ED && durationMs > startMs) {
            durationMs
        } else return
        out += IntroSegment(kind, startMs, endMs, label, source = "server", confidence = 0.96f)
    }
    if (root.containsKey("Introduction") || root.containsKey("Credits")) {
        parseObj(root["Introduction"] as? JsonObject, IntroKind.OP, "片头")
        parseObj(root["Credits"] as? JsonObject, IntroKind.ED, "片尾")
    } else if (root.containsKey("IntroStart") || root.containsKey("Start")) {
        parseObj(root, IntroKind.OP, "片头")
    }
    return out
}
