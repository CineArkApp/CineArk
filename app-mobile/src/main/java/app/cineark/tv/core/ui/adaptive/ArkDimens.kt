package app.cineark.tv.core.ui.adaptive

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 三端动态度量令牌，平滑替代静态写死的 `ArkCardMetrics`。
 */
@Immutable
data class ArkDimens(
    val pageMarginHorizontal: Dp,
    val portraitCardWidth: Dp,
    val landscapeCardWidth: Dp,
    val heroThumbWidth: Dp,
    val portraitSpacing: Dp,
    val landscapeSpacing: Dp,
    val heroThumbSpacing: Dp,
    val rowTopPadding: Dp,
    val rowBottomPadding: Dp,
    val castAvatarSize: Dp,
    val castSpacing: Dp,
    val episodeSpacing: Dp,
    val cardCornerRadius: Dp,
    val compactCornerRadius: Dp,
    val dockCornerRadius: Dp,
    val dockItemCornerRadius: Dp,
    val defaultCardScale: Float,
    val wideCardScale: Float,
    val circleCardScale: Float,
    val libraryMinCellWidth: Dp,
    val sidePanelWidth: Dp,
)

/** 手机竖屏紧凑度量。 */
val PhoneCompactArkDimens = ArkDimens(
    pageMarginHorizontal = 16.dp,
    portraitCardWidth = 112.dp,
    landscapeCardWidth = 188.dp,
    heroThumbWidth = 136.dp,
    portraitSpacing = 10.dp,
    landscapeSpacing = 12.dp,
    heroThumbSpacing = 10.dp,
    rowTopPadding = 8.dp,
    rowBottomPadding = 12.dp,
    castAvatarSize = 84.dp,
    castSpacing = 12.dp,
    episodeSpacing = 12.dp,
    cardCornerRadius = 12.dp,
    compactCornerRadius = 8.dp,
    dockCornerRadius = 14.dp,
    dockItemCornerRadius = 10.dp,
    defaultCardScale = 1.0f,
    wideCardScale = 1.0f,
    circleCardScale = 1.0f,
    libraryMinCellWidth = 96.dp,
    sidePanelWidth = 320.dp,
)

/** 平板与手机横屏中宽度量。 */
val TabletMediumArkDimens = ArkDimens(
    pageMarginHorizontal = 28.dp,
    portraitCardWidth = 132.dp,
    landscapeCardWidth = 216.dp,
    heroThumbWidth = 156.dp,
    portraitSpacing = 16.dp,
    landscapeSpacing = 18.dp,
    heroThumbSpacing = 14.dp,
    rowTopPadding = 12.dp,
    rowBottomPadding = 16.dp,
    castAvatarSize = 104.dp,
    castSpacing = 16.dp,
    episodeSpacing = 16.dp,
    cardCornerRadius = 12.dp,
    compactCornerRadius = 10.dp,
    dockCornerRadius = 14.dp,
    dockItemCornerRadius = 10.dp,
    defaultCardScale = 1.02f,
    wideCardScale = 1.02f,
    circleCardScale = 1.03f,
    libraryMinCellWidth = 136.dp,
    sidePanelWidth = 360.dp,
)

/** Windows 桌面宽屏度量（预留轻量 Hover 微抬缩放）。 */
val DesktopArkDimens = ArkDimens(
    pageMarginHorizontal = 36.dp,
    portraitCardWidth = 156.dp,
    landscapeCardWidth = 248.dp,
    heroThumbWidth = 172.dp,
    portraitSpacing = 16.dp,
    landscapeSpacing = 18.dp,
    heroThumbSpacing = 16.dp,
    rowTopPadding = 14.dp,
    rowBottomPadding = 16.dp,
    castAvatarSize = 116.dp,
    castSpacing = 18.dp,
    episodeSpacing = 18.dp,
    cardCornerRadius = 12.dp,
    compactCornerRadius = 10.dp,
    dockCornerRadius = 14.dp,
    dockItemCornerRadius = 10.dp,
    defaultCardScale = 1.03f,
    wideCardScale = 1.025f,
    circleCardScale = 1.04f,
    libraryMinCellWidth = 156.dp,
    sidePanelWidth = 360.dp,
)

