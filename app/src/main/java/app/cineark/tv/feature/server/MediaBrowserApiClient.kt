package app.cineark.tv.feature.server

import app.cineark.tv.core.data.net.PlaybackSetupRequest
import app.cineark.tv.core.data.net.execute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

/**
 * Emby / Jellyfin 共用 MediaBrowser REST 客户端基类：
 * 统一封装媒体库查询、详情、继续观看、最新入库、搜索、演职员、相似推荐、季/集、收藏、已看与播放进度上报。
 * 子类仅需提供协议差异（路径前缀、鉴权头、字段扩展与 `playSource`）。
 */
abstract class MediaBrowserApiClient(
    protected val server: MediaServer,
    protected val http: OkHttpClient,
    protected val emby: Boolean,
) {
    protected val base: String = normalizeScheme(server.baseUrl)
    protected val apiRoot: String = if (emby) "$base/emby" else base
    protected val token: String? = server.accessToken?.takeIf { it.isNotBlank() }
    private val encodedToken: String? = token?.let { URLEncoder.encode(it, "UTF-8") }
    internal val parser: LibraryItemParser = LibraryItemParser(base, token, emby = emby)
    internal val httpClientForTest: OkHttpClient get() = http
    protected val json: Json = Json
    protected val apiKeyParam: String = if (emby && !encodedToken.isNullOrBlank()) "&api_key=$encodedToken" else ""
    protected val apiKeyQuery: String = if (emby && !encodedToken.isNullOrBlank()) "?api_key=$encodedToken" else ""

    protected open val detailExtraFields: String = ""
    protected abstract val browseErrorPrefix: String

    protected abstract fun authedBuilder(url: String): Request.Builder
    protected open fun mutationBuilder(url: String): Request.Builder = authedBuilder(url)
    protected fun authed(url: String, forPlaybackSetup: Boolean = false): Request =
        authedBuilder(url).apply {
            if (forPlaybackSetup) tag(PlaybackSetupRequest::class.java, PlaybackSetupRequest)
        }.build()

    protected open fun findPersonUrl(encodedQuery: String, uid: String?): String {
        val uidPart = uid?.let { "&UserId=$it" }.orEmpty()
        return "$apiRoot/Persons?SearchTerm=$encodedQuery&Limit=5$uidPart$apiKeyParam"
    }

    protected fun userIdOrNull(): String? = server.userId?.takeIf { it.isNotBlank() }

    protected fun itemsPrefix(): String {
        val uid = userIdOrNull()
        return if (uid != null) "$apiRoot/Users/$uid/Items?" else "$apiRoot/Items?"
    }

    internal fun itemUrl(id: String): String {
        val uid = userIdOrNull()
        return if (uid != null) "$apiRoot/Users/$uid/Items/$id" else "$apiRoot/Items/$id"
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
        val extraHero = if (includeHeroFields) ",Overview,Genres,ProviderIds,RemoteTrailers" else ""
        val useDirectChildren = types.isEmpty() && parentId != null
        val sb = StringBuilder(itemsPrefix())
            .append(if (useDirectChildren) "Recursive=false" else "Recursive=true")
        if (types.isNotEmpty()) {
            sb.append("&IncludeItemTypes=").append(types.joinToString(",") { it.apiName() })
        }
        sb.append("&StartIndex=").append(startIndex)
            .append("&Limit=").append(limit)
            .append("&SortBy=").append(sortBy)
            .append("&SortOrder=").append(sortOrder)
            .append("&Fields=").append(LIST_FIELDS).append(extraHero)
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
        sortBy: String = "DateCreated",
        includeHeroFields: Boolean = false,
    ): List<LibraryItem> = browseLibraryPage(
        parentId = parentId,
        types = types,
        startIndex = startIndex,
        limit = limit,
        sortBy = sortBy,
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
        val url = browseUrl(parentId, types, startIndex, limit, sortBy, sortOrder, collapseBoxSetItems, filters, includeHeroFields)
        return http.execute(authed(url)) { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("$browseErrorPrefix${resp.code}")
            val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
            val arr = root["Items"] as? JsonArray ?: error("媒体库响应缺少 Items")
            val list = arr.mapNotNull { (it as? JsonObject)?.let { o -> parser.mapItem(o, imageMaxWidth = 400) } }
            val total = root.int("TotalRecordCount") ?: list.size
            LibraryPage(items = list, totalCount = total)
        }
    }

    /** 查询条目的服务器本地预告片（GET /Users/{uid}/Items/{id}/LocalTrailers）。 */
    suspend fun localTrailers(itemId: String): List<LibraryItem> {
        val uid = userIdOrNull() ?: return emptyList()
        val url = "$apiRoot/Users/$uid/Items/$itemId/LocalTrailers$apiKeyQuery"
        return parser.list(http, authed(url), 400, optionalEndpoint = true)
    }

    /** 单条完整详情（按需拉取 Overview/OfficialRating/Studios/People/ProviderIds/MediaSources/Chapters）。 */
    suspend fun itemDetail(itemId: String, forPlaybackSetup: Boolean = false): LibraryItem? {
        val url = "${itemUrl(itemId)}?Fields=$DETAIL_FIELDS$detailExtraFields$apiKeyParam"
        return runCatching {
            http.execute(authed(url, forPlaybackSetup)) { resp ->
                if (!resp.isSuccessful) return@execute null
                parser.mapItem(json.parseToJsonElement(resp.body!!.string()).jsonObject, imageMaxWidth = 400)
            }
        }.getOrNull()
    }

    /** 拉取服务器真实用户名、服务器名与头像 tag（供「谁在看」页展示）。 */
    suspend fun fetchAccountProfile(): RemoteAccountProfile? {
        val uid = userIdOrNull() ?: return null
        val userInfo = fetchJsonObject("$apiRoot/Users/$uid$apiKeyQuery")
        val sysInfo = fetchJsonObject("$apiRoot/System/Info/Public")
        if (userInfo == null && sysInfo == null) return null
        return RemoteAccountProfile(
            username = userInfo?.str("Name")?.takeIf { it.isNotBlank() },
            serverName = sysInfo?.str("ServerName")?.takeIf { it.isNotBlank() },
            avatarTag = userInfo?.str("PrimaryImageTag")?.takeIf { it.isNotBlank() },
        )
    }

    /** 专用继续观看接口（GET /Users/{uid}/Items/Resume，轻量字段）。 */
    suspend fun resumeItems(limit: Int = 20): List<LibraryItem> {
        val uid = userIdOrNull() ?: return emptyList()
        val url = "$apiRoot/Users/$uid/Items/Resume?Limit=$limit&Recursive=true&MediaTypes=Video&Fields=$RESUME_FIELDS$apiKeyParam"
        return parser.list(http, authed(url), 400)
    }

    /** 指定媒体库分类的最新入库条目（GET /Users/{uid}/Items/Latest?ParentId=...）。 */
    suspend fun latestItems(parentId: String? = null, limit: Int = 14): List<LibraryItem> {
        val uid = userIdOrNull() ?: return emptyList()
        val parentPart = parentId?.takeIf { it.isNotBlank() }?.let { "&ParentId=$it" }.orEmpty()
        val url = "$apiRoot/Users/$uid/Items/Latest?Limit=$limit$parentPart&Fields=$LIST_FIELDS$apiKeyParam"
        return parser.list(http, authed(url), 400, optionalEndpoint = true)
    }

    /** 用户媒体库分类视图（GET /Users/{uid}/Views）。 */
    suspend fun userViews(): List<MediaLibraryView> {
        val uid = userIdOrNull() ?: return emptyList()
        val url = "$apiRoot/Users/$uid/Views$apiKeyQuery"
        return http.execute(authed(url)) { resp ->
            check(resp.isSuccessful) { "媒体库目录请求失败 HTTP ${resp.code}" }
            val arr = json.parseToJsonElement(resp.body!!.string()).jsonObject["Items"] as? JsonArray
                ?: error("媒体库目录响应缺少 Items")
            arr.mapNotNull { elem ->
                val o = elem as? JsonObject ?: return@mapNotNull null
                val id = o.str("Id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = o.str("Name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                MediaLibraryView(
                    id = id,
                    name = name,
                    collectionType = o.str("CollectionType").takeIf { it.isNotBlank() },
                    imageUrl = parser.primaryImageUrl(o, maxWidth = 640),
                )
            }
        }
    }

    /** 站内媒体库搜索（GET /Users/{uid}/Items?SearchTerm=...&Recursive=true）。 */
    suspend fun searchItems(query: String, limit: Int = 30): List<LibraryItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(q, "UTF-8")
        val url = "${itemsPrefix()}SearchTerm=$encoded&Recursive=true&IncludeItemTypes=Movie,Series,Episode&Limit=$limit&Fields=$SEARCH_FIELDS$apiKeyParam"
        return parser.list(http, authed(url), 400)
    }

    /** 按外部 ProviderIds（AnyProviderIdEquals）精准匹配同源作品（跨服务器搜版本）。 */
    suspend fun itemsByProviderIds(
        providerIds: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        limit: Int = 20,
    ): List<LibraryItem> {
        if (providerIds.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(providerIds.joinToString(","), "UTF-8")
        val typesParam = types.joinToString(",") { it.apiName() }
        val url = "${itemsPrefix()}Recursive=true&AnyProviderIdEquals=$encoded&IncludeItemTypes=$typesParam&Limit=$limit&Fields=$PROVIDER_FIELDS$apiKeyParam"
        return parser.list(http, authed(url), 400)
    }

    /** 按演职员名称查找人物条目 ID。 */
    suspend fun findPersonId(personName: String): String? {
        val q = personName.trim()
        if (q.isEmpty()) return null
        val url = findPersonUrl(URLEncoder.encode(q, "UTF-8"), userIdOrNull())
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
        val url = "${itemUrl(personId)}?Fields=Overview,PremiereDate,EndDate,ProductionLocations$apiKeyParam"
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
        val url = "${itemsPrefix()}Recursive=true&PersonIds=$pid&IncludeItemTypes=Movie,Series,Episode&Limit=$limit" +
            "&SortBy=PremiereDate,SortName&SortOrder=Descending&Fields=$SEARCH_FIELDS$apiKeyParam"
        return parser.list(http, authed(url), 400)
    }

    /** 相似影视推荐（GET /Items/{id}/Similar）。 */
    suspend fun similarItems(itemId: String, limit: Int = 12): List<LibraryItem> {
        val uidPart = userIdOrNull()?.let { "&UserId=$it" }.orEmpty()
        val url = "$apiRoot/Items/$itemId/Similar?Limit=$limit$uidPart&Fields=$LIST_FIELDS$apiKeyParam"
        return parser.list(http, authed(url), 400, optionalEndpoint = true)
    }

    /** 按类型或高分/最近入库兜底推荐（用于 /Similar 返回空或未入库条目详情）。 */
    suspend fun itemsByGenres(
        genres: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        excludeItemIds: Set<String> = emptySet(),
        limit: Int = 12,
    ): List<LibraryItem> {
        val cleanGenres = genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3)
        val requestLimit = limit + excludeItemIds.size.coerceAtMost(4)
        val sb = StringBuilder(itemsPrefix())
            .append("Recursive=true&SortBy=CommunityRating,DateCreated&SortOrder=Descending")
            .append("&Limit=").append(requestLimit)
        if (types.isNotEmpty()) {
            sb.append("&IncludeItemTypes=").append(types.joinToString(",") { it.apiName() })
        }
        if (cleanGenres.isNotEmpty()) {
            sb.append("&Genres=").append(URLEncoder.encode(cleanGenres.joinToString("|"), "UTF-8"))
        }
        if (excludeItemIds.isNotEmpty()) {
            sb.append("&ExcludeItemIds=").append(URLEncoder.encode(excludeItemIds.joinToString(","), "UTF-8"))
        }
        sb.append("&Fields=").append(LIST_FIELDS).append(apiKeyParam)
        return parser.list(http, authed(sb.toString()), 400)
            .filterNot { it.id in excludeItemIds }
            .distinctBy { it.id }
            .take(limit)
    }

    /** 剧集的季列表（GET /Shows/{seriesId}/Seasons）。 */
    suspend fun seasons(seriesId: String, forPlaybackSetup: Boolean = false): List<LibraryItem> {
        val params = buildList {
            userIdOrNull()?.let { add("UserId=$it") }
            if (emby && !encodedToken.isNullOrBlank()) add("api_key=$encodedToken")
        }
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val url = "$apiRoot/Shows/$seriesId/Seasons$query"
        return parser.list(http, authed(url, forPlaybackSetup), 400)
    }

    /** 某季的集列表：优先官方 /Shows/{seriesId}/Episodes，回退通用 /Items?ParentId={seasonId}&IncludeItemTypes=Episode。 */
    suspend fun episodes(
        seasonId: String,
        seriesId: String? = null,
        forPlaybackSetup: Boolean = false,
    ): List<LibraryItem> {
        val uidPart = userIdOrNull()?.let { "&UserId=$it" }.orEmpty()
        if (!seriesId.isNullOrBlank()) {
            val showUrl = "$apiRoot/Shows/$seriesId/Episodes?SeasonId=$seasonId$uidPart&Fields=$EPISODE_FIELDS$apiKeyParam"
            val list = parser.list(http, authed(showUrl, forPlaybackSetup), 400, optionalEndpoint = true)
            if (list.isNotEmpty()) return list
        }
        val fallbackUrl = "${itemsPrefix()}ParentId=$seasonId&IncludeItemTypes=Episode&SortBy=IndexNumber,SortName&SortOrder=Ascending&Fields=$EPISODE_FIELDS$apiKeyParam"
        return parser.list(http, authed(fallbackUrl, forPlaybackSetup), 400)
    }

    /** 收藏列表（GET /Users/{uid}/Items?Filters=IsFavorite&Recursive=true）。 */
    suspend fun favorites(limit: Int = 100): List<LibraryItem> {
        val uid = userIdOrNull() ?: return emptyList()
        val url = "$apiRoot/Users/$uid/Items?Recursive=true&IncludeItemTypes=Movie,Episode,Series&Limit=$limit&SortBy=SortName&Filters=IsFavorite&Fields=$FAVORITES_FIELDS$apiKeyParam"
        return parser.list(http, authed(url), 400)
    }

    /** 标记/取消收藏（POST/DELETE /Users/{uid}/FavoriteItems/{id}）。 */
    suspend fun setFavorite(itemId: String, favorite: Boolean): Boolean {
        val uid = userIdOrNull() ?: return false
        return toggleUserItemFlag("$apiRoot/Users/$uid/FavoriteItems/$itemId$apiKeyQuery", favorite)
    }

    /** 标记/取消已看（POST/DELETE /Users/{uid}/PlayedItems/{id}）。 */
    suspend fun setPlayed(itemId: String, played: Boolean): Boolean {
        val uid = userIdOrNull() ?: return false
        return toggleUserItemFlag("$apiRoot/Users/$uid/PlayedItems/$itemId$apiKeyQuery", played)
    }

    /** 上报开始播放（POST /Sessions/Playing，不支持时回退无状态 PlayingItems 接口）。 */
    suspend fun reportPlaybackStart(
        itemId: String,
        mediaSourceId: String? = null,
        positionTicks: Long = 0L,
        playSessionId: String? = null,
    ): Boolean {
        val effectiveSourceId = mediaSourceId?.takeIf { it.isNotBlank() } ?: itemId
        val ok = postPlaybackEvent(
            url = "$apiRoot/Sessions/Playing$apiKeyQuery",
            itemId = itemId,
            mediaSourceId = effectiveSourceId,
            playSessionId = playSessionId,
            positionTicks = positionTicks,
            isPaused = false,
        )
        if (ok != null) return ok
        val uid = userIdOrNull() ?: return false
        val encSrc = URLEncoder.encode(effectiveSourceId, "UTF-8")
        val sessionParam = playSessionId?.takeIf { it.isNotBlank() }
            ?.let { "&PlaySessionId=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val req = mutationBuilder("$apiRoot/Users/$uid/PlayingItems/$itemId?MediaSourceId=$encSrc$sessionParam$apiKeyParam")
            .post(ByteArray(0).toRequestBody())
            .build()
        return runCatching { http.execute(req) { it.isSuccessful } }.getOrDefault(false)
    }

    /** 上报播放进度（POST /Sessions/Playing/Progress，不支持时回退无状态 PlayingItems/Progress 接口）。 */
    suspend fun reportPlaybackProgress(
        itemId: String,
        mediaSourceId: String? = null,
        positionTicks: Long,
        isPaused: Boolean,
        playSessionId: String? = null,
    ): Boolean {
        val effectiveSourceId = mediaSourceId?.takeIf { it.isNotBlank() } ?: itemId
        val safeTicks = positionTicks.coerceAtLeast(0L)
        val ok = postPlaybackEvent(
            url = "$apiRoot/Sessions/Playing/Progress$apiKeyQuery",
            itemId = itemId,
            mediaSourceId = effectiveSourceId,
            playSessionId = playSessionId,
            positionTicks = safeTicks,
            isPaused = isPaused,
            eventName = if (isPaused) "Pause" else "TimeUpdate",
        )
        if (ok != null) return ok
        val uid = userIdOrNull() ?: return false
        val encSrc = URLEncoder.encode(effectiveSourceId, "UTF-8")
        val sessionParam = playSessionId?.takeIf { it.isNotBlank() }
            ?.let { "&PlaySessionId=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val req = mutationBuilder("$apiRoot/Users/$uid/PlayingItems/$itemId/Progress?PositionTicks=$safeTicks&IsPaused=$isPaused&MediaSourceId=$encSrc$sessionParam$apiKeyParam")
            .post(ByteArray(0).toRequestBody())
            .build()
        return runCatching { http.execute(req) { it.isSuccessful } }.getOrDefault(false)
    }

    /** 上报停止播放（POST /Sessions/Playing/Stopped，不支持时回退无状态 DELETE PlayingItems 接口）。 */
    suspend fun reportPlaybackStopped(
        itemId: String,
        mediaSourceId: String? = null,
        positionTicks: Long,
        playSessionId: String? = null,
    ): Boolean {
        val effectiveSourceId = mediaSourceId?.takeIf { it.isNotBlank() } ?: itemId
        val safeTicks = positionTicks.coerceAtLeast(0L)
        val ok = postPlaybackEvent(
            url = "$apiRoot/Sessions/Playing/Stopped$apiKeyQuery",
            itemId = itemId,
            mediaSourceId = effectiveSourceId,
            playSessionId = playSessionId,
            positionTicks = safeTicks,
            isPaused = true,
            isStopped = true,
        )
        if (ok != null) return ok
        val uid = userIdOrNull() ?: return false
        val encSrc = URLEncoder.encode(effectiveSourceId, "UTF-8")
        val sessionParam = playSessionId?.takeIf { it.isNotBlank() }
            ?.let { "&PlaySessionId=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val req = mutationBuilder("$apiRoot/Users/$uid/PlayingItems/$itemId?PositionTicks=$safeTicks&MediaSourceId=$encSrc$sessionParam$apiKeyParam")
            .delete()
            .build()
        return runCatching { http.execute(req) { it.isSuccessful } }.getOrDefault(false)
    }

    abstract suspend fun playSource(
        id: String,
        mediaSourceId: String? = null,
        externalSubtitles: List<ExternalSubtitle> = emptyList(),
        forPlaybackSetup: Boolean = true,
    ): PlaySource

    private suspend fun toggleUserItemFlag(url: String, enabled: Boolean): Boolean {
        val builder = mutationBuilder(url)
        val req = (if (enabled) builder.post(ByteArray(0).toRequestBody()) else builder.delete()).build()
        return runCatching { http.execute(req) { it.isSuccessful } }.getOrDefault(false)
    }

    // null 表示服务端不支持该端点，只有这种情况才尝试旧版接口。
    private suspend fun postPlaybackEvent(
        url: String,
        itemId: String,
        mediaSourceId: String?,
        playSessionId: String?,
        positionTicks: Long,
        isPaused: Boolean,
        eventName: String? = null,
        isStopped: Boolean = false,
    ): Boolean? {
        val body = buildJsonObject {
            put("ItemId", itemId)
            put("MediaSourceId", mediaSourceId?.takeIf { it.isNotBlank() } ?: itemId)
            if (!playSessionId.isNullOrBlank()) put("PlaySessionId", playSessionId)
            put("PositionTicks", positionTicks.coerceAtLeast(0L))
            put("IsPaused", isPaused)
            put("IsMuted", false)
            put("PlayMethod", "DirectPlay")
            put("CanSeek", true)
            if (!eventName.isNullOrBlank()) put("EventName", eventName)
            if (isStopped) put("Failed", false)
        }.toString()
        val req = mutationBuilder(url)
            .header("Content-Type", "application/json")
            .post(body.toJsonRequestBody())
            .build()
        return try {
            http.execute(req) { response ->
                when (response.code) {
                    404, 405, 501 -> null
                    else -> response.isSuccessful
                }
            }
        } catch (_: java.io.IOException) {
            false
        }
    }

    private suspend fun fetchJsonObject(url: String): JsonObject? = runCatching {
        http.execute(authed(url)) { resp ->
            if (!resp.isSuccessful) null else json.parseToJsonElement(resp.body!!.string()).jsonObject
        }
    }.getOrNull()

    protected fun String.toJsonRequestBody(): RequestBody =
        toRequestBody(JSON_MEDIA_TYPE)

    companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val SCHEME_REGEX = Regex("^(?i)(https?)://")
        private val DIRECT_SUBTITLE_FORMATS = listOf(
            "srt", "ass", "ssa", "vtt", "subrip", "pgssub", "dvdsub", "tx3g", "ttml",
        )
        private val FORBIDDEN_REQUIRED_HEADERS = setOf(
            "host",
            "content-length",
            "transfer-encoding",
            "range",
            "connection",
            "keep-alive",
            "upgrade",
            "proxy-connection",
            "te",
            "trailer",
        )

        internal fun normalizeScheme(url: String): String =
            url.trim().trimEnd('/').replace(SCHEME_REGEX) { it.groupValues[1].lowercase() + "://" }

        internal fun isHttpUrl(url: String): Boolean {
            val trimmed = url.trim()
            return trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
        }

        /** 仅规整空白与协议大小写，保留签名直链等 URL 末尾可能存在的 `/`。 */
        internal fun normalizeStreamUrl(url: String): String =
            url.trim().replace(SCHEME_REGEX) { it.groupValues[1].lowercase() + "://" }

        internal fun sameUrlHost(a: String, b: String): Boolean {
            val urlA = a.trim().toHttpUrlOrNull() ?: return false
            val urlB = b.trim().toHttpUrlOrNull() ?: return false
            return urlA.host.equals(urlB.host, ignoreCase = true) && urlA.port == urlB.port
        }

        internal fun isSafeHeaderName(name: String): Boolean =
            name.isNotEmpty() && name.all { it.code in 0x21..0x7E && it != ':' }

        internal fun isSafeHeaderValue(value: String): Boolean =
            value.isNotEmpty() && value.all { it == '\t' || it.code in 0x20..0x7E }

        /** 过滤非法/逐跳/分帧请求头，并按大小写不敏感去重（保留最后一条）。 */
        internal fun sanitizeRequiredHttpHeaders(headers: Map<String, String>): Map<String, String> {
            if (headers.isEmpty()) return emptyMap()
            val orderedByLowerKey = LinkedHashMap<String, Pair<String, String>>()
            headers.forEach { (rawKey, rawValue) ->
                val key = rawKey.trim()
                val value = rawValue.trim()
                val lowerKey = key.lowercase()
                if (lowerKey in FORBIDDEN_REQUIRED_HEADERS) return@forEach
                if (!isSafeHeaderName(key) || !isSafeHeaderValue(value)) return@forEach
                orderedByLowerKey.remove(lowerKey)
                orderedByLowerKey[lowerKey] = key to value
            }
            if (orderedByLowerKey.isEmpty()) return emptyMap()
            return LinkedHashMap<String, String>(orderedByLowerKey.size).apply {
                orderedByLowerKey.values.forEach { (k, v) -> put(k, v) }
            }
        }

        /** 解析 MediaSources[].RequiredHttpHeaders 对象（忽略 JsonNull、空白与不安全头）。 */
        internal fun parseRequiredHttpHeaders(src: JsonObject): Map<String, String> {
            val obj = src["RequiredHttpHeaders"] as? JsonObject ?: return emptyMap()
            val raw = LinkedHashMap<String, String>(obj.size)
            obj.forEach { (k, v) ->
                val prim = (v as? JsonPrimitive)?.takeIf { it !is JsonNull } ?: return@forEach
                raw[k] = prim.content
            }
            return sanitizeRequiredHttpHeaders(raw)
        }

        internal fun buildStreamUrl(
            endpoint: String,
            token: String?,
            extraParams: List<String> = emptyList(),
        ): String {
            val params = buildList {
                token?.takeIf { it.isNotBlank() }?.let { add("api_key=${URLEncoder.encode(it, "UTF-8")}") }
                addAll(extraParams)
            }
            return if (params.isEmpty()) endpoint else "$endpoint?${params.joinToString("&")}"
        }

        /** 拼接相对流地址，防止 `/emby` 或 `/jellyfin` 等子路径重复，并确保缺少 `api_key` 时自动补齐。 */
        internal fun resolveRelativeStreamUrl(baseUrl: String, relativePath: String, token: String?): String {
            val cleanBase = baseUrl.trimEnd('/')
            val rel = if (relativePath.startsWith("/")) relativePath else "/$relativePath"
            val basePath = cleanBase.toHttpUrlOrNull()?.encodedPath?.trimEnd('/').orEmpty()
            val dedupRel = when {
                basePath.isNotEmpty() && rel.startsWith("$basePath/", ignoreCase = true) ->
                    rel.substring(basePath.length).ifEmpty { "/" }
                cleanBase.endsWith("/emby", ignoreCase = true) && rel.startsWith("/emby/", ignoreCase = true) ->
                    rel.removePrefix("/emby").ifEmpty { "/" }
                else -> rel
            }
            val joined = "$cleanBase$dedupRel"
            val tok = token?.takeIf { it.isNotBlank() } ?: return joined
            if (joined.contains("api_key=", ignoreCase = true)) return joined
            val sep = if (joined.contains('?')) "&" else "?"
            return "$joined${sep}api_key=${URLEncoder.encode(tok, "UTF-8")}"
        }

        /** 构造仅 DirectPlay 的 PlaybackInfo 请求体，禁止服务端触发转码。 */
        internal fun buildDirectPlayPlaybackInfoBody(
            mediaSourceId: String? = null,
            userId: String? = null,
        ): String = buildJsonObject {
            mediaSourceId?.takeIf { it.isNotBlank() }?.let { put("MediaSourceId", it) }
            userId?.takeIf { it.isNotBlank() }?.let { put("UserId", it) }
            put("EnableDirectPlay", true)
            put("EnableDirectStream", true)
            put("EnableTranscoding", false)
            put("AllowVideoStreamCopy", true)
            put("AllowAudioStreamCopy", true)
            put("AutoOpenLiveStream", false)
            put("MaxStreamingBitrate", 200_000_000)
            put(
                "DeviceProfile",
                buildJsonObject {
                    put("Name", "CineArk TV")
                    put("MaxStreamingBitrate", 200_000_000)
                    put("MaxStaticBitrate", 200_000_000)
                    put(
                        "DirectPlayProfiles",
                        buildJsonArray {
                            add(buildJsonObject { put("Type", "Video") })
                            add(buildJsonObject { put("Type", "Audio") })
                        },
                    )
                    put(
                        "SubtitleProfiles",
                        buildJsonArray {
                            for (fmt in DIRECT_SUBTITLE_FORMATS) {
                                add(
                                    buildJsonObject {
                                        put("Format", fmt)
                                        put("Method", "External")
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("Format", fmt)
                                        put("Method", "Embed")
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }.toString()

        /** 统一解析 Emby / Jellyfin PlaybackInfo 响应中的直链、RequiredHttpHeaders 与同源鉴权头。 */
        internal fun parsePlaybackInfoPlaySource(
            root: JsonObject,
            itemId: String,
            baseUrl: String,
            apiRoot: String,
            token: String?,
            mediaSourceId: String?,
            externalSubtitles: List<ExternalSubtitle>,
            serverAuthHeaders: Map<String, String>,
        ): PlaySource? {
            val playSessionId = root.str("PlaySessionId").takeIf { it.isNotBlank() }
            val sources = root["MediaSources"] as? JsonArray ?: return null
            val sourceObjects = sources.mapNotNull { it as? JsonObject }
            val src = sourceObjects.firstOrNull { mediaSourceId.isNullOrBlank() || it.str("Id") == mediaSourceId }
                ?: sourceObjects.firstOrNull()
                ?: return null
            val chosenId = src.str("Id").ifBlank { mediaSourceId }
            val container = src.str("Container").ifBlank { "mp4" }
            val protocol = src.str("Protocol")
            val isRemote = src["IsRemote"]?.jsonPrimitive?.booleanOrNull == true
            val path = src.str("Path")
            val directUrl = src.str("DirectStreamUrl")
            val transcodeUrl = src.str("TranscodingUrl")
            val supportsDirectPlay = src["SupportsDirectPlay"]?.jsonPrimitive?.booleanOrNull
            val supportsDirectStream = src["SupportsDirectStream"]?.jsonPrimitive?.booleanOrNull
            val canDirect = supportsDirectPlay != false || supportsDirectStream != false
            val requiredHttpHeaders = parseRequiredHttpHeaders(src)
            val staticDirectUrl = buildStreamUrl(
                endpoint = "$apiRoot/Videos/$itemId/stream",
                token = token,
                extraParams = listOfNotNull(
                    "static=true",
                    chosenId?.takeIf { it.isNotBlank() }?.let { "MediaSourceId=$it" },
                ),
            )
            val (streamUrl, isDirectPlay) = when {
                (protocol.equals("Http", ignoreCase = true) || isRemote) && isHttpUrl(path) ->
                    path to true
                isHttpUrl(directUrl) ->
                    directUrl to true
                directUrl.isNotBlank() ->
                    resolveRelativeStreamUrl(baseUrl, directUrl, token) to true
                canDirect ->
                    staticDirectUrl to true
                isHttpUrl(transcodeUrl) ->
                    transcodeUrl to false
                transcodeUrl.isNotBlank() ->
                    resolveRelativeStreamUrl(baseUrl, transcodeUrl, token) to false
                else -> null to false
            }
            val normalizedUrl = streamUrl?.let(::normalizeStreamUrl)
            if (normalizedUrl.isNullOrBlank()) return null
            val effectiveAuthHeaders = if (sameUrlHost(baseUrl, normalizedUrl)) serverAuthHeaders else emptyMap()
            return PlaySource(
                itemId = itemId,
                streamUrl = normalizedUrl,
                container = container,
                directPlay = isDirectPlay,
                mediaSourceId = chosenId,
                externalSubtitles = externalSubtitles,
                playSessionId = playSessionId,
                requestHeaders = effectiveAuthHeaders,
                requiredHttpHeaders = requiredHttpHeaders,
            )
        }

        private const val RESUME_FIELDS =
            "ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,OriginalTitle,SeriesName,SeriesId,SeasonName,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData"

        private const val LIST_FIELDS =
            "PrimaryImageAspectRatio,$RESUME_FIELDS"

        private const val SEARCH_FIELDS =
            "PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,OriginalTitle,SeriesName,SeriesId,SeasonName,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,UserData"

        private const val PROVIDER_FIELDS =
            "PrimaryImageAspectRatio,ProductionYear,CommunityRating,CriticRating,RunTimeTicks,OriginalTitle,SeriesName,SeriesId,SeasonId,SeasonName,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,ProviderIds,MediaSources,UserData"

        private const val FAVORITES_FIELDS =
            "PrimaryImageAspectRatio,ProductionYear,EndDate,Status,CommunityRating,CriticRating,RunTimeTicks,OriginalTitle,SeriesName,SeriesId,SeasonId,SeasonName,SeriesPrimaryImageTag,ParentThumbItemId,ParentThumbImageTag,BackdropImageTags,UserData"

        private const val DETAIL_FIELDS =
            "ProductionYear,EndDate,Status,Genres,CommunityRating,CriticRating,RunTimeTicks,BackdropImageTags,Overview,OfficialRating,OriginalTitle,Studios,People,ProviderIds,SeriesName,SeriesId,SeasonId,SeasonName,UserData,MediaSources,Chapters"

        private const val EPISODE_FIELDS =
            "Overview,CommunityRating,CriticRating,MediaSources,ProviderIds,UserData,RunTimeTicks,OriginalTitle,SeriesName,SeriesId,SeasonId,SeasonName,SeriesPrimaryImageTag,Chapters"
    }
}
