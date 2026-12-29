package app.cineark.tv.core.ui.platform.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile

/** 本应用为独立移动端，形态恒定为非 TV。 */
fun detectIsAndroidTv(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = false

/** 将 Android 按键码归类为平台无关输入事件；忽略音量、电源、返回等系统按键。 */
fun classifyAndroidKeyEvent(keyCode: Int): ArkRawInputEvent? = when (keyCode) {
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

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findHostActivity()
    else -> null
}

/** 在 Compose 树顶层动态计算并记住当前 Android 窗口的 [ArkUiProfile]。进入 PiP 小窗期间冻结进入前的设备形态（防止平板因小窗缩窄误切换为手机态触发横屏锁）。 */
@Composable
fun rememberAndroidArkUiProfile(lastInputMode: ArkInputMode? = null): ArkUiProfile {
    val config = LocalConfiguration.current
    val context = LocalContext.current
    val inPip = remember(context, config.screenWidthDp, config.screenHeightDp) {
        val act = context.findHostActivity()
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && act?.isInPictureInPictureMode == true
    }
    var lastStableFormFactor by remember { mutableStateOf<ArkFormFactor?>(null) }
    val profile = remember(config.screenWidthDp, config.screenHeightDp, lastInputMode, inPip, lastStableFormFactor) {
        resolveArkUiProfile(
            isDesktopDevice = false,
            windowWidthDp = config.screenWidthDp,
            windowHeightDp = config.screenHeightDp,
            lastInputMode = lastInputMode,
            forcedFormFactor = if (inPip) lastStableFormFactor else null,
        )
    }
    if (!inPip && lastStableFormFactor != profile.formFactor) {
        lastStableFormFactor = profile.formFactor
    }
    return profile
}
