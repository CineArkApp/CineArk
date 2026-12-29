package app.cineark.tv.core.ui.adaptive

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/**
 * 设备形态分类（TV 独立应用恒为 TV）。
 */
enum class ArkFormFactor {
    TV,
}

/**
 * 窗口逻辑宽度分级（TV 独立应用恒为 EXPANDED）。
 */
enum class ArkWindowSize {
    EXPANDED,
}

/**
 * 当前活跃输入模态（TV 默认 DPAD，支持外接鼠标/触控等事件归类）。
 */
enum class ArkInputMode {
    DPAD,
    TOUCH,
    POINTER_KEYBOARD,
}

/**
 * 平台无关原始输入事件分类，供运行时状态机动态更新 [ArkInputMode]。
 */
enum class ArkRawInputEvent {
    DPAD_KEY,
    KEYBOARD_KEY,
    TOUCH,
    MOUSE_POINTER,
}

/**
 * TV 端 UI 环境画像。
 */
@Immutable
data class ArkUiProfile(
    val formFactor: ArkFormFactor = ArkFormFactor.TV,
    val windowSize: ArkWindowSize = ArkWindowSize.EXPANDED,
    val inputMode: ArkInputMode = ArkInputMode.DPAD,
    val isLandscape: Boolean = true,
    val windowWidthDp: Int = 960,
    val windowHeightDp: Int = 540,
) {
    val isTv: Boolean get() = true
    val useFocusZoom: Boolean get() = inputMode == ArkInputMode.DPAD
    val useHoverEffects: Boolean get() = inputMode == ArkInputMode.POINTER_KEYBOARD
    val useTouchRipple: Boolean get() = inputMode == ArkInputMode.TOUCH
    val usePivotScroll: Boolean get() = inputMode == ArkInputMode.DPAD
    val useDeferredTextInput: Boolean get() = true
}

/**
 * 纯函数（供 JVM 单测）：生成 Android TV 端 [ArkUiProfile]。
 */
fun resolveArkUiProfile(
    isTvDevice: Boolean = true,
    isDesktopDevice: Boolean = false,
    windowWidthDp: Int,
    windowHeightDp: Int,
    lastInputMode: ArkInputMode? = null,
    forcedFormFactor: ArkFormFactor? = null,
    forcedInputMode: ArkInputMode? = null,
): ArkUiProfile {
    require(isTvDevice && !isDesktopDevice) { "TV 端不支持移动端或桌面布局" }
    val safeW = windowWidthDp.coerceAtLeast(0)
    val safeH = windowHeightDp.coerceAtLeast(0)
    val inputMode = forcedInputMode ?: lastInputMode ?: ArkInputMode.DPAD
    return ArkUiProfile(
        formFactor = forcedFormFactor ?: ArkFormFactor.TV,
        windowSize = ArkWindowSize.EXPANDED,
        inputMode = inputMode,
        isLandscape = safeW >= safeH,
        windowWidthDp = safeW,
        windowHeightDp = safeH,
    )
}

/**
 * 纯函数（供 JVM 单测）：根据最新原始输入事件计算目标输入模态。
 */
fun resolveInputModeTransition(
    @Suppress("UNUSED_PARAMETER") formFactor: ArkFormFactor,
    @Suppress("UNUSED_PARAMETER") current: ArkInputMode,
    event: ArkRawInputEvent,
): ArkInputMode = when (event) {
    ArkRawInputEvent.TOUCH -> ArkInputMode.TOUCH
    ArkRawInputEvent.MOUSE_POINTER -> ArkInputMode.POINTER_KEYBOARD
    ArkRawInputEvent.DPAD_KEY, ArkRawInputEvent.KEYBOARD_KEY -> ArkInputMode.DPAD
}

/**
 * 纯函数（供 JVM 单测）：TV 端启用 960×540dp 归一化密度。
 */
fun resolveEffectiveDensity(
    @Suppress("UNUSED_PARAMETER") formFactor: ArkFormFactor,
    widthPx: Int,
    heightPx: Int,
    systemDensity: Float,
    tvNormalizer: (Int, Int, Float) -> Float,
): Float = tvNormalizer(widthPx, heightPx, systemDensity)

val LocalArkUiProfile = compositionLocalOf {
    resolveArkUiProfile(
        isTvDevice = true,
        windowWidthDp = 960,
        windowHeightDp = 540,
    )
}
