package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.delay
import kotlin.math.abs

internal val BENTO_OPACITY_STEPS = listOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f)
internal val BENTO_DM_FONT_STEPS = listOf("小", "标准", "大")
internal val BENTO_DM_SPEED_STEPS = listOf("0.75×", "1×", "1.25×", "1.5×")
internal val BENTO_DM_AREA_STEPS = listOf("1/4 屏", "半屏", "3/4 屏", "全屏")
internal val BENTO_DM_DENSITY_STEPS = listOf("清爽", "标准", "不限")
internal val BENTO_SUB_SIZE_STEPS = listOf("小", "标准", "大", "特大")
internal val BENTO_SUB_POS_STEPS = listOf("底部", "标准", "偏高")
internal val BENTO_SUB_COLOR_STEPS = listOf("白色", "黄色", "浅灰")
/**
 * 尽快把焦点交给已挂载节点：提交帧立即可用则 0ms 抢回焦点，
 * 避免子页面切换时出现可见闪烁；若尚未附着则等下一帧重试。
 */
internal suspend fun requestFocusAfterAttach(requester: FocusRequester) {
    if (runCatching { requester.requestFocus() }.isSuccess) return
    withFrameNanos {}
    if (runCatching { requester.requestFocus() }.isSuccess) return
    delay(16)
    runCatching { requester.requestFocus() }
}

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
