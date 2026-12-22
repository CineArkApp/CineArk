package app.cineark.tv.core.ui.adaptive

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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

/** TV 默认度量：与现有 `ArkCardMetrics` 逐项完全一致，确保 Android TV 零回归。 */
val TvDefaultArkDimens = ArkDimens(
    pageMarginHorizontal = 58.dp,
    portraitCardWidth = 138.dp,
    landscapeCardWidth = 222.dp,
    heroThumbWidth = 164.dp,
    portraitSpacing = 26.dp,
    landscapeSpacing = 28.dp,
    heroThumbSpacing = 22.dp,
    rowTopPadding = 24.dp,
    rowBottomPadding = 20.dp,
    castAvatarSize = 134.dp,
    castSpacing = 26.dp,
    episodeSpacing = 28.dp,
    cardCornerRadius = 14.dp,
    compactCornerRadius = 10.dp,
    dockCornerRadius = 16.dp,
    dockItemCornerRadius = 12.dp,
    defaultCardScale = 1.11f,
    wideCardScale = 1.09f,
    circleCardScale = 1.12f,
    libraryMinCellWidth = 156.dp,
    sidePanelWidth = 340.dp,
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

/** 根据当前 UI 画像解析对应动态度量令牌。 */
fun resolveArkDimens(profile: ArkUiProfile): ArkDimens = when (profile.formFactor) {
    ArkFormFactor.TV -> TvDefaultArkDimens
    ArkFormFactor.DESKTOP -> if (profile.isCompact) PhoneCompactArkDimens else DesktopArkDimens
    ArkFormFactor.PHONE -> if (profile.isCompact) PhoneCompactArkDimens else TabletMediumArkDimens
    ArkFormFactor.TABLET -> if (profile.isCompact) PhoneCompactArkDimens else TabletMediumArkDimens
}

val LocalArkDimens = compositionLocalOf { TvDefaultArkDimens }
