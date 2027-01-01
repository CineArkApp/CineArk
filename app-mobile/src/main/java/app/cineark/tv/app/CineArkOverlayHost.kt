package app.cineark.tv.app

import androidx.compose.runtime.Composable
import app.cineark.tv.feature.account.AccountEditProfileOverlay
import app.cineark.tv.feature.account.AccountMenuAction
import app.cineark.tv.feature.account.AccountMenuOverlay
import app.cineark.tv.feature.account.AccountServerRouteOverlay
import app.cineark.tv.feature.account.WatchAccount
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.state.AccountUiState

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
            canReorder = accounts.size > 1,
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
                vm.dismissPendingRouteConfirmation()
                nav.editingRouteAccount = null
            },
            routeError = accountState.routeError,
            routeTesting = accountState.routeTesting,
            routeProbeResults = accountState.routeProbeResults,
            onTestRoutes = { vm.testServerRoutes(editRoute.id) },
            onToggleAllowInsecureHttp = { enabled -> vm.setServerAllowInsecureHttp(editRoute.id, enabled) },
            pendingRouteConfirmation = accountState.pendingRouteConfirmation,
            onConfirmPendingRoute = { vm.confirmPendingRoute() },
            onDismissPendingRouteConfirmation = { vm.dismissPendingRouteConfirmation() },
        )
    }
}
