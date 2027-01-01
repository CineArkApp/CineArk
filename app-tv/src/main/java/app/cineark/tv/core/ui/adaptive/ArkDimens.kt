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
    val portraitRowTopPadding: Dp,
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
    rowTopPadding = 16.dp,
    portraitRowTopPadding = 20.dp,
    rowBottomPadding = 10.dp,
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

/** 根据当前 UI 画像解析 TV 度量令牌。 */
fun resolveArkDimens(@Suppress("UNUSED_PARAMETER") profile: ArkUiProfile): ArkDimens = TvDefaultArkDimens

val LocalArkDimens = compositionLocalOf { TvDefaultArkDimens }
