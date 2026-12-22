package app.cineark.tv.core.ui.platform.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import kotlin.math.roundToInt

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
        runCatching {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (enabled) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                // 退出播放页时仅恢复系统导航栏，保持全 App 状态栏沉浸隐藏。
                controller.show(WindowInsetsCompat.Type.navigationBars())
                controller.hide(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    override fun requestOrientation(landscape: Boolean?) {
        val act = activity ?: return
        runCatching {
            act.requestedOrientation = when (landscape) {
                true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                false -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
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
