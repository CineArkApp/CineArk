package app.cineark.tv.core.ui.platform.android

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile

/**
 * Debug 构建下的形态/输入覆写钩子，便于在单一模拟器上调试手机、平板与桌面画像。
 * Release 构建下完全忽略。
 */
object ArkUiProfileDebugOverride {
    var forcedFormFactor: ArkFormFactor? by mutableStateOf(null)
    var forcedInputMode: ArkInputMode? by mutableStateOf(null)
}

/** 硬件层面检测当前 Android 设备是否为 TV / Leanback 设备（保留供诊断或参考）。 */
internal fun detectHardwareAndroidTv(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return isTvMode || hasLeanback
}

/**
 * 按构建变体锁定端形态：
 * - `tv` 包（`app.cineark.tv`）恒为 TV 界面，兼容非标准/无 Leanback 声明的外贸 AOSP 电视盒子；
 * - `mobile` 包（`app.cineark.app`）恒为触控移动/平板界面。
 * Debug 环境下仍可通过 [ArkUiProfileDebugOverride] 临时覆写形态。
 */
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
    val forcedFormFactor = if (BuildConfig.DEBUG) ArkUiProfileDebugOverride.forcedFormFactor else null
    val forcedInputMode = if (BuildConfig.DEBUG) ArkUiProfileDebugOverride.forcedInputMode else null
    return remember(isTv, config.screenWidthDp, config.screenHeightDp, lastInputMode, forcedFormFactor, forcedInputMode) {
        resolveArkUiProfile(
            isTvDevice = isTv,
            isDesktopDevice = false,
            windowWidthDp = config.screenWidthDp,
            windowHeightDp = config.screenHeightDp,
            lastInputMode = lastInputMode,
            forcedFormFactor = forcedFormFactor,
            forcedInputMode = forcedInputMode,
        )
    }
}
