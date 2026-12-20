package app.cineark.tv.feature.server

import app.cineark.tv.BuildConfig

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.emby.EmbyClient
import app.cineark.tv.feature.server.jellyfin.JellyfinClient
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * 服务器仓库：账号持久化与 Jellyfin / Emby 客户端分发。
 */
class ServerRepository(
    private val dao: ServerAccountDao,
    private val http: OkHttpClient = OkHttpClient(),
    private val filesDir: File? = null,
) {

    suspend fun servers(): List<MediaServer> = dao.all().map { it.toServer() }

    suspend fun activeServer(): MediaServer? = dao.active()?.toServer()

    suspend fun addServer(account: ServerAccount): Long {
        val norm = normalizeBaseUrl(account.baseUrl)
        return dao.upsert(
            account.copy(
                baseUrl = norm,
                defaultBaseUrl = account.defaultBaseUrl.ifBlank { norm },
            ),
        )
    }

    suspend fun remove(id: Long) = dao.delete(id)

    suspend fun removeByServerId(serverId: String) = dao.deleteByServerId(serverId)

    /** 更新服务器显示名称、用户昵称与可选头像覆盖（谁在看长按菜单「编辑显示资料」）。 */
    suspend fun updateProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val updated = existing.copy(
            name = displayName.trim().ifBlank { existing.name },
            username = username.trim(),
            avatarOverrideJson = if (updateAvatar) {
                AccountAvatarPresets.encodeAvatarOverride(avatarOverride)
            } else {
                existing.avatarOverrideJson
            },
        )
        dao.upsert(updated)
        return updated.toServer()
    }

    /** 更新服务器线路地址（谁在看长按菜单「服务器线路」直接修改）。 */
    suspend fun updateBaseUrl(serverId: String, newBaseUrl: String): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val cleaned = normalizeRouteUrl(newBaseUrl)
        if (cleaned.isBlank()) return existing.toServer()
        val updated = existing.copy(
            baseUrl = cleaned,
            selectedUrl = if (existing.selectedUrl != null) cleaned else null,
            defaultBaseUrl = if (existing.selectedUrl == null) cleaned else existing.effectiveDefaultBaseUrl(),
        )
        dao.upsert(updated)
        return updated.toServer()
    }

    /** 新增自定义服务器线路并可选立即切换为当前生效线路。 */
    suspend fun addServerRoute(
        serverId: String,
        routeName: String,
        routeUrl: String,
        select: Boolean = true,
    ): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val cleanedUrl = normalizeRouteUrl(routeUrl)
        if (cleanedUrl.isBlank()) return existing.toServer()
        val cleanedName = routeName.trim().ifBlank { cleanedUrl }
        val defUrl = existing.effectiveDefaultBaseUrl()
        val currentRoutes = AccountAvatarPresets.decodeRoutes(existing.routesJson).toMutableList()
        val duplicateIdx = currentRoutes.indexOfFirst { it.url.equals(cleanedUrl, ignoreCase = true) }
        if (duplicateIdx >= 0) {
            currentRoutes[duplicateIdx] = currentRoutes[duplicateIdx].copy(name = cleanedName, url = cleanedUrl)
        } else {
            currentRoutes.add(
                ServerRoute(
                    id = "route-${System.currentTimeMillis()}-${currentRoutes.size}",
                    name = cleanedName,
                    url = cleanedUrl,
                ),
            )
        }
        val updated = existing.copy(
            baseUrl = if (select) cleanedUrl else existing.baseUrl,
            defaultBaseUrl = defUrl,
            routesJson = AccountAvatarPresets.encodeRoutes(currentRoutes),
            selectedUrl = if (select) cleanedUrl else existing.selectedUrl,
        )
        dao.upsert(updated)
        return updated.toServer()
    }

    /** 切换生效线路：`routeUrl == null` 切回「默认线路」，否则切换到对应自定义线路。 */
    suspend fun selectServerRoute(serverId: String, routeUrl: String?): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val defUrl = existing.effectiveDefaultBaseUrl()
        val target = routeUrl?.let(::normalizeRouteUrl)?.takeIf { it.isNotBlank() }
        val updated = if (target == null) {
            existing.copy(
                baseUrl = defUrl,
                defaultBaseUrl = defUrl,
                selectedUrl = null,
            )
        } else {
            existing.copy(
                baseUrl = target,
                defaultBaseUrl = defUrl,
                selectedUrl = target,
            )
        }
        dao.upsert(updated)
        return updated.toServer()
    }

    /** 编辑自定义服务器线路（若该线路当前正被选中，同步更新激活地址）。 */
    suspend fun updateServerRoute(
        serverId: String,
        routeId: String,
        routeName: String,
        routeUrl: String,
    ): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val cleanedUrl = normalizeRouteUrl(routeUrl)
        if (cleanedUrl.isBlank()) return existing.toServer()
        val cleanedName = routeName.trim().ifBlank { cleanedUrl }
        val defUrl = existing.effectiveDefaultBaseUrl()
        val currentRoutes = AccountAvatarPresets.decodeRoutes(existing.routesJson)
        val oldRoute = currentRoutes.firstOrNull { it.id == routeId } ?: return existing.toServer()
        val wasActive = existing.selectedUrl != null &&
            existing.selectedUrl.equals(oldRoute.url, ignoreCase = true)
        val nextRoutes = currentRoutes.map {
            if (it.id == routeId) it.copy(name = cleanedName, url = cleanedUrl) else it
        }
        val updated = existing.copy(
            baseUrl = if (wasActive) cleanedUrl else existing.baseUrl,
            defaultBaseUrl = defUrl,
            routesJson = AccountAvatarPresets.encodeRoutes(nextRoutes),
            selectedUrl = if (wasActive) cleanedUrl else existing.selectedUrl,
        )
        dao.upsert(updated)
        return updated.toServer()
    }

    /** 删除自定义服务器线路（若删掉的是当前选中线路，自动回退到默认线路）。 */
    suspend fun deleteServerRoute(serverId: String, routeId: String): MediaServer? {
        val existing = dao.byServerId(serverId) ?: return null
        val defUrl = existing.effectiveDefaultBaseUrl()
        val currentRoutes = AccountAvatarPresets.decodeRoutes(existing.routesJson)
        val removed = currentRoutes.firstOrNull { it.id == routeId } ?: return existing.toServer()
        val nextRoutes = currentRoutes.filterNot { it.id == routeId }
        val wasActive = existing.selectedUrl != null &&
            existing.selectedUrl.equals(removed.url, ignoreCase = true)
        val updated = existing.copy(
            baseUrl = if (wasActive) defUrl else existing.baseUrl,
            defaultBaseUrl = defUrl,
            routesJson = AccountAvatarPresets.encodeRoutes(nextRoutes),
            selectedUrl = if (wasActive) null else existing.selectedUrl,
        )
        dao.upsert(updated)
        return updated.toServer()
    }

    /** 置顶账号（更新 lastUsed 使其在谁在看列表中排首位）。 */
    suspend fun promoteToTop(serverId: String) {
        val existing = dao.byServerId(serverId) ?: return
        dao.touch(existing.id, System.currentTimeMillis())
    }

    /** 收藏列表（按服务器类型分发）。 */
    suspend fun favorites(server: MediaServer, limit: Int = 100): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).favorites(limit)
        ServerType.EMBY -> EmbyClient(server, http).favorites(limit)
    }

    /** 标记/取消收藏。 */
    suspend fun setFavorite(server: MediaServer, itemId: String, favorite: Boolean): Boolean = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).setFavorite(itemId, favorite)
        ServerType.EMBY -> EmbyClient(server, http).setFavorite(itemId, favorite)
    }

    /** 剧集的季列表。 */
    suspend fun seasons(server: MediaServer, seriesId: String): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).seasons(seriesId)
        ServerType.EMBY -> EmbyClient(server, http).seasons(seriesId)
    }

    /** 某季的集列表（支持传 seriesId 走官方 /Shows/{seriesId}/Episodes）。 */
    suspend fun episodes(server: MediaServer, seasonId: String, seriesId: String? = null): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).episodes(seasonId, seriesId)
        ServerType.EMBY -> EmbyClient(server, http).episodes(seasonId, seriesId)
    }

    /** 登录：按类型分发到 Jellyfin / Emby 客户端。 */
    suspend fun login(server: MediaServer, username: String, password: String): MediaServer {
        val account = dao.byServerId(server.id)
        val cred = when (server.type) {
            ServerType.JELLYFIN -> {
                val r = JellyfinClient(server, http).authenticate(username, password)
                Triple(r.userId, r.accessToken, r.serverId)
            }
            ServerType.EMBY -> {
                val (uid, tok) = EmbyClient(server, http).authenticate(username, password)
                Triple(uid, tok, server.id)
            }
        }
        val cleanUser = username.trim()
        val updated = (account ?: ServerAccount(
            serverId = server.id, userId = cred.first, name = server.name,
            baseUrl = server.baseUrl, accessToken = cred.second, type = server.type,
            username = cleanUser,
        )).copy(
            userId = cred.first,
            accessToken = cred.second,
            username = cleanUser.ifBlank { account?.username.orEmpty() },
            lastUsed = System.currentTimeMillis(),
        )
        dao.upsert(updated)
        return updated.toServer()
    }

    suspend fun browse(
        server: MediaServer,
        parentId: String? = null,
        start: Int = 0,
        limit: Int = 50,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        includeHeroFields: Boolean = false,
    ): List<LibraryItem> =
        when (server.type) {
            ServerType.JELLYFIN -> JellyfinClient(server, http).browseLibrary(
                parentId,
                includeItemTypes = types,
                startIndex = start,
                limit = limit,
                includeHeroFields = includeHeroFields,
            )
            ServerType.EMBY -> EmbyClient(server, http).browseLibrary(
                parentId,
                types = types,
                startIndex = start,
                limit = limit,
                includeHeroFields = includeHeroFields,
            )
        }

    /** 查询服务器本地预告片列表。 */
    suspend fun localTrailers(server: MediaServer, itemId: String): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).localTrailers(itemId)
        ServerType.EMBY -> EmbyClient(server, http).localTrailers(itemId)
    }

    /** 分页拉取媒体库条目 + TotalRecordCount（支持全库服务端排序、状态过滤与归组合集）。 */
    suspend fun browsePage(
        server: MediaServer,
        parentId: String? = null,
        start: Int = 0,
        limit: Int = 100,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        sortBy: String = "DateCreated",
        sortOrder: String = "Descending",
        collapseBoxSetItems: Boolean = false,
        filters: String? = null,
    ): LibraryPage =
        when (server.type) {
            ServerType.JELLYFIN -> JellyfinClient(server, http).browseLibraryPage(
                parentId = parentId,
                includeItemTypes = types,
                startIndex = start,
                limit = limit,
                sortBy = sortBy,
                sortOrder = sortOrder,
                collapseBoxSetItems = collapseBoxSetItems,
                filters = filters,
            )
            ServerType.EMBY -> EmbyClient(server, http).browseLibraryPage(
                parentId = parentId,
                types = types,
                startIndex = start,
                limit = limit,
                sortBy = sortBy,
                sortOrder = sortOrder,
                collapseBoxSetItems = collapseBoxSetItems,
                filters = filters,
            )
        }

    /** 按需拉取单条完整详情（含 Overview/OfficialRating/Studios/People/MediaSources/Chapters）。 */
    suspend fun itemDetail(server: MediaServer, itemId: String): LibraryItem? = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).itemDetail(itemId)
        ServerType.EMBY -> EmbyClient(server, http).itemDetail(itemId)
    }

    /** 拉取服务端原生片头片尾片段（Jellyfin 10.10+ MediaSegments 或插件兜底；Emby 通过 Chapters MarkerType 解析）。 */
    suspend fun mediaSegments(server: MediaServer, itemId: String, durationMs: Long = 0L): List<IntroSegment> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).mediaSegments(itemId, durationMs)
        ServerType.EMBY -> emptyList()
    }

    /** 从服务器同步真实用户名、服务器名与头像 tag 并写回 auth.db（修复「谁在看」显示）。 */
    suspend fun syncAccountProfile(server: MediaServer): MediaServer? {
        val remote = when (server.type) {
            ServerType.JELLYFIN -> JellyfinClient(server, http).fetchAccountProfile()
            ServerType.EMBY -> EmbyClient(server, http).fetchAccountProfile()
        } ?: return null
        val existing = dao.byServerId(server.id) ?: return null
        val nameIsUrl = existing.name.startsWith("http://", ignoreCase = true) ||
            existing.name.startsWith("https://", ignoreCase = true) ||
            existing.name.isBlank()
        val nextName = if (nameIsUrl && !remote.serverName.isNullOrBlank()) remote.serverName else existing.name
        val nextUser = if (existing.username.isBlank() && !remote.username.isNullOrBlank()) remote.username else existing.username
        val nextTag = remote.avatarTag?.takeIf { it.isNotBlank() } ?: existing.avatarTag
        if (nextName == existing.name && nextUser == existing.username && nextTag == existing.avatarTag) {
            return existing.toServer()
        }
        val updated = existing.copy(name = nextName, username = nextUser, avatarTag = nextTag)
        dao.upsert(updated)
        return updated.toServer()
    }

    /** 专用继续观看列表（/Users/{uid}/Items/Resume）。 */
    suspend fun resumeItems(server: MediaServer, limit: Int = 20): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).resumeItems(limit)
        ServerType.EMBY -> EmbyClient(server, http).resumeItems(limit)
    }

    /** 用户媒体库分类视图（/Users/{uid}/Views）。 */
    suspend fun userViews(server: MediaServer): List<MediaLibraryView> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).userViews()
        ServerType.EMBY -> EmbyClient(server, http).userViews()
    }

    /** 媒体库最新入库条目（优先 /Items/Latest，空结果回退按 ParentId 拉库）。 */
    suspend fun latestItems(
        server: MediaServer,
        parentId: String? = null,
        limit: Int = 14,
        fallbackTypes: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
    ): List<LibraryItem> {
        val latest = when (server.type) {
            ServerType.JELLYFIN -> JellyfinClient(server, http).latestItems(parentId, limit)
            ServerType.EMBY -> EmbyClient(server, http).latestItems(parentId, limit)
        }
        if (latest.isNotEmpty()) return latest
        return runCatching { browse(server, parentId = parentId, limit = limit, types = fallbackTypes) }.getOrDefault(emptyList())
    }

    /** 相似影视推荐（/Items/{id}/Similar）。 */
    suspend fun similarItems(server: MediaServer, itemId: String, limit: Int = 12): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).similarItems(itemId, limit)
        ServerType.EMBY -> EmbyClient(server, http).similarItems(itemId, limit)
    }

    /** 按类型或高分/最近入库查询推荐候选（兜底相似推荐）。 */
    suspend fun itemsByGenres(
        server: MediaServer,
        genres: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        excludeItemIds: Set<String> = emptySet(),
        limit: Int = 12,
    ): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).itemsByGenres(genres, types, excludeItemIds, limit)
        ServerType.EMBY -> EmbyClient(server, http).itemsByGenres(genres, types, excludeItemIds, limit)
    }

    /** 三级相似推荐：/Similar → 同类型高分/最近入库 → 全类型(电影/剧集)高分/最近入库。 */
    suspend fun similarItemsWithFallback(
        server: MediaServer,
        itemId: String,
        genres: List<String> = emptyList(),
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        excludeIds: Set<String> = setOfNotNull(itemId.takeIf { it.isNotBlank() }),
        limit: Int = 12,
    ): List<LibraryItem> {
        if (itemId.isNotBlank()) {
            val direct = runCatching { similarItems(server, itemId, limit) }
                .getOrDefault(emptyList())
                .filterNot { it.id in excludeIds }
                .distinctBy { it.id }
            if (direct.isNotEmpty()) return direct.take(limit)
        }
        val cleanGenres = genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanGenres.isNotEmpty()) {
            val byGenre = runCatching { itemsByGenres(server, cleanGenres, types, excludeIds, limit) }
                .getOrDefault(emptyList())
            if (byGenre.isNotEmpty()) return byGenre.take(limit)
        }
        val sameTypeTop = runCatching { itemsByGenres(server, emptyList(), types, excludeIds, limit) }
            .getOrDefault(emptyList())
        if (sameTypeTop.isNotEmpty()) return sameTypeTop.take(limit)
        val broadTypes = listOf(ItemType.MOVIE, ItemType.SERIES)
        if (types != broadTypes) {
            return runCatching { itemsByGenres(server, emptyList(), broadTypes, excludeIds, limit) }
                .getOrDefault(emptyList())
                .take(limit)
        }
        return emptyList()
    }

    /** 媒体库站内搜索（/Users/{uid}/Items?SearchTerm=...）。 */
    suspend fun search(server: MediaServer, query: String, limit: Int = 30): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).searchItems(query, limit)
        ServerType.EMBY -> EmbyClient(server, http).searchItems(query, limit)
    }

    /** 按外部 ProviderIds（AnyProviderIdEquals）跨服务器匹配同源电影/剧集。 */
    suspend fun itemsByProviderIds(
        server: MediaServer,
        providerIds: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        limit: Int = 20,
    ): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).itemsByProviderIds(providerIds, types, limit)
        ServerType.EMBY -> EmbyClient(server, http).itemsByProviderIds(providerIds, types, limit)
    }

    /** 按人物名解析人物条目 ID。 */
    suspend fun findPersonId(server: MediaServer, personName: String): String? = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).findPersonId(personName)
        ServerType.EMBY -> EmbyClient(server, http).findPersonId(personName)
    }

    /** 查询人物详情（简介/出生日期/出生地）。 */
    suspend fun personInfo(server: MediaServer, personId: String): PersonServerInfo? = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).personInfo(personId)
        ServerType.EMBY -> EmbyClient(server, http).personInfo(personId)
    }

    /** 查询演职员关联影视作品与单集（PersonIds）。 */
    suspend fun personItems(
        server: MediaServer,
        personId: String?,
        personName: String,
        limit: Int = 80,
    ): List<LibraryItem> = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).personItems(personId, personName, limit)
        ServerType.EMBY -> EmbyClient(server, http).personItems(personId, personName, limit)
    }

    /** 自动探测服务器类型（Emby vs Jellyfin），免去手动选型错配。 */
    suspend fun detectServerType(baseUrl: String, fallback: ServerType = ServerType.JELLYFIN): ServerType {
        val clean = normalizeBaseUrl(baseUrl)
        if (clean.isBlank()) return fallback
        val pubReq = Request.Builder().url("$clean/System/Info/Public").header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()
        val pubBody = runCatching {
            http.execute(pubReq) { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull()
        productType(pubBody)?.let { return it }
        val embyReq = Request.Builder().url("$clean/emby/System/Info/Public").header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()
        val embyOk = runCatching {
            http.execute(embyReq) { it.isSuccessful }
        }.getOrDefault(false)
        return if (embyOk) ServerType.EMBY else fallback
    }

    companion object {
        /** 规范化服务器地址：移除首尾空白与末尾斜杠，并将 HTTP/HTTPS scheme 转为小写（Coil 3 Uri 区分大小写）。 */
        internal fun normalizeBaseUrl(url: String): String =
            url.trim().trimEnd('/').replace(Regex("^(?i)(https?)://")) {
                it.groupValues[1].lowercase() + "://"
            }

        /** 规范化线路地址：无 scheme 时自动补全 `http://`。 */
        internal fun normalizeRouteUrl(url: String): String {
            val cleaned = normalizeBaseUrl(url)
            if (cleaned.isBlank()) return ""
            return if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                cleaned
            } else {
                "http://$cleaned"
            }
        }

        private fun productType(publicInfoJson: String?): ServerType? {
            val lower = publicInfoJson?.lowercase().orEmpty()
            return when {
                "\"productname\":\"jellyfin" in lower.replace(" ", "") || "jellyfin" in lower -> ServerType.JELLYFIN
                "\"productname\":\"emby" in lower.replace(" ", "") || "emby" in lower -> ServerType.EMBY
                else -> null
            }
        }
    }

    suspend fun playSource(
        server: MediaServer,
        itemId: String,
        mediaSourceId: String? = null,
        externalSubtitles: List<ExternalSubtitle> = emptyList(),
    ): PlaySource = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).playSource(itemId, mediaSourceId = mediaSourceId, externalSubtitles = externalSubtitles)
        ServerType.EMBY -> EmbyClient(server, http).playSource(itemId, mediaSourceId = mediaSourceId, externalSubtitles = externalSubtitles)
    }

    /** 标记/取消已看（POST/DELETE /Users/{uid}/PlayedItems/{id}）。 */
    suspend fun setPlayed(server: MediaServer, itemId: String, played: Boolean): Boolean = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).setPlayed(itemId, played)
        ServerType.EMBY -> EmbyClient(server, http).setPlayed(itemId, played)
    }

    /** 上报开始播放。 */
    suspend fun reportPlaybackStart(server: MediaServer, itemId: String, mediaSourceId: String? = null, positionTicks: Long = 0L): Boolean = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).reportPlaybackStart(itemId, mediaSourceId, positionTicks)
        ServerType.EMBY -> EmbyClient(server, http).reportPlaybackStart(itemId, mediaSourceId, positionTicks)
    }

    /** 上报定时播放进度。 */
    suspend fun reportPlaybackProgress(server: MediaServer, itemId: String, mediaSourceId: String? = null, positionTicks: Long, isPaused: Boolean): Boolean = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).reportPlaybackProgress(itemId, mediaSourceId, positionTicks, isPaused)
        ServerType.EMBY -> EmbyClient(server, http).reportPlaybackProgress(itemId, mediaSourceId, positionTicks, isPaused)
    }

    /** 上报停止播放。 */
    suspend fun reportPlaybackStopped(server: MediaServer, itemId: String, mediaSourceId: String? = null, positionTicks: Long): Boolean = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http).reportPlaybackStopped(itemId, mediaSourceId, positionTicks)
        ServerType.EMBY -> EmbyClient(server, http).reportPlaybackStopped(itemId, mediaSourceId, positionTicks)
    }

    private fun ServerAccount.effectiveDefaultBaseUrl(): String =
        normalizeBaseUrl(defaultBaseUrl).ifBlank { normalizeBaseUrl(baseUrl) }

    private fun ServerAccount.toServer(): MediaServer {
        val cleanBase = normalizeBaseUrl(baseUrl)
        val serverDefaultAvatar = userId.takeIf { it.isNotBlank() }?.let { uid ->
            val pathPrefix = if (type == ServerType.EMBY) "$cleanBase/emby" else cleanBase
            val tagPart = avatarTag.takeIf { it.isNotBlank() }?.let { "&tag=$it" }.orEmpty()
            val tokPart = accessToken.takeIf { it.isNotBlank() }?.let { "&api_key=$it" }.orEmpty()
            "$pathPrefix/Users/$uid/Images/Primary?maxWidth=256&quality=85$tagPart$tokPart"
        }
        val avatarOverride = AccountAvatarPresets.decodeAvatarOverride(avatarOverrideJson)
        val effectiveAvatar = AccountAvatarPresets.resolveEffectiveAvatarUrl(
            serverAvatarUrl = serverDefaultAvatar,
            avatarOverride = avatarOverride,
            filesDir = filesDir,
        )
        val routes = AccountAvatarPresets.decodeRoutes(routesJson)
        return MediaServer(
            id = serverId,
            name = name,
            baseUrl = cleanBase,
            type = type,
            accessToken = accessToken,
            userId = userId,
            username = username.takeIf { it.isNotBlank() },
            avatarUrl = effectiveAvatar,
            defaultAvatarUrl = serverDefaultAvatar,
            avatarOverride = avatarOverride,
            routes = routes,
            selectedRouteUrl = selectedUrl,
            defaultBaseUrl = effectiveDefaultBaseUrl(),
        )
    }
}
