package app.cineark.tv.core.ui.platform.android

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost

/**
 * Android 端返回拦截宿主：全项目唯一允许直接引用 `androidx.activity.compose.BackHandler` 的位置。
 */
object AndroidArkBackHandlerHost : ArkBackHandlerHost {
    @Composable
    override fun Register(enabled: Boolean, onBack: () -> Unit) {
        BackHandler(enabled = enabled, onBack = onBack)
    }
}
