package app.cineark.tv.core.ui.platform.android

import android.content.Context
import android.view.KeyEvent
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent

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
