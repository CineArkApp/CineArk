package app.cineark.tv.feature.settings

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.data.home.ChartCardOrientation
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartLayoutPreset
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkFocusBorder
import app.cineark.tv.core.ui.theme.CineArkFocusSubText
import app.cineark.tv.core.ui.theme.CineArkFocusSurface
import app.cineark.tv.core.ui.theme.CineArkFocusText
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurface
import app.cineark.tv.core.ui.theme.CineArkWarning

/** 「Cinema Control Deck · 影院控制台」设置页专用色板（映射至 CineArkTheme 暖曜石语义色板）。 */
internal object SettingsDeckPalette {
    val CanvasBg = CineArkCanvasElevated
    val HeaderGlassBg = CineArkGlassFill
    val CardBg = CineArkSurface
    val CardBorder = CineArkGlassBorder
    val StageBg = CineArkBg
    val RowIdleBg = Color.Transparent
    val RowFocusBg = CineArkFocusSurface
    val RowFocusBorder = CineArkFocusBorder
    val RowFocusText = CineArkFocusText
    val RowFocusSubText = CineArkFocusSubText
    val TextPrimary = ArkTextPrimary
    val TextSecondary = ArkTextSecondary
    val TextMuted = ArkHintGrey
    val ChipBg = CineArkGlassHighlight
    val ChipFocusBg = CineArkPrimary.copy(alpha = 0.20f)
    val StatusGreen = CineArkSuccess
    val StatusAmber = CineArkWarning
}

/** 右侧聚焦说明卡的数据模型。 */
@androidx.compose.runtime.Immutable
internal data class SettingInspectorInfo(
    val section: String,
    val title: String,
    val description: String,
    val valueBadge: String? = null,
    val hint: String = "确定切换",
)

/** 列表循环选择工具（供所有枚举/多档位设置项与播放器快捷菜单复用）。 */
internal fun <T> cycleNext(current: T, options: List<T>): T {
    if (options.isEmpty()) return current
    val idx = options.indexOf(current)
    return options[(idx + 1) % options.size]
}

/**
 * 遥控器分档步进工具。
 * - 左移（delta < 0）在首项时返回 consumed = false，使焦点自然回到左侧分类栏；
 * - 右移（delta > 0）即使到达末项也返回 consumed = true，避免焦点意外跑出中栏。
 */
internal fun <T> stepOption(current: T, options: List<T>, delta: Int): Pair<T, Boolean> {
    if (options.isEmpty() || delta == 0) return current to false
    val idx = options.indexOf(current).let { if (it < 0) 0 else it }
    return if (delta < 0) {
        if (idx == 0) options[0] to false
        else options[(idx + delta).coerceAtLeast(0)] to true
    } else {
        val nextIdx = (idx + delta).coerceAtMost(options.lastIndex)
        options[nextIdx] to true
    }
}

internal fun formatHomeRecSummary(raw: String): String {
    val tokens = AppSettingsStore.parseTokens(raw).filterNot { it == "未设置" }
    if (tokens.isEmpty()) return "未设置"
    val typePart = tokens.firstOrNull { it == "仅电影" || it == "仅剧集" }
    val excludes = tokens.filterNot { it == "仅电影" || it == "仅剧集" }
    return buildList {
        typePart?.let { add(it) }
        if (excludes.isNotEmpty()) {
            add("已屏蔽 ${excludes.size} 项：${excludes.take(2).joinToString("、")}${if (excludes.size > 2) "…" else ""}")
        }
    }.joinToString(" · ").ifBlank { "未设置" }
}

internal fun formatSearchSourceSummary(raw: String): String {
    val (lib, tmdb) = AppSettingsStore.parseSearchTargets(raw)
    return when {
        lib && tmdb -> "媒体库 · TMDB"
        lib -> "仅媒体库"
        tmdb -> "仅 TMDB"
        else -> "全部"
    }
}

internal fun formatSubtitlePrefSummary(raw: String): String {
    val tokens = AppSettingsStore.parseTokens(raw)
    return when {
        tokens.isEmpty() -> "自动"
        tokens.size == 1 -> tokens[0]
        else -> "多选 ${tokens.size} 项：${tokens.joinToString(" · ")}"
    }
}

