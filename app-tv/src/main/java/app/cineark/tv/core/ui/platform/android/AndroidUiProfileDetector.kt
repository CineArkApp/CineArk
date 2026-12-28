package app.cineark.tv.core.ui.platform.android

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile

/** 产品形态仅由构建变体决定，外接设备和调试构建均不能切换端。 */
fun detectIsAndroidTv(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = BuildConfig.IS_TV_FLAVOR

/** 将 Android 按键码归类为平台无关输入事件；忽略音量、电源、返回等系统按键。 */
fun classifyAndroidKeyEvent(keyCode: Int): ArkRawInputEvent? = when (keyCode) {
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_DPAD_UP_LEFT,
    KeyEvent.KEYCODE_DPAD_UP_RIGHT,
    KeyEvent.KEYCODE_DPAD_DOWN_LEFT,
    KeyEvent.KEYCODE_DPAD_DOWN_RIGHT,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_MENU,
    KeyEvent.KEYCODE_TAB,
    -> ArkRawInputEvent.DPAD_KEY

    KeyEvent.KEYCODE_BACK,
    KeyEvent.KEYCODE_HOME,
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_POWER,
    KeyEvent.KEYCODE_CAMERA,
    KeyEvent.KEYCODE_HEADSETHOOK,
    KeyEvent.KEYCODE_UNKNOWN,
    -> null

    else -> ArkRawInputEvent.KEYBOARD_KEY
}

/** 在 Compose 树顶层动态计算并记住当前 Android 窗口的 [ArkUiProfile]。 */
@Composable
fun rememberAndroidArkUiProfile(lastInputMode: ArkInputMode? = null): ArkUiProfile {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val isTv = remember(context) { detectIsAndroidTv(context) }
    return remember(isTv, config.screenWidthDp, config.screenHeightDp, lastInputMode) {
        resolveArkUiProfile(
            isTvDevice = isTv,
            isDesktopDevice = false,
            windowWidthDp = config.screenWidthDp,
            windowHeightDp = config.screenHeightDp,
            lastInputMode = if (isTv) ArkInputMode.DPAD else lastInputMode,
        )
    }
}
