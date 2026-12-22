package app.cineark.tv.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.data.home.ChartCardOrientation
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.data.home.HomeChartLayoutPreset
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkCanvasElevated
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurface
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CineArkWarning

/** 「Cinema Control Deck · 影院控制台」设置页专用色板（映射至 CineArkTheme 语义色板）。 */
internal object SettingsDeckPalette {
    val CanvasBg = CineArkCanvasElevated
    val HeaderGlassBg = CineArkGlassFill
    val CardBg = CineArkSurface
    val CardBorder = CineArkGlassBorder
    val StageBg = CineArkBg
    val RowIdleBg = Color.Transparent
    val RowFocusBg = ArkFocusBg
    val RowFocusText = ArkFocusText
    val RowFocusSubText = CineArkTextOnFocusMuted
    val TextPrimary = ArkTextPrimary
    val TextSecondary = ArkTextSecondary
    val TextMuted = ArkHintGrey
    val ChipBg = CineArkGlassHighlight
    val ChipFocusBg = CineArkBg.copy(alpha = 0.12f)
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
    val hint: String = "确定切换 · ← 返回分类",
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

internal fun formatVideoVersionRuleSummary(s: AppSettingsStore.Settings): String {
    val preset = s.defaultVideoVersion.trim()
    if (preset in listOf("影院发烧", "均衡高画质", "电视兼容优先", "流畅省流", "最高画质", "1080p", "省流")) {
        return preset
    }
    val parts = buildList {
        if (s.videoPrefResolution != "不限") add(s.videoPrefResolution)
        if (s.videoPrefDynamicRange != "不限") add(s.videoPrefDynamicRange)
        if (s.videoPrefAudioCodec != "不限") add(s.videoPrefAudioCodec.removeSuffix("优先"))
        if (s.videoPrefAudioChannels != "不限") add(s.videoPrefAudioChannels.removeSuffix(" 优先").removeSuffix("优先"))
        if (s.videoPrefBitrate != "最高码率") add(s.videoPrefBitrate)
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

private val SettingCardShape = RoundedCornerShape(16.dp)
private val SettingRowShape = RoundedCornerShape(11.dp)
private val SettingChipShape = RoundedCornerShape(9.dp)
private val SettingBadgeShape = RoundedCornerShape(7.dp)
private val SettingCompactBtnShape = RoundedCornerShape(10.dp)
private val SettingIconBoxShape = RoundedCornerShape(8.dp)
private val SettingAccentBarShape = RoundedCornerShape(1.dp)
private val SettingDotShape = RoundedCornerShape(2.dp)

/**
 * 统一绘制阶段零重组设置行外壳：
 * - `animateFloatAsState` 与 `animateColorAsState` 仅在 `graphicsLayer` / `drawBehind` 阶段读取 `.value`；
 * - 聚焦切换与遥控器连按时零动画帧重组。
 */
@Composable
private fun SettingRowShell(
    label: String,
    inspector: SettingInspectorInfo,
    onInspect: (SettingInspectorInfo) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leftFocusTarget: FocusRequester? = null,
    extraModifier: Modifier = Modifier,
    verticalPadding: Dp = 8.dp,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.SpaceBetween,
    spacerWidth: Dp = 12.dp,
    boldWhenUnfocused: Boolean = false,
    leading: (@Composable (focused: Boolean) -> Unit)? = null,
    trailing: @Composable (focused: Boolean) -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val isTouchMobile = !profile.isTv
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused, inspector) {
        if (focused) onInspect(inspector)
    }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && profile.useFocusZoom) 1.015f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 700f),
        label = "settingRowScale",
    )
    val bgState = animateColorAsState(
        targetValue = if (focused) SettingsDeckPalette.RowFocusBg else SettingsDeckPalette.RowIdleBg,
        animationSpec = tween(120),
        label = "settingRowBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(SettingRowShape)
            .drawBehind { drawRect(bgState.value) }
            .focusProperties {
                if (leftFocusTarget != null) left = leftFocusTarget
            }
            .then(extraModifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onInspect(inspector)
            }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = if (isTouchMobile) maxOf(verticalPadding, 11.dp) else verticalPadding),
        horizontalArrangement = horizontalArrangement,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading(focused)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = if (isTouchMobile) MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp) else MaterialTheme.typography.titleSmall,
                fontWeight = if (focused || boldWhenUnfocused) FontWeight.SemiBold else FontWeight.Medium,
                color = if (focused) SettingsDeckPalette.RowFocusText else SettingsDeckPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (isTouchMobile) 12.sp else 11.sp,
                    ),
                    color = if (focused) SettingsDeckPalette.RowFocusSubText else SettingsDeckPalette.TextSecondary,
                    maxLines = if (isTouchMobile) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (spacerWidth > 0.dp) {
            Spacer(Modifier.width(spacerWidth))
        }
        trailing(focused)
    }
}

