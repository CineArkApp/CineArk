package app.cineark.tv.core.ui.adaptive

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/**
 * 设备形态分类（决定导航骨架与布局策略）。
 */
enum class ArkFormFactor {
    TV,
    PHONE,
    TABLET,
    DESKTOP,
}

/**
 * 窗口逻辑宽度分级（参考 Material WindowSizeClass 断点：<600dp / 600..839dp / >=840dp）。
 */
enum class ArkWindowSize {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

/**
 * 当前活跃输入模态（与设备形态正交解耦，支持手机接键鼠、桌面触屏等动态切换）。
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
 * 三端统一 UI 环境画像。
 * 所有布局与交互适配均应消费本画像或其派生令牌，避免在业务页面散落平台判断。
 */
@Immutable
data class ArkUiProfile(
    val formFactor: ArkFormFactor,
    val windowSize: ArkWindowSize,
    val inputMode: ArkInputMode,
    val isLandscape: Boolean,
    val windowWidthDp: Int,
    val windowHeightDp: Int,
) {
    val isTv: Boolean get() = formFactor == ArkFormFactor.TV
    val isPhone: Boolean get() = formFactor == ArkFormFactor.PHONE
    val isCompact: Boolean get() = windowSize == ArkWindowSize.COMPACT
    /** 手机形态（含横屏）或任意端窄窗，用于保持移动端安全区、单栏与精简导航壳。 */
    val isMobileLayout: Boolean get() = !isTv && (isCompact || isPhone)
    val useFocusZoom: Boolean get() = inputMode == ArkInputMode.DPAD
    val useHoverEffects: Boolean get() = inputMode == ArkInputMode.POINTER_KEYBOARD
    val useTouchRipple: Boolean get() = inputMode == ArkInputMode.TOUCH
    val usePivotScroll: Boolean get() = inputMode == ArkInputMode.DPAD
    val useDeferredTextInput: Boolean get() = formFactor == ArkFormFactor.TV
    val useBottomSheetForPanels: Boolean get() = windowSize == ArkWindowSize.COMPACT && !isTv
}

/** 按逻辑窗口宽度（dp）解析窗口分级。 */
fun resolveArkWindowSize(widthDp: Int): ArkWindowSize = when {
    widthDp < 600 -> ArkWindowSize.COMPACT
    widthDp < 840 -> ArkWindowSize.MEDIUM
    else -> ArkWindowSize.EXPANDED
}

/**
 * 纯函数（供 JVM 单测）：根据设备特征、窗口逻辑尺寸与最近输入模态生成 [ArkUiProfile]。
 */
fun resolveArkUiProfile(
    isTvDevice: Boolean,
    isDesktopDevice: Boolean = false,
    windowWidthDp: Int,
    windowHeightDp: Int,
    lastInputMode: ArkInputMode? = null,
    forcedFormFactor: ArkFormFactor? = null,
    forcedInputMode: ArkInputMode? = null,
): ArkUiProfile {
    val safeW = windowWidthDp.coerceAtLeast(0)
    val safeH = windowHeightDp.coerceAtLeast(0)
    val formFactor = forcedFormFactor ?: when {
        isDesktopDevice -> ArkFormFactor.DESKTOP
        isTvDevice -> ArkFormFactor.TV
        minOf(safeW, safeH) >= 600 -> ArkFormFactor.TABLET
        else -> ArkFormFactor.PHONE
    }
    val windowSize = if (formFactor == ArkFormFactor.TV) {
        ArkWindowSize.EXPANDED
    } else {
        resolveArkWindowSize(safeW)
    }
    val defaultInputMode = when (formFactor) {
        ArkFormFactor.TV -> ArkInputMode.DPAD
        ArkFormFactor.DESKTOP -> ArkInputMode.POINTER_KEYBOARD
        ArkFormFactor.PHONE, ArkFormFactor.TABLET -> ArkInputMode.TOUCH
    }
    val inputMode = forcedInputMode ?: lastInputMode ?: defaultInputMode
    return ArkUiProfile(
        formFactor = formFactor,
        windowSize = windowSize,
        inputMode = inputMode,
        isLandscape = safeW >= safeH,
        windowWidthDp = safeW,
        windowHeightDp = safeH,
    )
}

/**
 * 纯函数（供 JVM 单测）：根据当前形态与最新原始输入事件计算目标输入模态。
 */
fun resolveInputModeTransition(
    formFactor: ArkFormFactor,
    current: ArkInputMode,
    event: ArkRawInputEvent,
): ArkInputMode = when (event) {
    ArkRawInputEvent.TOUCH -> ArkInputMode.TOUCH
    ArkRawInputEvent.MOUSE_POINTER -> ArkInputMode.POINTER_KEYBOARD
    ArkRawInputEvent.DPAD_KEY -> if (formFactor == ArkFormFactor.DESKTOP) {
        ArkInputMode.POINTER_KEYBOARD
    } else {
        ArkInputMode.DPAD
    }
    ArkRawInputEvent.KEYBOARD_KEY -> if (formFactor == ArkFormFactor.TV) {
        ArkInputMode.DPAD
    } else {
        ArkInputMode.POINTER_KEYBOARD
    }
}

/**
 * 纯函数（供 JVM 单测）：仅在 TV 形态下启用 960×540dp 归一化密度；
 * 手机横屏、平板与 Windows 桌面窗口一律保持系统原生密度。
 */
fun resolveEffectiveDensity(
    formFactor: ArkFormFactor,
    widthPx: Int,
    heightPx: Int,
    systemDensity: Float,
    tvNormalizer: (Int, Int, Float) -> Float,
): Float = if (formFactor == ArkFormFactor.TV) {
    tvNormalizer(widthPx, heightPx, systemDensity)
} else {
    systemDensity
}

val LocalArkUiProfile = compositionLocalOf {
    ArkUiProfile(
        formFactor = ArkFormFactor.TV,
        windowSize = ArkWindowSize.EXPANDED,
        inputMode = ArkInputMode.DPAD,
        isLandscape = true,
        windowWidthDp = 960,
        windowHeightDp = 540,
    )
}
