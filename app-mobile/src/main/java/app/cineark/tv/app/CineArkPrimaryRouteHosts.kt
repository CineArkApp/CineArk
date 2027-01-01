package app.cineark.tv.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.home.DASHBOARD_RETURN_TOPBAR_SECTION
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.home.HubServerLibrariesSection
import app.cineark.tv.feature.home.MobileServerLibraryLayoutSheet
import app.cineark.tv.feature.home.TOPBAR_IDX_FAVORITES
import app.cineark.tv.feature.home.TOPBAR_IDX_HISTORY
import app.cineark.tv.feature.home.TOPBAR_IDX_HOME
import app.cineark.tv.feature.home.applyServerLibraryLayout
import app.cineark.tv.feature.home.applyServerSectionLayout
import app.cineark.tv.feature.home.filterHeroItemsExcludingHiddenSections
import app.cineark.tv.feature.home.filterHomeItemsForLibraryLayout
import app.cineark.tv.feature.home.isDashboardHubTab
import app.cineark.tv.feature.home.resolveServerLibraryLayout
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.search.SearchScreen
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.settings.rememberMobileSettings
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.orderedServerLibraries
import app.cineark.tv.feature.state.personalFavoritesShelf
import app.cineark.tv.feature.state.personalHistoryShelf
import app.cineark.tv.feature.state.personalServers
import app.cineark.tv.feature.state.rawServerLibraries
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
internal fun DashboardRouteHost(
    accountState: AccountUiState,
    appSettings: AppSettingsStore.Settings,
    hasServers: Boolean,
    hasRootOverlay: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val homeState by vm.homeState.collectAsStateWithLifecycle()
    val personalState by vm.personalState.collectAsStateWithLifecycle()
    val mobileSettings = rememberMobileSettings(vm.settingsStore)
    val activeServer = accountState.activeServer
    val layoutConfig = remember(mobileSettings.serverLibraryLayouts, activeServer?.id) {
        resolveServerLibraryLayout(mobileSettings.serverLibraryLayouts, activeServer?.id)
    }
    val visibleLibraryViews = remember(homeState.libraryViews, layoutConfig) {
        applyServerLibraryLayout(homeState.libraryViews, layoutConfig)
    }
    val visibleLibrarySections = remember(homeState.librarySections, layoutConfig) {
        applyServerSectionLayout(homeState.librarySections, layoutConfig)
    }
    val visibleHeroItems = remember(homeState.heroItems, homeState.librarySections, layoutConfig, homeState.loading) {
        filterHeroItemsExcludingHiddenSections(
            heroItems = homeState.heroItems,
            rawSections = homeState.librarySections,
            config = layoutConfig,
            loading = homeState.loading,
        )
    }
    val visibleHomeItems = remember(homeState.items, homeState.librarySections, layoutConfig, homeState.loading) {
        filterHomeItemsForLibraryLayout(
            items = homeState.items,
            rawSections = homeState.librarySections,
            config = layoutConfig,
            loading = homeState.loading,
        )
    }
    var managingLayoutServer by remember { mutableStateOf<app.cineark.tv.feature.server.MediaServer?>(null) }
    val hubServers = remember(accountState.activeServer, accountState.servers, accountState.isolatedAccountMode) {
        accountState.personalServers()
    }
    val hubServerLibraries = remember(
        hubServers, accountState, personalState, homeState.libraryViews, mobileSettings.serverLibraryLayouts,
    ) {
        hubServers.map { srv ->
            val rawLib = rawServerLibraries(srv.id, accountState, personalState, homeState.libraryViews)
            val cfg = resolveServerLibraryLayout(mobileSettings.serverLibraryLayouts, srv.id)
            val projectedViews = if (cfg.orderedIds.isNotEmpty()) {
                applyServerLibraryLayout(rawLib.views, cfg)
            } else {
                val orderedLib = orderedServerLibraries(srv.id, accountState, personalState, homeState.libraryViews)
                if (cfg.hiddenIds.isEmpty()) orderedLib.views
                else orderedLib.views.filterNot { it.id in cfg.hiddenIds }
            }
            HubServerLibrariesSection(
                server = srv,
                views = projectedViews,
                rawViewsCount = rawLib.views.size,
                loading = rawLib.loading,
                error = rawLib.error,
            )
        }
    }
    DashboardScreen(
        personalHistoryShelf = remember(
            accountState.activeServer, accountState.servers, accountState.isolatedAccountMode,
            personalState.personal, homeState.resumeItems, homeState.nextUpItems,
        ) {
            personalHistoryShelf(accountState, personalState, homeState.resumeItems, homeState.nextUpItems)
        },
        personalFavoritesShelf = remember(accountState.activeServer, accountState.servers, accountState.isolatedAccountMode, personalState.personal, personalState.favorites) {
            personalFavoritesShelf(accountState, personalState)
        },
        onPersonalClick = { card ->
            nav.openItemOrContainer(
                item = card.item,
                hasServers = hasServers,
                targetServer = card.server,
                fromCrossServer = card.server.id != accountState.activeServer?.id,
            )
        },
        onPersonalPlay = { card ->
            if (card.item.isBrowsableContainer()) {
                nav.openItemOrContainer(
                    item = card.item,
                    hasServers = hasServers,
                    targetServer = card.server,
                    fromCrossServer = card.server.id != accountState.activeServer?.id,
                )
            } else if (card.item.type == ItemType.SERIES || card.item.type == ItemType.SEASON) {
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
        isResumeItemFavorite = { item ->
            val targetId = app.cineark.tv.feature.state.resolveFavoriteTargetItem(item).id
            val serverFavs = accountState.activeServer?.id?.let { personalState.personal.favoritesByServer[it]?.items }
            if (serverFavs != null) {
                serverFavs.any { it.id == targetId }
            } else {
                personalState.favorites.any { it.id == targetId }
            }
        },
        onToggleResumeFavorite = { item -> accountState.activeServer?.let { vm.toggleItemFavorite(item, it) } },
        onToggleResumePlayed = { item -> accountState.activeServer?.let { vm.toggleItemPlayed(item, it) } },
        isCardFavorite = { card ->
            val targetId = app.cineark.tv.feature.state.resolveFavoriteTargetItem(card.item).id
            val serverFavs = personalState.personal.favoritesByServer[card.server.id]?.items
            if (serverFavs != null) {
                serverFavs.any { it.id == targetId }
            } else {
                card.server.id == accountState.activeServer?.id && personalState.favorites.any { it.id == targetId }
            }
        },
        onTogglePersonalFavorite = { card -> vm.togglePersonalFavorite(card) },
        onTogglePersonalPlayed = { card -> vm.togglePersonalPlayed(card) },
        onRemovePersonalResume = { card -> vm.removePersonalResumeItem(card) },
        onRemovePersonalFavorite = { card -> vm.removePersonalFavorite(card) },
        onRetryHistoryServer = { serverId -> vm.retryPersonalHistoryServer(serverId) },
        onRetryFavoritesServer = { serverId -> vm.retryPersonalFavoritesServer(serverId) },
        hubServers = hubServers,
        activeServerId = activeServer?.id,
        hubServerFilterId = nav.hubServerFilterId,
        onSelectHubServerFilterId = { nav.hubServerFilterId = it },
        hubServerLibraries = hubServerLibraries,
        hubTargetTab = nav.lastHubTab,
        onOpenServerLibraryView = { srv, view ->
            nav.openLibraryFromDrawerOrGrid(srv, view, hasServers, accountState.activeServer, Route.Dashboard)
        },
        onManageServerLibraries = { srv -> managingLayoutServer = srv },
        onRetryLibraryServer = { serverId -> vm.retryServerLibraries(serverId) },
        hasExternalOverlay = hasRootOverlay || managingLayoutServer != null,
        items = if (nav.dashboardTab == DashboardTab.FAVORITES) personalState.favorites else visibleHomeItems,
        selectedTab = nav.dashboardTab,
        onTabSelected = { tab ->
            if (isDashboardHubTab(tab)) nav.lastHubTab = tab
            nav.dashboardTab = tab
            nav.dashboardReturnFocus = null
            if (tab == DashboardTab.LIBRARY) vm.loadAllServerLibraries()
        },
        onItemClick = { item -> nav.openItemOrContainer(item, hasServers) },
        onSearchClick = {
            nav.resetSearchBrowseState()
            android.util.Log.i("CineArkNav", "onSearchClick -> Route.Search")
            nav.navigateTo(Route.Search, hasServers)
        },
        onSettingsClick = { nav.navigateTo(Route.Settings, hasServers) },
        onAccountClick = { nav.navigateTo(Route.WhoIsWatching, hasServers) },
        onOpenLibrary = { type, title ->
            nav.resetLibraryBrowseState()
            nav.activeLibraryView = null
            vm.openLibraryView(null, type)
            nav.libraryFilterType = type
            nav.libraryTitle = title
            nav.navigateTo(Route.Library, hasServers)
        },
        heroItems = visibleHeroItems,
        heroMetadataFlow = vm.heroMetadata,
        heroTrailerUrlFlow = vm.heroTrailerUrl,
        heroTrailerAuthUrl = remember(accountState.activeServer?.baseUrl) { accountState.activeServer?.baseUrl },
        heroTrailerAuthHeaders = remember(accountState.activeServer?.accessToken) {
            accountState.activeServer?.accessToken?.takeIf { it.isNotBlank() }?.let { mapOf("X-Emby-Token" to it) }.orEmpty()
        },
        trailerAudioEnabled = appSettings.trailerAudioEnabled,
        onHeroFocusChanged = { item -> vm.onHeroItemFocused(item) },
        onHeroTrailerError = { url -> vm.onHeroTrailerPlaybackError(url) },
        hideHomeRecommendations = appSettings.hideHomeRecommendations,
        homeCharts = if (nav.dashboardTab != DashboardTab.HOME || !appSettings.homeRankings) emptyList() else homeState.homeCharts,
        onChartWorkClick = { work -> nav.openDetails(hasServers) { vm.openChartWork(work) } },
        libraryViews = visibleLibraryViews,
        totalLibraryViewsCount = homeState.libraryViews.size,
        librarySections = if (nav.dashboardTab != DashboardTab.HOME) emptyList() else visibleLibrarySections,
        landscapePoster = appSettings.landscapePoster,
        homeChartLayouts = appSettings.homeChartLayouts,
        showCardWatchIndicators = appSettings.showCardWatchIndicators,
        showCardRatings = appSettings.showCardRatings,
        ratingSources = appSettings.ratingSources,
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
        nextUpItems = if (nav.dashboardTab != DashboardTab.HOME) emptyList() else homeState.nextUpItems,
        listState = nav.dashboardListState,
        historyListState = nav.historyListState,
        historyGridState = nav.historyGridState,
        hubLibraryGridState = nav.hubLibraryGridState,
        hubFavoritesGridState = nav.hubFavoritesGridState,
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
    val layoutTarget = managingLayoutServer
    if (layoutTarget != null) {
        val rawTargetLibs = rawServerLibraries(layoutTarget.id, accountState, personalState, homeState.libraryViews)
        MobileServerLibraryLayoutSheet(
            serverId = layoutTarget.id,
            serverName = layoutTarget.name.ifBlank { displayUserName(layoutTarget) },
            rawViews = rawTargetLibs.views,
            rawLayoutsJson = mobileSettings.serverLibraryLayouts,
            settingsStore = vm.settingsStore,
            onDismiss = { managingLayoutServer = null },
        )
    }
}

@Composable
internal fun SearchRouteHost(
    accountState: AccountUiState,
    appSettings: AppSettingsStore.Settings,
    hasServers: Boolean,
    hasRootOverlay: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val searchState by vm.searchState.collectAsStateWithLifecycle()
    SearchScreen(
        searchState = searchState,
        accountState = accountState,
        onSearch = { q -> vm.search(q) },
        onQueryEdited = vm::scheduleSearch,
        onCancelSearch = vm::cancelSearch,
        onClearSearch = { vm.clearSearch() },
        onRemoveSearchHistory = vm::removeSearchHistory,
        onClearSearchHistory = vm::clearSearchHistory,
        onPickLibraryItem = { item -> nav.openItemOrContainer(item, hasServers) },
        onPickCrossServerItem = { srv, item ->
            nav.openItemOrContainer(item, hasServers, targetServer = srv, fromCrossServer = srv.id != accountState.activeServer?.id)
        },
        onPick = { hit -> nav.openDetails(hasServers) { vm.openSearchHit(hit) } },
        onBack = { nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null) },
        onTabSelected = { tab ->
            val targetTab = if (isDashboardHubTab(tab)) nav.lastHubTab else DashboardTab.HOME
            nav.dashboardTab = targetTab
            val tabIdx = when (targetTab) {
                DashboardTab.HISTORY -> TOPBAR_IDX_HISTORY
                DashboardTab.FAVORITES -> TOPBAR_IDX_FAVORITES
                else -> TOPBAR_IDX_HOME
            }
            nav.dashboardReturnFocus = DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, tabIdx.toString(), tabIdx)
            nav.resetTo(Route.Dashboard)
        },
        onSettingsClick = { nav.navigateTo(Route.Settings, hasServers) },
        onAccountClick = { nav.navigateTo(Route.WhoIsWatching, hasServers) },
        hasExternalOverlay = hasRootOverlay,
        crossServerSearch = appSettings.crossServerSearch && !appSettings.isolatedAccountMode,
        onToggleCrossServerSearch = { enabled -> vm.setCrossServerSearch(enabled, nav.searchQuery) },
        onSelectSearchServerScope = { serverId -> vm.selectSearchServerScope(serverId, nav.searchQuery) },
        showCardWatchIndicators = appSettings.showCardWatchIndicators,
        showCardRatings = appSettings.showCardRatings,
        externalQuery = nav.searchQuery,
        onQueryChange = { nav.searchQuery = it },
        resultsListState = nav.searchResultsListState,
        rowListStates = nav.searchRowListStates,
        returnFocus = nav.searchReturnFocus,
        onSaveReturnFocus = { nav.searchReturnFocus = it },
        onReturnFocusConsumed = { nav.searchReturnFocus = null },
    )
}

@Composable
internal fun LibraryRouteHost(
    accountState: AccountUiState,
    appSettings: AppSettingsStore.Settings,
    hasServers: Boolean,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    val libraryState by vm.libraryState.collectAsStateWithLifecycle()
    val fallbackItems by remember(vm) {
        vm.homeState.map { it.items }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    LibraryScreen(
        libraryState = libraryState,
        activeServer = accountState.activeServer,
        fallbackItems = fallbackItems,
        loading = libraryState.loading,
        error = libraryState.error,
        onItemClicked = { item -> nav.openItemOrContainer(item, hasServers) },
        onBack = { nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null) },
        onSearch = { nav.resetSearchBrowseState(); nav.navigateTo(Route.Search, hasServers) },
        onLoadMore = { vm.loadMoreLibrary() },
        onReloadOptions = { sortApi, desc, collapse, filterApi, typeFilter ->
            vm.reloadLibraryWithOptions(sortApi, desc, collapse, filterApi, typeFilter)
        },
        initialTypeFilter = nav.libraryFilterType,
        titleOverride = libraryState.activeContainerTitle ?: nav.libraryTitle,
        defaultSortSetting = appSettings.libraryDefaultSort,
        showCardWatchIndicators = appSettings.showCardWatchIndicators,
        showCardRatings = appSettings.showCardRatings,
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
    )
}
