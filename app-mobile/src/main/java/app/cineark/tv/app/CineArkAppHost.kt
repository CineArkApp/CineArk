package app.cineark.tv.app

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.player.LocalMobilePlayerBridge
import app.cineark.tv.feature.state.DashboardTab

/**
 * 主界面路由宿主：仅在顶层订阅 [MainViewModel.accountState]、设置与导航信号，
 * 各路由页面在其专属宿主内按需订阅对应领域 [kotlinx.coroutines.flow.StateFlow]，
 * 彻底消除跨领域状态变更引发的整棵路由树重组。
 */
@Composable
internal fun CineArkAppHost(
    context: Context,
    vm: MainViewModel,
    nav: AppNavigationController,
    onStartExternalIntent: (Intent) -> Unit,
) {
    val accountState by vm.accountState.collectAsStateWithLifecycle()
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
    val inHubTab = activeRoute == Route.Dashboard && nav.dashboardTab != DashboardTab.HOME
    LaunchedEffect(inHubTab, accountState.servers, accountState.isolatedAccountMode) {
        if (inHubTab && accountState.servers.isNotEmpty()) {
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
    ArkBackHandler(enabled = accountOverlayActive) {
        when {
            nav.editingProfileAccount != null -> nav.editingProfileAccount = null
            nav.editingRouteAccount != null -> {
                vm.clearRouteError()
                vm.dismissPendingRouteConfirmation()
                nav.editingRouteAccount = null
            }
            nav.menuAccount != null -> nav.menuAccount = null
        }
    }
    ArkBackHandler(enabled = accountState.serversLoaded && !accountOverlayActive && nav.navState.canHandleBack(hasServers)) {
        nav.navigateBack(hasServers, vm.detailsState.value.currentItem != null)
    }

    val navTick by vm.navigateToPlayer.collectAsState()
    LaunchedEffect(navTick, accountState.serversLoaded) {
        if (navTick > 0 && accountState.serversLoaded) {
            if (nav.navState.current == null && hasServers) {
                nav.dashboardTab = startupDashboardTab(appSettings.startupPage)
                nav.resetTo(configuredStartRoute)
            }
            vm.consumeNavigateToPlayer(navTick)
            nav.navigateTo(Route.Player, hasServers || vm.currentSession.value != null)
        }
    }
    val mobileBridge = LocalMobilePlayerBridge.current
    val completedTick by vm.playbackCompleted.collectAsState()
    LaunchedEffect(completedTick) {
        if (completedTick > 0) {
            vm.consumePlaybackCompleted(completedTick)
            val wasInPip = mobileBridge.isInPipMode
            nav.exitPlayerOnComplete(hasServers, vm.detailsState.value.currentItem)
            if (wasInPip) {
                mobileBridge.dismissPipIfActive()
            }
        }
    }

    if (!accountState.serversLoaded) {
        Box(Modifier.fillMaxSize().background(ArkBgDeep))
        return
    }
    Box(Modifier.fillMaxSize()) {
        when (activeRoute) {
            Route.Dashboard -> DashboardRouteHost(accountState, appSettings, hasServers, false, vm, nav)
            Route.Search -> SearchRouteHost(accountState, appSettings, hasServers, false, vm, nav)
            Route.Library -> LibraryRouteHost(accountState, appSettings, hasServers, vm, nav)
            Route.Details -> DetailsRouteHost(accountState, appSettings, hasServers, vm, nav, onStartExternalIntent)
            Route.PersonDetails -> PersonDetailsRouteHost(appSettings, hasServers, vm, nav)
            Route.Player -> PlayerRouteHost(hasServers, vm, nav)
            Route.Settings -> SettingsRouteHost(context, activeRoute, accountState, hasServers, vm, nav)
            Route.ServerPicker -> ServerPickerRouteHost(accountState, hasServers, vm, nav)
            Route.Login -> LoginRouteHost(accountState, hasServers, vm, nav)
            Route.WhoIsWatching -> WhoIsWatchingRouteHost(accountState, hasServers, vm, nav)
            Route.AddAccount -> AddAccountRouteHost(context, activeRoute, accountState, hasServers, vm, nav)
        }
    }
}
