package app.cineark.tv.app

import androidx.compose.runtime.Composable
import app.cineark.tv.feature.main.MainViewModel
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember

@Composable
internal fun rememberLoginUrl(context: android.content.Context, vm: MainViewModel, nav: AppNavigationController): String? {
    val activity = context as? android.app.Activity ?: return null
    val login = remember(activity, vm, nav) {
        QrLoginSessionController(
            context = activity,
            vm = vm,
            isActivityAlive = { !activity.isDestroyed && !activity.isFinishing },
            runOnUiThread = { action -> activity.runOnUiThread(action) },
            isOnAddAccountRoute = {
                val hasServers = vm.accountState.value.servers.isNotEmpty()
                val configuredStart = startupRoute(vm.settingsStore.state.value.startupPage)
                nav.navState.active(hasServers, configuredStart) == Route.AddAccount
            },
            onLoginSuccess = { logged ->
                vm.openServer(logged)
                nav.resetTo(postLoginRoute())
            },
        )
    }
    DisposableEffect(login) {
        login.startAsync()
        onDispose { login.shutdown() }
    }
    return login.qrUrl
}
