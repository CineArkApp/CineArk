package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.BoundedLruMap
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CachedHome
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.home.HomeChartsRepository
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Random
import java.util.concurrent.ConcurrentHashMap

/**
 * 首页数据、公共榜单、每日推荐 Hero 元数据/预告片缓存与服务器账号资料管理协调器。
 * 独占维护 `homeJob`、`chartsJob`、`heroFocusJob` 及 `heroMetaCache` / `heroTrailerCache`。
 * `loadServerHome()` 的代次递增、切号判定与跨域重置编排由 `MainViewModel` 门面负责。
 */
internal class HomeAndAccountCoordinator(
    private val appContext: Application,
    private val serverRepository: () -> ServerRepository,
    private val accountIconCatalogRepository: () -> AccountIconCatalogRepository,
    private val homeChartsRepository: () -> HomeChartsRepository,
    private val metadataRepository: () -> MetadataRepository,
    private val externalVideoProvider: () -> ExternalVideoProvider,
    private val settingsState: () -> AppSettingsStore.Settings,
    private val scope: CoroutineScope,
    private val readState: () -> MainUiState,
    private val updateState: ((MainUiState) -> MainUiState) -> Unit,
    private val currentEpoch: () -> Long,
    private val onReloadServerHome: (MediaServer?) -> Unit,
    private val reportError: (String, Throwable) -> String,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class CachedTrailer(val url: String?, val storedAtMs: Long)

    private val _heroMetadata = MutableStateFlow<AggregatedMetadata?>(null)
    val heroMetadata: StateFlow<AggregatedMetadata?> = _heroMetadata.asStateFlow()

    private val _heroTrailerUrl = MutableStateFlow<String?>(null)
    val heroTrailerUrl: StateFlow<String?> = _heroTrailerUrl.asStateFlow()

    private var homeJob: Job? = null
    private var chartsJob: Job? = null
    private var heroFocusJob: Job? = null
    private var profileSyncJob: Job? = null
    private var currentHeroFocusId: String? = null
    private val heroMetaCache = BoundedLruMap<String, AggregatedMetadata>(100)
    private val heroTrailerCache = BoundedLruMap<String, CachedTrailer>(64)
    private val profileSyncedAtMs = ConcurrentHashMap<String, Long>()
    private val fullHomeCachedAtMs = ConcurrentHashMap<String, Long>()

    fun recordHomeCacheTimestamp(serverId: String, cachedAtMs: Long) {
        if (cachedAtMs > 0L) {
            fullHomeCachedAtMs[serverId] = cachedAtMs
        }
    }

    fun cancelHomeLoad() {
        homeJob?.cancel()
    }

    fun onAccountSwitched() {
        heroFocusJob?.cancel()
        currentHeroFocusId = null
        _heroMetadata.value = null
        _heroTrailerUrl.value = null
        heroMetaCache.clear()
        heroTrailerCache.clear()
    }

    fun clearMemoryCaches() {
        heroMetaCache.clear()
        heroTrailerCache.clear()
        profileSyncedAtMs.clear()
        fullHomeCachedAtMs.clear()
    }

    /** 监听设置项变动（隐藏首页推荐、首页推荐过滤、首页影视榜单、TMDB Key、元数据语言、评分源）实时联动。 */
    fun startSettingsObserver(settingsFlow: StateFlow<AppSettingsStore.Settings>) {
        scope.launch {
            val initial = settingsFlow.value
            var lastRecFilter = initial.homeRecFilter
            var lastHideHero = initial.hideHomeRecommendations
            var lastChartsKey = Triple(initial.homeRankings, initial.tmdbApiKey.trim(), initial.preferredMetadataLang)
            var lastRatingSources = initial.ratingSources
            settingsFlow.collect { st ->
                val ratingSourcesChanged = st.ratingSources != lastRatingSources
                if (ratingSourcesChanged) {
                    lastRatingSources = st.ratingSources
                    heroMetaCache.clear()
                    val curHeroId = currentHeroFocusId
                    val heroItems = readState().heroItems
                    val curHero = heroItems.firstOrNull { it.id == curHeroId }
                        ?: heroItems.firstOrNull()
                    if (!st.hideHomeRecommendations && curHero != null) {
                        onHeroItemFocused(curHero)
                    }
                }
                val filterChanged = st.homeRecFilter != lastRecFilter
                val hideChanged = st.hideHomeRecommendations != lastHideHero
                if (filterChanged || hideChanged) {
                    lastRecFilter = st.homeRecFilter
                    lastHideHero = st.hideHomeRecommendations
                    val curState = readState()
                    val pool = curState.items
                    if (pool.isNotEmpty()) {
                        val nextHero = buildDailyHeroItems(pool, st.homeRecFilter, curState.librarySections)
                        updateState { it.copy(heroItems = nextHero) }
                        if (st.hideHomeRecommendations) {
                            heroFocusJob?.cancel()
                            _heroTrailerUrl.value = null
                        } else if (filterChanged || _heroMetadata.value == null) {
                            nextHero.firstOrNull()?.let { onHeroItemFocused(it) }
                        }
                    }
                }
                val chartsKey = Triple(st.homeRankings, st.tmdbApiKey.trim(), st.preferredMetadataLang)
                if (chartsKey != lastChartsKey) {
                    lastChartsKey = chartsKey
                    if (!st.homeRankings) {
                        chartsJob?.cancel()
                        updateState { it.copy(homeCharts = emptyList()) }
                    } else {
                        loadHomeCharts(forceRefresh = true)
                    }
                }
            }
        }
    }

    /** 拉取首页 TMDB / 豆瓣公共影视榜单（SWR：先秒出硬过期内缓存，仅后台静默刷新软过期榜单）。 */
    fun loadHomeCharts(forceRefresh: Boolean = false) {
        if (!settingsState().homeRankings) {
            updateState { it.copy(homeCharts = emptyList()) }
            return
        }
        chartsJob?.cancel()
        chartsJob = scope.launch {
            val chartsRepo = homeChartsRepository()
            if (!forceRefresh) {
                val swr = chartsRepo.readCachedSnapshot()
                if (swr != null) {
                    updateState { it.copy(homeCharts = swr.rows) }
                    if (swr.staleCharts.isEmpty()) return@launch
                }
            }
            val rows = runCatching { chartsRepo.loadCharts(forceRefresh = forceRefresh) }
                .getOrDefault(emptyList())
            if (settingsState().homeRankings && rows.isNotEmpty()) {
                updateState { it.copy(homeCharts = rows) }
            }
        }
    }

    /** 静默从服务器同步用户名（User.Name）、服务器名（ServerName）与头像 tag（按服 10 分钟冷却，防频繁反复请求）。 */
    suspend fun syncAllAccountProfiles(servers: List<MediaServer>, forceRefresh: Boolean = false) {
        val repo = serverRepository()
        val now = clockMs()
        var changed = false
        for (srv in servers) {
            currentCoroutineContext().ensureActive()
            if (srv.accessToken.isNullOrBlank() || srv.userId.isNullOrBlank()) continue
            val syncKey = "${srv.id}|${srv.userId}|${srv.baseUrl}"
            val lastSync = profileSyncedAtMs[syncKey]
            val missingName = srv.username.isNullOrBlank()
            if (!forceRefresh && !missingName && lastSync != null &&
                (now - lastSync) in 0L until CachePolicy.SERVER_ACCOUNT_SYNC_COOLDOWN_MS
            ) {
                continue
            }
            val synced = try {
                repo.syncAccountProfile(srv)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            currentCoroutineContext().ensureActive()
            if (synced != null) {
                profileSyncedAtMs[syncKey] = clockMs()
                if (synced != srv) changed = true
            }
        }
        currentCoroutineContext().ensureActive()
        if (changed) {
            val fresh = repo.servers()
            currentCoroutineContext().ensureActive()
            updateState { cur ->
                val curId = cur.activeServer?.id
                val freshActive = curId?.let { id -> fresh.firstOrNull { it.id == id } } ?: cur.activeServer
                cur.copy(servers = fresh, activeServer = freshActive)
            }
        }
    }

    /** 进入「谁在看」时按需刷新账号资料与头像（带并发去重与按服冷却）。 */
    fun refreshAccountProfiles(forceRefresh: Boolean = false) {
        if (readState().servers.isEmpty()) return
        if (!forceRefresh && profileSyncJob?.isActive == true) return
        profileSyncJob?.cancel()
        profileSyncJob = scope.launch {
            syncAllAccountProfiles(readState().servers, forceRefresh = forceRefresh)
        }
    }

    /** 在门面完成代次递增与切号清理后，启动新的首页全量拉取。 */
    fun startHomeLoad(server: MediaServer, skipCacheRead: Boolean, epoch: Long) {
        homeJob?.cancel()
        homeJob = scope.launch { fetchServerHome(server, skipCacheRead, epoch) }
    }

    private suspend fun fetchServerHome(server: MediaServer, skipCacheRead: Boolean, epoch: Long) {
        val st = settingsState()
        val repo = serverRepository()
        if (!skipCacheRead) {
            // 冷启动秒开：先展示上次缓存的首页数据，再后台刷新（服务器响应慢时不再长时间空等）。
            val cached = LibraryCache.read(appContext, server.id)
            currentCoroutineContext().ensureActive()
            if (epoch != currentEpoch()) return
            if (cached != null && cached.cachedAtMs > 0L) {
                fullHomeCachedAtMs[server.id] = cached.cachedAtMs
            }
            if (cached != null && cached.items.isNotEmpty()) {
                val cachedHero = buildDailyHeroItems(cached.items, st.homeRecFilter, cached.librarySections)
                updateState {
                    it.copy(
                        activeServer = server,
                        items = cached.items,
                        heroItems = cachedHero,
                        resumeItems = cached.resumeItems,
                        libraryViews = cached.libraryViews,
                        librarySections = cached.librarySections,
                        loading = false,
                        error = null,
                        libraryViewItems = null,
                    )
                }
                if (!st.hideHomeRecommendations) {
                    cachedHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
            } else {
                _heroMetadata.value = null
                _heroTrailerUrl.value = null
                updateState {
                    it.copy(
                        loading = true,
                        error = null,
                        activeServer = server,
                        heroItems = emptyList(),
                        librarySections = emptyList(),
                        libraryViewItems = null,
                    )
                }
            }
        } else if (readState().items.isEmpty()) {
            if (epoch != currentEpoch()) return
            updateState { it.copy(loading = true, error = null, activeServer = server) }
        }
        coroutineScope {
            // 四个请求互不依赖并行：电影 + 剧集（Series）各自拉最新 24 条（附带 Hero 简介/类型/评分/ProviderIds 字段）。
            val resumeDeferred = async { runCatching { repo.resumeItems(server, 20) }.getOrDefault(emptyList()) }
            val viewsDeferred = async { runCatching { repo.userViews(server) }.getOrDefault(emptyList()) }
            val moviesDeferred = async {
                runCatching {
                    repo.browse(
                        server,
                        limit = 24,
                        types = listOf(ItemType.MOVIE),
                        includeHeroFields = true,
                    )
                }
            }
            val seriesDeferred = async {
                runCatching {
                    repo.browse(
                        server,
                        limit = 24,
                        types = listOf(ItemType.SERIES),
                        includeHeroFields = true,
                    )
                }.getOrDefault(emptyList())
            }
            val moviesRes = moviesDeferred.await()
            val seriesList = seriesDeferred.await()
            ensureActive()
            if (epoch != currentEpoch()) return@coroutineScope
            val moviesList = moviesRes.getOrDefault(emptyList())
            val combined = (moviesList + seriesList).distinctBy { it.id }
            if (moviesRes.isSuccess || seriesList.isNotEmpty()) {
                val fallbackResume = combined
                    .filter { !it.userDataPlayed && (it.playbackPositionTicks ?: 0) > 0 }
                    .sortedByDescending { it.playbackPositionTicks ?: 0 }
                    .take(20)
                val dailyHero = buildDailyHeroItems(combined, settingsState().homeRecFilter, readState().librarySections)
                updateState {
                    it.copy(
                        items = combined,
                        heroItems = dailyHero,
                        loading = false,
                        error = null,
                    )
                }
                if (!settingsState().hideHomeRecommendations) {
                    dailyHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
                val apiResume = resumeDeferred.await()
                val views = viewsDeferred.await()
                ensureActive()
                if (epoch != currentEpoch()) return@coroutineScope
                val resume = enrichResumeRatings(apiResume.ifEmpty { fallbackResume }, combined, readState().librarySections)
                updateState {
                    it.copy(
                        resumeItems = resume,
                        libraryViews = views,
                    )
                }
                // 按媒体库分类（/Views）分批低并发（每批 2 个）拉取每个库的最新入库横栏，完成后统一原子落盘一次。
                if (views.isEmpty()) {
                    val syncedAt = clockMs().coerceAtLeast(1L)
                    fullHomeCachedAtMs[server.id] = syncedAt
                    LibraryCache.write(
                        appContext,
                        server.id,
                        CachedHome(
                            items = combined,
                            resumeItems = resume,
                            libraryViews = views,
                            librarySections = readState().librarySections,
                            cachedAtMs = syncedAt,
                        ),
                    )
                } else {
                    val sectionMap = ConcurrentHashMap<String, HomeLibrarySection>()
                    for (batch in views.chunked(2)) {
                        if (epoch != currentEpoch() || readState().activeServer?.id != server.id) break
                        batch.map { view ->
                            async {
                                val fallbackTypes = when (view.collectionType?.lowercase()) {
                                    "movies" -> listOf(ItemType.MOVIE)
                                    "tvshows" -> listOf(ItemType.SERIES)
                                    else -> listOf(ItemType.MOVIE, ItemType.SERIES)
                                }
                                val latest = runCatching {
                                    repo.latestItems(server, parentId = view.id, limit = 14, fallbackTypes = fallbackTypes)
                                }.getOrDefault(emptyList())
                                if (latest.isNotEmpty()) {
                                    sectionMap[view.id] = HomeLibrarySection(view, latest)
                                }
                            }
                        }.awaitAll()
                        ensureActive()
                        val ordered = views.mapNotNull { sectionMap[it.id] }
                        if (epoch == currentEpoch() && readState().activeServer?.id == server.id && ordered.isNotEmpty()) {
                            updateState { it.copy(librarySections = ordered) }
                        }
                    }
                    val finalSections = views.mapNotNull { sectionMap[it.id] }
                    if (epoch == currentEpoch() && readState().activeServer?.id == server.id) {
                        val effectiveSections = finalSections.ifEmpty { readState().librarySections }
                        if (finalSections.isNotEmpty()) {
                            val curFilter = settingsState().homeRecFilter
                            val refreshedHero = if (curFilter != "未设置") {
                                buildDailyHeroItems(combined, curFilter, finalSections)
                            } else {
                                readState().heroItems
                            }
                            updateState { cur ->
                                cur.copy(
                                    librarySections = finalSections,
                                    heroItems = refreshedHero,
                                    resumeItems = enrichResumeRatings(cur.resumeItems, combined, finalSections),
                                )
                            }
                        }
                        val syncedAt = clockMs().coerceAtLeast(1L)
                        fullHomeCachedAtMs[server.id] = syncedAt
                        LibraryCache.write(
                            appContext,
                            server.id,
                            CachedHome(
                                items = combined,
                                resumeItems = enrichResumeRatings(resume, combined, effectiveSections),
                                libraryViews = views,
                                librarySections = effectiveSections,
                                cachedAtMs = syncedAt,
                            ),
                        )
                    }
                }
            } else {
                resumeDeferred.cancel()
                viewsDeferred.cancel()
                val e = moviesRes.exceptionOrNull()
                if (epoch == currentEpoch() && readState().items.isEmpty()) {
                    updateState {
                        it.copy(loading = false, error = reportError("openServer", e ?: RuntimeException("browse failed")))
                    }
                }
            }
        }
    }

    /** 若「继续观看」里的单集自身无评分，则从已加载的剧集/栏目列表中按 seriesId 继承剧集评分。 */
    fun enrichResumeRatings(
        resume: List<LibraryItem>,
        poolItems: List<LibraryItem>,
        sections: List<HomeLibrarySection>,
    ): List<LibraryItem> {
        if (resume.isEmpty()) return resume
        val seriesRatingMap = HashMap<String, Pair<Double?, Int?>>()
        fun collect(item: LibraryItem) {
            if (item.type == ItemType.SERIES && (item.communityRating != null || item.criticRating != null)) {
                seriesRatingMap.putIfAbsent(item.id, item.communityRating to item.criticRating)
            }
        }
        poolItems.forEach(::collect)
        sections.forEach { sec -> sec.items.forEach(::collect) }
        return resume.map { ep ->
            if (ep.type == ItemType.EPISODE && (ep.communityRating == null || ep.criticRating == null)) {
                val sid = ep.seriesId
                val inherited = if (!sid.isNullOrBlank()) seriesRatingMap[sid] else null
                if (inherited != null) {
                    ep.copy(
                        communityRating = ep.communityRating ?: inherited.first,
                        criticRating = ep.criticRating ?: inherited.second,
                    )
                } else ep
            } else ep
        }
    }

    /** 刷新服务端「继续观看」列表并同步首页磁盘缓存（保留上次全量首页同步时间戳，避免滑动重置冷启动软 TTL）。 */
    suspend fun refreshResumeFromServer(server: MediaServer) {
        val epoch = currentEpoch()
        if (readState().activeServer?.id != server.id) return
        val apiResume = try {
            serverRepository().resumeItems(server, 20)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return
        }
        currentCoroutineContext().ensureActive()
        val snapshot = readState()
        if (epoch != currentEpoch() || snapshot.activeServer?.id != server.id) return
        val enrichedResume = enrichResumeRatings(apiResume, snapshot.items, snapshot.librarySections)
        updateState { cur ->
            if (epoch != currentEpoch() || cur.activeServer?.id != server.id) cur
            else cur.copy(resumeItems = enrichedResume)
        }
        val preservedCachedAtMs = fullHomeCachedAtMs[server.id]
            ?: LibraryCache.read(appContext, server.id)?.cachedAtMs?.takeIf { it > 0L }?.also {
                fullHomeCachedAtMs.putIfAbsent(server.id, it)
            }
            ?: 1L
        currentCoroutineContext().ensureActive()
        val latest = readState()
        if (epoch != currentEpoch() || latest.activeServer?.id != server.id) return
        val finalCachedAtMs = fullHomeCachedAtMs[server.id] ?: preservedCachedAtMs
        LibraryCache.write(
            appContext,
            server.id,
            CachedHome(
                items = latest.items,
                resumeItems = enrichedResume,
                libraryViews = latest.libraryViews,
                librarySections = latest.librarySections,
                cachedAtMs = finalCachedAtMs,
            ),
        )
    }

    /** 移除服务器账号（长按菜单「移除账号」）。 */
    fun removeServer(server: MediaServer) {
        scope.launch {
            val repo = serverRepository()
            fullHomeCachedAtMs.remove(server.id)
            runCatching { repo.removeByServerId(server.id) }
            val next = repo.servers()
            updateState { it.copy(servers = next) }
            if (readState().activeServer?.id == server.id && next.none { it.id == server.id }) {
                onReloadServerHome(next.firstOrNull())
            }
        }
    }

    /** 加载已配置的在线头像图标库（编辑显示资料 → 图标库）。 */
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) {
        if (readState().avatarCatalogLoading) return
        scope.launch {
            updateState { it.copy(avatarCatalogLoading = true, avatarCatalogError = null) }
            runCatching { accountIconCatalogRepository().loadCatalog(forceRefresh = forceRefresh) }
                .onSuccess { icons ->
                    updateState {
                        it.copy(
                            avatarCatalog = icons,
                            avatarCatalogLoading = false,
                            avatarCatalogError = null,
                        )
                    }
                }
                .onFailure { e ->
                    updateState {
                        it.copy(
                            avatarCatalogLoading = false,
                            avatarCatalogError = e.message ?: "图标库加载失败",
                        )
                    }
                }
        }
    }

    /** 更新账号显示资料（服务器显示名 + 用户昵称 + 头像覆盖）。 */
    fun updateAccountProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ) {
        scope.launch {
            val finalAvatar = if (updateAvatar && avatarOverride is AccountAvatar.Library) {
                accountIconCatalogRepository().cacheLibraryAvatar(avatarOverride)
            } else {
                avatarOverride
            }
            val repo = serverRepository()
            val updated = runCatching {
                repo.updateProfile(
                    serverId = serverId,
                    displayName = displayName,
                    username = username,
                    avatarOverride = finalAvatar,
                    updateAvatar = updateAvatar,
                )
            }.getOrNull()
            val list = repo.servers()
            updateState { cur ->
                val active = if (cur.activeServer?.id == serverId && updated != null) updated else cur.activeServer
                cur.copy(servers = list, activeServer = active)
            }
        }
    }

    /** 更新服务器连接线路（直接修改 baseUrl）。 */
    fun updateAccountRoute(serverId: String, newBaseUrl: String) {
        scope.launch {
            val updated = runCatching { serverRepository().updateBaseUrl(serverId, newBaseUrl) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 新增自定义服务器线路并切换为当前生效线路。 */
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) {
        scope.launch {
            val updated = runCatching {
                serverRepository().addServerRoute(serverId, routeName, routeUrl, select = true)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 切换服务器线路（`routeUrl == null` 切回默认线路）。 */
    fun selectServerRoute(serverId: String, routeUrl: String?) {
        scope.launch {
            val updated = runCatching { serverRepository().selectServerRoute(serverId, routeUrl) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 编辑自定义服务器线路。 */
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) {
        scope.launch {
            val updated = runCatching {
                serverRepository().updateServerRoute(serverId, routeId, routeName, routeUrl)
            }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    /** 删除自定义服务器线路。 */
    fun deleteServerRoute(serverId: String, routeId: String) {
        scope.launch {
            val updated = runCatching { serverRepository().deleteServerRoute(serverId, routeId) }.getOrNull()
            applyServerListUpdate(serverId, updated, reloadIfActive = true)
        }
    }

    private suspend fun applyServerListUpdate(
        serverId: String,
        updated: MediaServer?,
        reloadIfActive: Boolean,
    ) {
        val list = serverRepository().servers()
        val wasActive = readState().activeServer?.id == serverId
        if (reloadIfActive && wasActive && updated != null) {
            updateState { it.copy(servers = list) }
            onReloadServerHome(updated)
        } else {
            updateState { cur ->
                val active = if (cur.activeServer?.id == serverId && updated != null) updated else cur.activeServer
                cur.copy(servers = list, activeServer = active)
            }
        }
    }

    /** 将账号置顶到「谁在看」列表首位。 */
    fun promoteAccount(serverId: String) {
        scope.launch {
            val repo = serverRepository()
            runCatching { repo.promoteToTop(serverId) }
            val fresh = repo.servers()
            updateState { it.copy(servers = fresh) }
        }
    }

    /** 添加服务器账号（先存未登录占位，登录在 loginServer 完成）。 */
    fun addServer(name: String, baseUrl: String, type: ServerType, onDone: () -> Unit = {}) {
        scope.launch {
            updateState { it.copy(error = null) }
            runCatching {
                val repo = serverRepository()
                val serverId = "srv-${System.currentTimeMillis()}"
                repo.addServer(
                    ServerAccount(
                        serverId = serverId,
                        userId = "",
                        name = name.ifBlank { baseUrl },
                        baseUrl = baseUrl.trimEnd('/'),
                        accessToken = "",
                        type = type,
                    ),
                )
                val fresh = repo.servers()
                updateState { it.copy(servers = fresh) }
            }.onSuccess { onDone() }
                .onFailure { e -> updateState { it.copy(error = reportError("addServer", e)) } }
        }
    }

    /** 登录服务器：登录前自动探测 Emby vs Jellyfin 类型，成功则同步资料并设为活动。 */
    fun loginServer(server: MediaServer, username: String, password: String, onDone: (MediaServer) -> Unit = {}) {
        scope.launch {
            val repo = serverRepository()
            updateState { it.copy(loading = true, error = null) }
            val detectedType = runCatching {
                repo.detectServerType(server.baseUrl, server.type)
            }.getOrDefault(server.type)
            val target = server.copy(type = detectedType)
            runCatching { repo.login(target, username, password) }
                .onSuccess { logged ->
                    val synced = runCatching { repo.syncAccountProfile(logged) }.getOrNull() ?: logged
                    val accounts = repo.servers()
                    updateState { it.copy(loading = false, error = null, servers = accounts) }
                    onDone(synced)
                }
                .onFailure { e -> updateState { it.copy(loading = false, error = reportError("loginServer", e)) } }
        }
    }

    /**
     * 生成「每日推荐」Hero 精选条目：
     * 按设置项「首页推荐过滤」筛选后，优先挑选具备高清 Backdrop + 简介的电影/剧集，并按当日日期种子轮换排序。
     */
    fun buildDailyHeroItems(
        pool: List<LibraryItem>,
        filter: String = settingsState().homeRecFilter,
        sections: List<HomeLibrarySection> = readState().librarySections,
    ): List<LibraryItem> {
        val excludedIds = computeExcludedViewItemIds(sections, filter)
        val filtered = filterHeroCandidates(pool, filter, excludedIds)
        if (filtered.isEmpty()) return emptyList()
        val withBackdrop = filtered.filter { !it.backdropUrl.isNullOrBlank() }
        val base = (withBackdrop.ifEmpty { filtered }).distinctBy { it.id }
        val rich = base.filter { !it.overview.isNullOrBlank() || !it.logoUrl.isNullOrBlank() }
        val ordered = if (rich.size >= 6) rich else base
        val daySeed = LocalDate.now().toEpochDay()
        return ordered.shuffled(Random(daySeed)).take(12)
    }

    /**
     * Hero 缩略图焦点切换：防抖 700ms 后自动拉取 IMDb/TMDB 评分聚合信息，
     * 并解析本地预告片 / RemoteTrailers / IMDb / 豆瓣直链宣传片用于背景自动静默播发。
     */
    fun onHeroItemFocused(item: LibraryItem) {
        if (settingsState().hideHomeRecommendations) return
        currentHeroFocusId = item.id
        heroFocusJob?.cancel()
        val cachedMeta = heroMetaCache[item.id]
        val now = clockMs()
        val cachedTrailerEntry = heroTrailerCache[item.id]
        val trailerTtl = if (cachedTrailerEntry?.url != null) {
            CachePolicy.TRAILER_MEMORY_TTL_MS
        } else {
            CachePolicy.TRAILER_MISS_MEMORY_TTL_MS
        }
        val hasFreshTrailerCache = cachedTrailerEntry != null && (now - cachedTrailerEntry.storedAtMs) in 0L until trailerTtl
        val cachedTrailer = if (hasFreshTrailerCache) cachedTrailerEntry?.url else null
        if (cachedTrailerEntry != null && !hasFreshTrailerCache) {
            heroTrailerCache.remove(item.id)
        }
        _heroMetadata.value = cachedMeta
        _heroTrailerUrl.value = cachedTrailer
        if (cachedMeta != null && hasFreshTrailerCache) return
        val server = readState().activeServer
        val epoch = currentEpoch()
        heroFocusJob = scope.launch {
            delay(700)
            if (epoch != currentEpoch() || currentHeroFocusId != item.id) return@launch
            val queryName = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
            val isTv = item.type == ItemType.SERIES || item.type == ItemType.EPISODE || item.type == ItemType.SEASON
            val enabledSources = AppSettingsStore.parseRatingSources(settingsState().ratingSources)
            val md = cachedMeta ?: runCatching {
                metadataRepository().fetchForItem(
                    title = queryName,
                    year = item.year,
                    isTv = isTv,
                    imdbId = item.imdbId,
                    tmdbId = item.tmdbId?.toLongOrNull(),
                    doubanId = item.doubanId,
                    genres = item.genres,
                    enabledRatingSources = enabledSources,
                )
            }.getOrNull()
            ensureActive()
            if (epoch != currentEpoch()) return@launch
            if (md != null) heroMetaCache[item.id] = md
            if (currentHeroFocusId != item.id) return@launch
            if (md != null) {
                _heroMetadata.value = md
            }
            if (hasFreshTrailerCache) return@launch
            val trailerUrl = resolveTrailerUrl(server, item, md)
            ensureActive()
            if (epoch != currentEpoch()) return@launch
            heroTrailerCache[item.id] = CachedTrailer(trailerUrl, clockMs())
            if (trailerUrl != null && currentHeroFocusId == item.id) {
                _heroTrailerUrl.value = trailerUrl
            }
        }
    }

    private suspend fun resolveTrailerUrl(
        server: MediaServer?,
        item: LibraryItem,
        md: AggregatedMetadata?,
    ): String? {
        val directRemote = item.remoteTrailerUrl?.takeIf { isPlayableDirectUrl(it) }
        if (directRemote != null) return directRemote
        if (server != null) {
            val repo = serverRepository()
            val local = runCatching { repo.localTrailers(server, item.id) }.getOrDefault(emptyList())
            val firstLocal = local.firstOrNull()
            if (firstLocal != null) {
                val src = runCatching { repo.playSource(server, firstLocal.id) }.getOrNull()
                if (src != null && src.streamUrl.isNotBlank()) return src.streamUrl
            }
        }
        val imdbId = item.imdbId ?: md?.externalIds?.imdb
        if (!imdbId.isNullOrBlank()) {
            val imdbVideos = runCatching { externalVideoProvider().imdbPlayback(imdbId) }.getOrDefault(emptyList())
            val direct = imdbVideos.firstOrNull { isPlayableDirectUrl(it.url) }?.url ?: imdbVideos.firstOrNull()?.url
            if (!direct.isNullOrBlank()) return direct
        }
        val doubanId = md?.externalIds?.douban
        if (!doubanId.isNullOrBlank()) {
            val dbVideos = runCatching { externalVideoProvider().doubanTrailers(doubanId) }.getOrDefault(emptyList())
            val direct = dbVideos.firstOrNull { it.url.isNotBlank() }?.url
            if (!direct.isNullOrBlank()) return direct
        }
        return null
    }

    private fun isPlayableDirectUrl(url: String): Boolean {
        val lower = url.lowercase()
        if ("youtube.com" in lower || "youtu.be" in lower || "bilibili.com" in lower) return false
        return lower.startsWith("http://") || lower.startsWith("https://")
    }
}
