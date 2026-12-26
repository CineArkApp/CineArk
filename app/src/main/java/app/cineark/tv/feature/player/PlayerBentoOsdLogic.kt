package app.cineark.tv.feature.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.size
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

internal val BENTO_OPACITY_STEPS = listOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f)
internal val BENTO_DM_FONT_STEPS = listOf("小", "标准", "大")
internal val BENTO_DM_SPEED_STEPS = listOf("0.75×", "1×", "1.25×", "1.5×")
internal val BENTO_DM_AREA_STEPS = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
internal val BENTO_SUB_SIZE_STEPS = listOf("小", "标准", "大", "特大")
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

/** 按步进档位调整弹幕不透明度（夹紧在 20%..100%）。 */
internal fun stepBentoOpacity(current: Float, delta: Int): Float {
    val curIdx = BENTO_OPACITY_STEPS.indices.minByOrNull { abs(BENTO_OPACITY_STEPS[it] - current) } ?: 3
    val nextIdx = (curIdx + delta).coerceIn(0, BENTO_OPACITY_STEPS.lastIndex)
    return BENTO_OPACITY_STEPS[nextIdx]
}

/** 按步进档位调整播放倍速（夹紧在 SPEED_OPTIONS 范围内）。 */
internal fun stepPlaybackSpeed(current: Float, delta: Int): Float {
    val curIdx = SPEED_OPTIONS.indices.minByOrNull { abs(SPEED_OPTIONS[it] - current) } ?: 2
    val nextIdx = (curIdx + delta).coerceIn(0, SPEED_OPTIONS.lastIndex)
    return SPEED_OPTIONS[nextIdx]
}

/** 解析字符串档位在选项列表中的索引，保留 index 0（如「小」「0.75×」「1/4 屏」），仅在未命中时回退默认值。 */
internal fun resolveBentoStepIndex(steps: List<String>, current: String, defaultIndex: Int): Int {
    val idx = steps.indexOf(current)
    return if (idx >= 0) idx else defaultIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0))
}

/** 弹幕区域对应的迷你电视图标填充高度比例。 */
internal fun danmakuAreaFillFraction(area: String): Float = when (area) {
    "1/4 屏" -> 0.25f
    "半屏" -> 0.50f
    "3/4 屏" -> 0.75f
    else -> 1.0f
}

/** 弹幕区域在紧凑三列 Bento 磁贴中的短文案。 */
internal fun danmakuAreaShortLabel(area: String): String = when (area) {
    "1/4 屏" -> "1/4"
    "半屏" -> "半屏"
    "3/4 屏" -> "3/4"
    else -> "全屏"
}

/** 将弹幕加载状态转换为紧凑副标题及是否需要琥珀色提示。 */
internal fun formatDanmakuTileStatus(
    loading: Boolean,
    count: Int,
    message: String?,
): Pair<String, Boolean> = when {
    loading -> "搜索中…" to false
    count > 0 -> "已加载 $count 条" to false
    !message.isNullOrBlank() -> {
        val compact = when {
            "AppId" in message || "鉴权" in message -> "需配置凭据/自定义源"
            else -> message.replace("未找到", "未命中").take(14)
        }
        compact to true
    }
    else -> "未命中弹幕" to true
}

/** 从字幕轨道文案中提取 ASS/外挂徽章并清洗重复词，避免列表标题与左侧徽章重复出现。 */
internal fun parseSubtitleTrackDisplay(rawLabel: String): Pair<String, List<String>> {
    val hasAss = Regex("""\bASS\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawLabel)
    val hasExternal = rawLabel.contains("外挂")
    val badges = buildList {
        if (hasAss) add("ASS")
        if (hasExternal) add("外挂")
    }
    var cleaned = rawLabel
        .replace(Regex("""[（(\[]\s*(?:外挂\s*[/·]\s*)?ASS\s*(?:[/·]\s*外挂)?\s*[）)\]]""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""[（(\[]\s*外挂\s*[）)\]]"""), " ")
        .replace(Regex("""外挂\s*/\s*ASS|ASS\s*/\s*外挂""", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("""\bASS\b""", RegexOption.IGNORE_CASE), " ")
        .replace("外挂", " ")
        .replace(Regex("""\s*/\s*"""), " ")
        .replace(Regex("""(\s*·\s*)+"""), " · ")
        .replace(Regex("""^\s*·\s*|\s*·\s*$"""), "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
    cleaned = cleaned
        .replace(Regex("""\s+·\s+(#\d+)$"""), " $1")
        .trim()
    if (cleaned.isBlank() || Regex("""^#\d+$""").matches(cleaned)) {
        cleaned = if (cleaned.isBlank()) "字幕" else "字幕 $cleaned"
    }
    return cleaned to badges
}

