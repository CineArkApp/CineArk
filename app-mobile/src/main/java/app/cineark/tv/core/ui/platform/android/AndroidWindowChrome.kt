package app.cineark.tv.core.ui.platform.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.provider.Settings
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import kotlin.math.roundToInt

internal fun Window.applyPlaybackSystemBars(playing: Boolean) {
    val insets = ViewCompat.getRootWindowInsets(decorView)
    val gestures = insets?.getInsets(WindowInsetsCompat.Type.systemGestures())
    val navigation = insets?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
    // 隐藏手势导航栏会使部分系统在横屏拦截首次侧滑，要求用户再滑一次。
    val edgeBack = gestures != null && navigation != null &&
        (gestures.left > navigation.left || gestures.right > navigation.right)
    WindowCompat.getInsetsController(this, decorView).apply {
        isAppearanceLightStatusBars = false
        isAppearanceLightNavigationBars = false
        systemBarsBehavior = if (playing && edgeBack) {
            WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        } else {
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        if (playing && !edgeBack) {
            hide(WindowInsetsCompat.Type.systemBars())
        } else {
            hide(WindowInsetsCompat.Type.statusBars())
            show(WindowInsetsCompat.Type.navigationBars())
        }
    }
}

/**
 * Android 端窗口控制实现：屏幕常亮、沉浸式全屏与方向请求。
 */
class AndroidArkWindowChrome(private val activity: Activity?) : ArkWindowChrome {

    override fun setKeepScreenOn(enabled: Boolean) {
        val window = activity?.window ?: return
        runCatching {
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun setImmersiveFullscreen(enabled: Boolean) {
        val window = activity?.window ?: return
        runCatching { window.applyPlaybackSystemBars(enabled) }
    }

    override fun requestOrientation(landscape: Boolean?) {
        val act = activity ?: return
        runCatching {
            when (landscape) {
                true -> act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                false -> act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                null -> {
                    // PiP 小窗期间 smallestScreenWidthDp 会缩小到 ~150-250dp，绝不能据此误判平板为手机而锁死竖屏。
                    if (act.isInPictureInPictureMode) {
                        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        return
                    }
                    val isCompactPhone = act.resources.configuration.smallestScreenWidthDp in 1..599
                    val autoRotateOn = runCatching {
                        Settings.System.getInt(act.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1
                    }.getOrDefault(true)
                    if (isCompactPhone && !autoRotateOn) {
                        // ColorOS 17 等定制系统在关闭自动旋转时请求 SENSOR_LANDSCAPE 会把窗口 mUserRotation 锁在 ROTATION_90，
                        // 若切回 UNSPECIFIED 会再次弹回横屏；锁定自动旋转的手机在非播放页直接保持 PORTRAIT。
                        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    } else {
                        act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }
            }
        }
    }

    override fun getBrightness(): Float {
        val act = activity ?: return 0.5f
        val current = runCatching { act.window.attributes.screenBrightness }.getOrDefault(-1f)
        if (current >= 0f) return current.coerceIn(0.01f, 1.0f)
        val systemVal = runCatching {
            Settings.System.getInt(act.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrNull()
        return if (systemVal != null) {
            (systemVal / 255f).coerceIn(0.01f, 1.0f)
        } else {
            0.5f
        }
    }

    override fun setBrightness(level: Float) {
        val window = activity?.window ?: return
        runCatching {
            val attrs = window.attributes
            attrs.screenBrightness = level.coerceIn(0.01f, 1.0f)
            window.attributes = attrs
        }
    }

    override fun resetBrightness() {
        val window = activity?.window ?: return
        runCatching {
            val attrs = window.attributes
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = attrs
        }
    }

    override fun getVolume(): Float {
        val act = activity ?: return 0.5f
        return runCatching {
            val am = act.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0.5f
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return 0f
            (am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max.toFloat()).coerceIn(0f, 1f)
        }.getOrDefault(0.5f)
    }

    override fun setVolume(level: Float) {
        val act = activity ?: return
        runCatching {
            val am = act.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return
            val target = (level.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }
}

private tailrec fun Context.unwrapActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.unwrapActivity()
    else -> null
}

@Composable
fun rememberAndroidArkWindowChrome(): ArkWindowChrome {
    val context = LocalContext.current
    return remember(context) { AndroidArkWindowChrome(context.unwrapActivity()) }
}
