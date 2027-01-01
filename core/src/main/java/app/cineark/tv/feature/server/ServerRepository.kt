package app.cineark.tv.feature.server

import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.TimedValue
import app.cineark.tv.core.data.net.withRequestBackoff
import app.cineark.tv.feature.server.emby.EmbyClient
import app.cineark.tv.feature.server.jellyfin.JellyfinClient
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsEndpointMode
import app.cineark.tv.feature.server.jellyfin.MediaSegmentsProbeResult
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import java.io.File

/**
 * 服务器仓库门面：协调 [ServerAccountRouteStore]、[ServerAuthService]、[ServerLibraryCacheStore] 与协议客户端。
 */
class ServerRepository(
    private val dao: ServerAccountDao,
    http: OkHttpClient = OkHttpClient.Builder().restrictCleartextToLan().build(),
    private val filesDir: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val deleteAccount: (suspend (String) -> Unit)? = null,
    private val syncStore: () -> app.cineark.tv.core.player.db.PlaybackSyncDao = { error("未配置播放进度存储") },
    private val deviceIdProvider: () -> String = { clientPlatform.embyDeviceId },
) {
    val progressSync by lazy { PlaybackProgressSync(this, syncStore) }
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

    private val cacheStore = ServerLibraryCacheStore(clockMs)
    private val accountStore = ServerAccountRouteStore(
        dao = dao,
        http = this.http,
        filesDir = filesDir,
        deleteAccount = deleteAccount,
        deviceIdProvider = deviceIdProvider,
        routeHealth = routeHealth,
        onInvalidateServerCache = cacheStore::invalidateServerCache,
    )
    private val authService = ServerAuthService(
        dao = dao,
        http = this.http,
        deviceIdProvider = deviceIdProvider,
        toServer = { with(accountStore) { it.toServer() } },
        effectiveDefaultBaseUrl = { with(accountStore) { it.effectiveDefaultBaseUrl() } },
        onInvalidateServerCache = cacheStore::invalidateServerCache,
    )

    val libraryRevisions get() = cacheStore.libraryRevisions
    fun invalidateServerCache(serverId: String) = cacheStore.invalidateServerCache(serverId)
    fun clearMemoryCache() = cacheStore.clearMemoryCache()
    private fun invalidatePlaybackAndItemState(server: MediaServer, itemId: String) =
        cacheStore.invalidatePlaybackAndItemState(server, itemId)
    private fun serverScopeKey(server: MediaServer): String = cacheStore.serverScopeKey(server)

    suspend fun servers(): List<MediaServer> = accountStore.servers()
    suspend fun activeServer(): MediaServer? = accountStore.activeServer()
    suspend fun addServer(account: ServerAccount): Long = accountStore.addServer(account)
    suspend fun remove(id: Long) = accountStore.remove(id)
    suspend fun removeByServerId(serverId: String) = accountStore.removeByServerId(serverId)
    suspend fun updateProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ): MediaServer? = accountStore.updateProfile(serverId, displayName, username, avatarOverride, updateAvatar)
    suspend fun updateBaseUrl(serverId: String, newBaseUrl: String): MediaServer? =
        accountStore.updateBaseUrl(serverId, newBaseUrl)
    suspend fun addServerRoute(serverId: String, routeName: String, routeUrl: String, select: Boolean = true): MediaServer? =
        accountStore.addServerRoute(serverId, routeName, routeUrl, select)
    suspend fun selectServerRoute(serverId: String, routeUrl: String?): MediaServer? =
        accountStore.selectServerRoute(serverId, routeUrl)
    suspend fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String): MediaServer? =
        accountStore.updateServerRoute(serverId, routeId, routeName, routeUrl)
    suspend fun verifyRouteIdentity(serverId: String, candidateUrl: String): RouteProbeResult =
        accountStore.verifyRouteIdentity(serverId, candidateUrl)
    suspend fun probeSavedRouteHealth(server: MediaServer, routeUrl: String = server.baseUrl): RouteProbeResult =
        accountStore.probeSavedRouteHealth(server, routeUrl)
    suspend fun testServerRoutes(serverId: String): Map<String, RouteProbeResult> =
        accountStore.testServerRoutes(serverId)
    suspend fun setAllowInsecureHttp(serverId: String, enabled: Boolean): MediaServer? =
        accountStore.setAllowInsecureHttp(serverId, enabled)
    suspend fun tryFailoverRoute(server: MediaServer, failedUrl: String = server.baseUrl): MediaServer? =
        accountStore.tryFailoverRoute(server, failedUrl)
    suspend fun deleteServerRoute(serverId: String, routeId: String): MediaServer? =
        accountStore.deleteServerRoute(serverId, routeId)
    suspend fun promoteToTop(serverId: String) = accountStore.promoteToTop(serverId)

    suspend fun login(
        server: MediaServer,
        username: String,
        password: String,
        allowTypeFallback: Boolean = false,
        rawInputUrl: String = server.baseUrl,
    ): MediaServer = authService.login(server, username, password, allowTypeFallback, rawInputUrl).also {
        accountStore.refreshCleartextPolicy()
    }

    suspend fun detectServerType(baseUrl: String, fallback: ServerType = ServerType.JELLYFIN): ServerType =
        authService.detectServerType(baseUrl, fallback)

    suspend fun resolveServerEndpoint(
        baseUrl: String,
        fallback: ServerType = ServerType.JELLYFIN,
        allowInsecureHttp: Boolean = true,
    ): ServerEndpointProbe =
        authService.resolveServerEndpoint(baseUrl, fallback, allowInsecureHttp)

    private fun client(server: MediaServer): MediaBrowserApiClient {
        val deviceId = deviceIdProvider()
        return when (server.type) {
            ServerType.JELLYFIN -> JellyfinClient(server, http, deviceId)
            ServerType.EMBY -> EmbyClient(server, http, deviceId)
        }
    }

    /** 收藏列表（短周期缓存 + 并发合并，收藏变更后自动失效）。 */
    suspend fun favorites(server: MediaServer, limit: Int = 100, forceRefresh: Boolean = false): List<LibraryItem> =
        cacheStore.favoritesCache.getOrLoad(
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
        cacheStore.seasonsCache.getOrLoad(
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
        cacheStore.episodesCache.getOrLoad(
            key = "${serverScopeKey(server)}|${seriesId.orEmpty()}|$seasonId",
        ) {
            client(server).episodes(seasonId, seriesId, forPlaybackSetup = forPlaybackSetup)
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
        cacheStore.localTrailersCache.getOrLoad(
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
        return cacheStore.pageLoads.getOrLoad(key) {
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
        cacheStore.itemDetailCache.getOrLoad(
            key = "${serverScopeKey(server)}|$itemId",
            shouldCache = { it.item != null },
        ) {
            ServerLibraryCacheStore.NullableItem(client(server).itemDetail(itemId, forPlaybackSetup = forPlaybackSetup))
        }.item

    /** 拉取服务端原生片头片尾片段（Jellyfin 10.10+ MediaSegments 或插件兜底；按服能力负缓存避免每集重复 404）。 */
    suspend fun mediaSegments(server: MediaServer, itemId: String, durationMs: Long = 0L): List<IntroSegment> = when (server.type) {
        ServerType.JELLYFIN -> {
            val scope = serverScopeKey(server)
            val cachedMode = cacheStore.currentJellyfinSegmentsMode(scope)
            if (cachedMode == MediaSegmentsEndpointMode.UNSUPPORTED) {
                emptyList()
            } else {
                cacheStore.mediaSegmentsCache.getOrLoad(
                    key = "$scope|$itemId|$durationMs",
                    shouldCache = { it.authoritative },
                ) { isStale ->
                    val mode = cacheStore.currentJellyfinSegmentsMode(scope)
                    if (mode == MediaSegmentsEndpointMode.UNSUPPORTED) {
                        MediaSegmentsProbeResult(emptyList(), MediaSegmentsEndpointMode.UNSUPPORTED, authoritative = false)
                    } else {
                        val probe = JellyfinClient(server, http, deviceIdProvider()).mediaSegmentsWithProbe(itemId, durationMs, mode)
                        if (!isStale() && probe.authoritative && probe.mode != MediaSegmentsEndpointMode.UNKNOWN) {
                            cacheStore.jellyfinSegmentsModeCache[scope] = TimedValue(probe.mode, clockMs())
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
                current.type != server.type || ServerAuthService.normalizeBaseUrl(current.baseUrl) != ServerAuthService.normalizeBaseUrl(server.baseUrl)
            ) return@mergeProfile null
            val useRemoteName = current.name.isBlank() || current.name.startsWith("http://", ignoreCase = true) ||
                current.name.startsWith("https://", ignoreCase = true)
            ServerProfileUpdate(
                id = current.id,
                name = remote.serverName?.takeIf { useRemoteName && it.isNotBlank() } ?: current.name,
                username = remote.username?.takeIf { current.username.isBlank() && it.isNotBlank() } ?: current.username,
                avatarTag = remote.avatarTag?.takeIf { it.isNotBlank() } ?: current.avatarTag,
            )
        }?.let { with(accountStore) { it.toServer() } }
    }

    /** 专用继续观看列表（/Users/{uid}/Items/Resume）。 */
    suspend fun resumeItems(server: MediaServer, limit: Int = 20): List<LibraryItem> =
        cacheStore.listLoads.getOrLoad("${serverScopeKey(server)}|resume|$limit") {
            client(server).resumeItems(limit)
        }

    /** 接下来观看列表（/Shows/NextUp，返回已追剧集的下一待看单集）。 */
    suspend fun nextUpItems(server: MediaServer, limit: Int = 20, seriesId: String? = null): List<LibraryItem> =
        cacheStore.listLoads.getOrLoad("${serverScopeKey(server)}|nextup|$limit|${seriesId.orEmpty()}") {
            client(server).nextUpItems(limit, seriesId)
        }

    /** 播放列表子条目（优先 /Playlists/{id}/Items，回退 ParentId 直属子项）。 */
    suspend fun playlistItems(server: MediaServer, playlistId: String, start: Int = 0, limit: Int = 100): LibraryPage {
        val key = "${serverScopeKey(server)}|playlist|$playlistId|$start|$limit"
        return cacheStore.pageLoads.getOrLoad(key) {
            val direct = try {
                client(server).playlistItems(playlistId, start, limit)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (direct != null && direct.items.isNotEmpty()) {
                direct
            } else {
                client(server).browseLibraryPage(parentId = playlistId, types = emptyList(), startIndex = start, limit = limit)
            }
        }
    }

    /** 查询该账号在服务端最近一次观看时间戳（毫秒）。 */
    suspend fun latestRemoteWatchedAtMs(server: MediaServer): Long? =
        client(server).latestRemoteWatchedAtMs()

    /** 用户媒体库分类视图（/Users/{uid}/Views；短周期缓存 + 并发合并）。 */
    suspend fun userViews(server: MediaServer, forceRefresh: Boolean = false): List<MediaLibraryView> =
        cacheStore.userViewsCache.getOrLoad(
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
        return cacheStore.listLoads.getOrLoad("${serverScopeKey(server)}|latest|$limit|$fallbackTypes|${parentId.orEmpty()}") {
            client(server).latestItems(parentId, limit).ifEmpty {
                browse(server, parentId = parentId, limit = limit, types = fallbackTypes)
            }
        }
    }

    /** 相似影视推荐（/Items/{id}/Similar；短周期缓存 + 并发合并）。 */
    suspend fun similarItems(server: MediaServer, itemId: String, limit: Int = 12): List<LibraryItem> =
        cacheStore.similarCache.getOrLoad(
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
            cacheStore.similarCache.getOrLoad(key) {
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
        cacheStore.listLoads.getOrLoad("${serverScopeKey(server)}|search|$limit|${query.trim()}") {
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

    suspend fun account(id: String): MediaServer? = accountStore.toServerOrNull(id)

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


    companion object {
        internal fun isEndpointMismatchAuthError(message: String?): Boolean =
            ServerAuthService.isEndpointMismatchAuthError(message)

        internal fun normalizeBaseUrl(url: String): String =
            ServerAuthService.normalizeBaseUrl(url)

        fun normalizeRouteUrl(url: String): String =
            ServerAuthService.normalizeRouteUrl(url)

        fun probeBaseUrlCandidates(rawUrl: String): List<String> =
            ServerAuthService.probeBaseUrlCandidates(rawUrl)

        internal fun extractExplicitPort(hostPortAndPath: String): Int? =
            ServerAuthService.extractExplicitPort(hostPortAndPath)

        internal fun shouldPreferHttps(hostPortAndPath: String): Boolean =
            ServerAuthService.shouldPreferHttps(hostPortAndPath)
    }
}