/** 声明式设置分组 DSL：自动透传 `section` / `accent` / `leftFocusTarget` / `onInspect`，消除重复样板。 */
internal class SettingsSectionScope(
    private val section: String,
    private val accent: Color,
    private val defaultLeftFocusTarget: FocusRequester?,
    private val onInspect: (SettingInspectorInfo) -> Unit,
    private val columnScope: ColumnScope,
) : ColumnScope by columnScope {
    @Composable
    fun toggle(
        label: String,
        subtitle: String? = null,
        checked: Boolean,
        description: String,
        onBadge: String = "开启",
        offBadge: String = "关闭",
        hint: String = "确定切换 · ← 返回分类",
        modifier: Modifier = Modifier,
        onChange: (Boolean) -> Unit,
    ) = SettingToggleRow(
        label = label,
        subtitle = subtitle,
        checked = checked,
        accent = accent,
        leftFocusTarget = defaultLeftFocusTarget,
        modifier = modifier,
        inspector = SettingInspectorInfo(section, label, description, if (checked) onBadge else offBadge, hint),
        onInspect = onInspect,
        onChange = onChange,
    )

    @Composable
    fun <T> stepper(
        label: String,
        options: List<T>,
        current: T,
        description: String,
        valueLabel: (T) -> String = { it.toString() },
        subtitle: String? = null,
        inspectorTitle: String = label,
        hint: String = "←→ 调档 · 确定循环",
        modifier: Modifier = Modifier,
        onSelect: (T) -> Unit,
    ) = SettingStepperRow(
        label = label,
        subtitle = subtitle,
        options = options,
        current = current,
        valueLabel = valueLabel,
        accent = accent,
        leftFocusTarget = defaultLeftFocusTarget,
        modifier = modifier,
        inspector = SettingInspectorInfo(section, inspectorTitle, description, valueLabel(current), hint),
        onInspect = onInspect,
        onSelect = onSelect,
    )

    @Composable
    fun drill(
        label: String,
        summary: String,
        description: String,
        badgeText: String? = null,
        hint: String = "确定进入多选设置",
        modifier: Modifier = Modifier,
        onClick: () -> Unit,
    ) = SettingDrillRow(
        label = label,
        summary = summary,
        badgeText = badgeText,
        accent = accent,
        leftFocusTarget = defaultLeftFocusTarget,
        modifier = modifier,
        inspector = SettingInspectorInfo(section, label, description, summary, hint),
        onInspect = onInspect,
        onClick = onClick,
    )

    @Composable
    fun action(
        label: String,
        subtitle: String,
        icon: ImageVector,
        description: String,
        statusTag: String? = null,
        statusHighlight: Boolean = false,
        inspectorTitle: String = label,
        valueBadge: String? = null,
        hint: String = "确定切换 · ← 返回分类",
        modifier: Modifier = Modifier,
        onClick: () -> Unit,
    ) = SettingActionRow(
        label = label,
        subtitle = subtitle,
        icon = icon,
        accent = accent,
        statusTag = statusTag,
        statusHighlight = statusHighlight,
        leftFocusTarget = defaultLeftFocusTarget,
        modifier = modifier,
        inspector = SettingInspectorInfo(section, inspectorTitle, description, valueBadge, hint),
        onInspect = onInspect,
        onClick = onClick,
    )

    @Composable
    fun check(
        label: String,
        subtitle: String? = null,
        checked: Boolean,
        description: String = subtitle.orEmpty(),
        onBadge: String = "已启用",
        offBadge: String = "未启用",
        hint: String = "确定勾选 · 返回保存",
        modifier: Modifier = Modifier,
        onToggle: () -> Unit,
    ) = SettingCheckRow(
        label = label,
        subtitle = subtitle,
        checked = checked,
        accent = accent,
        modifier = modifier,
        leftFocusTarget = defaultLeftFocusTarget,
        inspector = SettingInspectorInfo(section, label, description, if (checked) onBadge else offBadge, hint),
        onInspect = onInspect,
        onToggle = onToggle,
    )

    @Composable
    fun tokenMultiSelect(
        items: List<Pair<String, String>>,
        rawValue: String,
        orderedPool: List<String> = items.map { it.first },
        requireAtLeastOne: Boolean = false,
        selectedCheck: (String) -> Boolean,
        onBadge: String = "已启用",
        offBadge: String = "未启用",
        hint: String = "确定勾选 · 返回保存",
        firstItemFocusRequester: FocusRequester? = null,
        onCommit: (String) -> Unit,
    ) {
        items.forEachIndexed { idx, (name, desc) ->
            val isOn = selectedCheck(name)
            check(
                label = name,
                subtitle = desc,
                checked = isOn,
                description = desc,
                onBadge = onBadge,
                offBadge = offBadge,
                hint = hint,
                modifier = if (idx == 0 && firstItemFocusRequester != null) {
                    Modifier.focusRequester(firstItemFocusRequester)
                } else Modifier,
                onToggle = {
                    onCommit(
                        AppSettingsStore.toggleToken(
                            raw = rawValue,
                            token = name,
                            orderedPool = orderedPool,
                            requireAtLeastOne = requireAtLeastOne,
                        ),
                    )
                },
            )
        }
    }
}

