package app.cineark.tv.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// —— CineArk 移动端主题色板令牌（映射至 CineArkTheme 单一来源）——
val ArkBgDeep = CineArkBg
val ArkTextPrimary = CineArkOnDark
val ArkTextSecondary = CineArkTextMuted
val ArkHintGrey = CineArkTextSubtle
val ArkFocusBg = CineArkFocusSurfaceStrong
val ArkFocusText = CineArkFocusText
val ArkFocusSubText = CineArkFocusSubText
val ArkFocusBorder = CineArkFocusBorder
val ArkTextOnGold = CineArkTextOnAccent
val ArkBtnUnfocused = CineArkControlHover
val ArkTabPillSelected = CineArkGlassFillWarm
val ArkTabPillUnselected = CineArkSurfaceElevated
val ArkIconCircleBg = CineArkControlIdle
val ArkAccentGold = CineArkPrimary

val FocusFillBg = CineArkFocusSurfaceStrong
val FocusFillText = CineArkFocusText
val CardIdleBg = CineArkSurface
val PanelBg = CineArkSurface
val SettingsCanvasBg = CineArkCanvasElevated
val TopBarPillBg = CineArkControlIdle
val ArkAccentPrimary = CineArkPrimary
val WeakGrey = CineArkTextDim

fun focusFillBg(focused: Boolean, idle: Color): Color = if (focused) FocusFillBg else idle

fun focusFillText(focused: Boolean, idle: Color = Color.White): Color = if (focused) FocusFillText else idle

object ArkCardMetrics {
    val PageMarginHorizontal: Dp = 58.dp
    val PortraitWidth: Dp = 138.dp
    val LandscapeWidth: Dp = 222.dp
    val HeroThumbWidth: Dp = 164.dp
    val PortraitSpacing: Dp = 26.dp
    val LandscapeSpacing: Dp = 28.dp
    val HeroThumbSpacing: Dp = 22.dp
    val RowTopPadding: Dp = 24.dp
    val RowBottomPadding: Dp = 20.dp
    val CastAvatarSize: Dp = 134.dp
    val CastSpacing: Dp = 26.dp
    val EpisodeSpacing: Dp = 28.dp
    val CardCornerRadius: Dp = 14.dp
    val CompactCornerRadius: Dp = 10.dp
    val DockCornerRadius: Dp = 16.dp
    val DockItemCornerRadius: Dp = 12.dp
    const val DefaultCardScale: Float = 1.11f
    const val WideCardScale: Float = 1.09f
    const val CircleCardScale: Float = 1.12f
    const val PortraitImageMaxWidth: Int = 400
    const val LandscapeImageMaxWidth: Int = 640
}