/** 根据当前 UI 画像解析对应预设度量令牌（基准预设，供断点校验）。 */
fun resolveArkDimens(profile: ArkUiProfile): ArkDimens = when (profile.formFactor) {
    ArkFormFactor.DESKTOP -> if (profile.isCompact) PhoneCompactArkDimens else DesktopArkDimens
    ArkFormFactor.PHONE -> if (profile.isCompact) PhoneCompactArkDimens else TabletMediumArkDimens
    ArkFormFactor.TABLET -> if (profile.isCompact) PhoneCompactArkDimens else TabletMediumArkDimens
}

/**
 * 连续响应式度量令牌：根据真实逻辑屏宽/高平滑适配 320–360dp 窄屏手机、390–430dp 常规手机、折叠屏与平板，
 * 避免“360dp 下卡片过大占满屏、大屏下卡片过小空荡”的断层观感。
 */
fun resolveResponsiveArkDimens(profile: ArkUiProfile): ArkDimens {
    val base = resolveArkDimens(profile)
    val w = profile.windowWidthDp.coerceAtLeast(320)
    return when {
        profile.isCompact -> {
            val margin = if (w < 380) 14.dp else 16.dp
            val pGap = if (w < 380) 9.dp else 10.dp
            val lGap = if (w < 380) 10.dp else 12.dp
            val usable = (w - margin.value * 2f).coerceAtLeast(280f)
            val portraitW = ((usable - pGap.value * 2f) / 3.16f).roundToInt().coerceIn(92, 128).dp
            val landscapeW = ((usable - lGap.value) * 0.50f).roundToInt().coerceIn(148, 204).dp
            val castSize = (w * 0.205f).roundToInt().coerceIn(68, 88).dp
            val libMin = ((usable - pGap.value * 2f) / 3.12f).roundToInt().coerceIn(90, 118).dp
            base.copy(
                pageMarginHorizontal = margin,
                portraitCardWidth = portraitW,
                landscapeCardWidth = landscapeW,
                portraitSpacing = pGap,
                landscapeSpacing = lGap,
                castAvatarSize = castSize,
                castSpacing = if (w < 380) 10.dp else 12.dp,
                episodeSpacing = lGap,
                libraryMinCellWidth = libMin,
            )
        }
        profile.windowSize == ArkWindowSize.MEDIUM -> {
            val margin = if (profile.isPhone) 20.dp else 24.dp
            val usable = (w - margin.value * 2f).coerceAtLeast(520f)
            val portraitW = (usable / 5.2f).roundToInt().coerceIn(116, 140).dp
            val landscapeW = (usable / 3.3f).roundToInt().coerceIn(188, 224).dp
            base.copy(
                pageMarginHorizontal = margin,
                portraitCardWidth = portraitW,
                landscapeCardWidth = landscapeW,
                castAvatarSize = if (profile.isPhone) 84.dp else 96.dp,
            )
        }
        else -> base
    }
}

/** 首页 Hero 高度按屏幕高度自适应（窄屏竖屏约占 43% 屏高，首屏自然露出「继续观看」行，绝不硬编码 448dp 占大半屏）。 */
fun resolveAdaptiveHeroHeight(profile: ArkUiProfile): Dp {
    val h = profile.windowHeightDp.coerceAtLeast(560)
    return (h * 0.43f).roundToInt().coerceIn(292, 392).dp
}

/** 详情页首屏 Hero 最小高度按屏幕高度自适应。 */
fun resolveAdaptiveDetailsHeroMinHeight(profile: ArkUiProfile): Dp {
    val h = profile.windowHeightDp.coerceAtLeast(560)
    return if (profile.isMobileLayout && !profile.isLandscape) {
        (h * 0.34f).roundToInt().coerceIn(248, 326).dp
    } else {
        412.dp
    }
}

/** 移动端主操作按钮高度自适应（紧凑手机 42dp 更利落，中大屏 46dp）。 */
fun resolveAdaptiveActionHeight(profile: ArkUiProfile): Dp =
    if (profile.isCompact) 42.dp else 46.dp

val LocalArkDimens = compositionLocalOf { PhoneCompactArkDimens }