/** 分组玻璃卡片容器：顶部带细微主题色标签，内部承载相关联的设置行。 */
@Composable
internal fun SettingsSectionCard(
    title: String,
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 6.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(12.dp)
                    .height(2.dp)
                    .clip(SettingAccentBarShape)
                    .background(accent.copy(alpha = 0.88f)),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent.copy(alpha = 0.90f),
                letterSpacing = 0.6.sp,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SettingCardShape)
                .background(SettingsDeckPalette.CardBg)
                .border(1.dp, SettingsDeckPalette.CardBorder, SettingCardShape)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            content = content,
        )
    }
}

/** 数据驱动分组玻璃卡片重载：自动注入 [SettingsSectionScope]。 */
@Composable
internal fun SettingsSectionCard(
    title: String,
    accent: Color,
    onInspect: (SettingInspectorInfo) -> Unit,
    leftFocusTarget: FocusRequester? = null,
    inspectorSection: String = title,
    modifier: Modifier = Modifier,
    content: @Composable SettingsSectionScope.() -> Unit,
) = SettingsSectionCard(title = title, accent = accent, modifier = modifier) {
    SettingsSectionScope(inspectorSection, accent, leftFocusTarget, onInspect, this).content()
}

/** 高对比开关行：整行聚焦，内部 Switch 禁用独立焦点避免遥控器二次停留。 */
@Composable
internal fun SettingToggleRow(
    label: String,
    checked: Boolean,
    accent: Color,
    inspector: SettingInspectorInfo,
    onInspect: (SettingInspectorInfo) -> Unit,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leftFocusTarget: FocusRequester? = null,
) {
    SettingRowShell(
        label = label,
        subtitle = subtitle,
        inspector = inspector,
        onInspect = onInspect,
        onClick = { onChange(!checked) },
        modifier = modifier,
        leftFocusTarget = leftFocusTarget,
    ) { focused ->
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier
                .height(26.dp)
                .focusProperties { canFocus = false },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = if (focused) CineArkSurfaceElevated else accent,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = if (focused) CineArkTextSubtle else ArkTextSecondary,
                uncheckedTrackColor = if (focused) CineArkBg.copy(alpha = 0.16f) else CineArkControlIdle,
                uncheckedBorderColor = if (focused) CineArkBg.copy(alpha = 0.22f) else CineArkGlassBorder,
            ),
        )
    }
}

