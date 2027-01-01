package app.cineark.tv.feature.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.cineark.tv.app.AppGraph
import app.cineark.tv.core.auth.ActiveAccountStore
import app.cineark.tv.core.auth.model.AccountAvatar
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.feature.server.discovery.ServerDiscoveryInitializer
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.clearItemFavoriteOverride
import app.cineark.tv.feature.state.forAccount
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import app.cineark.tv.feature.search.CrossServerAndSearchCoordinator
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.details.DetailsNavigationCoordinator
import app.cineark.tv.feature.home.HomeAndAccountCoordinator
import app.cineark.tv.feature.library.LibraryBrowseCoordinator
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.player.PlaybackSessionCoordinator
import app.cineark.tv.feature.player.PlayerController
import app.cineark.tv.feature.search.SearchHistoryStore
import app.cineark.tv.feature.player.SeekThumbnailSession
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.HomeUiState
import app.cineark.tv.feature.state.PersonalShelfUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.LibraryUiState
import app.cineark.tv.feature.state.SearchUiState
import app.cineark.tv.feature.state.MaintenanceUiState
import app.cineark.tv.feature.state.applyIsolatedAccountMode
import app.cineark.tv.feature.state.applyItemFavoriteLocally
import app.cineark.tv.feature.state.applyItemPlayedLocally
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyResumeRemovedLocally
import app.cineark.tv.feature.state.applyRouteFailover
import app.cineark.tv.feature.state.applyStartupSnapshot
import app.cineark.tv.feature.state.commitHomeSnapshot

/**
 * 主 ViewModel 门面：统一对外暴露 7 个按领域拆分的只读状态流与兼容全量 [uiState]，
 * 编排 `accountEpoch`、跨域任务取消顺序、切号重置与生命周期收尾；
 * 领域状态与协程分别由 [MainStateStore]、[StartupSessionLoader]、[PersonalShelfCoordinator] 及各业务 Coordinator 维护。
 */
