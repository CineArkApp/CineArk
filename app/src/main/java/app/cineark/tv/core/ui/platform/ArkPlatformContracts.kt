package app.cineark.tv.core.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 窗口外观与系统控制抽象（未来 KMP Stage 3 直接转为 expect/actual 边界）。
 */
interface ArkWindowChrome {
    fun setKeepScreenOn(enabled: Boolean)
    fun setImmersiveFullscreen(enabled: Boolean)
    fun requestOrientation(landscape: Boolean?)
    fun getBrightness(): Float = 0.5f
    fun setBrightness(level: Float) = Unit
    fun resetBrightness() = Unit
    fun getVolume(): Float = 0.5f
    fun setVolume(level: Float) = Unit
}

object NoOpArkWindowChrome : ArkWindowChrome {
    override fun setKeepScreenOn(enabled: Boolean) = Unit
    override fun setImmersiveFullscreen(enabled: Boolean) = Unit
    override fun requestOrientation(landscape: Boolean?) = Unit
}

val LocalArkWindowChrome = staticCompositionLocalOf<ArkWindowChrome> { NoOpArkWindowChrome }

/**
 * 跨端返回键/Esc 拦截宿主契约。
 */
interface ArkBackHandlerHost {
    @Composable
    fun Register(enabled: Boolean, onBack: () -> Unit)
}

object NoOpArkBackHandlerHost : ArkBackHandlerHost {
    @Composable
    override fun Register(enabled: Boolean, onBack: () -> Unit) = Unit
}

val LocalArkBackHandlerHost = staticCompositionLocalOf<ArkBackHandlerHost> { NoOpArkBackHandlerHost }
