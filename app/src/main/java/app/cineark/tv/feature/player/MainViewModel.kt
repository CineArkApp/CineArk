package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.auth.ActiveAccountStore
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.startup.ServerDiscoveryInitializer
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * 主 ViewModel 门面：由 MainActivity 持有，统一对外暴露只读状态流与业务入口，
 * 负责 `accountEpoch`、跨域任务取消顺序、切号重置编排与生命周期收尾；
 * 具体业务域状态与协程任务分别由六个专用 Coordinator 独占维护。
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as CineArkApplication).graph
    val previewHttpClient: OkHttpClient get() = graph.previewHttpClient
    val settingsStore get() = graph.settingsStore
    val discovered = androidx.startup.AppInitializer.getInstance(app)
        .initializeComponent(ServerDiscoveryInitializer::class.java).found

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val externalVideoProvider by lazy { ExternalVideoProvider(graph.httpClient) }
    private val recentLibraryPrefs by lazy {
        app.getSharedPreferences("cineark_recent_library_views", Context.MODE_PRIVATE)
    }
    private val searchHistoryStore by lazy { SearchHistoryStore(app) }
    private val activeAccountStore by lazy {
        ActiveAccountStore(app)
    }
    private val historyRetryJobs = mutableMapOf<String, Job>()
    private val favoritesRetryJobs = mutableMapOf<String, Job>()
    private val serverLibrariesJobs = mutableMapOf<String, Job>()
    private var allServerLibrariesJob: Job? = null
    // 同服刷新只淘汰上次首页请求。切号时再使播放、详情等账号相关回调失效。
    private var homeEpoch = 0L
    private var accountEpoch = 0L

    private inline fun updateUiState(transform: (MainUiState) -> MainUiState) {
        _uiState.update(transform)
    }

    private val libraryBrowseCoordinator = LibraryBrowseCoordinator(
        appContext = app,
        serverRepository = graph.serverRepository,
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readState = { _uiState.value },
        updateState = { transform -> updateUiState(transform) },
        currentEpoch = { accountEpoch },
        reportError = ::reportError,
    )

    private val appMaintenanceCoordinator = AppMaintenanceCoordinator(
        appContext = app,
        httpClient = { graph.httpClient },
        serverRepository = { graph.serverRepository },
        serverAccountDao = { graph.serverAccountDao },
        metadataCacheDao = { graph.metadataCacheDao },
        homeChartsRepository = { graph.homeChartsRepository },
        metadataRepository = { graph.metadataRepository },
        danmakuDiskCache = { graph.danmakuDiskCache },
        bifDiskCache = { graph.bifDiskCache },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readState = { _uiState.value },
        updateState = { transform -> updateUiState(transform) },
    )

    private val crossServerAndSearchCoordinator = CrossServerAndSearchCoordinator(
        serverRepository = { graph.serverRepository },
        metadataRepository = { graph.metadataRepository },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readState = { _uiState.value },
        updateState = { transform -> updateUiState(transform) },
        currentEpoch = { accountEpoch },
        searchHistoryStorage = searchHistoryStore,
    )

    private val homeAndAccountCoordinator = HomeAndAccountCoordinator(
        appContext = app,
        serverRepository = { graph.serverRepository },
        accountIconCatalogRepository = { graph.accountIconCatalogRepository },
        homeChartsRepository = { graph.homeChartsRepository },
        metadataRepository = { graph.metadataRepository },
        externalVideoProvider = { externalVideoProvider },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readState = { _uiState.value },
        updateState = { transform -> updateUiState(transform) },
        currentEpoch = { homeEpoch },
        onReloadServerHome = { server -> loadServerHome(server) },
        reportError = ::reportError,
        onServerRemoved = { server ->
            activeAccountStore.clearIfMatches(server.id)
            onAccountPlaybackRemoved(server.id)
            historyRetryJobs.remove(server.id)?.cancel()
            favoritesRetryJobs.remove(server.id)?.cancel()
            serverLibrariesJobs.remove(server.id)?.cancel()
            recentLibraryPrefs.edit().remove(server.id).apply()
            updateUiState { cur ->
                cur.copy(
                    personal = cur.personal.copy(
                        historyByServer = cur.personal.historyByServer - server.id,
                        favoritesByServer = cur.personal.favoritesByServer - server.id,
                    ),
                    personalExpandedGrid = cur.personalExpandedGrid?.takeUnless { it.server.id == server.id },
                    allServerLibraries = cur.allServerLibraries - server.id,
                    recentLibraryViewIds = cur.recentLibraryViewIds - server.id,
                    allLibrariesGridServer = cur.allLibrariesGridServer?.takeUnless { it.id == server.id },
                )
            }
            crossServerAndSearchCoordinator.onServerRemoved(server.id)
            detailsNavigationCoordinator.onServerRemoved(server.id)
        },
    )

    private val detailsNavigationCoordinator: DetailsNavigationCoordinator = DetailsNavigationCoordinator(
        serverRepository = { graph.serverRepository },
        metadataRepository = { graph.metadataRepository },
        playbackPositionDao = { graph.playbackPositionDao },
        externalVideoProvider = { externalVideoProvider },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readState = { _uiState.value },
        updateState = { transform -> updateUiState(transform) },
        currentEpoch = { accountEpoch },
        currentSessionItemSeriesId = { playbackSessionCoordinator.currentSession.value?.item?.seriesId },
        onLoadFavorites = { libraryBrowseCoordinator.loadFavorites() },
        onRefreshResumeFromServer = { server -> homeAndAccountCoordinator.refreshResumeFromServer(server) },
        onSchedulePrefetch = { server, item -> playbackSessionCoordinator.schedulePrefetch(server, item) },
    )

    private val playbackSessionCoordinator: PlaybackSessionCoordinator = PlaybackSessionCoordinator(
        appContext = app,
        httpClient = { graph.httpClient },
        danmakuRepository = { graph.danmakuRepository },
        introRepository = { graph.introRepository },
        serverRepository = { graph.serverRepository },
        playbackPositionDao = { graph.playbackPositionDao },
        introManualMarkDao = { graph.introManualMarkDao },
        settingsState = { settingsStore.state.value },
        onEnableFfmpegAudioDecode = { settingsStore.setFfmpegAudioDecode(true) },
        scope = viewModelScope,
        readState = { _uiState.value },
        updateState = { transform -> updateUiState(transform) },
        currentEpoch = { accountEpoch },
        detailServer = { detailsNavigationCoordinator.detailServer() },
        onEnsureEpisodesLoaded = { server, ep -> detailsNavigationCoordinator.ensureEpisodesLoadedForEpisode(server, ep) },
        onRefreshResumeFromServer = { server -> homeAndAccountCoordinator.refreshResumeFromServer(server) },
        onRefreshSeriesEpisodesAfterPlayback = { server, item ->
            detailsNavigationCoordinator.refreshSeriesEpisodesAfterPlayback(server, item)
        },
        onBeforePlaybackStart = {
            detailsNavigationCoordinator.cancelDetailMetadataLoadForPlayback()
            homeAndAccountCoordinator.cancelHomeLoadForPlayback()
        },
    )

    val heroMetadata: StateFlow<AggregatedMetadata?> get() = homeAndAccountCoordinator.heroMetadata
    val heroTrailerUrl: StateFlow<String?> get() = homeAndAccountCoordinator.heroTrailerUrl
    val currentSession: StateFlow<PlayerSession?> get() = playbackSessionCoordinator.currentSession
    val controller: StateFlow<PlayerController?> get() = playbackSessionCoordinator.controller
    private val _navigateToPlayer = MutableStateFlow(0)
    val navigateToPlayer: StateFlow<Int> = _navigateToPlayer.asStateFlow()
    val playbackCompleted: StateFlow<Int> get() = playbackSessionCoordinator.playbackCompleted

    private val connectivity = app.getSystemService(android.net.ConnectivityManager::class.java)
    private val progressNetwork = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            graph.serverRepository.progressSync.scheduleRetry()
        }
    }

    init {
        runCatching { connectivity?.registerDefaultNetworkCallback(progressNetwork) }
        viewModelScope.launch(Dispatchers.IO) {
            crossServerAndSearchCoordinator.hydrateSearchHistory()
            graph.finishAccountCleanup()
            val sync = graph.serverRepository.progressSync
            if (!sync.replayPending()) sync.scheduleRetry()
        }
        viewModelScope.launch {
            val st = settingsStore.state.value
            val ctx = getApplication<Application>()
            // 单次 IO 读取账号列表、最近打开的媒体库与首服首页缓存，原子化落定首屏路由与每日推荐 Hero，彻底消除闪烁登录页。
            val startupEpoch = homeEpoch
            val (servers, selected, cached, recentViews) = withContext(Dispatchers.IO) {
                val srvs = graph.serverRepository.servers()
                val picked = ActiveAccountStore.resolveStartupServer(
                    srvs,
                    activeAccountStore.getActiveAccountId(),
                )
                val firstCache = picked?.let { srv ->
                    LibraryCache.read(
                        ctx = ctx,
                        serverId = srv.id,
                        accountScope = srv.cacheScope(),
                        hydrateBaseUrl = srv.baseUrl,
                        hydrateToken = srv.accessToken,
                        isEmby = srv.type == ServerType.EMBY,
                    )
                }
                val recentMap = readRecentLibraryViewIds(srvs.map { it.id }.toSet())
                StartupSeed(srvs, picked, firstCache, recentMap)
            }
            if (startupEpoch != homeEpoch) return@launch
            val active = selected
            if (active != null && cached != null && cached.cachedAtMs > 0L) {
                homeAndAccountCoordinator.recordHomeCacheTimestamp(active, cached.cachedAtMs)
            }
            if (active != null && cached != null && cached.items.isNotEmpty()) {
                val cachedHero = homeAndAccountCoordinator.buildDailyHeroItems(cached.items, st.homeRecFilter, cached.librarySections)
                updateUiState {
                    it.copy(
                        servers = servers,
                        serversLoaded = true,
                        activeServer = active,
                        isolatedAccountMode = st.isolatedAccountMode,
                        items = cached.items,
                        heroItems = cachedHero,
                        resumeItems = cached.resumeItems,
                        libraryViews = cached.libraryViews,
                        librarySections = cached.librarySections,
                        recentLibraryViewIds = recentViews,
                        loading = false,
                        error = null,
                        libraryViewItems = null,
                    )
                }
                if (!st.hideHomeRecommendations) {
                    cachedHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
            } else if (active != null) {
                updateUiState {
                    it.copy(
                        servers = servers,
                        serversLoaded = true,
                        activeServer = active,
                        isolatedAccountMode = st.isolatedAccountMode,
                        recentLibraryViewIds = recentViews,
                        loading = true,
                        error = null,
                    )
                }
            } else {
                updateUiState {
                    it.copy(
                        servers = emptyList(),
                        serversLoaded = true,
                        isolatedAccountMode = st.isolatedAccountMode,
                        recentLibraryViewIds = emptyMap(),
                    )
                }
            }
            // 后台静默同步所有账号的真实用户名、服务器名与头像（经 refreshAccountProfiles 去重，避免启动页为「谁在看」时重复并发同步）。
            homeAndAccountCoordinator.refreshAccountProfiles()
            // 首页公共榜单（TMDB / 豆瓣）：不依赖服务器列表，按设置项开关并行拉取。
            if (st.homeRankings) {
                loadHomeCharts()
            }
            // 冷启动后台刷新：首页快照仍在 3 分钟软周期内且栏目完整时，仅轻量同步继续观看，避免冷启动重打整套库接口。
            if (active != null) {
                val homeCacheFresh = cached?.isFreshFor(active, System.currentTimeMillis()) == true
                if (homeCacheFresh) {
                    launch { homeAndAccountCoordinator.refreshResumeFromServer(active) }
                } else {
                    loadServerHome(active, skipCacheRead = true)
                }
            }
            appMaintenanceCoordinator.scheduleStartupMaintenance(autoCheckUpdate = st.autoCheckUpdate)
        }
        // 监听设置项变动（隐藏首页推荐、首页推荐过滤、首页影视榜单、TMDB Key、元数据语言）实时联动业务状态。
        homeAndAccountCoordinator.startSettingsObserver(settingsStore.state)
    }

    private fun reportError(action: String, e: Throwable): String {
        android.util.Log.e("CineArkVM", "$action failed", e)
        return e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    /** 拉取首页全量数据：媒体条目 + 专用续播列表（/Items/Resume）+ 2:1 媒体库视图（/Views）。 */
    private fun loadServerHome(
        server: MediaServer?,
        skipCacheRead: Boolean = false,
        silentLoading: Boolean = false,
    ) {
        val previous = _uiState.value
        val switched = server == null || previous.activeServer?.cacheScope() != server.cacheScope()
        // 停播会同步触发进度回调，必须先更新代次，包含 A → B → A 的情况。
        homeEpoch++
        if (switched) accountEpoch++
        homeAndAccountCoordinator.cancelHomeLoad()
        if (switched) {
            if (playbackSessionCoordinator.hasActivePlayback()) stopPlayback()
            libraryBrowseCoordinator.onAccountSwitched()
            crossServerAndSearchCoordinator.onAccountSwitched()
            homeAndAccountCoordinator.onAccountSwitched()
            playbackSessionCoordinator.onAccountSwitched()
            detailsNavigationCoordinator.onAccountSwitched()
            val reset = previous.forAccount(server)
            _uiState.value = if (silentLoading) reset.copy(loading = false) else reset
        }
        if (server == null) return
        activeAccountStore.setActiveAccountId(server.id)
        homeAndAccountCoordinator.startHomeLoad(
            server = server,
            skipCacheRead = skipCacheRead,
            epoch = homeEpoch,
            silentLoading = silentLoading,
        )
    }

    // —— 导航快照栈 ——

    /** 压入当前详情页快照（从详情跳转相似影片/演员作品前调用）。 */
    fun pushDetailSnapshot() = detailsNavigationCoordinator.pushDetailSnapshot()

    /** 弹出并恢复上一级详情页快照；栈空返回 false。 */
    fun popDetailSnapshot(): Boolean = detailsNavigationCoordinator.popDetailSnapshot()

    /** 压入当前演职员页快照（避免二级人物跳转丢失上级状态）。 */
    fun pushPersonSnapshot() = detailsNavigationCoordinator.pushPersonSnapshot()

    /** 弹出并恢复上一级演职员页快照；栈空返回 false。 */
    fun popPersonSnapshot(): Boolean = detailsNavigationCoordinator.popPersonSnapshot()

    /** 清空详情与演职员快照栈（resetTo / 切换账号时调用）。 */
    fun clearNavigationSnapshots() = detailsNavigationCoordinator.clearNavigationSnapshots()

    /** 取消进行中的详情加载任务（从详情返回上一页时防旧请求回写覆盖）。 */
    fun cancelPendingDetailLoad() = detailsNavigationCoordinator.cancelPendingDetailLoad()

    // —— 首页、榜单与服务器账号 ——

    /** 拉取首页 TMDB / 豆瓣公共影视榜单（SWR：先秒出硬过期内缓存，仅后台静默刷新软过期榜单）。 */
    fun loadHomeCharts(forceRefresh: Boolean = false) = homeAndAccountCoordinator.loadHomeCharts(forceRefresh)

    /** 进入「谁在看」时按需刷新账号资料与头像。 */
    fun refreshAccountProfiles() = homeAndAccountCoordinator.refreshAccountProfiles()

    /** 选中服务器 → 拉库 + Resume + Views。 */
    fun openServer(server: MediaServer) = loadServerHome(server)

    /** 移除服务器账号（长按菜单「移除账号」）。 */
    private fun onAccountPlaybackRemoved(id: String) {
        playbackSessionCoordinator.cancelPrefetch()
        playbackSessionCoordinator.clearPrefetchCache()
        if (currentSession.value?.server?.id == id) stopPlayback()
    }

    fun removeServer(server: MediaServer) = homeAndAccountCoordinator.removeServer(server)

    /** 加载已配置的在线头像图标库（编辑显示资料 → 图标库）。 */
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) =
        homeAndAccountCoordinator.loadAccountIconCatalog(forceRefresh)

    /** 更新账号显示资料（服务器显示名 + 用户昵称 + 头像覆盖）。 */
    fun updateAccountProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ) = homeAndAccountCoordinator.updateAccountProfile(serverId, displayName, username, avatarOverride, updateAvatar)

    /** 更新服务器连接线路（直接修改 baseUrl）。 */
    fun updateAccountRoute(serverId: String, newBaseUrl: String) =
        homeAndAccountCoordinator.updateAccountRoute(serverId, newBaseUrl)

    /** 新增自定义服务器线路并切换为当前生效线路。 */
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) =
        homeAndAccountCoordinator.addServerRoute(serverId, routeName, routeUrl)

    /** 切换服务器线路（`routeUrl == null` 切回默认线路）。 */
    fun selectServerRoute(serverId: String, routeUrl: String?) =
        homeAndAccountCoordinator.selectServerRoute(serverId, routeUrl)

    /** 编辑自定义服务器线路。 */
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) =
        homeAndAccountCoordinator.updateServerRoute(serverId, routeId, routeName, routeUrl)

    /** 清空线路管理浮层的验证错误提示。 */
    fun clearRouteError() = homeAndAccountCoordinator.clearRouteError()

    /** 删除自定义服务器线路。 */
    fun deleteServerRoute(serverId: String, routeId: String) =
        homeAndAccountCoordinator.deleteServerRoute(serverId, routeId)

    /** 将账号置顶到「谁在看」列表首位。 */
    fun promoteAccount(serverId: String) = homeAndAccountCoordinator.promoteAccount(serverId)

    /** 添加服务器账号（先存未登录占位，登录在 loginServer 完成）。 */
    fun addServer(name: String, baseUrl: String, type: ServerType, onDone: () -> Unit = {}) =
        homeAndAccountCoordinator.addServer(name, baseUrl, type, onDone)

    /** 登录服务器：默认自动探测 Emby vs Jellyfin，也支持用户显式指定类型，成功则同步资料并设为活动。 */
    fun loginServer(
        server: MediaServer,
        username: String,
        password: String,
        autoDetectType: Boolean = true,
        onDone: (MediaServer) -> Unit = {},
    ) = homeAndAccountCoordinator.loginServer(server, username, password, autoDetectType, onDone)

    /** 清理添加账号/登录页自身的加载态与报错，并取消未完成的登录请求。 */
    fun clearLoginState() = homeAndAccountCoordinator.clearLoginState()

    /** Hero 缩略图焦点切换：防抖 700ms 后自动拉取评分聚合与宣传片直链。 */
    fun onHeroItemFocused(item: LibraryItem) = homeAndAccountCoordinator.onHeroItemFocused(item)

    /** Hero 宣传片播放失败时自动切到下一条候选直链（如豆瓣切 IMDb）。 */
    fun onHeroTrailerPlaybackError(failedUrl: String) = homeAndAccountCoordinator.onHeroTrailerPlaybackError(failedUrl)

    // —— 跨服历史、收藏、媒体库与分页浏览 ——

    private fun readRecentLibraryViewIds(validServerIds: Set<String>): Map<String, List<String>> {
        if (validServerIds.isEmpty()) return emptyMap()
        return buildMap {
            recentLibraryPrefs.all.forEach { (serverId, raw) ->
                if (serverId in validServerIds && raw is String && raw.isNotBlank()) {
                    val ids = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    if (ids.isNotEmpty()) put(serverId, ids)
                }
            }
        }
    }

    private fun recordRecentLibraryView(serverId: String, viewId: String) {
        if (serverId.isBlank() || viewId.isBlank()) return
        val next = prependRecentLibraryViewId(_uiState.value.recentLibraryViewIds[serverId].orEmpty(), viewId)
        updateUiState { cur ->
            cur.copy(recentLibraryViewIds = cur.recentLibraryViewIds + (serverId to next))
        }
        recentLibraryPrefs.edit().putString(serverId, next.joinToString(",")).apply()
    }

    /** 随「历史」或「收藏」页的可见生命周期刷新跨服数据；首页严格只用本服 `resumeItems`。 */
    internal suspend fun observePersonal(tab: DashboardTab) {
        observePersonalShelf(
            tab = tab,
            repo = graph.serverRepository,
            read = { _uiState.value },
            update = { updateUiState(it) },
        )
    }

    /** 历史页单服失败重试。 */
    fun retryPersonalHistoryServer(serverId: String) {
        historyRetryJobs[serverId]?.cancel()
        historyRetryJobs[serverId] = viewModelScope.launch {
            performRetryPersonalHistoryServer(
                serverId = serverId,
                repo = graph.serverRepository,
                read = { _uiState.value },
                update = { updateUiState(it) },
            )
        }
    }

    /** 收藏页单服失败重试。 */
    fun retryPersonalFavoritesServer(serverId: String) {
        favoritesRetryJobs[serverId]?.cancel()
        favoritesRetryJobs[serverId] = viewModelScope.launch {
            performRetryPersonalFavoritesServer(
                serverId = serverId,
                repo = graph.serverRepository,
                read = { _uiState.value },
                update = { updateUiState(it) },
            )
        }
    }

    /** 跨服/本服历史页移出继续观看：定位来源服务器并立即更新历史与首页续播状态。 */
    fun removePersonalResumeItem(card: PersonalCard) {
        detailsNavigationCoordinator.removeFromResume(card.item, card.server)
    }

    /** 跨服/本服收藏页取消收藏：立即更新收藏页与详情状态，失败时回滚重试该服。 */
    fun removePersonalFavorite(card: PersonalCard) {
        val server = card.server
        val item = card.item
        val epoch = accountEpoch
        val isActive = server.id == _uiState.value.activeServer?.id
        updateUiState { cur ->
            val nextFavByServer = cur.personal.favoritesByServer[server.id]?.let { existing ->
                cur.personal.favoritesByServer + (server.id to existing.copy(
                    items = existing.items.filterNot { it.id == item.id },
                ))
            } ?: cur.personal.favoritesByServer
            val nextOverrides = cur.itemFavoriteOverrides + ((server.id to item.id) to false)
            val sameDetailItem = (cur.detailServer ?: cur.activeServer)?.id == server.id &&
                cur.currentItem?.id == item.id
            cur.copy(
                favorites = if (isActive) cur.favorites.filterNot { it.id == item.id } else cur.favorites,
                items = if (isActive) cur.items.map { if (it.id == item.id) it.copy(userDataFavorite = false) else it } else cur.items,
                resumeItems = if (isActive) cur.resumeItems.map { if (it.id == item.id) it.copy(userDataFavorite = false) else it } else cur.resumeItems,
                librarySections = if (isActive) cur.librarySections.map { sec ->
                    sec.copy(items = sec.items.map { if (it.id == item.id) it.copy(userDataFavorite = false) else it })
                } else cur.librarySections,
                libraryViewItems = if (isActive) cur.libraryViewItems?.map {
                    if (it.id == item.id) it.copy(userDataFavorite = false) else it
                } else cur.libraryViewItems,
                currentItem = if (sameDetailItem) cur.currentItem?.copy(userDataFavorite = false) else cur.currentItem,
                currentItemFavoriteOverride = if (sameDetailItem) false else cur.currentItemFavoriteOverride,
                itemFavoriteOverrides = nextOverrides,
                personal = cur.personal.copy(favoritesByServer = nextFavByServer),
            )
        }
        viewModelScope.launch {
            val ok = runCatching { graph.serverRepository.setFavorite(server, item.id, false) }.getOrDefault(false)
            if (epoch != accountEpoch) return@launch
            if (!ok) {
                retryPersonalFavoritesServer(server.id)
            }
        }
    }

    /** 打开历史或收藏行尾「全部」全屏多列网格。 */
    fun openPersonalExpandedGrid(
        server: MediaServer,
        feed: PersonalFeed,
        itemType: ItemType? = null,
        title: String? = null,
    ) {
        val multiServer = _uiState.value.personalServers().size > 1
        val suffix = when {
            feed == PersonalFeed.RESUME -> "继续观看"
            itemType != null -> typeGroupLabel(itemType)
            else -> "收藏"
        }
        val resolvedTitle = title?.takeIf { it.isNotBlank() }
            ?: if (multiServer) "${server.name} · $suffix" else suffix
        updateUiState {
            it.copy(
                personalExpandedGrid = PersonalExpandedGridTarget(
                    server = server,
                    feed = feed,
                    itemType = itemType,
                    title = resolvedTitle,
                ),
            )
        }
    }

    /** 关闭历史或收藏「全部」全屏多列网格。 */
    fun closePersonalExpandedGrid() {
        updateUiState { if (it.personalExpandedGrid == null) it else it.copy(personalExpandedGrid = null) }
    }

    /** 左侧抽屉打开时加载并缓存全部已登录服务器的媒体库目录列表。 */
    fun loadAllServerLibraries(forceRefresh: Boolean = false) {
        allServerLibrariesJob?.cancel()
        allServerLibrariesJob = viewModelScope.launch {
            performLoadAllServerLibraries(
                repo = graph.serverRepository,
                read = { _uiState.value },
                update = { updateUiState(it) },
                forceRefresh = forceRefresh,
            )
        }
    }

    /** 左侧抽屉或全屏目录页单服媒体库重试。 */
    fun retryServerLibraries(serverId: String) {
        serverLibrariesJobs[serverId]?.cancel()
        serverLibrariesJobs[serverId] = viewModelScope.launch {
            performRetryServerLibraries(
                serverId = serverId,
                repo = graph.serverRepository,
                read = { _uiState.value },
                update = { updateUiState(it) },
            )
        }
    }

    /** 从左侧抽屉或全屏 2:1 目录网格打开指定服务器的媒体库视图（自动记录高频最近打开并在后台静默预热首页，不抢占库加载态）。 */
    fun openServerLibrary(server: MediaServer, view: MediaLibraryView) {
        recordRecentLibraryView(server.id, view.id)
        if (_uiState.value.allLibrariesGridServer != null) {
            updateUiState { it.copy(allLibrariesGridServer = null) }
        }
        if (server.cacheScope() != _uiState.value.activeServer?.cacheScope()) {
            loadServerHome(server, skipCacheRead = false, silentLoading = true)
        }
        libraryBrowseCoordinator.openLibraryView(view)
    }

    /** 打开指定服务器的全屏 2:1 媒体库目录网格（抽屉内超过 6 个库时点击「其余 N 个 ›」）。 */
    fun openAllLibrariesGrid(server: MediaServer) {
        updateUiState { it.copy(allLibrariesGridServer = server) }
        val existing = _uiState.value.rawServerLibraries(server.id)
        if (existing.views.isEmpty() && !existing.loading) {
            retryServerLibraries(server.id)
        }
    }

    /** 关闭全屏 2:1 媒体库目录网格。 */
    fun closeAllLibrariesGrid() {
        updateUiState { if (it.allLibrariesGridServer == null) it else it.copy(allLibrariesGridServer = null) }
    }

    /** 进入「媒体库」标签时若目录尚未拉取则按需补拉服务器全部媒体库视图。 */
    fun refreshLibraryViewsIfNeeded() = libraryBrowseCoordinator.refreshLibraryViewsIfNeeded()

    /** 打开指定媒体库视图或全库分页浏览。 */
    fun openLibraryView(view: MediaLibraryView?, typeFilter: ItemType? = null) {
        if (view != null) {
            _uiState.value.activeServer?.id?.let { recordRecentLibraryView(it, view.id) }
        }
        libraryBrowseCoordinator.openLibraryView(view, typeFilter)
    }

    /** 媒体库排序 / 筛选 / 归组合集变更：向服务端全库重新拉取第 0 页，保证 4000+ 大库排序准确。 */
    fun reloadLibraryWithOptions(
        sortBy: String,
        descending: Boolean,
        collapseBoxSetItems: Boolean,
        filters: String?,
        typeOverride: ItemType? = null,
    ) = libraryBrowseCoordinator.reloadLibraryWithOptions(
        sortBy = sortBy,
        descending = descending,
        collapseBoxSetItems = collapseBoxSetItems,
        filters = filters,
        typeOverride = typeOverride,
    )

    /** 媒体库滚动触底加载下一页（每次追加 100 条直到拉完 TotalRecordCount）。 */
    fun loadMoreLibrary() = libraryBrowseCoordinator.loadMoreLibrary()

    suspend fun observeLibraryChanges() = libraryBrowseCoordinator.observeLibraryChanges()

    // —— 缓存、备份、TMDB 测试与应用更新 ——

    /** 统计当前本地缓存占用并刷新设置页展示。 */
    fun refreshCacheStatus() = appMaintenanceCoordinator.refreshCacheStatus()

    /** 彻底清除本地缓存（先取消在途后台刷新防回写，再清元数据、榜单、首页/视图快照、在线弹幕、BIF 缩略图与 Coil 图片缓存）。 */
    fun clearMediaCache() {
        playbackSessionCoordinator.cancelPrefetch()
        homeAndAccountCoordinator.cancelBackgroundCacheWrites()
        libraryBrowseCoordinator.cancelBackgroundLoads()
        graph.metadataRepository.cancelInFlightSwr()
        playbackSessionCoordinator.clearPrefetchCache()
        homeAndAccountCoordinator.clearMemoryCaches()
        libraryBrowseCoordinator.clearMemoryCache()
        graph.serverRepository.clearMemoryCache()
        graph.danmakuRepository.clearMemoryCache()
        SeekThumbnailSession.clearBifNegativeCache()
        appMaintenanceCoordinator.clearDiskCache()
    }

    /** 导出账号与设置到本地备份文件。 */
    fun exportBackup() = appMaintenanceCoordinator.exportBackup()

    /** 生成实时备份快照 JSON（供手机扫码下载即时生成）。 */
    suspend fun exportBackupSnapshotJson(): String = appMaintenanceCoordinator.exportBackupSnapshotJson()

    private suspend fun onBackupRestored(res: BackupManager.BackupResult) {
        settingsStore.reload()
        val servers = graph.serverRepository.servers()
        updateUiState {
            it.copy(
                servers = servers,
                backupStatus = "已恢复 ${res.accountCount} 账号 · ${res.settingCount} 设置",
            )
        }
        loadServerHome(servers.firstOrNull())
    }

    /** 确认恢复导入的备份数据（仅在用户确认后写入数据库与设置）。 */
    suspend fun applyRestoredBackup(
        data: BackupManager.RestoreData,
        sourceLabel: String = "手机扫码上传",
        onSuccess: () -> Unit = {},
    ): Result<BackupManager.BackupResult> = appMaintenanceCoordinator.applyRestoredBackup(
        data = data,
        onRestored = ::onBackupRestored,
        sourceLabel = sourceLabel,
        onSuccess = onSuccess,
    )

    /** 从本地备份文件恢复账号与设置，并立即刷新内存态与首页。 */
    fun restoreBackup(onSuccess: () -> Unit = {}) = appMaintenanceCoordinator.restoreBackup(
        onRestored = ::onBackupRestored,
        onSuccess = onSuccess,
    )

    /** 测试 TMDB 连接（发一次轻量查询）。 */
    fun testTmdbConnection() = appMaintenanceCoordinator.testTmdbConnection()

    /** 检查 GitHub Releases 更新并自动下载安装匹配 ABI 的安装包（含 SHA-256 校验与进度提示）。 */
    fun checkUpdate() = appMaintenanceCoordinator.checkUpdate()

    // —— 详情、演职员、搜索与跨服版本（保留跨领域任务取消顺序） ——

    /** 打开条目详情：并发拉取单条完整详情 + TMDB 元数据 + 相似推荐；若开启媒体预取则后台预热流地址。 */
    fun openItem(item: LibraryItem) = openItemOnServer(_uiState.value.activeServer, item, fromCrossServer = false)

    /** 从详情页点击「更多类似的」时沿用当前详情页所在服务器，避免跨服 ID 误查主服导致 404。 */
    fun openSimilarItem(item: LibraryItem) {
        val srv = detailsNavigationCoordinator.detailServer()
        val isCross = srv != null && srv.id != _uiState.value.activeServer?.id
        openItemOnServer(srv, item, fromCrossServer = isCross)
    }

    /** 在指定服务器上打开条目详情（支持跨服务器搜索直达播放与收藏）。 */
    fun openItemOnServer(
        targetServer: MediaServer?,
        item: LibraryItem,
        fromCrossServer: Boolean = true,
    ) {
        crossServerAndSearchCoordinator.cancelSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        playbackSessionCoordinator.cancelPrefetch()
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        detailsNavigationCoordinator.loadItemOnServer(targetServer, item, fromCrossServer)
    }

    /** 从搜索命中打开详情：拉聚合元数据。 */
    fun openSearchHit(hit: TmdbProvider.SearchHit) {
        crossServerAndSearchCoordinator.cancelSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        playbackSessionCoordinator.cancelPrefetch()
        detailsNavigationCoordinator.loadSearchHit(hit)
    }

    /** 打开首页 TMDB / 豆瓣公共榜单条目详情。 */
    fun openChartWork(work: ChartWork) {
        crossServerAndSearchCoordinator.cancelSearch()
        playbackSessionCoordinator.cancelPrefetch()
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        detailsNavigationCoordinator.loadChartWork(work)
    }

    /** 清空搜索结果与进行中的搜索请求。 */
    fun clearSearch() = crossServerAndSearchCoordinator.clearSearch()

    /** 确认搜索：记录共享历史搜索词，并发增量刷新当前/全部已登录媒体库与 TMDB/外部源。 */
    fun search(query: String) = crossServerAndSearchCoordinator.search(query, recordHistory = true)

    fun scheduleSearch(query: String) = crossServerAndSearchCoordinator.scheduleSearch(query)

    fun cancelSearch() = crossServerAndSearchCoordinator.cancelSearch()

    fun removeSearchHistory(query: String) = crossServerAndSearchCoordinator.removeSearchHistory(query)

    fun clearSearchHistory() = crossServerAndSearchCoordinator.clearSearchHistory()

    /** 搜索页快捷切换「跨服搜索」开关，立即同步设置项并按当前关键词重搜。 */
    fun setCrossServerSearch(enabled: Boolean, currentQuery: String = _uiState.value.lastSearchQuery) {
        settingsStore.setCrossServerSearch(enabled)
        updateUiState { it.copy(searchServerScopeId = null) }
        val q = currentQuery.trim()
        if (q.isNotEmpty()) {
            crossServerAndSearchCoordinator.search(q, force = true)
        }
    }

    /** 搜索页切换服务器范围胶囊：`null` 切回全部服务器（自动开启跨服搜索），指定 `serverId` 仅搜索该服。 */
    fun selectSearchServerScope(serverId: String?, currentQuery: String = _uiState.value.lastSearchQuery) {
        if (serverId == null && !settingsStore.state.value.crossServerSearch) {
            settingsStore.setCrossServerSearch(true)
        }
        updateUiState { it.copy(searchServerScopeId = serverId) }
        val q = currentQuery.trim()
        if (q.isNotEmpty()) {
            crossServerAndSearchCoordinator.search(q, force = true)
        }
    }

    /** 跨服务器 + 同服务器其它媒体库「搜索其它版本」：按 ProviderIds + 标题/年份匹配同源可播副本。 */
    fun searchCrossServerVersions() =
        crossServerAndSearchCoordinator.searchCrossServerVersions(detailsNavigationCoordinator.detailServer())

    /** 收藏/取消收藏当前条目（详情页 ♡ 按钮）；成功后刷新收藏列表。 */
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) = detailsNavigationCoordinator.toggleFavorite(onResult)

    /** 消费已展示的详情页一次性提示，防止切入其它剧集详情页时重复弹出。 */
    fun consumeDetailsNotice(tick: Int) = detailsNavigationCoordinator.consumeDetailsNotice(tick)

    /** 收藏/取消收藏任意条目（详情页主体或选集长按菜单）；同步服务器并刷新状态。 */
    fun toggleItemFavorite(item: LibraryItem, onResult: (Boolean) -> Unit = {}) =
        detailsNavigationCoordinator.toggleItemFavorite(item, onResult)

    /** 标记/取消已看当前条目（详情页 ✓ 按钮）；同步服务器并刷新续播列表。 */
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) = detailsNavigationCoordinator.togglePlayed(onResult)

    /** 标记/取消已看任意条目（详情页主体或选集长按菜单）；同步更新剧集列表与续播状态。 */
    fun toggleItemPlayed(item: LibraryItem, onResult: (Boolean) -> Unit = {}) =
        detailsNavigationCoordinator.toggleItemPlayed(item, onResult)

    /** 详情页：载入剧集的季列表（series 类型条目）并默认选第一季。 */
    fun loadSeasons(seriesId: String) = detailsNavigationCoordinator.loadSeasons(seriesId)

    /** 详情页/播放页抽屉：切换季并载入该季集列表。 */
    fun selectSeason(seasonId: String) = detailsNavigationCoordinator.selectSeason(seasonId)

    /** 打开演职员详情页。 */
    fun openPerson(member: CastMember) = detailsNavigationCoordinator.openPerson(member)

    /** 删除首页当前服「继续观看」记录（长按菜单「移出继续观看」）：重置服务器续播位置并清本地进度。 */
    fun removeFromResume(item: LibraryItem) {
        val server = _uiState.value.activeServer ?: return
        detailsNavigationCoordinator.removeFromResume(item, server)
    }

    /** 载入外部视频（当前条目的 IMDb tt 播放源 / 豆瓣预告片）。 */
    fun loadExternalVideos() = detailsNavigationCoordinator.loadExternalVideos()

    // —— 播放会话、预取、连播与生命周期 ——

    /** 播放跨服务器候选版本。 */
    fun playCrossServerCandidate(candidate: CrossServerVersionCandidate) {
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        playbackSessionCoordinator.cancelPrefetch()
        detailsNavigationCoordinator.beginCandidatePlayback(candidate.server, candidate.item)
        playbackSessionCoordinator.playOnServer(candidate.server, candidate.item, candidate.version)
    }

    /** 播放某条目（支持指定多版本 MediaVersion 与起播预选音轨）。 */
    fun play(
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
    ) = playbackSessionCoordinator.play(item, version, preferredAudio)

    /** 播放页内切换视频版本，保留当前播放进度无感重载。 */
    fun switchPlaybackVersion(version: MediaVersion) = playbackSessionCoordinator.switchPlaybackVersion(version)

    /** 播放失败时一键重试（可选强制 FFmpeg 音频软解）。 */
    fun retryPlayback(preferFfmpeg: Boolean = false) = playbackSessionCoordinator.retryPlayback(preferFfmpeg)

    /** 用户在结尾倒计时卡片点击「取消」后，抑制当前集的自动连播。 */
    fun setAutoNextSuppressed(itemId: String?) = playbackSessionCoordinator.setAutoNextSuppressed(itemId)

    /** 深链解析、详情切换和导航由门面编排。查询和准备播放共用同一个可取消任务。 */
    fun deepLinkOpen(itemId: String) {
        if (itemId.isBlank()) return
        val epoch = accountEpoch
        playbackSessionCoordinator.playWhenResolved(
            resolve = {
                val repo = graph.serverRepository
                val server = _uiState.value.activeServer ?: repo.activeServer() ?: return@playWhenResolved null
                val item = repo.itemDetail(server, itemId) ?: run {
                    currentCoroutineContext().ensureActive()
                    runCatching { repo.browse(server).firstOrNull { it.id == itemId } }.getOrNull()
                }
                currentCoroutineContext().ensureActive()
                if (item == null || epoch != accountEpoch) return@playWhenResolved null

                val sameTarget = detailsNavigationCoordinator.detailServer()?.id == server.id &&
                    _uiState.value.currentItem?.id == item.id
                if (!sameTarget) {
                    detailsNavigationCoordinator.cancelPendingDetailLoad()
                    playbackSessionCoordinator.cancelPrefetch()
                    crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
                    detailsNavigationCoordinator.prepareItem(server, item)
                }
                server to item
            },
            onReady = {
                if (epoch == accountEpoch) _navigateToPlayer.value += 1
            },
        )
    }

    /** 播放一个外部视频 URL（预告片/IMDb）。 */
    fun playExternal(url: String) = playbackSessionCoordinator.playExternal(url)

    /** 保存本地手动片头片尾标记（剧集按季共享并自动沿用；片尾按距结尾偏移存储以适配集长差异）。 */
    fun saveManualIntroMark(
        item: LibraryItem,
        introStartMs: Long? = null,
        introEndMs: Long? = null,
        outroStartMs: Long? = null,
        durationMs: Long,
    ) = playbackSessionCoordinator.saveManualIntroMark(item, introStartMs, introEndMs, outroStartMs, durationMs)

    /** 清除当前季/片手动片头片尾标记并重新加载自动来源。 */
    fun clearManualIntroMark(item: LibraryItem, durationMs: Long) =
        playbackSessionCoordinator.clearManualIntroMark(item, durationMs)

    fun onWindowFocus(hasFocus: Boolean) = playbackSessionCoordinator.onWindowFocus(hasFocus)

    /** Activity 进入后台时暂停并立即补报当前播放进度。 */
    fun onActivityStop() = playbackSessionCoordinator.onActivityStop()

    /** 退出播放页时保存进度并释放 ExoPlayer，避免后台继续出声；若首页拉取曾因起播被中断则自动无感续拉。 */
    fun stopPlayback() {
        playbackSessionCoordinator.stopPlayback()
        detailsNavigationCoordinator.finishCandidatePlayback()
        homeAndAccountCoordinator.resumeInterruptedHomeLoadIfNeeded(_uiState.value.activeServer, homeEpoch)
    }

    private data class StartupSeed(
        val servers: List<MediaServer>,
        val selected: MediaServer?,
        val cached: app.cineark.tv.core.data.cache.CachedHome?,
        val recentViews: Map<String, List<String>>,
    )

    override fun onCleared() {
        runCatching { connectivity?.unregisterNetworkCallback(progressNetwork) }
        super.onCleared()
        stopPlayback()
    }
}