class MainViewModel(
    app: Application,
    private val graph: AppGraph,
    private val disableExoFrameRateSwitching: () -> Boolean = { false },
    private val autoPlayHeroTrailerProvider: () -> Boolean = { true },
) : AndroidViewModel(app) {

    val previewHttpClient: OkHttpClient get() = graph.previewHttpClient
    val settingsStore get() = graph.settingsStore
    val discovered = androidx.startup.AppInitializer.getInstance(app)
        .initializeComponent(ServerDiscoveryInitializer::class.java).found

    private val stateStore = MainStateStore()
    val uiState: StateFlow<MainUiState> = stateStore.uiState
    val accountState: StateFlow<AccountUiState> = stateStore.accountState
    val homeState: StateFlow<HomeUiState> = stateStore.homeState
    val personalState: StateFlow<PersonalShelfUiState> = stateStore.personalState
    val detailsState: StateFlow<DetailsUiState> = stateStore.detailsState
    val libraryState: StateFlow<LibraryUiState> = stateStore.libraryState
    val searchState: StateFlow<SearchUiState> = stateStore.searchState
    val maintenanceState: StateFlow<MaintenanceUiState> = stateStore.maintenanceState

    private val externalVideoProvider by lazy { ExternalVideoProvider(graph.httpClient) }
    private val searchHistoryStore by lazy { SearchHistoryStore(app) }
    private val activeAccountStore by lazy { ActiveAccountStore(app) }
    private var homeEpoch = 0L
    private var accountEpoch = 0L

    private val personalShelfCoordinator = PersonalShelfCoordinator(
        appContext = app,
        serverRepository = { graph.serverRepository },
        scope = viewModelScope,
        readAccount = { stateStore.accountState.value },
        readPersonal = { stateStore.personalState.value },
        readHomeLibraryViews = { stateStore.homeState.value.libraryViews },
        updatePersonal = stateStore::updatePersonal,
        updateHomeLibraryViews = { views -> stateStore.updateHome { it.copy(libraryViews = views) } },
        applyFavoriteRemovedLocally = { serverId, item, isActive ->
            stateStore.applyItemFavoriteLocally(
                serverId = serverId,
                item = item,
                nextFav = false,
                sameDetailServer = (stateStore.detailsState.value.detailServer ?: stateStore.accountState.value.activeServer)?.id == serverId,
                isActiveServer = isActive,
                insertIfMissingInPersonal = false,
                removeFromTopLevelFavoritesWhenUnfavorited = true,
            )
        },
        revertFavoriteOverrideLocally = stateStore::clearItemFavoriteOverride,
        currentAccountEpoch = { accountEpoch },
    )

    private val libraryBrowseCoordinator = LibraryBrowseCoordinator(
        appContext = app,
        serverRepository = graph.serverRepository,
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readAccount = { stateStore.accountState.value },
        readHomeLibraryViews = { stateStore.homeState.value.libraryViews },
        readLibrary = { stateStore.libraryState.value },
        updateLibrary = stateStore::updateLibrary,
        updateFavorites = { fav -> stateStore.updatePersonal { it.copy(favorites = fav) } },
        updateHomeLibraryViews = { views -> stateStore.updateHome { it.copy(libraryViews = views) } },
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
        readMaintenance = { stateStore.maintenanceState.value },
        updateMaintenance = stateStore::updateMaintenance,
    )

    private val crossServerAndSearchCoordinator = CrossServerAndSearchCoordinator(
        serverRepository = { graph.serverRepository },
        metadataRepository = { graph.metadataRepository },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readAccount = { stateStore.accountState.value },
        readSearch = { stateStore.searchState.value },
        readDetails = { stateStore.detailsState.value },
        updateSearch = stateStore::updateSearch,
        updateDetails = stateStore::updateDetails,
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
        readAccount = { stateStore.accountState.value },
        readHome = { stateStore.homeState.value },
        hasLibraryViewItems = { stateStore.libraryState.value.libraryViewItems != null },
        hasCurrentDetailItem = { stateStore.detailsState.value.currentItem != null },
        updateAccount = stateStore::updateAccount,
        updateHome = stateStore::updateHome,
        applyIsolatedAccountMode = { enabled ->
            crossServerAndSearchCoordinator.onAccountSwitched()
            stateStore.applyIsolatedAccountMode(enabled)
            crossServerAndSearchCoordinator.hydrateSearchHistory()
        },
        commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
            stateStore.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
        },
        clearLibraryViewItems = { stateStore.updateLibrary { it.copy(libraryViewItems = null) } },
        applyRouteFailover = { srv, srvs -> stateStore.applyRouteFailover(srv, srvs, syncDetailServer = false) },
        currentEpoch = { homeEpoch },
        onReloadServerHome = { server -> loadServerHome(server) },
        reportError = ::reportError,
        onServerRemoved = { server ->
            activeAccountStore.clearIfMatches(server.id)
            onAccountPlaybackRemoved(server.id)
            personalShelfCoordinator.onServerRemoved(server.id)
            crossServerAndSearchCoordinator.onServerRemoved(server.id)
            detailsNavigationCoordinator.onServerRemoved(server.id)
            stateStore.updateAccount { it.copy(serverLastWatchedMs = it.serverLastWatchedMs - server.id) }
        },
        readLocalLastPlayedByServer = {
            graph.playbackPositionDao.latestPlayedByServer().associate { it.serverId to it.lastPlayedMs }
        },
        autoPlayHeroTrailerProvider = autoPlayHeroTrailerProvider,
    )

    private val detailsNavigationCoordinator: DetailsNavigationCoordinator = DetailsNavigationCoordinator(
        serverRepository = { graph.serverRepository },
        metadataRepository = { graph.metadataRepository },
        playbackPositionDao = { graph.playbackPositionDao },
        externalVideoProvider = { externalVideoProvider },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        readAccount = { stateStore.accountState.value },
        readDetails = { stateStore.detailsState.value },
        readPersonal = { stateStore.personalState.value },
        readResumeItems = { stateStore.homeState.value.resumeItems },
        updateDetails = stateStore::updateDetails,
        applyFavoriteLocally = { serverId, item, nextFav, sameDetailServer, isActive ->
            stateStore.applyItemFavoriteLocally(
                serverId = serverId,
                item = item,
                nextFav = nextFav,
                sameDetailServer = sameDetailServer,
                isActiveServer = isActive,
                insertIfMissingInPersonal = true,
            )
        },
        applyPlayedLocally = stateStore::applyItemPlayedLocally,
        applyResumeRemovedLocally = stateStore::applyResumeRemovedLocally,
        currentEpoch = { accountEpoch },
        currentSessionItemSeriesId = { playbackSessionCoordinator.currentSession.value?.item?.seriesId },
        onLoadFavorites = { libraryBrowseCoordinator.loadFavorites() },
        onRefreshServerFavorites = { serverId -> personalShelfCoordinator.retryPersonalFavoritesServer(serverId) },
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
        disableExoFrameRateSwitching = disableExoFrameRateSwitching,
        onEnableFfmpegAudioDecode = { settingsStore.setAudioOutputMode(AudioOutputMode.PCM) },
        scope = viewModelScope,
        readAccount = { stateStore.accountState.value },
        readDetails = { stateStore.detailsState.value },
        updateDetails = stateStore::updateDetails,
        applyRouteFailover = { srv, srvs -> stateStore.applyRouteFailover(srv, srvs, syncDetailServer = true) },
        applyItemProgressLocally = { item, pos, dur, watched, updateHome ->
            val playingServerId = playbackSessionCoordinator.currentSession.value?.server?.id
                ?: stateStore.accountState.value.activeServer?.id
            stateStore.applyItemProgressLocally(item, pos, dur, watched, updateHome, serverId = playingServerId)
            if (playingServerId != null && (pos > 0L || watched)) {
                val now = System.currentTimeMillis()
                stateStore.updateAccount { cur ->
                    cur.copy(serverLastWatchedMs = cur.serverLastWatchedMs + (playingServerId to now))
                }
            }
        },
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
        seriesPlaybackPrefDao = { graph.seriesPlaybackPrefDao },
    )

    private val startupLoader = StartupSessionLoader(
        appContext = app,
        serverRepository = { graph.serverRepository },
        activeAccountStore = { activeAccountStore },
        settingsState = { settingsStore.state.value },
        scope = viewModelScope,
        currentHomeEpoch = { homeEpoch },
        applyStartupSnapshot = stateStore::applyStartupSnapshot,
        hydrateSearchHistory = { crossServerAndSearchCoordinator.hydrateSearchHistory() },
        finishAccountCleanup = { graph.finishAccountCleanup() },
        readRecentLibraryViewIds = personalShelfCoordinator::readRecentLibraryViewIds,
        homeCoordinator = homeAndAccountCoordinator,
        maintenanceCoordinator = appMaintenanceCoordinator,
        onLoadServerHome = { server, skipCache -> loadServerHome(server, skipCacheRead = skipCache) },
    )

    val heroMetadata: StateFlow<AggregatedMetadata?> get() = homeAndAccountCoordinator.heroMetadata
    val heroMetadataItemId: StateFlow<String?> get() = homeAndAccountCoordinator.heroMetadataItemId
    val heroTrailerUrl: StateFlow<String?> get() = homeAndAccountCoordinator.heroTrailerUrl
    val heroTrailerUrls: StateFlow<List<String>> get() = homeAndAccountCoordinator.heroTrailerUrls
    val detailsTrailerUrl: StateFlow<String?> get() = detailsNavigationCoordinator.detailsTrailerUrl
    val detailsTrailerUrls: StateFlow<List<String>> get() = detailsNavigationCoordinator.detailsTrailerUrls
    val currentSession: StateFlow<PlayerSession?> get() = playbackSessionCoordinator.currentSession
    val controller: StateFlow<PlayerController?> get() = playbackSessionCoordinator.controller
    private val _navigateToPlayer = MutableStateFlow(0)
    val navigateToPlayer: StateFlow<Int> = _navigateToPlayer.asStateFlow()
    val playbackCompleted: StateFlow<Int> get() = playbackSessionCoordinator.playbackCompleted

    fun consumeNavigateToPlayer(tick: Int) {
        if (_navigateToPlayer.value == tick) _navigateToPlayer.value = 0
    }

    fun consumePlaybackCompleted(tick: Int) = playbackSessionCoordinator.consumePlaybackCompleted(tick)

    private val connectivity = app.getSystemService(android.net.ConnectivityManager::class.java)
    private val progressNetwork = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            graph.serverRepository.progressSync.scheduleRetry(immediate = true)
        }
    }

    init {
        runCatching { connectivity?.registerDefaultNetworkCallback(progressNetwork) }
        startupLoader.start()
        viewModelScope.launch {
            settingsStore.state.map { AppSettingsStore.parseSearchTargets(it.searchSource) }
                .distinctUntilChanged().drop(1).collect { clearSearch() }
        }
        homeAndAccountCoordinator.startSettingsObserver(settingsStore.state)
        appMaintenanceCoordinator.observeTmdbSettings(settingsStore.state)
    }

    private fun reportError(action: String, e: Throwable): String {
        android.util.Log.e("CineArkVM", "$action failed", e)
        return e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    private fun loadServerHome(server: MediaServer?, skipCacheRead: Boolean = false, silentLoading: Boolean = false) {
        val previous = stateStore.value
        val switched = server == null || previous.activeServer?.cacheScope() != server.cacheScope()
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
            stateStore.update { cur ->
                val reset = cur.forAccount(server)
                if (silentLoading) reset.copy(loading = false) else reset
            }
            crossServerAndSearchCoordinator.hydrateSearchHistory()
        }
        if (server == null) return
        activeAccountStore.setActiveAccountId(server.id)
        homeAndAccountCoordinator.startHomeLoad(server, skipCacheRead, homeEpoch, silentLoading)
    }

    fun pushDetailSnapshot() = detailsNavigationCoordinator.pushDetailSnapshot()
    fun popDetailSnapshot(): Boolean = detailsNavigationCoordinator.popDetailSnapshot()
    fun pushPersonSnapshot() = detailsNavigationCoordinator.pushPersonSnapshot()
    fun popPersonSnapshot(): Boolean = detailsNavigationCoordinator.popPersonSnapshot()
    fun clearNavigationSnapshots() = detailsNavigationCoordinator.clearNavigationSnapshots()
    fun cancelPendingDetailLoad() = detailsNavigationCoordinator.cancelPendingDetailLoad()
    fun refreshCurrentDetailMediaIfMissing() = detailsNavigationCoordinator.refreshCurrentItemDetailIfMediaMissing()

    fun loadHomeCharts(forceRefresh: Boolean = false) = homeAndAccountCoordinator.loadHomeCharts(forceRefresh)
    fun refreshAccountProfiles() = homeAndAccountCoordinator.refreshAccountProfiles()
    fun openServer(server: MediaServer) = loadServerHome(server)

    private fun onAccountPlaybackRemoved(id: String) {
        playbackSessionCoordinator.cancelPrefetch()
        playbackSessionCoordinator.clearPrefetchCache()
        if (currentSession.value?.server?.id == id) stopPlayback()
    }

    fun removeServer(server: MediaServer) = homeAndAccountCoordinator.removeServer(server)
    fun loadAccountIconCatalog(forceRefresh: Boolean = false) = homeAndAccountCoordinator.loadAccountIconCatalog(forceRefresh)
    fun updateAccountProfile(serverId: String, displayName: String, username: String, avatarOverride: AccountAvatar? = null, updateAvatar: Boolean = false) =
        homeAndAccountCoordinator.updateAccountProfile(serverId, displayName, username, avatarOverride, updateAvatar)
    fun updateAccountRoute(serverId: String, newBaseUrl: String) = homeAndAccountCoordinator.updateAccountRoute(serverId, newBaseUrl)
    fun addServerRoute(serverId: String, routeName: String, routeUrl: String) = homeAndAccountCoordinator.addServerRoute(serverId, routeName, routeUrl)
    fun selectServerRoute(serverId: String, routeUrl: String?) = homeAndAccountCoordinator.selectServerRoute(serverId, routeUrl)
    fun updateServerRoute(serverId: String, routeId: String, routeName: String, routeUrl: String) =
        homeAndAccountCoordinator.updateServerRoute(serverId, routeId, routeName, routeUrl)
    fun clearRouteError() = homeAndAccountCoordinator.clearRouteError()
    fun confirmPendingRoute() = homeAndAccountCoordinator.confirmPendingRoute()
    fun dismissPendingRouteConfirmation() = homeAndAccountCoordinator.dismissPendingRouteConfirmation()
    fun testServerRoutes(serverId: String) = homeAndAccountCoordinator.testServerRoutes(serverId)
    fun setServerAllowInsecureHttp(serverId: String, enabled: Boolean) =
        homeAndAccountCoordinator.setServerAllowInsecureHttp(serverId, enabled)
    fun deleteServerRoute(serverId: String, routeId: String) = homeAndAccountCoordinator.deleteServerRoute(serverId, routeId)
    fun promoteAccount(serverId: String) = homeAndAccountCoordinator.promoteAccount(serverId)
    fun addServer(name: String, baseUrl: String, type: ServerType, onDone: () -> Unit = {}) =
        homeAndAccountCoordinator.addServer(name, baseUrl, type, onDone)
    fun loginServer(server: MediaServer, username: String, password: String, autoDetectType: Boolean = true, onDone: (MediaServer) -> Unit = {}) =
        homeAndAccountCoordinator.loginServer(server, username, password, autoDetectType, onDone)
    fun clearLoginState() = homeAndAccountCoordinator.clearLoginState()
    fun onHeroItemFocused(item: LibraryItem, fetchTrailers: Boolean? = null) =
        homeAndAccountCoordinator.onHeroItemFocused(item, fetchTrailers = fetchTrailers)
    fun onHeroTrailerPlaybackError(failedUrl: String) = homeAndAccountCoordinator.onHeroTrailerPlaybackError(failedUrl)

    suspend fun observePersonal(tab: DashboardTab) = personalShelfCoordinator.observePersonal(tab)
    fun retryPersonalHistoryServer(serverId: String) = personalShelfCoordinator.retryPersonalHistoryServer(serverId)
    fun retryPersonalFavoritesServer(serverId: String) = personalShelfCoordinator.retryPersonalFavoritesServer(serverId)
    fun removePersonalResumeItem(card: PersonalCard) = detailsNavigationCoordinator.removeFromResume(card.item, card.server)
    fun removePersonalFavorite(card: PersonalCard) = personalShelfCoordinator.removePersonalFavorite(card)
    fun togglePersonalFavorite(card: PersonalCard) =
        detailsNavigationCoordinator.toggleItemFavorite(card.item, targetServer = card.server)
    fun togglePersonalPlayed(card: PersonalCard) =
        detailsNavigationCoordinator.toggleItemPlayed(card.item, targetServer = card.server)
    fun openPersonalExpandedGrid(server: MediaServer, feed: PersonalFeed, itemType: ItemType? = null, title: String? = null) =
        personalShelfCoordinator.openPersonalExpandedGrid(server, feed, itemType, title)
    fun closePersonalExpandedGrid() = personalShelfCoordinator.closePersonalExpandedGrid()
    fun loadAllServerLibraries(forceRefresh: Boolean = false) = personalShelfCoordinator.loadAllServerLibraries(forceRefresh)
    fun retryServerLibraries(serverId: String) = personalShelfCoordinator.retryServerLibraries(serverId)

    fun openServerLibrary(server: MediaServer, view: MediaLibraryView) {
        personalShelfCoordinator.recordRecentLibraryView(server.id, view.id)
        if (stateStore.value.allLibrariesGridServer != null) {
            stateStore.updatePersonal { it.copy(allLibrariesGridServer = null) }
        }
        if (server.cacheScope() != stateStore.value.activeServer?.cacheScope()) {
            loadServerHome(server, skipCacheRead = false, silentLoading = true)
        }
        libraryBrowseCoordinator.openLibraryView(view)
    }

    fun openAllLibrariesGrid(server: MediaServer) = personalShelfCoordinator.openAllLibrariesGrid(server)
    fun closeAllLibrariesGrid() = personalShelfCoordinator.closeAllLibrariesGrid()
    fun refreshLibraryViewsIfNeeded() = libraryBrowseCoordinator.refreshLibraryViewsIfNeeded()

    fun openLibraryView(view: MediaLibraryView?, typeFilter: ItemType? = null) {
        if (view != null) stateStore.value.activeServer?.id?.let { personalShelfCoordinator.recordRecentLibraryView(it, view.id) }
        libraryBrowseCoordinator.openLibraryView(view, typeFilter)
    }

    fun openContainerItem(container: LibraryItem, pushCurrentIfInLibrary: Boolean) {
        libraryBrowseCoordinator.openContainerItem(container, pushCurrentIfInLibrary)
    }

    fun openContainerOnServer(server: MediaServer?, container: LibraryItem, pushCurrentIfInLibrary: Boolean) {
        if (server != null && server.cacheScope() != stateStore.value.activeServer?.cacheScope()) {
            loadServerHome(server, skipCacheRead = false, silentLoading = true)
            libraryBrowseCoordinator.openContainerItem(container, pushCurrentIfInLibrary = false)
        } else {
            libraryBrowseCoordinator.openContainerItem(container, pushCurrentIfInLibrary)
        }
    }

    fun popLibraryContainer(): Boolean = libraryBrowseCoordinator.popContainerLevel()

    fun reloadLibraryWithOptions(sortBy: String, descending: Boolean, collapseBoxSetItems: Boolean, filters: String?, typeOverride: ItemType? = null) =
        libraryBrowseCoordinator.reloadLibraryWithOptions(sortBy, descending, collapseBoxSetItems, filters, typeOverride)
    fun loadMoreLibrary() = libraryBrowseCoordinator.loadMoreLibrary()
    suspend fun observeLibraryChanges() = libraryBrowseCoordinator.observeLibraryChanges()

    fun refreshCacheStatus() = appMaintenanceCoordinator.refreshCacheStatus()

    fun clearMediaCache() {
        playbackSessionCoordinator.cancelPrefetch()
        homeAndAccountCoordinator.cancelBackgroundCacheWrites()
        libraryBrowseCoordinator.cancelBackgroundLoads()
        graph.metadataRepository.cancelInFlightSwr()
        playbackSessionCoordinator.clearPrefetchCache()
        homeAndAccountCoordinator.clearMemoryCaches()
        detailsNavigationCoordinator.clearDetailsTrailerCache()
        libraryBrowseCoordinator.clearMemoryCache()
        graph.serverRepository.clearMemoryCache()
        graph.danmakuRepository.clearMemoryCache()
        SeekThumbnailSession.clearBifNegativeCache()
        appMaintenanceCoordinator.clearDiskCache()
    }

    fun exportBackup() = appMaintenanceCoordinator.exportBackup()
    suspend fun exportBackupSnapshotJson(): String = appMaintenanceCoordinator.exportBackupSnapshotJson()

    private suspend fun onBackupRestored(res: BackupManager.BackupResult) {
        settingsStore.reload()
        val servers = graph.serverRepository.servers()
        stateStore.updateAccount { it.copy(servers = servers) }
        stateStore.updateMaintenance {
            it.copy(backupStatus = "已恢复 ${res.accountCount} 账号 · ${res.settingCount} 设置")
        }
        loadServerHome(servers.firstOrNull())
    }

    suspend fun applyRestoredBackup(data: BackupManager.RestoreData, sourceLabel: String = "手机扫码上传", onSuccess: () -> Unit = {}): Result<BackupManager.BackupResult> =
        appMaintenanceCoordinator.applyRestoredBackup(data, ::onBackupRestored, sourceLabel, onSuccess)
    fun restoreBackup(onSuccess: () -> Unit = {}) = appMaintenanceCoordinator.restoreBackup(::onBackupRestored, onSuccess)
    fun testTmdbConnection() = appMaintenanceCoordinator.testTmdbConnection()
    fun checkUpdate() = appMaintenanceCoordinator.checkUpdate()

    fun openItem(item: LibraryItem) = openItemOnServer(stateStore.value.activeServer, item, fromCrossServer = false)
    fun openSimilarItem(item: LibraryItem) {
        val srv = detailsNavigationCoordinator.detailServer()
        openItemOnServer(srv, item, fromCrossServer = srv != null && srv.id != stateStore.value.activeServer?.id)
    }

    fun openItemOnServer(targetServer: MediaServer?, item: LibraryItem, fromCrossServer: Boolean = true) {
        crossServerAndSearchCoordinator.cancelSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        playbackSessionCoordinator.cancelPrefetch()
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        detailsNavigationCoordinator.loadItemOnServer(targetServer, item, fromCrossServer)
    }

    fun openSearchHit(hit: TmdbProvider.SearchHit) {
        crossServerAndSearchCoordinator.cancelSearch()
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        playbackSessionCoordinator.cancelPrefetch()
        detailsNavigationCoordinator.loadSearchHit(hit)
    }

    fun openChartWork(work: ChartWork) {
        crossServerAndSearchCoordinator.cancelSearch()
        playbackSessionCoordinator.cancelPrefetch()
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        detailsNavigationCoordinator.cancelPendingDetailLoad()
        detailsNavigationCoordinator.loadChartWork(work)
    }

    fun clearSearch() = crossServerAndSearchCoordinator.clearSearch()
    fun search(query: String) = crossServerAndSearchCoordinator.search(query, recordHistory = true)
    fun scheduleSearch(query: String) = crossServerAndSearchCoordinator.scheduleSearch(query)
    fun cancelSearch() = crossServerAndSearchCoordinator.cancelSearch()
    fun removeSearchHistory(query: String) = crossServerAndSearchCoordinator.removeSearchHistory(query)
    fun clearSearchHistory() = crossServerAndSearchCoordinator.clearSearchHistory()

    fun setCrossServerSearch(enabled: Boolean, currentQuery: String = stateStore.value.lastSearchQuery) {
        settingsStore.setCrossServerSearch(enabled)
        stateStore.updateSearch { it.copy(searchServerScopeId = null) }
        val q = currentQuery.trim()
        if (q.isNotEmpty()) crossServerAndSearchCoordinator.search(q, force = true)
    }

    fun selectSearchServerScope(serverId: String?, currentQuery: String = stateStore.value.lastSearchQuery) {
        if (serverId == null && !settingsStore.state.value.crossServerSearch) settingsStore.setCrossServerSearch(true)
        stateStore.updateSearch { it.copy(searchServerScopeId = serverId) }
        val q = currentQuery.trim()
        if (q.isNotEmpty()) crossServerAndSearchCoordinator.search(q, force = true)
    }

    fun searchCrossServerVersions() =
        crossServerAndSearchCoordinator.searchCrossServerVersions(detailsNavigationCoordinator.detailServer())
    fun toggleFavorite(onResult: (Boolean) -> Unit = {}) = detailsNavigationCoordinator.toggleFavorite(onResult)
    fun consumeDetailsNotice(tick: Int) = detailsNavigationCoordinator.consumeDetailsNotice(tick)
    fun toggleItemFavorite(item: LibraryItem, targetServer: MediaServer? = null, onResult: (Boolean) -> Unit = {}) =
        detailsNavigationCoordinator.toggleItemFavorite(item, targetServer = targetServer, onResult = onResult)
    fun togglePlayed(onResult: (Boolean) -> Unit = {}) = detailsNavigationCoordinator.togglePlayed(onResult)
    fun toggleItemPlayed(item: LibraryItem, targetServer: MediaServer? = null, onResult: (Boolean) -> Unit = {}) =
        detailsNavigationCoordinator.toggleItemPlayed(item, targetServer = targetServer, onResult = onResult)
    fun loadSeasons(seriesId: String) = detailsNavigationCoordinator.loadSeasons(seriesId)
    fun selectSeason(seasonId: String) = detailsNavigationCoordinator.selectSeason(seasonId)
    fun previewEpisode(ep: LibraryItem) = detailsNavigationCoordinator.previewEpisode(ep)
    fun openPerson(member: CastMember) = detailsNavigationCoordinator.openPerson(member)
    fun removeFromResume(item: LibraryItem) {
        val server = stateStore.value.activeServer ?: return
        detailsNavigationCoordinator.removeFromResume(item, server)
    }
    fun loadExternalVideos() = detailsNavigationCoordinator.loadExternalVideos()
    fun requestDetailsTrailer() = detailsNavigationCoordinator.requestDetailsTrailer()
    fun onDetailsTrailerPlaybackError(failedUrl: String) = detailsNavigationCoordinator.onDetailsTrailerPlaybackError(failedUrl)

    fun playCrossServerCandidate(candidate: CrossServerVersionCandidate) {
        crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
        playbackSessionCoordinator.cancelPrefetch()
        detailsNavigationCoordinator.beginCandidatePlayback(candidate.server, candidate.item)
        playbackSessionCoordinator.playOnServer(candidate.server, candidate.item, candidate.version)
    }

    fun play(
        item: LibraryItem,
        version: MediaVersion? = null,
        preferredAudio: MediaAudioTrack? = null,
        startFromBeginning: Boolean = false,
    ) = playbackSessionCoordinator.play(item, version, preferredAudio, startFromBeginning = startFromBeginning)
    fun switchPlaybackVersion(version: MediaVersion) = playbackSessionCoordinator.switchPlaybackVersion(version)
    fun retryPlayback(preferFfmpeg: Boolean = false) = playbackSessionCoordinator.retryPlayback(preferFfmpeg)
    fun setAutoNextSuppressed(itemId: String?) = playbackSessionCoordinator.setAutoNextSuppressed(itemId)

    fun deepLinkOpen(itemId: String) {
        if (itemId.isBlank()) return
        val epoch = accountEpoch
        playbackSessionCoordinator.playWhenResolved(
            resolve = {
                val repo = graph.serverRepository
                // 冷启动时等首页选定账号，置顶顺序不代表上次使用的账号。
                val server = uiState.first { it.serversLoaded }.activeServer ?: return@playWhenResolved null
                if (epoch != accountEpoch) return@playWhenResolved null
                val item = repo.itemDetail(server, itemId) ?: run {
                    currentCoroutineContext().ensureActive()
                    runCatching { repo.browse(server).firstOrNull { it.id == itemId } }.getOrNull()
                }
                currentCoroutineContext().ensureActive()
                if (item == null || epoch != accountEpoch) return@playWhenResolved null
                val sameTarget = detailsNavigationCoordinator.detailServer()?.id == server.id &&
                    stateStore.value.currentItem?.id == item.id
                if (!sameTarget) {
                    detailsNavigationCoordinator.cancelPendingDetailLoad()
                    playbackSessionCoordinator.cancelPrefetch()
                    crossServerAndSearchCoordinator.cancelCrossServerVersionSearch()
                    detailsNavigationCoordinator.prepareItem(server, item)
                }
                server to item
            },
            onReady = { if (epoch == accountEpoch) _navigateToPlayer.value += 1 },
        )
    }

    fun playExternal(url: String) = playbackSessionCoordinator.playExternal(url)
    fun saveManualIntroMark(item: LibraryItem, introStartMs: Long? = null, introEndMs: Long? = null, outroStartMs: Long? = null, durationMs: Long) =
        playbackSessionCoordinator.saveManualIntroMark(item, introStartMs, introEndMs, outroStartMs, durationMs)
    fun clearManualIntroMark(item: LibraryItem, durationMs: Long) = playbackSessionCoordinator.clearManualIntroMark(item, durationMs)
    fun onWindowFocus(hasFocus: Boolean) = playbackSessionCoordinator.onWindowFocus(hasFocus)
    fun resumeIfPausedByWindowFocus() = playbackSessionCoordinator.resumeIfPausedByWindowFocus()
    fun onActivityStart() = playbackSessionCoordinator.onActivityStart()
    fun onActivityStop() = playbackSessionCoordinator.onActivityStop()
    fun flushPlaybackProgress() = playbackSessionCoordinator.flushPlaybackProgress()

    fun stopPlayback() {
        playbackSessionCoordinator.stopPlayback()
        detailsNavigationCoordinator.finishCandidatePlayback()
        homeAndAccountCoordinator.resumeInterruptedHomeLoadIfNeeded(stateStore.value.activeServer, homeEpoch)
    }

    override fun onCleared() {
        runCatching { connectivity?.unregisterNetworkCallback(progressNetwork) }
        super.onCleared()
        stopPlayback()
    }

    companion object {
        fun factory(
            app: Application,
            graph: AppGraph,
            disableExoFrameRateSwitching: () -> Boolean = { false },
            autoPlayHeroTrailerProvider: () -> Boolean = { true },
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
                    "Unsupported ViewModel class: ${modelClass.name}"
                }
                return MainViewModel(app, graph, disableExoFrameRateSwitching, autoPlayHeroTrailerProvider) as T
            }
        }
    }
}
