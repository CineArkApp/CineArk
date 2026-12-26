package app.cineark.tv.feature.server

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.matchesIdentity
import app.cineark.tv.core.auth.store.db.newAccountId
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
import app.cineark.tv.feature.server.MediaBrowserApiClient.Companion.applyMediaBrowserHeaders
import app.cineark.tv.feature.server.emby.EmbyClient
import app.cineark.tv.feature.server.jellyfin.JellyfinClient
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsEndpointMode
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsProbeResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
    private val deleteAccount: (suspend (String) -> Unit)? = null,
    private val syncStore: () -> app.cineark.tv.core.player.db.PlaybackSyncDao = { error("未配置播放进度存储") },
    private val deviceIdProvider: () -> String = { BuildConfig.EMBY_DEVICE_ID },
) {
    internal val progressSync by lazy { app.cineark.tv.feature.player.PlaybackProgressSync(this, syncStore) }
    internal val routeHealth by lazy { ServerRouteHealthTracker(clockMs) }

    data class ServerEndpointProbe(
        val type: ServerType,
        val resolvedBaseUrl: String,
        val definitive: Boolean = true,
    )
    private val http = http.withRequestBackoff(clockMs).newBuilder()
        .addNetworkInterceptor { chain ->
            val original = chain.call().request()
            val request = chain.request()
            if (original.url.encodedPath.endsWith("/PlaybackInfo", ignoreCase = true) &&
                !MediaBrowserApiClient.allowsOriginalMediaRequest(request.url)
            ) throw java.io.IOException("拒绝重定向到服务器转码地址")
            if (original.url != request.url &&
                (original.header("X-Emby-Token") != null || original.url.queryParameter("api_key") != null ||
                    original.header("Authorization") != null || original.header("X-Emby-Authorization") != null) &&
                !MediaBrowserApiClient.sameUrlHost(original.url.toString(), request.url.toString())
            ) throw java.io.IOException("拒绝跨来源转发媒体服务器鉴权")
            chain.proceed(request)
        }
        .build()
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
        if (serverId != null) removeByServerId(serverId)
    }

    suspend fun removeByServerId(serverId: String) {
        if (deleteAccount != null) deleteAccount.invoke(serverId) else dao.deleteByServerId(serverId)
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
        if (!dao.replaceExisting(existing, updated)) return null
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
        if (!dao.replaceExisting(existing, updated)) return null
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
        if (!dao.replaceExisting(existing, updated)) return null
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
        if (!dao.replaceExisting(existing, updated)) return null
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
        if (!dao.replaceExisting(existing, updated)) return null
        if (wasActive) invalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 验证候选线路地址的物理服务器身份（全程不携带账号令牌）。 */
    internal suspend fun verifyRouteIdentity(serverId: String, candidateUrl: String): RouteProbeResult {
        val existing = dao.byServerId(serverId)
            ?: return RouteProbeResult(
                url = normalizeRouteUrl(candidateUrl),
                reachable = false,
                errorMessage = "未找到账号记录",
            )
        return ServerRouteFailover.probeRouteIdentity(
            http = http,
            rawUrl = candidateUrl,
            expectedType = existing.type,
            expectedPhysicalServerId = existing.physicalServerId.ifBlank { null },
            deviceId = deviceIdProvider(),
        )
    }

    /** 自动探测并切换到已验证物理服务器身份的健康备用线路（内网优先、低延迟优先）。 */
    internal suspend fun tryFailoverRoute(
        server: MediaServer,
        failedUrl: String = server.baseUrl,
    ): MediaServer? {
        val expectedPid = server.physicalServerId.ifBlank {
            dao.byServerId(server.id)?.physicalServerId.orEmpty()
        }
        val healthy = ServerRouteFailover.findHealthyBackupRoute(
            server = server,
            failedUrl = failedUrl,
            expectedPhysicalServerId = expectedPid.ifBlank { null },
            http = http,
            tracker = routeHealth,
            deviceId = deviceIdProvider(),
        ) ?: return null
        val defaultNorm = normalizeRouteUrl(server.defaultBaseUrl)
        val targetRouteUrl = if (healthy.url.equals(defaultNorm, ignoreCase = true)) null else healthy.url
        return selectServerRoute(server.id, targetRouteUrl)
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
        if (!dao.replaceExisting(existing, updated)) return null
        if (wasActive) invalidateServerCache(serverId)
        return updated.toServer()
    }

    /** 置顶账号（更新 lastUsed 使其在谁在看列表中排首位）。 */
    suspend fun promoteToTop(serverId: String) {
        val existing = dao.byServerId(serverId) ?: return
        dao.touch(existing.id, System.currentTimeMillis())
    }

    private fun client(server: MediaServer): MediaBrowserApiClient {
        val deviceId = deviceIdProvider()
        return when (server.type) {
            ServerType.JELLYFIN -> JellyfinClient(server, http, deviceId)
            ServerType.EMBY -> EmbyClient(server, http, deviceId)
        }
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

    /**
     * 登录：按类型分发到 Jellyfin / Emby 客户端，并持久化重定向落地后的真实服务器地址。
     * 当 [allowTypeFallback] 为 true（自动探测无明确结论）且首选协议因 403/404/405 路径不匹配失败时，
     * 自动双向兜底另一种协议端点（`/Users/AuthenticateByName` ↔ `/emby/Users/AuthenticateByName`）。
     */
    suspend fun login(
        server: MediaServer,
        username: String,
        password: String,
        allowTypeFallback: Boolean = false,
    ): MediaServer {
        val deviceId = deviceIdProvider()
        val initialCleanUrl = normalizeRouteUrl(server.baseUrl)
        val normalizedServer = server.copy(baseUrl = initialCleanUrl)

        var effectiveType = server.type
        var physicalId = ""
        suspend fun authenticateAs(type: ServerType, allowUnprefixedEmbyFallback: Boolean): Triple<String, String, String> =
            when (type) {
                ServerType.JELLYFIN -> {
                    val r = JellyfinClient(normalizedServer.copy(type = ServerType.JELLYFIN), http, deviceId)
                        .authenticate(username, password)
                    physicalId = r.serverId.trim()
                    Triple(r.userId, r.accessToken, r.resolvedBaseUrl.ifBlank { initialCleanUrl })
                }
                ServerType.EMBY -> {
                    val r = EmbyClient(normalizedServer.copy(type = ServerType.EMBY), http, deviceId)
                        .authenticateWithResolvedBase(
                            username = username,
                            password = password,
                            allowUnprefixedFallback = allowUnprefixedEmbyFallback,
                        )
                    physicalId = r.serverId.trim()
                    Triple(r.userId, r.accessToken, r.resolvedBaseUrl.ifBlank { initialCleanUrl })
                }
            }

        val (uid, tok, resolvedBaseRaw) = try {
            authenticateAs(effectiveType, allowUnprefixedEmbyFallback = true)
        } catch (primaryError: IllegalStateException) {
            if (!allowTypeFallback || !isEndpointMismatchAuthError(primaryError.message)) {
                throw primaryError
            }
            val alternateType = if (effectiveType == ServerType.JELLYFIN) ServerType.EMBY else ServerType.JELLYFIN
            try {
                // 若首选 Jellyfin 已打过 /Users/AuthenticateByName，回退 Emby 时仅尝试 /emby 前缀，避免重复提交密码。
                authenticateAs(alternateType, allowUnprefixedEmbyFallback = false).also {
                    effectiveType = alternateType
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                throw primaryError
            }
        }
        val cleanUser = username.trim()
        // 局域网发现的物理服务器 ID 可能相同，不允许用另一个用户覆盖已有账号和缓存。
        val cleanUrl = normalizeRouteUrl(resolvedBaseRaw)
        require(uid.isNotBlank() && tok.isNotBlank()) { "服务器未返回有效的用户或令牌" }
        val updated = dao.saveLogin { rows ->
            val incoming = ServerAccount(
                serverId = newAccountId(), userId = uid, name = server.name,
                baseUrl = cleanUrl, defaultBaseUrl = cleanUrl, accessToken = tok, type = effectiveType,
                username = cleanUser, physicalServerId = physicalId,
            )
            val local = rows.firstOrNull { it.serverId == server.id }
            fun matches(row: ServerAccount): Boolean =
                row.matchesIdentity(incoming) ||
                    row.matchesIdentity(incoming.copy(defaultBaseUrl = initialCleanUrl)) ||
                    (row.type == effectiveType && row.userId == uid && row.physicalServerId.isBlank() &&
                        physicalId.isNotBlank() && row.serverId == physicalId)
            val sameAccount = local?.takeIf { matches(it) } ?: rows.singleOrNull { matches(it) }
                ?: local?.takeIf { it.userId.isBlank() && it.baseUrl.trimEnd('/') == initialCleanUrl }
            val nextDefaultUrl = when {
                sameAccount == null || sameAccount.selectedUrl == null -> cleanUrl
                else -> sameAccount.effectiveDefaultBaseUrl()
            }
            val nextSelectedUrl = when {
                sameAccount?.selectedUrl == null -> null
                cleanUrl.equals(nextDefaultUrl, ignoreCase = true) -> null
                else -> cleanUrl
            }
            (sameAccount ?: incoming).copy(
                baseUrl = cleanUrl,
                defaultBaseUrl = nextDefaultUrl,
                selectedUrl = nextSelectedUrl,
                type = effectiveType,
                userId = uid,
                accessToken = tok,
                physicalServerId = physicalId.ifBlank { sameAccount?.physicalServerId.orEmpty() },
                username = cleanUser.ifBlank { sameAccount?.username.orEmpty() },
                lastUsed = System.currentTimeMillis(),
            )
        }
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
                        val probe = JellyfinClient(server, http, deviceIdProvider()).mediaSegmentsWithProbe(itemId, durationMs, mode)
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
    suspend fun detectServerType(baseUrl: String, fallback: ServerType = ServerType.JELLYFIN): ServerType =
        resolveServerEndpoint(baseUrl, fallback).type

    /**
     * 登录前自动探测协议（公网无协议域名优先试 HTTPS 再回退 HTTP）、跟随重定向提取真实落地 baseUrl，
     * 并识别服务器类型（Emby vs Jellyfin），避免 POST 301/302 变 GET 或跨主机丢鉴权头。
     */
    suspend fun resolveServerEndpoint(
        baseUrl: String,
        fallback: ServerType = ServerType.JELLYFIN,
    ): ServerEndpointProbe {
        val urlHintsEmby = MediaBrowserApiClient.hasExplicitEmbySuffix(baseUrl)
        val effectiveFallback = if (urlHintsEmby) ServerType.EMBY else fallback
        val candidates = probeBaseUrlCandidates(baseUrl)
        if (candidates.isEmpty()) return ServerEndpointProbe(effectiveFallback, normalizeRouteUrl(baseUrl), definitive = false)
        val deviceId = deviceIdProvider()
        // 探测请求独立于主 RequestBackoff，避免探测 5xx/超时阻塞 /emby 二次探测或登录后首页加载。
        val probeHttp = http.newBuilder()
            .apply { interceptors().removeAll { it is RequestBackoff } }
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        for (candidate in candidates) {
            val pubReq = Request.Builder()
                .url("$candidate/System/Info/Public")
                .applyMediaBrowserHeaders(deviceId = deviceId, token = null, includeStandardAuthorization = false)
                .build()
            var pubResponded = false
            var pubFinalBase: String? = null
            var pubRedirectedToEmby = false
            val pubBody = try {
                probeHttp.execute(pubReq) { resp ->
                    pubResponded = true
                    val finalUrlStr = resp.request.url.toString()
                    val rawBody = if (resp.isSuccessful) resp.body?.string() else null
                    val validJsonBody = rawBody?.takeIf { isLikelyPublicInfoJson(it, resp.header("Content-Type")) }
                    pubRedirectedToEmby = validJsonBody != null &&
                        resp.request.url.encodedPath.endsWith("/emby/System/Info/Public", ignoreCase = true)
                    pubFinalBase = MediaBrowserApiClient.extractBaseUrlFromEndpoint(
                        finalUrlStr,
                        PUBLIC_INFO_SUFFIXES,
                    )
                    validJsonBody
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val effectiveBase = pubFinalBase ?: candidate
            productType(pubBody)?.let { return ServerEndpointProbe(it, effectiveBase, definitive = true) }
            if (pubRedirectedToEmby) {
                return ServerEndpointProbe(ServerType.EMBY, effectiveBase, definitive = true)
            }
            // 主机在传输层不可达时：若还有下一个候选协议（如 https -> http 回退），继续尝试，否则立即短路。
            if (!pubResponded) continue

            val embyReq = Request.Builder()
                .url("$effectiveBase/emby/System/Info/Public")
                .applyMediaBrowserHeaders(deviceId = deviceId, token = null, includeStandardAuthorization = false)
                .build()
            var embyFinalBase: String? = null
            val embyOk = try {
                probeHttp.execute(embyReq) { resp ->
                    embyFinalBase = MediaBrowserApiClient.extractBaseUrlFromEndpoint(
                        resp.request.url.toString(),
                        PUBLIC_INFO_SUFFIXES,
                    )
                    resp.isSuccessful && isLikelyPublicInfoJson(resp.body?.string().orEmpty(), resp.header("Content-Type"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            val resolvedBase = embyFinalBase ?: effectiveBase
            return if (embyOk) {
                ServerEndpointProbe(ServerType.EMBY, resolvedBase, definitive = true)
            } else {
                ServerEndpointProbe(effectiveFallback, resolvedBase, definitive = false)
            }
        }
        return ServerEndpointProbe(effectiveFallback, normalizeRouteUrl(baseUrl), definitive = false)
    }

    companion object {
        private val PUBLIC_INFO_SUFFIXES = listOf("/emby/System/Info/Public", "/System/Info/Public")
        private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val ENDPOINT_MISMATCH_STATUS_REGEX = Regex("^(?:Emby 认证失败 HTTP |认证失败 )(403|404|405)(?:\\b|$)")

        internal fun isEndpointMismatchAuthError(message: String?): Boolean =
            !message.isNullOrBlank() && ENDPOINT_MISMATCH_STATUS_REGEX.containsMatchIn(message)

        /** 规范化服务器地址：剥离尾部的 `/web`、`/web/index.html` 与 `/emby` 路径并小写化 scheme。 */
        internal fun normalizeBaseUrl(url: String): String =
            MediaBrowserApiClient.normalizeScheme(url)

        /** 规范化线路地址：无 scheme 时按主机/端口特征自动补全 `https://` 或 `http://`。 */
        internal fun normalizeRouteUrl(url: String): String {
            val cleaned = normalizeBaseUrl(url)
            if (cleaned.isBlank()) return ""
            return if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                cleaned
            } else if (shouldPreferHttps(cleaned)) {
                "https://$cleaned"
            } else {
                "http://$cleaned"
            }
        }

        /** 生成登录前探测候选地址：无 scheme 的公网域名（或 443/8920/8443 端口）优先试 https 再回退 http。 */
        internal fun probeBaseUrlCandidates(rawUrl: String): List<String> {
            val cleaned = normalizeBaseUrl(rawUrl)
            if (cleaned.isBlank()) return emptyList()
            if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                return listOf(cleaned)
            }
            return if (shouldPreferHttps(cleaned) || extractExplicitPort(cleaned) == 8443) {
                listOf("https://$cleaned", "http://$cleaned")
            } else {
                listOf("http://$cleaned")
            }
        }

        internal fun extractExplicitPort(hostPortAndPath: String): Int? {
            val authority = hostPortAndPath.substringBefore('/').substringBefore('?').trim()
            if (authority.isEmpty()) return null
            return if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close > 0 && close + 1 < authority.length && authority[close + 1] == ':') {
                    authority.substring(close + 2).toIntOrNull()
                } else {
                    null
                }
            } else {
                val colon = authority.lastIndexOf(':')
                if (colon > 0 && authority.indexOf(':') == colon) {
                    authority.substring(colon + 1).toIntOrNull()
                } else {
                    null
                }
            }
        }

        internal fun shouldPreferHttps(hostPortAndPath: String): Boolean {
            val authority = hostPortAndPath.substringBefore('/').substringBefore('?').trim()
            if (authority.isEmpty()) return false
            val hostRaw = if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close > 0) authority.substring(1, close) else authority
            } else {
                val colon = authority.lastIndexOf(':')
                if (colon > 0 && authority.indexOf(':') == colon) authority.substring(0, colon) else authority
            }
            val port = extractExplicitPort(hostPortAndPath)
            if (port == 443 || port == 8920) return true
            if (port != null) return false
            val host = hostRaw.lowercase()
            if (host == "localhost" || host == "::1" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal")) {
                return false
            }
            if (IPV4_REGEX.matches(host) || ':' in host) return false
            return '.' in host
        }

        private fun isLikelyPublicInfoJson(rawBody: String, contentType: String?): Boolean {
            val lowerType = contentType?.lowercase().orEmpty()
            if ("text/html" in lowerType || "application/xhtml" in lowerType) return false
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("{") || !trimmed.endsWith("}")) return false
            return runCatching { Json.parseToJsonElement(trimmed) is JsonObject }.getOrDefault(false)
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

    internal suspend fun freshPlaybackState(server: MediaServer, itemId: String): LibraryItem? =
        client(server).itemDetail(itemId)

    internal suspend fun account(id: String): MediaServer? = dao.byServerId(id)?.toServer()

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
            physicalServerId = physicalServerId,
        )
    }
}
