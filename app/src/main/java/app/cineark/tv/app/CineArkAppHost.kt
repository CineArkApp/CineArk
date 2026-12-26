package app.cineark.tv.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.feature.player.AddAccountScreen
import app.cineark.tv.feature.player.CrossServerVersionCandidate
import app.cineark.tv.feature.player.DASHBOARD_RETURN_TOPBAR_SECTION
import app.cineark.tv.feature.player.DashboardReturnFocus
import app.cineark.tv.feature.player.DashboardScreen
import app.cineark.tv.feature.player.DashboardTab
import app.cineark.tv.feature.player.LibraryScreen
import app.cineark.tv.feature.player.LoginScreen
import app.cineark.tv.feature.player.MainViewModel
import app.cineark.tv.feature.player.MediaDetailsScreen
import app.cineark.tv.feature.player.PersonDetailsScreen
import app.cineark.tv.feature.player.PlayerScreen
import app.cineark.tv.feature.player.SearchScreen
import app.cineark.tv.feature.player.ServerPickerScreen
import app.cineark.tv.feature.player.SettingsScreenV2
import app.cineark.tv.feature.player.TOPBAR_IDX_FAVORITES
import app.cineark.tv.feature.player.TOPBAR_IDX_HISTORY
import app.cineark.tv.feature.player.TOPBAR_IDX_HOME
import app.cineark.tv.feature.player.WatchAccount
import app.cineark.tv.feature.player.WhoIsWatchingScreen
import app.cineark.tv.feature.player.personalExpandedGridCards
import app.cineark.tv.feature.player.personalFavoritesShelf
import app.cineark.tv.feature.player.personalHistoryShelf
import app.cineark.tv.feature.player.resolveBackupRestoreSourceLabel
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaServer

