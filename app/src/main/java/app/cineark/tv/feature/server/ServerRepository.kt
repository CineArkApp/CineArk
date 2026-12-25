package app.cineark.tv.feature.server

import app.cineark.tv.BuildConfig

import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CoalescingTtlCache
import app.cineark.tv.core.data.cache.TimedValue
import app.cineark.tv.core.data.net.RequestBackoff
import app.cineark.tv.core.data.net.credentialFingerprint
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.core.data.net.withRequestBackoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.server.emby.EmbyClient
import app.cineark.tv.feature.server.jellyfin.JellyfinClient
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsEndpointMode
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsProbeResult
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * 服务器仓库：账号持久化、Jellyfin / Emby 客户端分发与只读接口短周期缓存/并发请求合并。
 */
class ServerRepository(
    private val dao: ServerAccountDao,
    http: OkHttpClient = OkHttpClient(),
    private val filesDir: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val http = http.withRequestBackoff(clockMs)
    private data class NullableItem(val item: LibraryItem?)

    // 分页、搜索与继续观看随服务端状态变化，只复用正在进行的读取。
    private val pageLoads = CoalescingTtlCache.inFlightOnly<LibraryPage>()
    private val listLoads = CoalescingTtlCache.inFlightOnly<List<LibraryItem>>()

    private val itemDetailCache = CoalescingTtlCache<NullableItem>(
        maxEntries = 128,
        ttlMs = CachePolicy.SERVER_ITEM_DETAIL_TTL_MS,
        clockMs = clockMs,
    )
    private val seasonsCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_SEASONS_TTL_MS,
        clockMs = clockMs,
    )
    private val episodesCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_EPISODES_TTL_MS,
        clockMs = clockMs,
    )
    private val userViewsCache = CoalescingTtlCache<List<MediaLibraryView>>(
        maxEntries = 32,
        ttlMs = CachePolicy.SERVER_VIEWS_TTL_MS,
        clockMs = clockMs,
    )
    private val favoritesCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 16,
        ttlMs = CachePolicy.SERVER_FAVORITES_TTL_MS,
        clockMs = clockMs,
    )
    private val similarCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_SIMILAR_TTL_MS,
        clockMs = clockMs,
    )
    private val localTrailersCache = CoalescingTtlCache<List<LibraryItem>>(
        maxEntries = 64,
        ttlMs = CachePolicy.SERVER_LOCAL_TRAILERS_TTL_MS,
        clockMs = clockMs,
    )
    private val mediaSegmentsCache = CoalescingTtlCache<MediaSegmentsProbeResult>(
        maxEntries = 128,
        ttlMs = CachePolicy.SERVER_MEDIA_SEGMENTS_TTL_MS,
        clockMs = clockMs,
    )
    private val jellyfinSegmentsModeCache = BoundedLruMap<String, TimedValue<MediaSegmentsEndpointMode>>(32)

    private val revisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    internal val libraryRevisions = revisions.asStateFlow()

    private fun bumpLibraryRevision(serverId: String) {
        revisions.update { it + (serverId to ((it[serverId] ?: 0L) + 1L)) }
    }

    private fun serverScopeKey(server: MediaServer): String =
        "${server.id}|${server.type}|${server.userId.orEmpty()}|${normalizeBaseUrl(server.baseUrl)}|${server.accessToken.orEmpty().credentialFingerprint()}"

    /** 清理指定服务器的全部内存缓存（线路变更、账号重登/删除时调用）。 */
    fun invalidateServerCache(serverId: String) {
        val prefix = "$serverId|"
        pageLoads.invalidateIf { it.startsWith(prefix) }
        listLoads.invalidateIf { it.startsWith(prefix) }
        itemDetailCache.invalidateIf { it.startsWith(prefix) }
        seasonsCache.invalidateIf { it.startsWith(prefix) }
        episodesCache.invalidateIf { it.startsWith(prefix) }
        userViewsCache.invalidateIf { it.startsWith(prefix) }
        favoritesCache.invalidateIf { it.startsWith(prefix) }
        similarCache.invalidateIf { it.startsWith(prefix) }
        localTrailersCache.invalidateIf { it.startsWith(prefix) }
        mediaSegmentsCache.invalidateIf { it.startsWith(prefix) }
        jellyfinSegmentsModeCache.removeIf { it.startsWith(prefix) }
        bumpLibraryRevision(serverId)
    }

    /** 清空所有只读内存缓存（响应「清除本地缓存」）。 */
    fun clearMemoryCache() {
        pageLoads.clear()
        listLoads.clear()
        itemDetailCache.clear()
        seasonsCache.clear()
        episodesCache.clear()
        userViewsCache.clear()
        favoritesCache.clear()
        similarCache.clear()
        localTrailersCache.clear()
        mediaSegmentsCache.clear()
        jellyfinSegmentsModeCache.clear()
    }

    private fun invalidatePlaybackAndItemState(server: MediaServer, itemId: String) {
        val scope = serverScopeKey(server)
        pageLoads.invalidateIf { it.startsWith("$scope|") }
        listLoads.invalidateIf { it.startsWith("$scope|") }
        itemDetailCache.invalidate("$scope|$itemId")
        episodesCache.invalidateIf { it.startsWith("$scope|") }
        favoritesCache.invalidateIf { it.startsWith("$scope|") }
        seasonsCache.invalidateIf { it.startsWith("$scope|") }
        bumpLibraryRevision(server.id)
    }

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

    suspend fun remove(id: Long) {
        val serverId = dao.all().firstOrNull { it.id == id }?.serverId
        dao.delete(id)
        if (serverId != null) invalidateServerCache(serverId)
    }

    suspend fun removeByServerId(serverId: String) {
        dao.deleteByServerId(serverId)
        invalidateServerCache(serverId)
    }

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
        invalidateServerCache(serverId)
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
        if (select) invalidateServerCache(serverId)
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
        invalidateServerCache(serverId)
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
        if (wasActive) invalidateServerCache(serverId)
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
        if (wasActive) invalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 置顶账号（更新 lastUsed 使其在谁在看列表中排首位）。 */
    suspend fun promoteToTop(serverId: String) {
        val existing = dao.byServerId(serverId) ?: return
        dao.touch(existing.id, System.currentTimeMillis())
    }

    private fun client(server: MediaServer): MediaBrowserApiClient = when (server.type) {
        ServerType.JELLYFIN -> JellyfinClient(server, http)
        ServerType.EMBY -> EmbyClient(server, http)
    }

    /** 收藏列表（短周期缓存 + 并发合并，收藏变更后自动失效）。 */
    suspend fun favorites(server: MediaServer, limit: Int = 100, forceRefresh: Boolean = false): List<LibraryItem> =
        favoritesCache.getOrLoad(
            key = "${serverScopeKey(server)}|$limit",
            forceRefresh = forceRefresh,
            shouldCache = { true },
        ) {
            client(server).favorites(limit)
        }

    /** 标记/取消收藏。 */
    suspend fun setFavorite(server: MediaServer, itemId: String, favorite: Boolean): Boolean =
        client(server).setFavorite(itemId, favorite).also { ok ->
            if (ok) invalidatePlaybackAndItemState(server, itemId)
        }

    /** 剧集的季列表（短周期缓存 + 并发合并）。 */
    suspend fun seasons(
        server: MediaServer,
        seriesId: String,
        forPlaybackSetup: Boolean = false,
    ): List<LibraryItem> =
        seasonsCache.getOrLoad(
            key = "${serverScopeKey(server)}|$seriesId",
        ) {
            client(server).seasons(seriesId, forPlaybackSetup = forPlaybackSetup)
        }

    /** 某季的集列表（支持传 seriesId 走官方 /Shows/{seriesId}/Episodes；短周期缓存 + 并发合并）。 */
    suspend fun episodes(
        server: MediaServer,
        seasonId: String,
        seriesId: String? = null,
        forPlaybackSetup: Boolean = false,
    ): List<LibraryItem> =
        episodesCache.getOrLoad(
            key = "${serverScopeKey(server)}|${seriesId.orEmpty()}|$seasonId",
        ) {
            client(server).episodes(seasonId, seriesId, forPlaybackSetup = forPlaybackSetup)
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
        // 局域网发现的物理服务器 ID 可能相同，不允许用另一个用户覆盖已有账号和缓存。
        val cleanUrl = normalizeRouteUrl(server.baseUrl)
        val sameAccount = account?.takeIf { it.userId.isBlank() || it.userId == cred.first }
            ?: dao.all().firstOrNull {
                it.type == server.type && it.userId == cred.first &&
                    it.effectiveDefaultBaseUrl() == cleanUrl
            }
        val nextDefaultUrl = when {
            sameAccount == null || sameAccount.selectedUrl == null -> cleanUrl
            else -> sameAccount.effectiveDefaultBaseUrl()
        }
        val nextSelectedUrl = when {
            sameAccount?.selectedUrl == null -> null
            cleanUrl.equals(nextDefaultUrl, ignoreCase = true) -> null
            else -> cleanUrl
        }
        val updated = (sameAccount ?: ServerAccount(
            serverId = if (account == null) server.id else "srv-" + java.util.UUID.randomUUID(),
            userId = cred.first, name = server.name,
            baseUrl = cleanUrl, defaultBaseUrl = cleanUrl, accessToken = cred.second, type = server.type,
            username = cleanUser,
        )).copy(
            baseUrl = cleanUrl,
            defaultBaseUrl = nextDefaultUrl,
            selectedUrl = nextSelectedUrl,
            type = server.type,
            userId = cred.first,
            accessToken = cred.second,
            username = cleanUser.ifBlank { sameAccount?.username.orEmpty() },
            lastUsed = System.currentTimeMillis(),
        )
        dao.upsert(updated)
        invalidateServerCache(updated.serverId)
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
        browsePage(
            server = server,
            parentId = parentId,
            types = types,
            start = start,
            limit = limit,
            includeHeroFields = includeHeroFields,
        ).items

    /** 查询服务器本地预告片列表（含空结果短周期负缓存 + 并发合并）。 */
    suspend fun localTrailers(server: MediaServer, itemId: String): List<LibraryItem> =
        localTrailersCache.getOrLoad(
            key = "${serverScopeKey(server)}|$itemId",
            shouldCache = { true },
        ) {
            client(server).localTrailers(itemId)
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
        includeHeroFields: Boolean = false,
    ): LibraryPage {
        val options = listOf(parentId, sortBy, sortOrder, filters).joinToString("|") { "${it?.length}:$it" }
        val key = "${serverScopeKey(server)}|$start|$limit|$types|$collapseBoxSetItems|$includeHeroFields|$options"
        return pageLoads.getOrLoad(key) {
            client(server).browseLibraryPage(
                parentId = parentId,
                types = types,
                startIndex = start,
                limit = limit,
                sortBy = sortBy,
                sortOrder = sortOrder,
                collapseBoxSetItems = collapseBoxSetItems,
                filters = filters,
                includeHeroFields = includeHeroFields,
            )
        }
    }

    /** 按需拉取单条完整详情（含 Overview/OfficialRating/Studios/People/MediaSources/Chapters；短周期缓存 + 并发合并）。 */
    suspend fun itemDetail(
        server: MediaServer,
        itemId: String,
        forPlaybackSetup: Boolean = false,
    ): LibraryItem? =
        itemDetailCache.getOrLoad(
            key = "${serverScopeKey(server)}|$itemId",
            shouldCache = { it.item != null },
        ) {
            NullableItem(client(server).itemDetail(itemId, forPlaybackSetup = forPlaybackSetup))
        }.item

    private fun currentJellyfinSegmentsMode(scope: String): MediaSegmentsEndpointMode {
        val hit = jellyfinSegmentsModeCache[scope] ?: return MediaSegmentsEndpointMode.UNKNOWN
        val age = clockMs() - hit.storedAtMs
        return if (age in 0L until CachePolicy.SERVER_CAPABILITY_NEGATIVE_TTL_MS) {
            hit.value
        } else {
            jellyfinSegmentsModeCache.remove(scope)
            MediaSegmentsEndpointMode.UNKNOWN
        }
    }

    /** 拉取服务端原生片头片尾片段（Jellyfin 10.10+ MediaSegments 或插件兜底；按服能力负缓存避免每集重复 404）。 */
    suspend fun mediaSegments(server: MediaServer, itemId: String, durationMs: Long = 0L): List<IntroSegment> = when (server.type) {
        ServerType.JELLYFIN -> {
            val scope = serverScopeKey(server)
            val cachedMode = currentJellyfinSegmentsMode(scope)
            if (cachedMode == MediaSegmentsEndpointMode.UNSUPPORTED) {
                emptyList()
            } else {
                mediaSegmentsCache.getOrLoad(
                    key = "$scope|$itemId|$durationMs",
                    shouldCache = { it.authoritative },
                ) { isStale ->
                    val mode = currentJellyfinSegmentsMode(scope)
                    if (mode == MediaSegmentsEndpointMode.UNSUPPORTED) {
                        MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.UNSUPPORTED, authoritative = false)
                    } else {
                        val probe = JellyfinClient(server, http).mediaSegmentsWithProbe(itemId, durationMs, mode)
                        if (!isStale() && probe.authoritative && probe.mode != MediaSegmentsEndpointMode.UNKNOWN) {
                            jellyfinSegmentsModeCache[scope] = TimedValue(probe.mode, clockMs())
                        }
                        probe
                    }
                }.segments
            }
        }
        ServerType.EMBY -> emptyList()
    }

    /** 从服务器同步真实用户名、服务器名与头像 tag 并写回 auth.db（修复「谁在看」显示）。 */
    suspend fun syncAccountProfile(server: MediaServer): MediaServer? {
        val remote = client(server).fetchAccountProfile() ?: return null
        return dao.mergeProfile(server.id) { current ->
            if (current.userId != server.userId || current.accessToken != server.accessToken ||
                current.type != server.type || normalizeBaseUrl(current.baseUrl) != normalizeBaseUrl(server.baseUrl)
            ) return@mergeProfile null
            val useRemoteName = current.name.isBlank() || current.name.startsWith("http://", ignoreCase = true) ||
                current.name.startsWith("https://", ignoreCase = true)
            ServerProfileUpdate(
                id = current.id,
                name = remote.serverName?.takeIf { useRemoteName && it.isNotBlank() } ?: current.name,
                username = remote.username?.takeIf { current.username.isBlank() && it.isNotBlank() } ?: current.username,
                avatarTag = remote.avatarTag?.takeIf { it.isNotBlank() } ?: current.avatarTag,
            )
        }?.toServer()
    }

    /** 专用继续观看列表（/Users/{uid}/Items/Resume）。 */
    suspend fun resumeItems(server: MediaServer, limit: Int = 20): List<LibraryItem> =
        listLoads.getOrLoad("${serverScopeKey(server)}|resume|$limit") {
            client(server).resumeItems(limit)
        }

    /** 用户媒体库分类视图（/Users/{uid}/Views；短周期缓存 + 并发合并）。 */
    suspend fun userViews(server: MediaServer, forceRefresh: Boolean = false): List<MediaLibraryView> =
        userViewsCache.getOrLoad(
            key = serverScopeKey(server),
            forceRefresh = forceRefresh,
        ) {
            client(server).userViews()
        }

    /** 媒体库最新入库条目（优先 /Items/Latest，空结果回退按 ParentId 拉库）。 */
    suspend fun latestItems(
        server: MediaServer,
        parentId: String? = null,
        limit: Int = 14,
        fallbackTypes: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
    ): List<LibraryItem> {
        return listLoads.getOrLoad("${serverScopeKey(server)}|latest|$limit|$fallbackTypes|${parentId.orEmpty()}") {
            client(server).latestItems(parentId, limit).ifEmpty {
                browse(server, parentId = parentId, limit = limit, types = fallbackTypes)
            }
        }
    }

    /** 相似影视推荐（/Items/{id}/Similar；短周期缓存 + 并发合并）。 */
    suspend fun similarItems(server: MediaServer, itemId: String, limit: Int = 12): List<LibraryItem> =
        similarCache.getOrLoad(
            key = "${serverScopeKey(server)}|direct|$itemId|$limit",
        ) {
            client(server).similarItems(itemId, limit)
        }

    /** 按类型或高分/最近入库查询推荐候选（兜底相似推荐）。 */
    suspend fun itemsByGenres(
        server: MediaServer,
        genres: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        excludeItemIds: Set<String> = emptySet(),
        limit: Int = 12,
    ): List<LibraryItem> =
        client(server).itemsByGenres(genres, types, excludeItemIds, limit)

    /** 三级相似推荐：/Similar → 同类型高分/最近入库 → 全类型(电影/剧集)高分/最近入库。 */
    suspend fun similarItemsWithFallback(
        server: MediaServer,
        itemId: String,
        genres: List<String> = emptyList(),
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        excludeIds: Set<String> = setOfNotNull(itemId.takeIf { it.isNotBlank() }),
        limit: Int = 12,
    ): List<LibraryItem> {
        val cleanGenres = genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val key = "${serverScopeKey(server)}|fallback|$itemId|$cleanGenres|$types|${excludeIds.sorted()}|$limit"
        return try {
            similarCache.getOrLoad(key) {
                if (itemId.isNotBlank()) {
                    val direct = similarItems(server, itemId, limit).filterNot { it.id in excludeIds }.distinctBy { it.id }
                    if (direct.isNotEmpty()) return@getOrLoad direct.take(limit)
                }
                if (cleanGenres.isNotEmpty()) {
                    val genre = itemsByGenres(server, cleanGenres, types, excludeIds, limit)
                    if (genre.isNotEmpty()) return@getOrLoad genre
                }
                val top = itemsByGenres(server, emptyList(), types, excludeIds, limit)
                val broadTypes = listOf(ItemType.MOVIE, ItemType.SERIES)
                if (top.isNotEmpty() || types == broadTypes) top
                else itemsByGenres(server, emptyList(), broadTypes, excludeIds, limit)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // 异常须在缓存加载器外处理，且不得继续发起降级请求。
            emptyList()
        }
    }

    /** 媒体库站内搜索（/Users/{uid}/Items?SearchTerm=...）。 */
    suspend fun search(server: MediaServer, query: String, limit: Int = 30): List<LibraryItem> =
        listLoads.getOrLoad("${serverScopeKey(server)}|search|$limit|${query.trim()}") {
            client(server).searchItems(query, limit)
        }

    /** 按外部 ProviderIds（AnyProviderIdEquals）跨服务器匹配同源电影/剧集。 */
    suspend fun itemsByProviderIds(
        server: MediaServer,
        providerIds: List<String>,
        types: List<ItemType> = listOf(ItemType.MOVIE, ItemType.SERIES),
        limit: Int = 20,
    ): List<LibraryItem> =
        client(server).itemsByProviderIds(providerIds, types, limit)

    /** 按人物名解析人物条目 ID。 */
    suspend fun findPersonId(server: MediaServer, personName: String): String? =
        client(server).findPersonId(personName)

    /** 查询人物详情（简介/出生日期/出生地）。 */
    suspend fun personInfo(server: MediaServer, personId: String): PersonServerInfo? =
        client(server).personInfo(personId)

    /** 查询演职员关联影视作品与单集（PersonIds）。 */
    suspend fun personItems(
        server: MediaServer,
        personId: String?,
        personName: String,
        limit: Int = 80,
    ): List<LibraryItem> =
        client(server).personItems(personId, personName, limit)

    /** 自动探测服务器类型（Emby vs Jellyfin），免去手动选型错配。 */
    suspend fun detectServerType(baseUrl: String, fallback: ServerType = ServerType.JELLYFIN): ServerType {
        val clean = normalizeRouteUrl(baseUrl)
        if (clean.isBlank()) return fallback
        // 探测请求独立于主 RequestBackoff，避免探测 5xx/超时阻塞 /emby 二次探测或登录后首页加载。
        val probeHttp = http.newBuilder()
            .apply { interceptors().removeAll { it is RequestBackoff } }
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val pubReq = Request.Builder().url("$clean/System/Info/Public").header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()
        var pubResponded = false
        val pubBody = try {
            probeHttp.execute(pubReq) {
                pubResponded = true
                if (it.isSuccessful) it.body?.string() else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        productType(pubBody)?.let { return it }
        // 主机在传输层就不可达时不再重复探测 /emby 路径，避免登录前连续超时卡顿。
        if (!pubResponded) return fallback
        val embyReq = Request.Builder().url("$clean/emby/System/Info/Public").header("User-Agent", "CineArk/${BuildConfig.VERSION_NAME}").build()
        val embyOk = try {
            probeHttp.execute(embyReq) { it.isSuccessful }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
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
        forPlaybackSetup: Boolean = true,
    ): PlaySource =
        client(server).playSource(
            itemId,
            mediaSourceId = mediaSourceId,
            externalSubtitles = externalSubtitles,
            forPlaybackSetup = forPlaybackSetup,
        )

    /** 标记/取消已看（POST/DELETE /Users/{uid}/PlayedItems/{id}）。 */
    suspend fun setPlayed(server: MediaServer, itemId: String, played: Boolean): Boolean =
        client(server).setPlayed(itemId, played).also { ok ->
            if (ok) invalidatePlaybackAndItemState(server, itemId)
        }

    /** 上报开始播放。 */
    suspend fun reportPlaybackStart(
        server: MediaServer,
        itemId: String,
        mediaSourceId: String? = null,
        positionTicks: Long = 0L,
        playSessionId: String? = null,
    ): Boolean = client(server).reportPlaybackStart(itemId, mediaSourceId, positionTicks, playSessionId)

    /** 上报定时播放进度。 */
    suspend fun reportPlaybackProgress(
        server: MediaServer,
        itemId: String,
        mediaSourceId: String? = null,
        positionTicks: Long,
        isPaused: Boolean,
        playSessionId: String? = null,
    ): Boolean = client(server).reportPlaybackProgress(itemId, mediaSourceId, positionTicks, isPaused, playSessionId)

    /** 上报停止播放。 */
    suspend fun reportPlaybackStopped(
        server: MediaServer,
        itemId: String,
        mediaSourceId: String? = null,
        positionTicks: Long,
        playSessionId: String? = null,
    ): Boolean = client(server).reportPlaybackStopped(itemId, mediaSourceId, positionTicks, playSessionId).also {
        invalidatePlaybackAndItemState(server, itemId)
    }

    private fun ServerAccount.effectiveDefaultBaseUrl(): String =
        normalizeBaseUrl(defaultBaseUrl).ifBlank { normalizeBaseUrl(baseUrl) }

    private fun ServerAccount.toServer(): MediaServer {
        val cleanBase = normalizeBaseUrl(baseUrl)
        val serverDefaultAvatar = userId.takeIf { it.isNotBlank() }?.let { uid ->
            val pathPrefix = if (type == ServerType.EMBY) "$cleanBase/emby" else cleanBase
            val tagPart = avatarTag.takeIf { it.isNotBlank() }?.let { "&tag=${java.net.URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
            val tokPart = if (type == ServerType.EMBY) {
                accessToken.takeIf { it.isNotBlank() }?.let { "&api_key=${java.net.URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
            } else {
                ""
            }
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