internal fun formatIntroSourceSummary(raw: String): String {
    val tokens = AppSettingsStore.parseTokens(raw)
    val total = AppSettingsStore.ALL_INTRO_SOURCES.size
    return when {
        tokens.isEmpty() -> "已全部关闭"
        tokens.size >= total -> "已启用全部 ${tokens.size} 项"
        else -> "已启用 ${tokens.size}/$total：${tokens.take(3).joinToString("、")}${if (tokens.size > 3) "…" else ""}"
    }
}

internal fun formatRatingSourcesSummary(raw: String): String {
    val selected = AppSettingsStore.parseRatingSources(raw)
    if (selected.isEmpty()) return "已全部关闭"
    if (selected.size == AppSettingsStore.ALL_RATING_SOURCES.size) return "全部 ${selected.size} 项"
    return AppSettingsStore.ALL_RATING_SOURCES.filter { it in selected }.joinToString(" · ")
}

internal fun formatVideoVersionRuleSummary(
    s: AppSettingsStore.Settings,
    isTv: Boolean = true,
): String {
    val preset = s.defaultVideoVersion.trim()
    if (preset == "电视兼容优先") {
        return if (isTv) preset else "兼容优先"
    }
    if (preset in listOf("影院发烧", "均衡高画质", "流畅省流", "最高画质", "1080p", "省流")) {
        return preset
    }
    val parts = buildList {
        if (s.videoPrefResolution != "不限") add(s.videoPrefResolution)
        if (s.videoPrefDynamicRange != "不限") add(s.videoPrefDynamicRange)
        if (s.videoPrefAudioCodec != "不限") add(s.videoPrefAudioCodec.removeSuffix("优先"))
        if (s.videoPrefAudioChannels != "不限") add(s.videoPrefAudioChannels.removeSuffix(" 优先").removeSuffix("优先"))
        if (s.videoPrefBitrate != "最高码率" || preset == "自定义") add(s.videoPrefBitrate)
    }
    return if (parts.isEmpty()) "自动" else parts.take(3).joinToString(" · ")
}

internal fun formatDanmakuSourceSummary(raw: String, customUrl: String = ""): String {
    val total = AppSettingsStore.ALL_DANMAKU_SOURCES.size
    val tokens = AppSettingsStore.parseDanmakuSources(raw)
    val detail = tokens.joinToString("、")
    val missingCustomUrl = tokens.any { it == "自定义" } && customUrl.isBlank()
    return when {
        tokens.isEmpty() -> "0/$total 启用"
        missingCustomUrl -> "${tokens.size}/$total 启用 · $detail（未填地址）"
        else -> "${tokens.size}/$total 启用 · $detail"
    }
}

internal fun formatMetadataLangLabel(code: String): String = when (code) {
    "zh" -> "简体中文"
    "en" -> "English"
    "ja" -> "日本語"
    else -> code
}

internal fun formatSeekDelayLabel(sec: Int): String = if (sec <= 0) "即时" else "$sec 秒"

internal fun formatHomeChartLayoutsSummary(raw: String): String =
    when (HomeChartLayoutPolicy.detectPreset(raw)) {
        HomeChartLayoutPreset.AUTO -> "智能混排（默认）"
        HomeChartLayoutPreset.ALTERNATING -> "横竖交替"
        HomeChartLayoutPreset.ALL_LANDSCAPE -> "全部横版 16:9"
        HomeChartLayoutPreset.ALL_PORTRAIT -> "全部竖版 2:3"
        null -> {
            val map = HomeChartLayoutPolicy.parse(raw)
            val l = HomeChart.entries.count { map[it] == ChartCardOrientation.LANDSCAPE }
            val p = HomeChart.entries.count { map[it] == ChartCardOrientation.PORTRAIT }
            val a = HomeChart.entries.count { map[it] == ChartCardOrientation.AUTO }
            val parts = buildList {
                if (l > 0) add("$l 横")
                if (p > 0) add("$p 竖")
                if (a > 0) add("$a 自动")
            }
            if (parts.isEmpty()) "智能混排（默认）" else "自定义 · ${parts.joinToString(" ")}"
        }
    }

internal fun formatHomeChartLayoutsBadge(raw: String, homeRankingsEnabled: Boolean): String {
    if (!homeRankingsEnabled) return "未开启"
    return when (HomeChartLayoutPolicy.detectPreset(raw)) {
        HomeChartLayoutPreset.AUTO -> "智能"
        HomeChartLayoutPreset.ALTERNATING -> "交替"
        HomeChartLayoutPreset.ALL_LANDSCAPE -> "16:9"
        HomeChartLayoutPreset.ALL_PORTRAIT -> "2:3"
        null -> "自定义"
    }
}