/** 分档步进器行：支持遥控器 ←/→ 直接调档（首项按 ← 回左栏），确定循环切换。 */
@Composable
internal fun <T> SettingStepperRow(
    label: String,
    options: List<T>,
    current: T,
    valueLabel: (T) -> String,
    accent: Color,
    inspector: SettingInspectorInfo,
    onInspect: (SettingInspectorInfo) -> Unit,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leftFocusTarget: FocusRequester? = null,
) {
    val curIdx = options.indexOf(current).let { if (it < 0) 0 else it }
    val atStart = curIdx <= 0
    val atEnd = curIdx >= options.lastIndex
    val keyModifier = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (ev.key) {
            Key.DirectionLeft -> {
                val (next, consumed) = stepOption(current, options, -1)
                if (consumed && next != current) onSelect(next)
                consumed
            }
            Key.DirectionRight -> {
                val (next, consumed) = stepOption(current, options, +1)
                if (consumed && next != current) onSelect(next)
                consumed
            }
            else -> false
        }
    }
    SettingRowShell(
        label = label,
        subtitle = subtitle,
        inspector = inspector,
        onInspect = onInspect,
        onClick = { onSelect(cycleNext(current, options)) },
        modifier = modifier,
        leftFocusTarget = leftFocusTarget,
        extraModifier = keyModifier,
        spacerWidth = 10.dp,
    ) { focused ->
        val isTouchStepper = !LocalArkUiProfile.current.isTv
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier
                    .clip(SettingChipShape)
                    .background(if (focused) SettingsDeckPalette.ChipFocusBg else SettingsDeckPalette.ChipBg)
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = if (isTouchStepper) {
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !atStart) {
                                val (next, consumed) = stepOption(current, options, -1)
                                if (consumed && next != current) onSelect(next)
                            }
                    } else Modifier,
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = when {
                            focused && atStart -> SettingsDeckPalette.RowFocusText.copy(alpha = 0.25f)
                            focused -> SettingsDeckPalette.RowFocusText
                            atStart -> SettingsDeckPalette.TextMuted.copy(alpha = 0.35f)
                            else -> SettingsDeckPalette.TextSecondary
                        },
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = valueLabel(current),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) SettingsDeckPalette.RowFocusText else SettingsDeckPalette.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                Box(
                    modifier = if (isTouchStepper) {
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !atEnd) {
                                val (next, consumed) = stepOption(current, options, +1)
                                if (consumed && next != current) onSelect(next)
                            }
                    } else Modifier,
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = when {
                            focused && atEnd -> SettingsDeckPalette.RowFocusText.copy(alpha = 0.25f)
                            focused -> SettingsDeckPalette.RowFocusText
                            atEnd -> SettingsDeckPalette.TextMuted.copy(alpha = 0.35f)
                            else -> SettingsDeckPalette.TextSecondary
                        },
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            if (options.size in 2..6) {
                Row(
                    modifier = Modifier.padding(end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    options.indices.forEach { i ->
                        val active = i == curIdx
                        Box(
                            modifier = Modifier
                                .height(3.dp)
                                .width(if (active) 10.dp else 4.dp)
                                .clip(SettingDotShape)
                                .background(
                                    when {
                                        active && focused -> SettingsDeckPalette.RowFocusText
                                        active -> accent
                                        focused -> SettingsDeckPalette.RowFocusText.copy(alpha = 0.22f)
                                        else -> CineArkGlassHighlightStrong
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

/** 下钻多选入口行：右侧展示紧凑计数/摘要胶囊与矢量箭头。 */
@Composable
internal fun SettingDrillRow(
    label: String,
    summary: String,
    accent: Color,
    inspector: SettingInspectorInfo,
    onInspect: (SettingInspectorInfo) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    leftFocusTarget: FocusRequester? = null,
) {
    SettingRowShell(
        label = label,
        subtitle = summary,
        inspector = inspector,
        onInspect = onInspect,
        onClick = onClick,
        modifier = modifier,
        leftFocusTarget = leftFocusTarget,
        verticalPadding = 9.dp,
        spacerWidth = 10.dp,
    ) { focused ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!badgeText.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(SettingBadgeShape)
                        .background(if (focused) SettingsDeckPalette.ChipFocusBg else accent.copy(alpha = 0.16f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (focused) SettingsDeckPalette.RowFocusText else accent,
                        maxLines = 1,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = if (focused) SettingsDeckPalette.RowFocusText else SettingsDeckPalette.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 动作执行行（备份/恢复/清理缓存/检查更新等）：带图标徽章与状态标签。 */
@Composable
internal fun SettingActionRow(
    label: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    inspector: SettingInspectorInfo,
    onInspect: (SettingInspectorInfo) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    statusTag: String? = null,
    statusHighlight: Boolean = false,
    leftFocusTarget: FocusRequester? = null,
) {
    SettingRowShell(
        label = label,
        subtitle = subtitle,
        inspector = inspector,
        onInspect = onInspect,
        onClick = onClick,
        modifier = modifier,
        leftFocusTarget = leftFocusTarget,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        spacerWidth = 0.dp,
        leading = { focused ->
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(SettingIconBoxShape)
                    .background(if (focused) SettingsDeckPalette.ChipFocusBg else accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) SettingsDeckPalette.RowFocusText else accent,
                    modifier = Modifier.size(16.dp),
                )
            }
        },
    ) { focused ->
        if (!statusTag.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .widthIn(max = 120.dp)
                    .clip(SettingBadgeShape)
                    .background(
                        when {
                            focused -> SettingsDeckPalette.ChipFocusBg
                            statusHighlight -> SettingsDeckPalette.StatusGreen.copy(alpha = 0.16f)
                            else -> SettingsDeckPalette.ChipBg
                        },
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = statusTag,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = when {
                        focused -> SettingsDeckPalette.RowFocusText
                        statusHighlight -> SettingsDeckPalette.StatusGreen
                        else -> SettingsDeckPalette.TextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = if (focused) SettingsDeckPalette.RowFocusText else SettingsDeckPalette.TextMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 升级版多选复选行：使用 Material 矢量勾选图标替换字符符号。 */
@Composable
internal fun SettingCheckRow(
    label: String,
    checked: Boolean,
    accent: Color,
    inspector: SettingInspectorInfo,
    onInspect: (SettingInspectorInfo) -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leftFocusTarget: FocusRequester? = null,
) {
    SettingRowShell(
        label = label,
        subtitle = subtitle,
        inspector = inspector,
        onInspect = onInspect,
        onClick = onToggle,
        modifier = modifier,
        leftFocusTarget = leftFocusTarget,
        spacerWidth = 10.dp,
        boldWhenUnfocused = checked,
    ) { focused ->
        Icon(
            imageVector = if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = when {
                focused && checked -> SettingsDeckPalette.RowFocusText
                focused -> SettingsDeckPalette.RowFocusSubText
                checked -> accent
                else -> SettingsDeckPalette.TextMuted
            },
            modifier = Modifier.size(20.dp),
        )
    }
}

/** 并排紧凑操作按钮（如 TMDb 保存 / 测试连接）。 */
@Composable
internal fun SettingCompactActionButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    inspector: SettingInspectorInfo,
    onInspect: (SettingInspectorInfo) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    primary: Boolean = false,
    leftFocusTarget: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused, inspector) {
        if (focused) onInspect(inspector)
    }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 700f),
        label = "compactBtnScale",
    )
    val bg = when {
        focused -> SettingsDeckPalette.RowFocusBg
        primary -> accent.copy(alpha = 0.20f)
        else -> CineArkControlIdle
    }
    val borderColor = when {
        focused -> Color.Transparent
        primary -> accent.copy(alpha = 0.45f)
        else -> SettingsDeckPalette.CardBorder
    }
    Row(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(SettingCompactBtnShape)
            .background(bg)
            .border(1.dp, borderColor, SettingCompactBtnShape)
            .focusProperties {
                if (leftFocusTarget != null) left = leftFocusTarget
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onInspect(inspector)
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                focused -> SettingsDeckPalette.RowFocusText
                primary -> accent
                else -> SettingsDeckPalette.TextPrimary
            },
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) SettingsDeckPalette.RowFocusText else SettingsDeckPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!badge.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = if (focused) SettingsDeckPalette.RowFocusSubText else SettingsDeckPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 静态信息条（不可聚焦，避免遥控器在只读技术参数上空停）。 */
@Composable
internal fun SettingInfoStrip(
    items: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(SettingCompactBtnShape)
            .background(CineArkBg)
            .border(1.dp, CineArkBorderSubtle.copy(alpha = 0.55f), SettingCompactBtnShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        items.forEachIndexed { idx, (k, v) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = k,
                    style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextMuted,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = v,
                    style = MaterialTheme.typography.labelSmall,
                    color = SettingsDeckPalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (idx < items.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(CineArkGlassHighlight),
                )
            }
        }
    }
}
