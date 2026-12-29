package app.cineark.tv.feature.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CineArkAccent
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import kotlin.math.abs

internal val SPEED_OPTION_ROWS = SPEED_OPTIONS.chunked(2)
internal val BentoPanelShape = RoundedCornerShape(24.dp)
internal val BentoTabBarShape = RoundedCornerShape(15.dp)
internal val BentoTabItemShape = RoundedCornerShape(11.dp)
internal val BentoTileShape = RoundedCornerShape(16.dp)
internal val BentoCardShape14 = RoundedCornerShape(14.dp)
internal val BentoTrackShape = RoundedCornerShape(7.dp)
internal val BentoBadgeShape = RoundedCornerShape(6.dp)
internal val BentoPillShape = RoundedCornerShape(50)
internal val BentoGlassBrush = Brush.verticalGradient(
    listOf(CineArkSurfaceElevated.copy(alpha = 0.90f), CineArkBg.copy(alpha = 0.95f)),
)
internal val BentoRimBrush = Brush.verticalGradient(
    listOf(CineArkGoldLight.copy(alpha = 0.30f), CineArkGlassBorder),
)
internal val BentoTileActiveFocusBrush = Brush.linearGradient(
    listOf(CineArkPrimary.copy(alpha = 0.62f), CineArkAccent.copy(alpha = 0.44f)),
)
internal val BentoTileActiveBrush = Brush.linearGradient(
    listOf(CineArkPrimary.copy(alpha = 0.42f), CineArkAccent.copy(alpha = 0.26f)),
)
internal val BentoTileFocusBrush = Brush.linearGradient(
    listOf(CineArkGlassHighlightStrong, CineArkGlassHighlight),
)
internal val BentoTileIdleBrush = Brush.linearGradient(
    listOf(CineArkGlassHighlight, CineArkGlassHighlight),
)
internal val BentoOpacityFillBrush = Brush.horizontalGradient(
    listOf(CineArkPrimary, CineArkGoldLight),
)
internal val BentoScaleSpring = spring<Float>(stiffness = Spring.StiffnessMediumLow)

/** 面板同 Tab 内子路由切换时的焦点落点。 */
internal enum class BentoRouteFocusTarget {
    NONE,
    FIRST_CONTENT,
    VERSION_ROW,
    CHAPTERS_ROW,
    INTRO_MARKS_ROW,
    DANMAKU_PICKER_TILE,
}

/**
 * 计算 (activeTab, subRoute) 变化后的目标焦点：
 * - 切 Tab（activeTab 变化）时返回 NONE，保持焦点留在顶部 Tab 栏，不抢焦；
 * - 同 Tab 内进出子页面时，始终将焦点拉回内容区对应目标，避免子页面卸载瞬间焦点回退到顶部栏后滞留。
 */
internal fun resolveBentoRouteFocusTarget(
    prevTab: OsdPanel,
    prevSubRoute: PlaybackSubPanel?,
    activeTab: OsdPanel,
    subRoute: PlaybackSubPanel?,
    hasMultipleVersions: Boolean,
    hasChapters: Boolean = false,
): BentoRouteFocusTarget {
    if (activeTab != prevTab || subRoute == prevSubRoute) return BentoRouteFocusTarget.NONE
    if (subRoute != null) return BentoRouteFocusTarget.FIRST_CONTENT
    return when (prevSubRoute) {
        PlaybackSubPanel.VERSION ->
            if (hasMultipleVersions) BentoRouteFocusTarget.VERSION_ROW else BentoRouteFocusTarget.FIRST_CONTENT
        PlaybackSubPanel.CHAPTERS ->
            if (hasChapters) BentoRouteFocusTarget.CHAPTERS_ROW else BentoRouteFocusTarget.FIRST_CONTENT
        PlaybackSubPanel.INTRO_MARKS -> BentoRouteFocusTarget.INTRO_MARKS_ROW
        PlaybackSubPanel.DANMAKU_PICKER -> BentoRouteFocusTarget.DANMAKU_PICKER_TILE
        PlaybackSubPanel.SPEED, null -> BentoRouteFocusTarget.FIRST_CONTENT
    }
}

/** 顶部 Tab 栏左右方向键步进，到达首尾边界返回 null（吞掉按键不越界）。 */
internal fun stepBentoTabIndex(tabCount: Int, currentIndex: Int, delta: Int): Int? {
    if (tabCount <= 0 || currentIndex !in 0 until tabCount) return null
    val next = currentIndex + delta
    return if (next in 0 until tabCount) next else null
}

/** 按步进档位调整弹幕不透明度（夹紧在 20%..100%）。 */
internal fun stepBentoOpacity(current: Float, delta: Int): Float {
    val curIdx = BENTO_OPACITY_STEPS.indices.minByOrNull { abs(BENTO_OPACITY_STEPS[it] - current) } ?: 3
    val nextIdx = (curIdx + delta).coerceIn(0, BENTO_OPACITY_STEPS.lastIndex)
    return BENTO_OPACITY_STEPS[nextIdx]
}

/** 按步进档位调整播放倍速（夹紧在 SPEED_OPTIONS 范围内）。 */
