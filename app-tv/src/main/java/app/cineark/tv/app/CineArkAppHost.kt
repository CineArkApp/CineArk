package app.cineark.tv.app

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.settings.TvSettings
import app.cineark.tv.feature.settings.rememberTvSettings
import app.cineark.tv.feature.state.DashboardTab
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 主界面路由宿主：仅在顶层订阅 [MainViewModel.accountState]、设置与导航信号，
 * 各路由页面在其专属宿主内按需订阅对应领域 [kotlinx.coroutines.flow.StateFlow]，
 * 彻底消除跨领域状态变更引发的整棵路由树重组。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CineArkAppHost(
    context: Context,
    vm: MainViewModel,
    nav: AppNavigationController,
    onStartExternalIntent: (Intent) -> Unit,
) {
    val accountState by vm.accountState.collectAsStateWithLifecycle()
    val appSettings by vm.settingsStore.state.collectAsState()
    val tvSettings = rememberTvSettings(vm.settingsStore)
    val hasAllLibrariesGrid by remember(vm) {
        vm.personalState.map { it.allLibrariesGridServer != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val hasPersonalExpandedGrid by remember(vm) {
        vm.personalState.map { it.personalExpandedGrid != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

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
    LaunchedEffect(nav.serverDrawerVisible, hasAllLibrariesGrid, accountState.servers, accountState.isolatedAccountMode) {
        if ((nav.serverDrawerVisible || hasAllLibrariesGrid) && accountState.servers.isNotEmpty()) {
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
        (nav.serverDrawerVisible || hasAllLibrariesGrid)
    val dashboardOverlayActive = activeRoute == Route.Dashboard && hasPersonalExpandedGrid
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
            rootDrawerOrGridActive && hasAllLibrariesGrid -> vm.closeAllLibrariesGrid()
            dashboardOverlayActive && hasPersonalExpandedGrid -> {
                nav.personalExpandedReturnCardKey = null
                vm.closePersonalExpandedGrid()
            }
        }
    }
    ArkBackHandler(enabled = accountState.serversLoaded && !hasOverlay && nav.navState.canHandleBack(hasServers)) {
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
    val completedTick by vm.playbackCompleted.collectAsState()
    LaunchedEffect(completedTick) {
        if (completedTick > 0) {
            vm.consumePlaybackCompleted(completedTick)
            nav.exitPlayerOnComplete(hasServers, vm.detailsState.value.currentItem)
        }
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
                Route.Dashboard -> DashboardRouteHost(accountState, appSettings, tvSettings, hasServers, hasRootOverlay, vm, nav)
                Route.Search -> SearchRouteHost(accountState, appSettings, tvSettings, hasServers, hasRootOverlay, vm, nav)
                Route.Library -> LibraryRouteHost(accountState, appSettings, tvSettings, hasServers, vm, nav)
                Route.Details -> DetailsRouteHost(accountState, appSettings, tvSettings, hasServers, vm, nav, onStartExternalIntent)
                Route.PersonDetails -> PersonDetailsRouteHost(appSettings, tvSettings, hasServers, vm, nav)
                Route.Player -> PlayerRouteHost(hasServers, vm, nav)
                Route.Settings -> SettingsRouteHost(context, activeRoute, accountState, hasServers, vm, nav)
                Route.ServerPicker -> ServerPickerRouteHost(accountState, hasServers, vm, nav)
                Route.Login -> LoginRouteHost(accountState, hasServers, vm, nav)
                Route.WhoIsWatching -> WhoIsWatchingRouteHost(accountState, hasServers, vm, nav)
                Route.AddAccount -> AddAccountRouteHost(context, activeRoute, accountState, hasServers, vm, nav)
            }
        }
        CineArkDrawerOverlaySubscriptionHost(activeRoute, hasServers, accountState, appSettings, tvSettings, vm, nav)
    }
}

@Composable
private fun CineArkDrawerOverlaySubscriptionHost(
    activeRoute: Route,
    hasServers: Boolean,
    accountState: app.cineark.tv.feature.state.AccountUiState,
    appSettings: app.cineark.tv.core.settings.AppSettingsStore.Settings,
    tvSettings: TvSettings,
    vm: MainViewModel,
    nav: AppNavigationController,
) {
    if (activeRoute != Route.Dashboard && activeRoute != Route.Search) return
    val personalState by vm.personalState.collectAsStateWithLifecycle()
    val homeLibraryViews by remember(vm) {
        vm.homeState.map { it.libraryViews }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val hasHomeItems by remember(vm) {
        vm.homeState.map { it.items.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    CineArkDrawerAndLibraryGridHost(
        activeRoute = activeRoute,
        hasServers = hasServers,
        accountState = accountState,
        personalState = personalState,
        homeLibraryViews = homeLibraryViews,
        hasHomeItems = hasHomeItems,
        appSettings = appSettings,
        tvSettings = tvSettings,
        vm = vm,
        nav = nav,
    )
}
