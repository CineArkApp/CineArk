package app.cineark.tv.core.ui.adaptive

import androidx.compose.runtime.Composable
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost

/**
 * 跨端统一返回拦截入口。
 * Android 端由 `AndroidArkBackHandlerHost` 委派至 `androidx.activity.compose.BackHandler`，
 * 未来 Windows 端由桌面宿主监听 `Esc` 与鼠标侧键。
 */
@Composable
fun ArkBackHandler(
    enabled: Boolean = true,
    onBack: () -> Unit,
) {
    LocalArkBackHandlerHost.current.Register(enabled = enabled, onBack = onBack)
}
