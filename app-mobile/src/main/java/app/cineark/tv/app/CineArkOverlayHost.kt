package app.cineark.tv.app

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.account.AccountEditProfileOverlay
import app.cineark.tv.feature.account.AccountMenuAction
import app.cineark.tv.feature.account.AccountMenuOverlay
import app.cineark.tv.feature.account.AccountServerRouteOverlay
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.home.DASHBOARD_RETURN_TOPBAR_SECTION
import app.cineark.tv.feature.home.DashboardLibraryDirectoriesGrid
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.account.DrawerServerLibraries
import app.cineark.tv.feature.account.ServerLibraryDrawerOverlay
import app.cineark.tv.feature.home.TOPBAR_IDX_ACCOUNT
import app.cineark.tv.feature.account.WatchAccount
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.state.PersonalShelfUiState
import app.cineark.tv.feature.state.orderedServerLibraries
import app.cineark.tv.feature.state.personalServers
import app.cineark.tv.feature.state.rawServerLibraries

@Composable
internal fun CineArkAccountOverlaysHost(
    accounts: List<WatchAccount>,
    accountState: AccountUiState,
    vm: MainViewModel,
    nav: AppNavigationController,
    hasServers: Boolean,
) {
    val menu = nav.menuAccount?.let { target -> accounts.firstOrNull { it.id == target.id } ?: target }
    if (menu != null) {
        AccountMenuOverlay(
            account = menu,
            onAction = { action ->
                when (action) {
                    AccountMenuAction.EDIT_PROFILE -> nav.editingProfileAccount = menu
                    AccountMenuAction.EDIT_CONNECTION -> nav.navigateTo(Route.ServerPicker, hasServers)
                    AccountMenuAction.MOVE -> vm.promoteAccount(menu.id)
                    AccountMenuAction.SERVER_ROUTE -> {
                        vm.clearRouteError()
                        nav.editingRouteAccount = menu
                    }
                    AccountMenuAction.REMOVE -> {
                        accountState.servers.firstOrNull { it.id == menu.id }?.let { vm.removeServer(it) }
                    }
                }
                nav.menuAccount = null
            },
            onDismiss = { nav.menuAccount = null },
        )
    }
    val editProfile = nav.editingProfileAccount?.let { target -> accounts.firstOrNull { it.id == target.id } ?: target }
    if (editProfile != null) {
        AccountEditProfileOverlay(
            account = editProfile,
            iconCatalog = accountState.avatarCatalog,
            iconCatalogLoading = accountState.avatarCatalogLoading,
            iconCatalogError = accountState.avatarCatalogError,
            onLoadIconCatalog = { vm.loadAccountIconCatalog() },
            onSave = { serverName, userName, avatarOverride ->
                vm.updateAccountProfile(
                    serverId = editProfile.id,
                    displayName = serverName,
                    username = userName,
                    avatarOverride = avatarOverride,
                    updateAvatar = true,
                )
                nav.editingProfileAccount = null
            },
            onDismiss = { nav.editingProfileAccount = null },
        )
    }
    val editRoute = nav.editingRouteAccount?.let { target -> accounts.firstOrNull { it.id == target.id } ?: target }
    if (editRoute != null) {
        AccountServerRouteOverlay(
            account = editRoute,
            onSelectRoute = { routeUrl -> vm.selectServerRoute(editRoute.id, routeUrl) },
            onAddRoute = { name, url -> vm.addServerRoute(editRoute.id, name, url) },
            onUpdateRoute = { routeId, name, url -> vm.updateServerRoute(editRoute.id, routeId, name, url) },
            onDeleteRoute = { routeId -> vm.deleteServerRoute(editRoute.id, routeId) },
            onDismiss = {
                vm.clearRouteError()
                nav.editingRouteAccount = null
            },
            routeError = accountState.routeError,
            routeTesting = accountState.routeTesting,
            routeProbeResults = accountState.routeProbeResults,
            onTestRoutes = { vm.testServerRoutes(editRoute.id) },
            onToggleAllowInsecureHttp = { enabled -> vm.setServerAllowInsecureHttp(editRoute.id, enabled) },
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CineArkDrawerAndLibraryGridHost(
    activeRoute: Route,
    hasServers: Boolean,
    accountState: AccountUiState,
    personalState: PersonalShelfUiState,
    homeLibraryViews: List<MediaLibraryView>,
    hasHomeItems: Boolean,
    appSettings: AppSettingsStore.Settings,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    if (activeRoute != Route.Dashboard && activeRoute != Route.Search) return
    val mobileSettings = app.cineark.tv.feature.settings.rememberMobileSettings(vm.settingsStore)
    var managingLayoutServer by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<app.cineark.tv.feature.server.MediaServer?>(null)
    }
    val allLibServer = personalState.allLibrariesGridServer
    if (allLibServer != null) {
        val rawLibs = rawServerLibraries(allLibServer.id, accountState, personalState, homeLibraryViews)
        val gridLayoutCfg = app.cineark.tv.feature.home.resolveServerLibraryLayout(
            mobileSettings.serverLibraryLayouts,
            allLibServer.id,
        )
        val visibleGridViews = app.cineark.tv.feature.home.applyServerLibraryLayout(rawLibs.views, gridLayoutCfg)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties {
                    enter = { if (nav.serverDrawerVisible) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            DashboardLibraryDirectoriesGrid(
                server = allLibServer,
                views = visibleGridViews,
                onOpenLibraryView = { srv, view ->
                    vm.closeAllLibrariesGrid()
                    nav.openLibraryFromDrawerOrGrid(srv, view, hasServers, accountState.activeServer, activeRoute)
                },
                onBack = { vm.closeAllLibrariesGrid() },
                loading = rawLibs.loading,
                error = rawLibs.error,
                onRetry = { vm.retryServerLibraries(allLibServer.id) },
                onManageLibraries = if (rawLibs.views.isNotEmpty()) {
                    { managingLayoutServer = allLibServer }
                } else null,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
    val drawerServers = remember(accountState.activeServer, accountState.servers, accountState.isolatedAccountMode) {
        accountState.personalServers()
    }
    ServerLibraryDrawerOverlay(
        visible = nav.serverDrawerVisible,
        servers = drawerServers,
        activeServerId = accountState.activeServer?.id,
        librariesForServer = { serverId ->
            val rawLib = rawServerLibraries(serverId, accountState, personalState, homeLibraryViews)
            val cfg = app.cineark.tv.feature.home.resolveServerLibraryLayout(
                mobileSettings.serverLibraryLayouts,
                serverId,
            )
            val projectedViews = if (cfg.orderedIds.isNotEmpty()) {
                app.cineark.tv.feature.home.applyServerLibraryLayout(rawLib.views, cfg)
            } else {
                val orderedLib = orderedServerLibraries(serverId, accountState, personalState, homeLibraryViews)
                if (cfg.hiddenIds.isEmpty()) orderedLib.views
                else orderedLib.views.filterNot { it.id in cfg.hiddenIds }
            }
            DrawerServerLibraries(
                views = projectedViews,
                loading = rawLib.loading,
                error = rawLib.error,
                rawTotalCount = rawLib.views.size,
            )
        },
        onSelectServer = { srv ->
            nav.serverDrawerVisible = false
            if (srv.accessToken.isNullOrBlank() || srv.userId.isNullOrBlank()) {
                nav.pendingLogin = srv
                nav.navigateTo(Route.Login, hasServers)
                return@ServerLibraryDrawerOverlay
            }
            val active = accountState.activeServer
            val sameActive = active != null &&
                srv.id == active.id &&
                srv.userId == active.userId &&
                srv.baseUrl == active.baseUrl &&
                srv.accessToken == active.accessToken &&
                hasHomeItems
            if (!sameActive) {
                vm.openServer(srv)
                nav.resetTo(Route.Dashboard, resetScroll = true)
                if (nav.dashboardTab != DashboardTab.HOME || appSettings.hideHomeRecommendations) {
                    nav.dashboardReturnFocus = DashboardReturnFocus(
                        DASHBOARD_RETURN_TOPBAR_SECTION,
                        TOPBAR_IDX_ACCOUNT.toString(),
                        TOPBAR_IDX_ACCOUNT,
                    )
                }
            } else if (activeRoute != Route.Dashboard) {
                nav.dashboardReturnFocus = DashboardReturnFocus(
                    DASHBOARD_RETURN_TOPBAR_SECTION,
                    TOPBAR_IDX_ACCOUNT.toString(),
                    TOPBAR_IDX_ACCOUNT,
                )
                nav.resetTo(Route.Dashboard, resetScroll = false)
            }
        },
        onSelectRoute = { serverId, routeUrl -> vm.selectServerRoute(serverId, routeUrl) },
        onOpenLibraryView = { srv, view ->
            nav.serverDrawerVisible = false
            nav.openLibraryFromDrawerOrGrid(srv, view, hasServers, accountState.activeServer, activeRoute)
        },
        onOpenAllLibraries = { srv ->
            nav.serverDrawerVisible = false
            vm.openAllLibrariesGrid(srv)
        },
        onRetryServerLibraries = { serverId -> vm.retryServerLibraries(serverId) },
        onAddServer = {
            nav.serverDrawerVisible = false
            nav.addAccountRoute(hasServers)
        },
        onManageAccounts = {
            nav.serverDrawerVisible = false
            nav.navigateTo(Route.WhoIsWatching, hasServers)
        },
        onManageServerLibraries = { srv -> managingLayoutServer = srv },
        onDismiss = { nav.serverDrawerVisible = false },
        modifier = Modifier.fillMaxSize(),
    )
    val targetLayoutServer = managingLayoutServer
    if (targetLayoutServer != null) {
        val targetRawViews = rawServerLibraries(
            targetLayoutServer.id,
            accountState,
            personalState,
            homeLibraryViews,
        ).views
        app.cineark.tv.feature.home.MobileServerLibraryLayoutSheet(
            serverId = targetLayoutServer.id,
            serverName = targetLayoutServer.name.ifBlank { displayUserName(targetLayoutServer) },
            rawViews = targetRawViews,
            rawLayoutsJson = mobileSettings.serverLibraryLayouts,
            settingsStore = vm.settingsStore,
            onDismiss = { managingLayoutServer = null },
        )
    }
}
