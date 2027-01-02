package app.cineark.tv.feature.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/** 监听移动端当前屏幕物理分辨率、动态刷新率（如 LTPO 60/90/120 Hz）与 HDR 支持能力。 */
@Composable
internal fun rememberMobileDisplayOutputInfo(): PlayerDisplayOutputInfo {
    val context = LocalContext.current
    val view = LocalView.current
    var info by remember(view) { mutableStateOf(readDisplayOutputInfo(view.display, context)) }

    DisposableEffect(context, view) {
        val displayManager = context.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val refresh = {
            val currentDisplay = view.display ?: displayManager?.displays?.firstOrNull()
            val updated = readDisplayOutputInfo(currentDisplay, context)
            if (updated != info) info = updated
        }
        refresh()
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val activeId = view.display?.displayId
                if (activeId == null || activeId == displayId) {
                    refresh()
                }
            }
        }
        runCatching {
            displayManager?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        }
        onDispose {
            runCatching { displayManager?.unregisterDisplayListener(listener) }
        }
    }
    return info
}
