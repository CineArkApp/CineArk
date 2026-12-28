package app.cineark.tv.core.ui.platform.android

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile

/** 本应用为独立 Android TV 端，形态恒定为 TV。 */
fun detectIsAndroidTv(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = true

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
    val config = LocalConfiguration.current
    return remember(config.screenWidthDp, config.screenHeightDp, lastInputMode) {
        resolveArkUiProfile(
            isTvDevice = true,
            isDesktopDevice = false,
            windowWidthDp = config.screenWidthDp,
            windowHeightDp = config.screenHeightDp,
            lastInputMode = ArkInputMode.DPAD,
        )
    }
}
