package app.cineark.tv.feature.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.buildIntroMarkScopeKey
import app.cineark.tv.feature.intro.ChapterIntroParser
import app.cineark.tv.feature.intro.IntroLookupRequest
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.core.startup.ServerDiscoveryInitializer
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch

/**
 * 主 ViewModel：由 MainActivity 持有，串联服务器、元数据、片头跳过、播放与弹幕状态。
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as CineArkApplication).graph
    val httpClient: okhttp3.OkHttpClient get() = graph.httpClient
    private val danmakuRepo get() = graph.danmakuRepository
    private val introRepo get() = graph.introRepository
    val settingsStore get() = graph.settingsStore
    val discovered = androidx.startup.AppInitializer.getInstance(app)
        .initializeComponent(ServerDiscoveryInitializer::class.java).found

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _currentSession = MutableStateFlow<PlayerSession?>(null)
    val currentSession: StateFlow<PlayerSession?> = _currentSession.asStateFlow()

    private val _controller = MutableStateFlow<PlayerController?>(null)
    val controller: StateFlow<PlayerController?> = _controller.asStateFlow()
    private val windowFocusTracker = WindowFocusPlaybackTracker()
    private var autoNextSuppressedItemId: String? = null
    private val mediaPrefetcher by lazy { MediaPrefetcher(graph.httpClient) }
    private val externalVideoProvider by lazy { ExternalVideoProvider(graph.httpClient) }
    private var accountEpoch = 0L
    private var playbackJob: Job? = null
    private var prefetchJob: Job? = null

    /** 压入当前详情页快照（从详情跳转相似影片/演员作品前调用）。 */
    fun pushDetailSnapshot() {
        detailsNavigationCoordinator.pushDetailSnapshot()
    }

    /** 弹出并恢复上一级详情页快照；栈空返回 false。 */
    fun popDetailSnapshot(): Boolean = detailsNavigationCoordinator.popDetailSnapshot()

    /** 压入当前演职员页快照（避免二级人物跳转丢失上级状态）。 */
    fun pushPersonSnapshot() {
        detailsNavigationCoordinator.pushPersonSnapshot()
    }

    /** 弹出并恢复上一级演职员页快照；栈空返回 false。 */
    fun popPersonSnapshot(): Boolean = detailsNavigationCoordinator.popPersonSnapshot()

    /** 清空详情与演职员快照栈（resetTo / 切换账号时调用）。 */
    fun clearNavigationSnapshots() {
        detailsNavigationCoordinator.clearNavigationSnapshots()
    }

    /** 取消进行中的详情加载任务（从详情返回上一页时防旧请求回写覆盖）。 */
    fun cancelPendingDetailLoad() {
        detailsNavigationCoordinator.cancelPendingDetailLoad()
    }

    private val playbackReportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 一次性导航事件（深链播放就绪后请求跳到 Player 页）。 */
    private val _navigateToPlayer = MutableStateFlow(0)
    val navigateToPlayer: StateFlow<Int> = _navigateToPlayer.asStateFlow()

    /** 一次性事件（播放结束且无下一集可连播时通知退出播放页回到详情页）。 */
    private val _playbackCompleted = MutableStateFlow(0)
    val playbackCompleted: StateFlow<Int> = _playbackCompleted.asStateFlow()

    private inline fun updateUiState(transform: (MainUiState) -> MainUiState) {
        _uiState.value = transform(_uiState.value)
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
        currentEpoch = { accountEpoch },
        onReloadServerHome = { server -> loadServerHome(server) },
        reportError = ::reportError,
    )

    private val detailsNavigationCoordinator = DetailsNavigationCoordinator(
        serverRepository = { graph.serverRepository },
        metadataRepository = { graph.metadataRepository },
        playbackPositionDao = { graph.playbackPositionDao },
        externalVideoProvider = { externalVideoProvider },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readState = { _uiState.value },
        updateState = { transform -> updateUiState(transform) },
        currentEpoch = { accountEpoch },
        currentSessionItemSeriesId = { _currentSession.value?.item?.seriesId },
        onLoadFavorites = { libraryBrowseCoordinator.loadFavorites() },
        onRefreshResumeFromServer = { server -> homeAndAccountCoordinator.refreshResumeFromServer(server) },
        onSchedulePrefetch = { server, item ->
            prefetchJob?.cancel()
            prefetchJob = viewModelScope.launch { prefetchForItem(server, item) }
        },
    )

    val heroMetadata: StateFlow<AggregatedMetadata?> get() = homeAndAccountCoordinator.heroMetadata
    val heroTrailerUrl: StateFlow<String?> get() = homeAndAccountCoordinator.heroTrailerUrl

    init {
        viewModelScope.launch {
            val st = settingsStore.state.value
            val ctx = getApplication<Application>()
            // 单次 IO 读取账号列表与首服首页缓存，原子化落定首屏路由与每日推荐 Hero，彻底消除闪烁登录页。
            val startupEpoch = accountEpoch
            val (servers, cached) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val srvs = graph.serverRepository.servers()
                val firstCache = srvs.firstOrNull()?.let { LibraryCache.read(ctx, it.id) }
                srvs to firstCache
            }
            if (startupEpoch != accountEpoch) return@launch
            val active = servers.firstOrNull()
            if (active != null && cached != null && cached.items.isNotEmpty()) {
                val cachedHero = homeAndAccountCoordinator.buildDailyHeroItems(cached.items, st.homeRecFilter, cached.librarySections)
                _uiState.value = _uiState.value.copy(
                    servers = servers,
                    serversLoaded = true,
                    activeServer = active,
                    items = cached.items,
                    heroItems = cachedHero,
                    resumeItems = cached.resumeItems,
                    libraryViews = cached.libraryViews,
                    librarySections = cached.librarySections,
                    loading = false,
                    error = null,
                    libraryViewItems = null,
                )
                if (!st.hideHomeRecommendations) {
                    cachedHero.firstOrNull()?.let { onHeroItemFocused(it) }
                }
            } else if (active != null) {
                _uiState.value = _uiState.value.copy(
                    servers = servers,
                    serversLoaded = true,
                    activeServer = active,
                    loading = true,
                    error = null,
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    servers = emptyList(),
                    serversLoaded = true,
                )
            }
            // 后台静默同步所有账号的真实用户名、服务器名与头像（不阻塞首页渲染）。
            launch { homeAndAccountCoordinator.syncAllAccountProfiles(servers) }
            // 首页公共榜单（TMDB / 豆瓣）：不依赖服务器列表，按设置项开关并行拉取。
            if (st.homeRankings) {
                loadHomeCharts()
            }
            // 冷启动后台静默刷新首页最新数据（已提前加载过缓存则跳过重复读盘）。
            if (active != null) {
                loadServerHome(active, skipCacheRead = true)
            }
            appMaintenanceCoordinator.scheduleStartupMaintenance(autoCheckUpdate = st.autoCheckUpdate)
        }
        // 监听设置项变动（隐藏首页推荐、首页推荐过滤、首页影视榜单、TMDB Key、元数据语言）实时联动业务状态。
        homeAndAccountCoordinator.startSettingsObserver(settingsStore.state)
    }

    private fun detailServer(): MediaServer? = detailsNavigationCoordinator.detailServer()

    /** 拉取首页 TMDB / 豆瓣公共影视榜单（SWR：先秒出硬过期内缓存，仅后台静默刷新软过期榜单）。 */
    fun loadHomeCharts(forceRefresh: Boolean = false) {
        homeAndAccountCoordinator.loadHomeCharts(forceRefresh)
    }

    /** 进入「谁在看」时按需刷新账号资料与头像。 */
    fun refreshAccountProfiles() {
        homeAndAccountCoordinator.refreshAccountProfiles()
    }

    /** 拉取首页全量数据：媒体条目 + 专用续播列表（/Items/Resume）+ 2:1 媒体库视图（/Views）。 */
    private fun loadServerHome(server: MediaServer?, skipCacheRead: Boolean = false) {
        // 主线程先使所有旧请求失效。即使 A → B → A，也不能接受第一次 A 的结果。
        accountEpoch++
        homeAndAccountCoordinator.cancelHomeLoad()
        val previous = _uiState.value
        val switched = server == null || previous.activeServer?.id != server.id ||
            previous.activeServer.userId != server.userId || previous.activeServer.baseUrl != server.baseUrl
        if (switched) {
            if (_currentSession.value != null || playbackJob?.isActive == true) stopPlayback()
            libraryBrowseCoordinator.onAccountSwitched()
            crossServerAndSearchCoordinator.onAccountSwitched()
            homeAndAccountCoordinator.onAccountSwitched()
            prefetchJob?.cancel()
            detailsNavigationCoordinator.onAccountSwitched()
            mediaPrefetcher.clear()
            _uiState.value = previous.forAccount(server)
        }
        if (server == null) return
        homeAndAccountCoordinator.startHomeLoad(server, skipCacheRead, epoch = accountEpoch)
    }

    /** 移除服务器账号（长按菜单「移除账号」）。 */
    fun removeServer(server: app.cineark.tv.feature.server.MediaServer) {
        homeAndAccountCoordinator.removeServer(server)
    }

    /** 加载已配置的在线头像图标库（编辑显示资料 → 图标库）。 */
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) {
        homeAndAccountCoordinator.loadAccountIconCatalog(forceRefresh)
    }

    /** 更新账号显示资料（服务器显示名 + 用户昵称 + 头像覆盖）。 */
    fun updateAccountProfile(
        serverId: String,
        displayName: String,
        username: String,
        avatarOverride: app.cineark.tv.core.auth.model.AccountAvatar? = null,
        updateAvatar: Boolean = false,
    ) {
        homeAndAccountCoordinator.updateAccountProfile(serverId, displayName, username, avatarOverride, updateAvatar)
    }

    /** 更新服务器连接线路（直接修改 baseUrl）。 */
    fun updateAccountRoute(serverId: String, newBaseUrl: String) {
        homeAndAccountCoordinator.updateAccountRoute(serverId, newBaseUrl)
    }

    /** 新增自定义服务器线路并切换为当前生效线路。 */
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) {
        homeAndAccountCoordinator.addServerRoute(serverId, routeName, routeUrl)
    }

    /** 切换服务器线路（`routeUrl == null` 切回默认线路）。 */
    fun selectServerRoute(serverId: String, routeUrl: String?) {
        homeAndAccountCoordinator.selectServerRoute(serverId, routeUrl)
    }

    /** 编辑自定义服务器线路。 */
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) {
        homeAndAccountCoordinator.updateServerRoute(serverId, routeId, routeName, routeUrl)
    }

    /** 删除自定义服务器线路。 */
    fun deleteServerRoute(serverId: String, routeId: String) {
        homeAndAccountCoordinator.deleteServerRoute(serverId, routeId)
    }

    /** 将账号置顶到「谁在看」列表首位。 */
    fun promoteAccount(serverId: String) {
        homeAndAccountCoordinator.promoteAccount(serverId)
    }

    /** 统计当前本地缓存占用并刷新设置页展示。 */
    fun refreshCacheStatus() {
        appMaintenanceCoordinator.refreshCacheStatus()
    }

    /** 彻底清除本地缓存（元数据、榜单、首页/视图快照、在线弹幕、BIF 缩略图与 Coil 图片缓存）。 */
    fun clearMediaCache() {
        mediaPrefetcher.clear()
        homeAndAccountCoordinator.clearMemoryCaches()
        libraryBrowseCoordinator.clearMemoryCache()
        appMaintenanceCoordinator.clearDiskCache()
    }

    /** 导出账号与设置到本地备份文件。 */
    fun exportBackup() {
        appMaintenanceCoordinator.exportBackup()
    }

    /** 生成实时备份快照 JSON（供手机扫码下载即时生成）。 */
    suspend fun exportBackupSnapshotJson(): String =
        appMaintenanceCoordinator.exportBackupSnapshotJson()

    private suspend fun onBackupRestored(res: app.cineark.tv.core.data.backup.BackupManager.BackupResult) {
        settingsStore.reload()
        val servers = graph.serverRepository.servers()
        updateUiState {
            it.copy(
                servers = servers,
                backupStatus = "已恢复 ${res.accountCount} 个账号与 ${res.settingCount} 项设置",
            )
        }
        loadServerHome(servers.firstOrNull())
    }

    /** 确认恢复手机扫码上传的备份数据（仅在用户按下「确认覆盖」后写入数据库与设置）。 */
    suspend fun applyRestoredBackup(
        data: app.cineark.tv.core.data.backup.BackupManager.RestoreData,
        onSuccess: () -> Unit = {},
    ): Result<app.cineark.tv.core.data.backup.BackupManager.BackupResult> =
        appMaintenanceCoordinator.applyRestoredBackup(
            data = data,
            onRestored = ::onBackupRestored,
            onSuccess = onSuccess,
        )

    /** 从本地备份文件恢复账号与设置，并立即刷新内存态与首页。 */
    fun restoreBackup(onSuccess: () -> Unit = {}) {
        appMaintenanceCoordinator.restoreBackup(
            onRestored = ::onBackupRestored,
            onSuccess = onSuccess,
        )
    }

    /** 测试 TMDB 连接（发一次轻量查询）。 */
    fun testTmdbConnection() {
        appMaintenanceCoordinator.testTmdbConnection()
    }

    /** 载入收藏列表（首页「收藏」标签 / 收藏页）。 */
    fun loadFavorites() {
        libraryBrowseCoordinator.loadFavorites()
    }

    /** 收藏/取消收藏当前条目（详情页 ♡ 按钮）；成功后刷新收藏列表。 */
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) {
        detailsNavigationCoordinator.toggleFavorite(onResult)
    }

    /** 消费已展示的详情页一次性提示，防止切入其它剧集详情页时重复弹出。 */
    fun consumeDetailsNotice(tick: Int) {
        detailsNavigationCoordinator.consumeDetailsNotice(tick)
    }

    /** 收藏/取消收藏任意条目（详情页主体或选集长按菜单）；同步服务器并刷新状态。 */
    fun toggleItemFavorite(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        detailsNavigationCoordinator.toggleItemFavorite(item, onResult)
    }

    /** 详情页：载入剧集的季列表（series 类型条目）并默认选第一季。 */
    fun loadSeasons(seriesId: String) {
        detailsNavigationCoordinator.loadSeasons(seriesId)
    }

    /** 详情页/播放页抽屉：切换季并载入该季集列表。 */
    fun selectSeason(seasonId: String) {
        detailsNavigationCoordinator.selectSeason(seasonId)
    }

    private fun reportError(action: String, e: Throwable): String {
        android.util.Log.e("CineArkVM", "$action failed", e)
        return e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    /** 添加服务器账号（先存未登录占位，登录在 loginServer 完成）。 */
    fun addServer(name: String, baseUrl: String, type: app.cineark.tv.core.auth.store.db.ServerType, onDone: () -> Unit = {}) {
        homeAndAccountCoordinator.addServer(name, baseUrl, type, onDone)
    }

    /** 登录服务器：登录前自动探测 Emby vs Jellyfin 类型，成功则同步资料并设为活动。 */
    fun loginServer(server: MediaServer, username: String, password: String, onDone: (MediaServer) -> Unit = {}) {
        homeAndAccountCoordinator.loginServer(server, username, password, onDone)
    }

    /** 选中服务器 → 拉库 + Resume + Views。 */
    fun openServer(server: MediaServer) {
        loadServerHome(server)
    }

    /** 进入「媒体库」标签时若目录尚未拉取则按需补拉服务器全部媒体库视图。 */
    fun refreshLibraryViewsIfNeeded() {
        libraryBrowseCoordinator.refreshLibraryViewsIfNeeded()
    }

    /** 打开指定媒体库视图或全库分页浏览。 */
    fun openLibraryView(
        view: app.cineark.tv.feature.server.MediaLibraryView?,
        typeFilter: app.cineark.tv.feature.server.ItemType? = null,
    ) {
        libraryBrowseCoordinator.openLibraryView(view, typeFilter)
    }

    /** 媒体库排序 / 筛选 / 归组合集变更：向服务端全库重新拉取第 0 页，保证 4000+ 大库排序准确。 */
    fun reloadLibraryWithOptions(
        sortBy: String,
        descending: Boolean,
        collapseBoxSetItems: Boolean,
        filters: String?,
        typeOverride: app.cineark.tv.feature.server.ItemType? = null,
    ) {
        libraryBrowseCoordinator.reloadLibraryWithOptions(
            sortBy = sortBy,
            descending = descending,
            collapseBoxSetItems = collapseBoxSetItems,
            filters = filters,
            typeOverride = typeOverride,
        )
    }

    /** 媒体库滚动触底加载下一页（每次追加 100 条直到拉完 TotalRecordCount）。 */
    fun loadMoreLibrary() {
        libraryBrowseCoordinator.loadMoreLibrary()
    }

    /** 打开条目详情：并发拉取单条完整详情（4K/DV/音轨/演职员）+ TMDB 元数据 + 相似推荐；若开启媒体预取则后台预热流地址。 */
    fun openItem(item: LibraryItem) {
        openItemOnServer(_uiState.value.activeServer, item, fromCrossServer = false)
    }

    /** 从详情页点击「更多类似的」时沿用当前详情页所在服务器，避免跨服 ID 误查主服导致 404。 */
    fun openSimilarItem(item: LibraryItem) {
        val srv = detailServer()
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
        prefetchJob?.cancel()
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        detailsNavigationCoordinator.cancelEpisodes()
        detailsNavigationCoordinator.loadItemOnServer(targetServer, item, fromCrossServer)
    }

    /** 标记/取消已看当前条目（详情页 ✓ 按钮）；同步服务器并刷新续播列表。 */
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) {
        detailsNavigationCoordinator.togglePlayed(onResult)
    }

    /** 标记/取消已看任意条目（详情页主体或选集长按菜单）；同步更新剧集列表与续播状态。 */
    fun toggleItemPlayed(item: LibraryItem, onResult: (Boolean) -> Unit = {}) {
        detailsNavigationCoordinator.toggleItemPlayed(item, onResult)
    }

    /** 打开演职员详情页：优先按 serverPersonId/名字查询服务器作品（电影/剧集 + 单集），并用 TMDB 人物信息补全简介与代表作。 */
    fun openPerson(member: CastMember) {
        detailsNavigationCoordinator.openPerson(member)
    }

    /** 跨服务器 + 同服务器其它媒体库「搜索其它版本」：按 ProviderIds + 标题/年份匹配同源可播副本。 */
    fun searchCrossServerVersions() {
        crossServerAndSearchCoordinator.searchCrossServerVersions(detailServer())
    }

    /** 播放跨服务器候选版本。 */
    fun playCrossServerCandidate(candidate: CrossServerVersionCandidate) {
        detailsNavigationCoordinator.setDetailServer(candidate.server)
        autoNextSuppressedItemId = null
        _currentSession.value = PlayerSession(item = candidate.item, activeVersionId = candidate.version?.id)
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            startPlayback(candidate.server, candidate.item, candidate.version)
        }
    }

    /** 删除「继续观看」记录（长按菜单「删除该继续播放」）：重置服务器续播位置并清本地进度。 */
    fun removeFromResume(item: LibraryItem) {
        detailsNavigationCoordinator.removeFromResume(item)
    }

    /** 刷新服务端「继续观看」列表并同步首页磁盘缓存。 */
    private suspend fun refreshResumeFromServer(server: MediaServer) {
        homeAndAccountCoordinator.refreshResumeFromServer(server)
    }

    /** 播放某条目（支持指定多版本 MediaVersion 与起播预选音轨）：注入外挂字幕 + 默认视频/字幕选流 + 服务端进度上报 + 剧集连播。 */
    fun play(
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
    ) {
        val server = detailServer() ?: return
        autoNextSuppressedItemId = null
        _currentSession.value = PlayerSession(item = item, activeVersionId = version?.id)
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch { startPlayback(server, item, version, preferredAudio = preferredAudio) }
    }

    /** 播放页内切换视频版本，保留当前播放进度无感重载。 */
    fun switchPlaybackVersion(version: MediaVersion) {
        val item = _currentSession.value?.item ?: return
        val server = detailServer() ?: return
        val curPos = _controller.value?.player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        autoNextSuppressedItemId = null
        _currentSession.value = PlayerSession(item = item, activeVersionId = version.id)
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            startPlayback(server, item, version, overrideResumeMs = curPos)
        }
    }

    /** 播放失败时一键重试（可选强制 FFmpeg 音频软解）。 */
    fun retryPlayback(preferFfmpeg: Boolean = false) {
        if (preferFfmpeg) settingsStore.setFfmpegAudioDecode(true)
        val ctrl = _controller.value
        if (ctrl != null) {
            ctrl.retryLast(forceFfmpeg = preferFfmpeg)
            return
        }
        val session = _currentSession.value ?: return
        val ver = session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
        play(session.item, ver)
    }

    /** 用户在结尾倒计时卡片点击「取消」后，抑制当前集的自动连播。 */
    fun setAutoNextSuppressed(itemId: String?) {
        autoNextSuppressedItemId = itemId
    }

    /** 单集直达播放或打开详情时自动补拉同季选集列表，确保选集抽屉与自动连播可用。 */
    private suspend fun ensureEpisodesLoadedForEpisode(server: MediaServer, ep: LibraryItem) {
        detailsNavigationCoordinator.ensureEpisodesLoadedForEpisode(server, ep)
    }

    private suspend fun resolvePlaySourceCached(
        server: MediaServer,
        item: LibraryItem,
        chosenVersion: MediaVersion?,
        consume: Boolean = false,
    ): PlaySource {
        val cached = if (consume) {
            mediaPrefetcher.consumeSource(server.id, item.id, chosenVersion?.id)
        } else {
            mediaPrefetcher.getCachedSource(server.id, item.id, chosenVersion?.id)
        }
        if (cached != null) return cached
        return graph.serverRepository.playSource(
            server = server,
            itemId = item.id,
            mediaSourceId = chosenVersion?.id,
            externalSubtitles = chosenVersion?.externalSubtitles.orEmpty(),
        ).also { src ->
            if (!consume && settingsStore.state.value.mediaPrefetch) {
                mediaPrefetcher.putSource(server.id, item.id, chosenVersion?.id, src)
            }
        }
    }

    private suspend fun prefetchForItem(server: MediaServer, rawItem: LibraryItem) {
        val target: LibraryItem = when (rawItem.type) {
            ItemType.MOVIE, ItemType.EPISODE -> rawItem
            ItemType.SERIES -> {
                val existingEps = _uiState.value.episodes
                val ep = resolveCurrentWatchingEpisode(existingEps, rawItem, _uiState.value.lastPlayedEpisodeId)
                    ?: run {
                        val firstSeason = runCatching { graph.serverRepository.seasons(server, rawItem.id) }.getOrNull()?.firstOrNull()
                        if (firstSeason != null) {
                            runCatching { graph.serverRepository.episodes(server, firstSeason.id, rawItem.id) }.getOrNull()?.firstOrNull()
                        } else null
                    }
                    ?: return
                if (ep.mediaVersions.isEmpty()) {
                    runCatching { graph.serverRepository.itemDetail(server, ep.id) }.getOrNull() ?: ep
                } else ep
            }
            else -> return
        }
        val chosenVersion = selectDefaultVideoVersion(
            target.mediaVersions,
            VideoVersionRule.fromSettings(settingsStore.state.value),
        )
        val source = runCatching { resolvePlaySourceCached(server, target, chosenVersion) }.getOrNull() ?: return
        mediaPrefetcher.warmStreamHead(source)
    }

    private suspend fun startPlayback(
        server: MediaServer,
        rawItem: LibraryItem,
        version: MediaVersion? = null,
        overrideResumeMs: Long? = null,
        preferredAudio: MediaAudioTrack? = null,
    ) {
        try {
        _uiState.value = _uiState.value.copy(loading = true, error = null)
        // 若传入的是剧集（Series）或季（Season），自动解析具体可播单集（优先有续播或未看首集），避免直接请求 Series ID 导致黑屏。
        val resolvedItem = when (rawItem.type) {
            ItemType.SERIES -> {
                val existingEps = _uiState.value.episodes
                val candidate = resolveCurrentWatchingEpisode(existingEps, rawItem, _uiState.value.lastPlayedEpisodeId)
                if (candidate != null) {
                    candidate
                } else {
                    val seasons = runCatching { graph.serverRepository.seasons(server, rawItem.id) }.getOrDefault(emptyList())
                    val firstSeason = seasons.firstOrNull()
                    val eps = if (firstSeason != null) {
                        runCatching { graph.serverRepository.episodes(server, firstSeason.id, rawItem.id) }.getOrDefault(emptyList())
                    } else emptyList()
                    if (seasons.isNotEmpty()) {
                        _uiState.value = _uiState.value.copy(
                            seasons = seasons,
                            selectedSeasonId = firstSeason?.id,
                            episodes = eps,
                        )
                    }
                    resolveCurrentWatchingEpisode(eps, rawItem, _uiState.value.lastPlayedEpisodeId)
                        ?: run {
                            _uiState.value = _uiState.value.copy(loading = false, error = "未找到可播放的分集")
                            return
                        }
                }
            }
            ItemType.SEASON -> {
                val eps = runCatching { graph.serverRepository.episodes(server, rawItem.id, rawItem.seriesId) }.getOrDefault(emptyList())
                eps.firstOrNull { !it.userDataPlayed } ?: eps.firstOrNull() ?: run {
                    _uiState.value = _uiState.value.copy(loading = false, error = "该季暂无可播放分集")
                    return
                }
            }
            else -> rawItem
        }
        val item = if (resolvedItem.mediaVersions.isEmpty() ||
            resolvedItem.chapters.isEmpty() ||
            (resolvedItem.type == ItemType.EPISODE && resolvedItem.seasonId.isNullOrBlank() && resolvedItem.seriesId.isNullOrBlank())
        ) {
            runCatching { graph.serverRepository.itemDetail(server, resolvedItem.id) }.getOrNull() ?: resolvedItem
        } else resolvedItem
        if (item.type == ItemType.EPISODE) {
            val cur = _uiState.value
            val sameSeries = cur.currentItem?.id == item.seriesId ||
                cur.currentItem?.seriesId == item.seriesId ||
                cur.currentItem?.id == item.id ||
                cur.episodes.any { it.id == item.id }
            if (sameSeries) {
                val curItem = cur.currentItem
                val nextCur = if (curItem != null && curItem.type == ItemType.EPISODE) {
                    syncCurrentEpisodeMetadata(curItem, item)
                } else curItem
                val nextPreview = if (curItem?.type == ItemType.SERIES) item else cur.detailsPreviewEpisode
                _uiState.value = cur.copy(
                    currentItem = nextCur,
                    lastPlayedEpisodeId = item.id,
                    detailsPreviewEpisode = nextPreview,
                )
            }
            viewModelScope.launch { ensureEpisodesLoadedForEpisode(server, item) }
        }
        val s = settingsStore.state.value
        // 按设置项多维度「默认视频版本」规则自动优选；若用户显式选择版本则优先生效。
        val chosenVersion = version ?: selectDefaultVideoVersion(
            item.mediaVersions,
            VideoVersionRule.fromSettings(s),
        )
        val source = resolvePlaySourceCached(server, item, chosenVersion, consume = true)
        val durationMs = (item.runTicks ?: 0L) / 10_000L
        val localPos = runCatching { graph.playbackPositionDao.get(server.id, item.id) }.getOrNull()
        currentCoroutineContext().ensureActive()
        val ctrl = PlayerController(
            context = getApplication(),
            danmakuRepo = danmakuRepo,
            introRepo = introRepo,
            positionDao = graph.playbackPositionDao,
            baseHttpClient = graph.httpClient,
        )
        ctrl.setResumeIdentity(item.id, server.id, durationMs)
        val serverResumeMs = (item.playbackPositionTicks ?: 0L) / 10_000L
        val resumeMs = resolveResumePositionMs(
            overrideResumeMs = overrideResumeMs,
            serverPlayed = item.userDataPlayed,
            serverResumeMs = serverResumeMs,
            localPosition = localPos,
            durationMs = durationMs,
        )

        // 接线服务端进度上报（严格串行，独立 IO 作用域保证退出/释放不丢最终 Stopped 与 setPlayed）。
        val srcId = source.mediaSourceId?.takeIf { it.isNotBlank() }
            ?: chosenVersion?.id
            ?: item.mediaVersions.firstOrNull()?.id
            ?: item.id
        val playSessionId = source.playSessionId?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().replace("-", "")
        val reportMutex = Mutex()
        val sessionStopped = AtomicBoolean(false)
        val playbackEpoch = accountEpoch
        ctrl.setProgressReporter { posMs, durMs, isPaused, stopped, completed ->
            val effectiveDur = if (durMs > 0L) durMs else durationMs
            val watched = completed || (effectiveDur > 0L && posMs >= effectiveDur * 0.90)
            val reportMs = if (watched && effectiveDur > 0L) maxOf(posMs, effectiveDur) else posMs.coerceAtLeast(0L)
            val ticks = reportMs * 10_000L
            if (stopped) {
                if (!sessionStopped.compareAndSet(false, true)) return@setProgressReporter
                if (playbackEpoch == accountEpoch) {
                    updateItemProgressLocally(item, posMs, effectiveDur, watched, server.id == _uiState.value.activeServer?.id)
                }
                playbackReportScope.launch {
                    reportMutex.withLock {
                        runCatching {
                            graph.serverRepository.reportPlaybackStopped(server, item.id, srcId, ticks, playSessionId)
                        }
                        if (watched) {
                            runCatching {
                                graph.serverRepository.setPlayed(server, item.id, true)
                            }
                        }
                    }
                    viewModelScope.launch refresh@{
                        if (playbackEpoch != accountEpoch) return@refresh
                        if (server.id == _uiState.value.activeServer?.id) {
                            refreshResumeFromServer(server)
                        }
                        refreshSeriesEpisodesAfterPlayback(server, item)
                    }
                }
            } else {
                if (sessionStopped.get()) return@setProgressReporter
                playbackReportScope.launch {
                    reportMutex.withLock {
                        if (!sessionStopped.get()) {
                            runCatching {
                                graph.serverRepository.reportPlaybackProgress(server, item.id, srcId, ticks, isPaused, playSessionId)
                            }
                        }
                    }
                }
            }
        }
        // 播放结束：先更新本地已看状态；剧集有下一集且未取消时自动连播，否则通知退出回详情页。
        ctrl.setOnPlaybackEnded {
            if (playbackEpoch != accountEpoch) return@setOnPlaybackEnded
            updateItemProgressLocally(item, durationMs, durationMs, watched = true, updateHome = server.id == _uiState.value.activeServer?.id)
            val (action, nextEp) = resolvePlaybackEndedAction(
                currentItemId = item.id,
                episodes = _uiState.value.episodes,
                suppressedItemId = autoNextSuppressedItemId,
            )
            if (action == PlaybackEndedAction.AUTO_PLAY_NEXT && nextEp != null) {
                val cur = _uiState.value
                val curItem = cur.currentItem
                if (curItem?.type == ItemType.EPISODE) {
                    _uiState.value = cur.copy(
                        currentItem = syncCurrentEpisodeMetadata(curItem, nextEp),
                        lastPlayedEpisodeId = nextEp.id,
                    )
                } else {
                    _uiState.value = cur.copy(
                        lastPlayedEpisodeId = nextEp.id,
                        detailsPreviewEpisode = if (curItem?.type == ItemType.SERIES) nextEp else cur.detailsPreviewEpisode,
                    )
                }
                play(nextEp)
            } else {
                _playbackCompleted.value += 1
            }
        }

        val isHls = source.container.equals("ts", ignoreCase = true) ||
            source.container.equals("m3u8", ignoreCase = true) ||
            source.streamUrl.contains(".m3u8", ignoreCase = true)
        val bufferConfig = resolvePlaybackBufferConfig(
            settings = s,
            streamBitrateBps = chosenVersion?.bitrate,
            largeMemoryClassMb = queryLargeMemoryClassMb(getApplication()),
            totalRamMb = queryTotalRamMb(getApplication()),
            isHls = isHls,
        )
        ctrl.prepare(
            source = source,
            resumeFromMs = resumeMs,
            preferFfmpegAudio = s.ffmpegAudioDecode,
            bufferConfig = bufferConfig,
        )
        if (preferredAudio != null) {
            ctrl.setPreferredAudio(
                PreferredAudioSpec(
                    audioOrderIndex = preferredAudio.audioOrderIndex,
                    language = preferredAudio.language,
                    channels = preferredAudio.channels,
                    codec = preferredAudio.codec,
                ),
            )
        }
        ctrl.setAssFontScaleForLabel(s.subtitleSize)
        loadIntroForController(server, ctrl, item, durationMs, s.introDataSource)
        playbackReportScope.launch {
            reportMutex.withLock {
                if (!sessionStopped.get()) {
                    runCatching {
                        graph.serverRepository.reportPlaybackStart(server, item.id, srcId, resumeMs * 10_000L, playSessionId)
                    }
                }
            }
        }
        val autoSkip = s.introSkipBehavior == "自动跳过"
        ctrl.applyUserPrefs(s.skipIntro && autoSkip, s.skipOutro && autoSkip, s.danmakuOpacity)
        ctrl.applyDanmakuStyle(s.danmakuOpacity, s.danmakuFontSize, s.danmakuSpeed, s.danmakuArea)
        ctrl.setDanmakuEnabled(s.danmakuEnabled && s.danmakuAutoEnable)
        ctrl.setSubtitlePolicy(s.subtitleEnabled, s.preferredSubtitleVersion)
        if (s.danmakuEnabled && s.danmakuAutoEnable) {
            val ep = (item.indexNumber ?: 1)
            ctrl.loadDanmaku(
                animeName = item.seriesName ?: item.name,
                episode = ep,
                durationMs = durationMs,
                sourceSetting = s.danmakuSource,
                customBaseUrl = s.danmakuCustomUrl,
                seasonNumber = item.parentIndexNumber,
                releaseYear = item.year,
            )
        }
        publishPlayback(ctrl, item, activeVersionId = chosenVersion?.id, source = source, server = server)
        // 若开启媒体预取，延迟 4s 避开首帧抢带宽，在后台预取下一集流头。
        if (s.mediaPrefetch) {
            val eps = _uiState.value.episodes
            val nextIdx = eps.indexOfFirst { it.id == item.id } + 1
            if (nextIdx in 1 until eps.size) {
                val nextEp = eps[nextIdx]
                prefetchJob?.cancel()
                prefetchJob = viewModelScope.launch {
                    delay(4_000)
                    prefetchForItem(server, nextEp)
                }
            }
        }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = "${t.javaClass.simpleName}: ${t.localizedMessage ?: t.message ?: "加载播放源失败"}"
            android.util.Log.e("CineArkPlayer", "startPlayback failed: $msg", t)
            _currentSession.value = _currentSession.value?.copy(setupError = msg)
            _uiState.value = _uiState.value.copy(loading = false, error = msg)
        }
    }

    private fun loadIntroForController(
        server: MediaServer,
        ctrl: PlayerController,
        item: LibraryItem,
        durationMs: Long,
        preferredSource: String,
    ) {
        viewModelScope.launch {
            val scopeKey = buildIntroMarkScopeKey(server.id, item)
            val manualMarkDeferred = async {
                runCatching { graph.introManualMarkDao.get(scopeKey) }.getOrNull()
            }
            val serverSegsDeferred = async {
                runCatching { graph.serverRepository.mediaSegments(server, item.id, durationMs) }.getOrDefault(emptyList())
            }
            val seriesDetailDeferred = async {
                if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) {
                    val cur = _uiState.value.currentItem
                    if (cur != null && cur.id == item.seriesId &&
                        (!cur.tvdbId.isNullOrBlank() || !cur.tmdbId.isNullOrBlank() || !cur.imdbId.isNullOrBlank())
                    ) {
                        cur
                    } else {
                        runCatching { graph.serverRepository.itemDetail(server, item.seriesId) }.getOrNull()
                    }
                } else null
            }

            val manualMark = manualMarkDeferred.await()
            val serverFromApi = serverSegsDeferred.await()
            val seriesDetail = seriesDetailDeferred.await()

            val markerChapters = ChapterIntroParser.parseServerMarkerChapters(item.chapters, durationMs)
            val keywordChapters = ChapterIntroParser.parseKeywordChapters(item.chapters, durationMs)

            val allGenres = (item.genres + seriesDetail?.genres.orEmpty()).map { it.lowercase() }
            val isAnimeHint = allGenres.any { g ->
                "anime" in g || "animation" in g || "动画" in g || "动漫" in g || "番剧" in g
            }
            val queryTitle = item.seriesName?.takeIf { it.isNotBlank() } ?: seriesDetail?.name?.takeIf { it.isNotBlank() } ?: item.name

            val req = IntroLookupRequest(
                itemId = item.id,
                title = queryTitle,
                seriesId = item.seriesId,
                tvdbId = seriesDetail?.tvdbId?.takeIf { it.isNotBlank() } ?: item.tvdbId,
                tmdbId = seriesDetail?.tmdbId?.takeIf { it.isNotBlank() } ?: item.tmdbId,
                imdbId = seriesDetail?.imdbId?.takeIf { it.isNotBlank() } ?: item.imdbId,
                seasonNumber = item.parentIndexNumber,
                episodeNumber = item.indexNumber,
                durationMs = durationMs,
                isAnimeHint = isAnimeHint,
                preferredSource = preferredSource,
                manualSegments = manualMark?.toIntroSegments(durationMs).orEmpty(),
                serverSegments = serverFromApi + markerChapters,
                chapterSegments = keywordChapters,
            )
            ctrl.loadIntro(req)
        }
    }

    /** 保存本地手动片头片尾标记（剧集按季共享并自动沿用；片尾按距结尾偏移存储以适配集长差异）。 */
    fun saveManualIntroMark(
        item: LibraryItem,
        introStartMs: Long? = null,
        introEndMs: Long? = null,
        outroStartMs: Long? = null,
        durationMs: Long,
    ) {
        val serverId = _currentSession.value?.playSource?.let { _uiState.value.activeServer?.id } ?: _uiState.value.activeServer?.id
        val scopeKey = buildIntroMarkScopeKey(serverId, item)
        val title = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name
        viewModelScope.launch {
            val prev = runCatching { graph.introManualMarkDao.get(scopeKey) }.getOrNull()
            val nextIntroStart = introStartMs ?: prev?.introStartMs ?: 0L
            val nextIntroEnd = introEndMs ?: prev?.introEndMs
            val nextOutroStart = outroStartMs ?: prev?.outroStartMs
            val nextOutroOffset = if (outroStartMs != null && durationMs > outroStartMs) {
                (durationMs - outroStartMs).coerceAtLeast(1L)
            } else {
                prev?.outroOffsetFromEndMs
            }
            val updated = IntroManualMark(
                scopeKey = scopeKey,
                title = title,
                introStartMs = nextIntroStart,
                introEndMs = nextIntroEnd,
                outroOffsetFromEndMs = nextOutroOffset,
                outroStartMs = nextOutroStart,
                updatedAt = System.currentTimeMillis(),
            )
            runCatching { graph.introManualMarkDao.upsert(updated) }
            _controller.value?.applyManualIntroMark(updated, durationMs)
        }
    }

    /** 清除当前季/片手动片头片尾标记并重新加载自动来源。 */
    fun clearManualIntroMark(item: LibraryItem, durationMs: Long) {
        val server = _uiState.value.activeServer
        val scopeKey = buildIntroMarkScopeKey(server?.id, item)
        viewModelScope.launch {
            runCatching { graph.introManualMarkDao.delete(scopeKey) }
            val ctrl = _controller.value ?: return@launch
            ctrl.applyManualIntroMark(null, durationMs)
            if (server != null) {
                loadIntroForController(server, ctrl, item, durationMs, settingsStore.state.value.introDataSource)
            }
        }
    }

    private fun publishPlayback(
        ctrl: PlayerController,
        item: LibraryItem,
        activeVersionId: String? = null,
        source: PlaySource? = null,
        server: MediaServer? = null,
    ) {
        _controller.value?.release()
        windowFocusTracker.reset()
        _currentSession.value = PlayerSession(
            item = item,
            activeVersionId = activeVersionId,
            playSource = source,
            server = server,
        )
        _controller.value = ctrl
        _uiState.value = _uiState.value.copy(loading = false)
    }

    /** 播完或中断停止后即时同步本地状态，返回详情页/选集立即可见准确已看与续播进度。 */
    private fun updateItemProgressLocally(item: LibraryItem, positionMs: Long, durationMs: Long, watched: Boolean, updateHome: Boolean) {
        if (item.type == ItemType.OTHER) return
        val cur = _uiState.value
        val nextTicks = if (watched || positionMs <= 0L) null else positionMs * 10_000L
        val mark: (LibraryItem) -> LibraryItem = { target ->
            if (target.id == item.id) {
                target.copy(
                    userDataPlayed = watched || target.userDataPlayed,
                    playbackPositionTicks = nextTicks,
                    runTicks = target.runTicks ?: durationMs.takeIf { it > 0L }?.let { it * 10_000L },
                )
            } else target
        }
        val nextEpisodes = cur.episodes.map(mark)
        val nextResume = if (watched) {
            cur.resumeItems.filterNot { it.id == item.id }
        } else {
            cur.resumeItems.map(mark)
        }
        val matchesCurrentSeries = item.type == ItemType.EPISODE && (
            cur.currentItem?.id == item.seriesId ||
                cur.currentItem?.seriesId == item.seriesId ||
                cur.currentItem?.id == item.id ||
                cur.episodes.any { it.id == item.id }
            )
        val nextLastPlayedId = if (matchesCurrentSeries) item.id else cur.lastPlayedEpisodeId
        val activeEp = if (matchesCurrentSeries) {
            resolveCurrentWatchingEpisode(nextEpisodes, cur.currentItem?.let(mark), nextLastPlayedId)
        } else null
        val nextCurrentItem = if (matchesCurrentSeries && cur.currentItem?.type == ItemType.EPISODE && activeEp != null) {
            syncCurrentEpisodeMetadata(cur.currentItem, activeEp)
        } else {
            cur.currentItem?.let(mark)
        }
        val nextPreview = if (matchesCurrentSeries && cur.currentItem?.type == ItemType.SERIES && activeEp != null) {
            val prev = cur.detailsPreviewEpisode
            if (prev != null && prev.id == activeEp.id && activeEp.mediaVersions.isEmpty()) {
                activeEp.copy(mediaVersions = prev.mediaVersions)
            } else activeEp
        } else {
            cur.detailsPreviewEpisode?.let(mark)
        }
        _uiState.value = cur.copy(
            currentItem = nextCurrentItem,
            items = if (updateHome) cur.items.map(mark) else cur.items,
            episodes = nextEpisodes,
            lastPlayedEpisodeId = nextLastPlayedId,
            detailsPreviewEpisode = nextPreview,
            resumeItems = if (updateHome) nextResume else cur.resumeItems,
        )
    }

    /** 播放上报落定后刷新当前详情页选集列表，确保分集已看/续播进度与服务器一致。 */
    private suspend fun refreshSeriesEpisodesAfterPlayback(server: MediaServer, item: LibraryItem) {
        detailsNavigationCoordinator.refreshSeriesEpisodesAfterPlayback(server, item)
    }

    /** cineark://open deep link。 */
    fun deepLinkOpen(itemId: String) {
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            val server = _uiState.value.activeServer ?: graph.serverRepository.activeServer() ?: return@launch
            val item = graph.serverRepository.itemDetail(server, itemId)
                ?: runCatching { graph.serverRepository.browse(server).firstOrNull { it.id == itemId } }.getOrNull()
                ?: return@launch
            ensureActive()
            detailsNavigationCoordinator.setDetailServer(server)
            if (_uiState.value.currentItem?.id != item.id) {
                _uiState.value = _uiState.value.copy(currentItem = item)
            }
            startPlayback(server, item)
            _navigateToPlayer.value += 1
        }
    }

    /** 清空搜索结果与进行中的搜索请求。 */
    fun clearSearch() {
        crossServerAndSearchCoordinator.clearSearch()
    }

    /** 关键词实时搜索：保留上一帧结果防闪烁，并发增量刷新当前/全部已登录媒体库与 TMDB/外部源。 */
    fun search(query: String) {
        crossServerAndSearchCoordinator.search(query)
    }

    /** 从搜索命中打开详情：拉聚合元数据。 */
    fun openSearchHit(hit: app.cineark.tv.feature.metadata.providers.TmdbProvider.SearchHit) {
        crossServerAndSearchCoordinator.cancelSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        prefetchJob?.cancel()
        detailsNavigationCoordinator.loadSearchHit(hit)
    }

    /**
     * 打开首页 TMDB / 豆瓣公共榜单条目详情：
     * 1) 立即展示榜单基础元信息，2) 并发拉取完整 TMDB/豆瓣/维基详情，3) 自动在已配置服务器中匹配可播放条目。
     */
    fun openChartWork(work: ChartWork) {
        crossServerAndSearchCoordinator.cancelSearch()
        prefetchJob?.cancel()
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        detailsNavigationCoordinator.loadChartWork(work)
    }

    /**
     * Hero 缩略图焦点切换：防抖 700ms 后自动拉取 IMDb/TMDB 评分聚合信息，
     * 并解析本地预告片 / RemoteTrailers / IMDb / 豆瓣直链宣传片用于背景自动静默播发。
     */
    fun onHeroItemFocused(item: LibraryItem) {
        homeAndAccountCoordinator.onHeroItemFocused(item)
    }

    /** 载入外部视频（当前条目的 IMDb tt 播放源 / 豆瓣预告片）。 */
    fun loadExternalVideos() {
        detailsNavigationCoordinator.loadExternalVideos()
    }

    /** 播放一个外部视频 URL（预告片/IMDb）。 */
    fun playExternal(url: String) {
        playbackJob?.cancel()
        val source = app.cineark.tv.feature.server.PlaySource("ext", url, "mp4", directPlay = true)
        val ctrl = PlayerController(
            context = getApplication(),
            danmakuRepo = danmakuRepo,
            introRepo = introRepo,
            positionDao = graph.playbackPositionDao,
            baseHttpClient = graph.httpClient,
        )
        ctrl.setOnPlaybackEnded { _playbackCompleted.value += 1 }
        val isHls = source.streamUrl.contains(".m3u8", ignoreCase = true)
        val bufferConfig = resolvePlaybackBufferConfig(
            settings = settingsStore.state.value,
            streamBitrateBps = null,
            largeMemoryClassMb = queryLargeMemoryClassMb(getApplication()),
            totalRamMb = queryTotalRamMb(getApplication()),
            isHls = isHls,
        )
        ctrl.prepare(source = source, bufferConfig = bufferConfig)
        val title = _uiState.value.externalVideos.firstOrNull { it.url == url }?.title ?: "预告片"
        publishPlayback(ctrl, LibraryItem("ext", title, app.cineark.tv.feature.server.ItemType.OTHER))
    }

    fun onWindowFocus(hasFocus: Boolean) {
        val ctrl = _controller.value ?: return
        val p = ctrl.player ?: return
        if (hasFocus) {
            if (windowFocusTracker.onFocusGained()) p.play()
        } else {
            if (windowFocusTracker.onFocusLost(p.playWhenReady)) p.pause()
            ctrl.flushPausedProgress()
        }
    }

    /** Activity 进入后台时暂停并立即补报当前播放进度。 */
    fun onActivityStop() {
        val ctrl = _controller.value ?: return
        val p = ctrl.player
        if (p != null && p.playWhenReady) {
            windowFocusTracker.onFocusLost(true)
            p.pause()
        }
        ctrl.flushPausedProgress()
    }

    /** 退出播放页时保存进度并释放 ExoPlayer，避免后台继续出声。 */
    fun stopPlayback() {
        if (playbackJob?.isActive == true) _uiState.value = _uiState.value.copy(loading = false)
        playbackJob?.cancel()
        prefetchJob?.cancel()
        windowFocusTracker.reset()
        autoNextSuppressedItemId = null
        _controller.value?.release()
        _controller.value = null
        _currentSession.value = null
    }

    /** 检查 GitHub Releases 更新并自动下载安装匹配 ABI 的安装包（含 SHA-256 校验与进度提示）。 */
    fun checkUpdate() {
        appMaintenanceCoordinator.checkUpdate()
    }

    override fun onCleared() {
        super.onCleared()
        stopPlayback()
    }
}