/**
 * 主界面路由宿主：订阅 7 个领域 [StateFlow]（兼顾旧签名页面的全量快照投影），协调页面切换与全局返回键。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CineArkAppHost(
    context: Context,
    vm: MainViewModel,
    nav: AppNavigationController,
    qrLogin: QrLoginSessionController,
    onStartExternalIntent: (Intent) -> Unit,
) {
    val accountState by vm.accountState.collectAsStateWithLifecycle()
    val homeState by vm.homeState.collectAsStateWithLifecycle()
    val personalState by vm.personalState.collectAsStateWithLifecycle()
    val detailsState by vm.detailsState.collectAsStateWithLifecycle()
    val maintenanceState by vm.maintenanceState.collectAsStateWithLifecycle()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val appSettings by vm.settingsStore.state.collectAsState()

    val hasServers = accountState.servers.isNotEmpty()
    val configuredStartRoute = startupRoute(appSettings.startupPage)
    val activeRoute = nav.navState.active(hasServers, configuredStartRoute)

    if (activeRoute == Route.Dashboard && accountState.serversLoaded &&
        (nav.dashboardTab == DashboardTab.HISTORY || nav.dashboardTab == DashboardTab.FAVORITES)
    ) {
        LaunchedEffect(nav.dashboardTab, accountState.activeServer?.id, accountState.servers, accountState.isolatedAccountMode) {
            vm.observePersonal(nav.dashboardTab)
        }
    }
    LaunchedEffect(nav.serverDrawerVisible, personalState.allLibrariesGridServer?.id, accountState.servers, accountState.isolatedAccountMode) {
        if ((nav.serverDrawerVisible || personalState.allLibrariesGridServer != null) && accountState.servers.isNotEmpty()) {
            vm.loadAllServerLibraries()
        }
    }
    if (activeRoute == Route.Library) {
        LaunchedEffect(accountState.activeServer?.id) { vm.observeLibraryChanges() }
    }
    LaunchedEffect(accountState.serversLoaded, hasServers) {
        if (accountState.serversLoaded && nav.navState.current == null && hasServers) {
            nav.dashboardTab = startupDashboardTab(appSettings.startupPage)
            nav.resetTo(configuredStartRoute)
        } else if (accountState.serversLoaded && !hasServers) {
            val cur = nav.navState.current
            val allowWithoutServers = cur == null ||
                cur == Route.AddAccount || cur == Route.Login || cur == Route.ServerPicker || cur == Route.Settings
            if (!allowWithoutServers) nav.resetTo(Route.AddAccount, resetScroll = true)
        }
    }

    val accountOverlayActive = activeRoute == Route.WhoIsWatching &&
        (nav.menuAccount != null || nav.editingProfileAccount != null || nav.editingRouteAccount != null)
    val rootDrawerOrGridActive = (activeRoute == Route.Dashboard || activeRoute == Route.Search) &&
        (nav.serverDrawerVisible || personalState.allLibrariesGridServer != null)
    val dashboardOverlayActive = activeRoute == Route.Dashboard && personalState.personalExpandedGrid != null
    val hasOverlay = accountOverlayActive || rootDrawerOrGridActive || dashboardOverlayActive
    ArkBackHandler(enabled = hasOverlay) {
        when {
            accountOverlayActive && nav.editingProfileAccount != null -> nav.editingProfileAccount = null
            accountOverlayActive && nav.editingRouteAccount != null -> {
                vm.clearRouteError()
                nav.editingRouteAccount = null
            }
            accountOverlayActive && nav.menuAccount != null -> nav.menuAccount = null
            rootDrawerOrGridActive && nav.serverDrawerVisible -> nav.serverDrawerVisible = false
            rootDrawerOrGridActive && personalState.allLibrariesGridServer != null -> vm.closeAllLibrariesGrid()
            dashboardOverlayActive && personalState.personalExpandedGrid != null -> {
                nav.personalExpandedReturnCardKey = null
                vm.closePersonalExpandedGrid()
            }
        }
    }
    ArkBackHandler(enabled = accountState.serversLoaded && !hasOverlay && nav.navState.canHandleBack(hasServers)) {
        nav.navigateBack(hasServers, detailsState.currentItem != null)
    }

    val navTick by vm.navigateToPlayer.collectAsState()
    LaunchedEffect(navTick) {
        if (navTick > 0) nav.navigateTo(Route.Player, hasServers)
    }
    val completedTick by vm.playbackCompleted.collectAsState()
    LaunchedEffect(completedTick) {
        if (completedTick > 0) nav.exitPlayerOnComplete(hasServers, vm.detailsState.value.currentItem)
    }

    if (!accountState.serversLoaded) {
        Box(Modifier.fillMaxSize().background(ArkBgDeep))
        return
    }
    Box(Modifier.fillMaxSize()) {
        val hasRootOverlay = rootDrawerOrGridActive
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties {
                    enter = { if (hasRootOverlay) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            when (activeRoute) {
                Route.Dashboard -> DashboardScreen(
                    personalHistoryShelf = remember(accountState.activeServer, accountState.servers, personalState.personal, homeState.resumeItems) {
                        state.personalHistoryShelf()
                    },
                    personalFavoritesShelf = remember(accountState.activeServer, accountState.servers, personalState.personal, personalState.favorites) {
                        state.personalFavoritesShelf()
                    },
                    onPersonalClick = { card ->
                        nav.openDetails(hasServers) {
                            vm.openItemOnServer(card.server, card.item, fromCrossServer = card.server.id != accountState.activeServer?.id)
                        }
                    },
                    onPersonalPlay = { card ->
                        if (card.item.type == ItemType.SERIES || card.item.type == ItemType.SEASON) {
                            nav.openDetails(hasServers) {
                                vm.openItemOnServer(card.server, card.item, fromCrossServer = card.server.id != accountState.activeServer?.id)
                            }
                        } else {
                            vm.playCrossServerCandidate(
                                CrossServerVersionCandidate(
                                    key = card.key, server = card.server, item = card.item, version = null,
                                    serverLabel = card.serverLabel, displayName = card.item.cardTitleText(),
                                    resolutionSpec = "", detailSpec = "",
                                ),
                            )
                            nav.navigateTo(Route.Player, hasServers)
                        }
                    },
                    onRemoveResume = { item -> vm.removeFromResume(item) },
                    onRemovePersonalResume = { card -> vm.removePersonalResumeItem(card) },
                    onRemovePersonalFavorite = { card -> vm.removePersonalFavorite(card) },
                    onRetryHistoryServer = { serverId -> vm.retryPersonalHistoryServer(serverId) },
                    onRetryFavoritesServer = { serverId -> vm.retryPersonalFavoritesServer(serverId) },
                    personalExpandedGrid = personalState.personalExpandedGrid,
                    personalExpandedGridCards = remember(
                        personalState.personalExpandedGrid, accountState.activeServer, accountState.servers,
                        personalState.personal, personalState.favorites, homeState.resumeItems,
                    ) {
                        personalState.personalExpandedGrid?.let { state.personalExpandedGridCards(it) }.orEmpty()
                    },
                    personalExpandedGridState = nav.personalExpandedGridState,
                    personalExpandedReturnCardKey = nav.personalExpandedReturnCardKey,
                    onPersonalExpandedItemClick = { card ->
                        nav.personalExpandedReturnCardKey = card.key
                        nav.openDetails(hasServers) {
                            vm.openItemOnServer(card.server, card.item, fromCrossServer = card.server.id != accountState.activeServer?.id)
                        }
                    },
                    onPersonalExpandedReturnFocusConsumed = { nav.personalExpandedReturnCardKey = null },
                    onOpenPersonalExpandedGrid = { server, feed, itemType, title ->
                        nav.personalExpandedGridState = LazyGridState()
                        nav.personalExpandedReturnCardKey = null
                        vm.openPersonalExpandedGrid(server, feed, itemType, title)
                    },
                    onClosePersonalExpandedGrid = {
                        nav.personalExpandedReturnCardKey = null
                        vm.closePersonalExpandedGrid()
                    },
                    hasExternalOverlay = hasRootOverlay,
                    items = if (nav.dashboardTab == DashboardTab.FAVORITES) personalState.favorites else homeState.items,
                    selectedTab = nav.dashboardTab,
                    onTabSelected = { tab ->
                        nav.dashboardTab = tab
                        nav.dashboardReturnFocus = null
                        if (tab == DashboardTab.LIBRARY) vm.refreshLibraryViewsIfNeeded()
                    },
                    onItemClick = { item -> nav.openDetails(hasServers) { vm.openItem(item) } },
                    onSearchClick = {
                        nav.searchQuery = ""
                        android.util.Log.i("CineArkNav", "onSearchClick -> Route.Search")
                        nav.navigateTo(Route.Search, hasServers)
                    },
                    onSettingsClick = { nav.navigateTo(Route.Settings, hasServers) },
                    onAccountClick = { nav.serverDrawerVisible = true },
                    onOpenLibrary = { type, title ->
                        nav.resetLibraryBrowseState()
                        nav.activeLibraryView = null
                        vm.openLibraryView(null, type)
                        nav.libraryFilterType = type
                        nav.libraryTitle = title
                        nav.navigateTo(Route.Library, hasServers)
                    },
                    heroItems = homeState.heroItems,
                    heroMetadataFlow = vm.heroMetadata,
                    heroTrailerUrlFlow = vm.heroTrailerUrl,
                    heroTrailerAuthUrl = remember(accountState.activeServer?.baseUrl) { accountState.activeServer?.baseUrl },
                    heroTrailerAuthHeaders = remember(accountState.activeServer?.accessToken) {
                        accountState.activeServer?.accessToken?.takeIf { it.isNotBlank() }?.let { mapOf("X-Emby-Token" to it) }.orEmpty()
                    },
                    onHeroFocusChanged = { item -> vm.onHeroItemFocused(item) },
                    onHeroTrailerError = { url -> vm.onHeroTrailerPlaybackError(url) },
                    hideHomeRecommendations = appSettings.hideHomeRecommendations,
                    homeCharts = if (nav.dashboardTab != DashboardTab.HOME || !appSettings.homeRankings) emptyList() else homeState.homeCharts,
                    onChartWorkClick = { work -> nav.openDetails(hasServers) { vm.openChartWork(work) } },
                    libraryViews = homeState.libraryViews,
                    librarySections = if (nav.dashboardTab != DashboardTab.HOME) emptyList() else homeState.librarySections,
                    landscapePoster = appSettings.landscapePoster,
                    homeChartLayouts = appSettings.homeChartLayouts,
                    showCardWatchIndicators = appSettings.showCardWatchIndicators,
                    showCardRatings = appSettings.showCardRatings,
                    ratingSources = appSettings.ratingSources,
                    cardGlowEnabled = appSettings.cardGlowEnabled,
                    cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                    unpinLeftFocus = appSettings.expUnpinLeftFocus,
                    onLibraryViewClick = { view ->
                        nav.resetLibraryBrowseState()
                        nav.activeLibraryView = view
                        nav.libraryFilterType = null
                        nav.libraryTitle = view.name
                        vm.openLibraryView(view)
                        nav.navigateTo(Route.Library, hasServers)
                    },
                    accountLabel = accountState.activeServer?.name?.takeIf { it.isNotBlank() }
                        ?: accountState.activeServer?.let { displayUserName(it) },
                    accountAvatarUrl = accountState.activeServer?.avatarUrl,
                    loading = homeState.loading,
                    error = homeState.error,
                    resumeItems = if (nav.dashboardTab != DashboardTab.HOME) emptyList() else homeState.resumeItems,
                    listState = nav.dashboardListState,
                    historyListState = nav.historyListState,
                    historyGridState = nav.historyGridState,
                    favoritesListState = nav.favoritesListState,
                    rowListStates = nav.dashboardRowListStates,
                    externalHeroIndex = nav.dashboardHeroIndex,
                    onHeroIndexChange = { nav.dashboardHeroIndex = it },
                    initialHeroLandedExternal = nav.dashboardInitialHeroLanded,
                    onInitialHeroLanded = { nav.dashboardInitialHeroLanded = true },
                    returnFocus = nav.dashboardReturnFocus,
                    onSaveReturnFocus = { nav.dashboardReturnFocus = it },
                    onReturnFocusConsumed = { nav.dashboardReturnFocus = null },
                )
                Route.ServerPicker -> ServerPickerScreen(
                    state = state,
                    discovered = vm.discovered.collectAsState().value,
                    onServerPicked = { server -> vm.openServer(server); nav.resetTo(Route.Dashboard, resetScroll = true) },
                    onDiscoveredPicked = { server -> nav.pendingLogin = server; nav.navigateTo(Route.Login, hasServers) },
                    onAddServer = { nav.addAccountRoute(hasServers) },
                    onOpenSettings = { nav.navigateTo(Route.Settings, hasServers) },
                )
                Route.Login -> {
                    val srv = nav.pendingLogin
                    if (srv == null) {
                        nav.navigateBack(hasServers, detailsState.currentItem != null)
                    } else {
                        DisposableEffect(srv.id) {
                            vm.clearLoginState()
                            onDispose { vm.clearLoginState() }
                        }
                        LoginScreen(
                            server = srv,
                            state = state,
                            onLogin = { u, p ->
                                vm.loginServer(srv, u, p) { logged ->
                                    nav.pendingLogin = null
                                    vm.openServer(logged)
                                    nav.resetTo(postLoginRoute())
                                }
                            },
                            onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                        )
                    }
                }
                Route.Search -> SearchScreen(
                    state = state,
                    onSearch = { q -> vm.search(q) },
                    onQueryEdited = vm::scheduleSearch,
                    onCancelSearch = vm::cancelSearch,
                    onClearSearch = { vm.clearSearch() },
                    onRemoveSearchHistory = vm::removeSearchHistory,
                    onClearSearchHistory = vm::clearSearchHistory,
                    onPickLibraryItem = { item -> nav.openDetails(hasServers) { vm.openItem(item) } },
                    onPickCrossServerItem = { srv, item -> nav.openDetails(hasServers) { vm.openItemOnServer(srv, item) } },
                    onPick = { hit -> nav.openDetails(hasServers) { vm.openSearchHit(hit) } },
                    onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                    onTabSelected = { tab ->
                        nav.dashboardTab = tab
                        val tabIdx = when (tab) {
                            DashboardTab.HISTORY -> TOPBAR_IDX_HISTORY
                            DashboardTab.FAVORITES -> TOPBAR_IDX_FAVORITES
                            else -> TOPBAR_IDX_HOME
                        }
                        nav.dashboardReturnFocus = DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, tabIdx.toString(), tabIdx)
                        nav.resetTo(Route.Dashboard)
                    },
                    onSettingsClick = { nav.navigateTo(Route.Settings, hasServers) },
                    onAccountClick = { nav.serverDrawerVisible = true },
                    hasExternalOverlay = hasRootOverlay,
                    crossServerSearch = appSettings.crossServerSearch && !appSettings.isolatedAccountMode,
                    onToggleCrossServerSearch = { enabled -> vm.setCrossServerSearch(enabled, nav.searchQuery) },
                    onSelectSearchServerScope = { serverId -> vm.selectSearchServerScope(serverId, nav.searchQuery) },
                    showCardWatchIndicators = appSettings.showCardWatchIndicators,
                    showCardRatings = appSettings.showCardRatings,
                    cardGlowEnabled = appSettings.cardGlowEnabled,
                    cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                    unpinLeftFocus = appSettings.expUnpinLeftFocus,
                    externalQuery = nav.searchQuery,
                    onQueryChange = { nav.searchQuery = it },
                )
                Route.Settings -> {
                    val localBackupExists = remember(activeRoute) { BackupManager.defaultBackupFile(context).exists() }
                    val settingsUiProfile = LocalArkUiProfile.current
                    LaunchedEffect(Unit) { vm.refreshCacheStatus() }
                    SettingsScreenV2(
                        onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                        store = vm.settingsStore,
                        updateStatus = maintenanceState.updateStatus,
                        onCheckUpdate = { vm.checkUpdate() },
                        cacheStatus = maintenanceState.cacheStatus,
                        onClearCache = { vm.clearMediaCache() },
                        tmdbStatus = maintenanceState.tmdbTestStatus,
                        onTestTmdb = { vm.testTmdbConnection() },
                        backupStatus = maintenanceState.backupStatus,
                        onExportBackup = { vm.exportBackup() },
                        onRestoreBackup = { vm.restoreBackup() },
                        onProvideExportSnapshot = { vm.exportBackupSnapshotJson() },
                        onConfirmRestoreData = { data ->
                            vm.applyRestoredBackup(data = data, sourceLabel = resolveBackupRestoreSourceLabel(settingsUiProfile))
                        },
                        localBackupExists = localBackupExists,
                        libraryViews = homeState.libraryViews,
                        activeAccountLabel = accountState.activeServer?.let { displayUserName(it) },
                        activeServerLabel = accountState.activeServer?.name,
                    )
                }
                Route.WhoIsWatching -> {
                    LaunchedEffect(Unit) { vm.refreshAccountProfiles() }
                    val accounts = accountState.servers.map { srv ->
                        WatchAccount(
                            id = srv.id, userName = displayUserName(srv), serverName = srv.name,
                            avatarUrl = srv.avatarUrl, defaultAvatarUrl = srv.defaultAvatarUrl,
                            avatarOverride = srv.avatarOverride, serverType = srv.type,
                            baseUrl = srv.baseUrl, defaultBaseUrl = srv.defaultBaseUrl,
                            routes = srv.routes, selectedRouteUrl = srv.selectedRouteUrl,
                        )
                    }
                    WhoIsWatchingScreen(
                        accounts = accounts,
                        onAccountChosen = { account ->
                            val srv = accountState.servers.firstOrNull { it.id == account.id }
                            val active = accountState.activeServer
                            val sameActive = srv != null && active != null &&
                                srv.id == active.id && srv.userId == active.userId &&
                                srv.baseUrl == active.baseUrl && srv.accessToken == active.accessToken &&
                                homeState.items.isNotEmpty()
                            if (srv != null && !sameActive) {
                                vm.openServer(srv); nav.resetTo(Route.Dashboard, resetScroll = true)
                            } else {
                                nav.resetTo(Route.Dashboard, resetScroll = false)
                            }
                        },
                        onAddAccount = { nav.addAccountRoute(hasServers) },
                        onAccountLongPress = { account -> nav.menuAccount = account },
                    )
                    CineArkAccountOverlaysHost(accounts, accountState, vm, nav, hasServers)
                }
                Route.Library -> LibraryScreen(
                    state = state,
                    onItemClicked = { item -> nav.libraryReturnFocusItemId = item.id; nav.openDetails(hasServers) { vm.openItem(item) } },
                    onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                    onSearch = { nav.searchQuery = ""; nav.navigateTo(Route.Search, hasServers) },
                    onLoadMore = { vm.loadMoreLibrary() },
                    onReloadOptions = { sortApi, desc, collapse, filterApi, typeFilter ->
                        vm.reloadLibraryWithOptions(sortApi, desc, collapse, filterApi, typeFilter)
                    },
                    initialTypeFilter = nav.libraryFilterType,
                    titleOverride = nav.libraryTitle,
                    defaultSortSetting = appSettings.libraryDefaultSort,
                    showCardWatchIndicators = appSettings.showCardWatchIndicators,
                    showCardRatings = appSettings.showCardRatings,
                    cardGlowEnabled = appSettings.cardGlowEnabled,
                    cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                    externalGridState = nav.libraryGridState,
                    externalSortBy = nav.librarySortBy,
                    externalDescending = nav.libraryDescending,
                    externalStatusFilter = nav.libraryStatusFilter,
                    externalTypeFilter = nav.libraryFilterType,
                    externalCollapseCollections = nav.libraryCollapseCollections,
                    onOptionsChanged = { sort, desc, status, type, collapse ->
                        nav.librarySortBy = sort; nav.libraryDescending = desc
                        nav.libraryStatusFilter = status; nav.libraryFilterType = type
                        nav.libraryCollapseCollections = collapse
                    },
                    returnFocusItemId = nav.libraryReturnFocusItemId,
                    onReturnFocusConsumed = { nav.libraryReturnFocusItemId = null },
                    activeLibraryViewId = nav.activeLibraryView?.id,
                    unpinLeftFocus = appSettings.expUnpinLeftFocus,
                )
                Route.Details -> MediaDetailsScreen(
                    state = state,
                    onPlay = { ver, audio -> vm.play(detailsState.currentItem ?: return@MediaDetailsScreen, ver, audio); nav.navigateTo(Route.Player, hasServers) },
                    onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                    onLoadExternal = { vm.loadExternalVideos() },
                    onPlayExternal = { url -> vm.playExternal(url); nav.navigateTo(Route.Player, hasServers) },
                    onToggleFavorite = { vm.toggleFavorite() },
                    onTogglePlayed = { vm.togglePlayed() },
                    onConsumeNotice = { tick -> vm.consumeDetailsNotice(tick) },
                    onPlayVersion = { ver -> vm.play(detailsState.currentItem ?: return@MediaDetailsScreen, ver); nav.navigateTo(Route.Player, hasServers) },
                    onTrailerClick = { trailer ->
                        val url = when {
                            trailer.key.startsWith("http://") || trailer.key.startsWith("https://") -> trailer.key
                            else -> "https://www.youtube.com/watch?v=${trailer.key}"
                        }
                        runCatching { onStartExternalIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                    appSettings = appSettings,
                    onFetchSeasons = { seriesId -> vm.loadSeasons(seriesId) },
                    onSelectSeason = { seasonId -> vm.selectSeason(seasonId) },
                    onPlayEpisode = { ep -> vm.play(ep); nav.navigateTo(Route.Player, hasServers) },
                    onPlayEpisodeVersion = { ep, ver -> vm.play(ep, ver); nav.navigateTo(Route.Player, hasServers) },
                    onToggleEpisodeFavorite = { ep -> vm.toggleItemFavorite(ep) },
                    onToggleEpisodePlayed = { ep -> vm.toggleItemPlayed(ep) },
                    onPersonClick = { member -> nav.openPerson(hasServers, member) },
                    onSearchCrossServerVersions = { vm.searchCrossServerVersions() },
                    onPlayCrossServerCandidate = { cand -> vm.playCrossServerCandidate(cand); nav.navigateTo(Route.Player, hasServers) },
                    onSimilarClick = { sim -> nav.openDetails(hasServers, allowSameRoute = true) { vm.openSimilarItem(sim) } },
                    showCardWatchIndicators = appSettings.showCardWatchIndicators,
                    showCardRatings = appSettings.showCardRatings,
                    ratingSources = appSettings.ratingSources,
                    cardGlowEnabled = appSettings.cardGlowEnabled,
                    cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                )
                Route.PersonDetails -> PersonDetailsScreen(
                    personState = detailsState.personDetails,
                    onItemClick = { item ->
                        nav.openDetails(hasServers, allowSameRoute = true) {
                            vm.openItemOnServer(detailsState.personDetails?.server, item, fromCrossServer = false)
                        }
                    },
                    onChartWorkClick = { work -> nav.openDetails(hasServers, allowSameRoute = true) { vm.openChartWork(work) } },
                    onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                    showCardWatchIndicators = appSettings.showCardWatchIndicators,
                    showCardRatings = appSettings.showCardRatings,
                    cardGlowEnabled = appSettings.cardGlowEnabled,
                    cardBorderBreathingEnabled = appSettings.cardBorderBreathingEnabled,
                    unpinLeftFocus = appSettings.expUnpinLeftFocus,
                )
                Route.AddAccount -> {
                    DisposableEffect(Unit) {
                        vm.clearLoginState()
                        onDispose { qrLogin.stop(); vm.clearLoginState() }
                    }
                    val localBackupExists = remember(activeRoute) { BackupManager.defaultBackupFile(context).exists() }
                    val uiProfile = LocalArkUiProfile.current
                    AddAccountScreen(
                        state = state,
                        qrOnly = !hasServers && uiProfile.isTv,
                        qrUrl = qrLogin.qrUrl,
                        onQrStart = { qrLogin.startAsync() },
                        onAdd = { name, base, type -> vm.addServer(name, base, type) { nav.resetTo(Route.ServerPicker) } },
                        onLogin = { name, base, type, user, pass ->
                            val cleanBase = base.trim().trimEnd('/')
                            val srv = MediaServer("srv-${System.currentTimeMillis()}", name.ifBlank { cleanBase }, cleanBase, type = type)
                            vm.loginServer(srv, user, pass) { vm.openServer(it); nav.resetTo(postLoginRoute()) }
                        },
                        onLoginWithTypeMode = { name, base, explicitType, user, pass ->
                            val cleanBase = base.trim().trimEnd('/')
                            val srv = MediaServer("srv-${System.currentTimeMillis()}", name.ifBlank { cleanBase }, cleanBase, type = explicitType ?: ServerType.JELLYFIN)
                            vm.loginServer(srv, user, pass, autoDetectType = explicitType == null) { vm.openServer(it); nav.resetTo(postLoginRoute()) }
                        },
                        onRestoreBackup = {
                            vm.restoreBackup { if (vm.accountState.value.servers.isNotEmpty()) nav.resetTo(Route.Dashboard) }
                        },
                        onConfirmRestoreData = { data ->
                            vm.applyRestoredBackup(data = data, sourceLabel = resolveBackupRestoreSourceLabel(uiProfile)) {
                                if (vm.accountState.value.servers.isNotEmpty()) nav.resetTo(Route.Dashboard)
                            }
                        },
                        localBackupExists = localBackupExists,
                        onDone = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                        onBack = if (hasServers) { { nav.navigateBack(hasServers, detailsState.currentItem != null) } } else null,
                    )
                }
                Route.Player -> PlayerScreen(
                    session = vm.currentSession.collectAsState().value,
                    controller = vm.controller.collectAsState().value,
                    settingsStore = vm.settingsStore,
                    httpClient = vm.previewHttpClient,
                    episodes = detailsState.episodes,
                    seasons = detailsState.seasons,
                    selectedSeasonId = detailsState.selectedSeasonId,
                    onSelectSeason = { sid -> vm.selectSeason(sid) },
                    onSelectEpisode = { ep -> vm.play(ep) },
                    onSwitchVersion = { ver -> vm.switchPlaybackVersion(ver) },
                    onRetryPlayback = { forceFfmpeg -> vm.retryPlayback(forceFfmpeg) },
                    onCancelAutoNext = { itemId -> vm.setAutoNextSuppressed(itemId) },
                    onMarkIntroStart = { item, pos, dur -> vm.saveManualIntroMark(item, introStartMs = pos, durationMs = dur) },
                    onMarkIntroEnd = { item, pos, dur -> vm.saveManualIntroMark(item, introEndMs = pos, durationMs = dur) },
                    onMarkOutroStart = { item, pos, dur -> vm.saveManualIntroMark(item, outroStartMs = pos, durationMs = dur) },
                    onClearIntroMark = { item, dur -> vm.clearManualIntroMark(item, dur) },
                    onOpenItemDetails = { nav.exitPlayerOnComplete(hasServers, vm.currentSession.value?.item ?: vm.detailsState.value.currentItem) },
                    onBack = { nav.navigateBack(hasServers, detailsState.currentItem != null) },
                )
            }
        }
        CineArkDrawerAndLibraryGridHost(activeRoute, hasServers, state, accountState, appSettings, vm, nav)
    }
}
