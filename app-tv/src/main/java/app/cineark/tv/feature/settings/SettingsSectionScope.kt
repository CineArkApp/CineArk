package app.cineark.tv.feature.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive

internal val SettingCardShape = RoundedCornerShape(16.dp)
internal val SettingRowShape = RoundedCornerShape(11.dp)
internal val SettingChipShape = RoundedCornerShape(9.dp)
internal val SettingBadgeShape = RoundedCornerShape(7.dp)
internal val SettingCompactBtnShape = RoundedCornerShape(10.dp)
internal val SettingIconBoxShape = RoundedCornerShape(8.dp)
internal val SettingAccentBarShape = RoundedCornerShape(1.dp)
internal val SettingDotShape = RoundedCornerShape(2.dp)

/**
 * 统一绘制阶段零重组设置行外壳：
 * - `animateFloatAsState` 与 `animateColorAsState` 仅在 `graphicsLayer` / `drawBehind` 阶段读取 `.value`；
 * - 聚焦切换与遥控器连按时零动画帧重组。
 */
@Composable
internal fun SettingRowShell(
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
            .then(
                if (focused) Modifier.border(2.dp, SettingsDeckPalette.RowFocusBorder, SettingRowShape)
                else Modifier,
            )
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
    fun Toggle(
        label: String,
        modifier: Modifier = Modifier,
        subtitle: String? = null,
        checked: Boolean,
        description: String,
        onBadge: String = "开启",
        offBadge: String = "关闭",
        hint: String = "确定切换",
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
    fun <T> Stepper(
        label: String,
        options: List<T>,
        current: T,
        description: String,
        modifier: Modifier = Modifier,
        valueLabel: (T) -> String = { it.toString() },
        subtitle: String? = null,
        inspectorTitle: String = label,
        hint: String = "←→ 调档 · 返回左栏",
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
    fun Drill(
        label: String,
        summary: String,
        description: String,
        modifier: Modifier = Modifier,
        badgeText: String? = null,
        hint: String = "进入设置",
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
    fun Action(
        label: String,
        subtitle: String,
        icon: ImageVector,
        description: String,
        modifier: Modifier = Modifier,
        statusTag: String? = null,
        statusHighlight: Boolean = false,
        inspectorTitle: String = label,
        valueBadge: String? = null,
        hint: String = "确定执行",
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
    fun CheckOption(
        label: String,
        modifier: Modifier = Modifier,
        subtitle: String? = null,
        checked: Boolean,
        description: String = subtitle.orEmpty(),
        onBadge: String = "已启用",
        offBadge: String = "未启用",
        hint: String = "确定勾选",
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
    fun TokenMultiSelect(
        items: List<Pair<String, String>>,
        rawValue: String,
        orderedPool: List<String> = items.map { it.first },
        requireAtLeastOne: Boolean = false,
        selectedCheck: (String) -> Boolean,
        onBadge: String = "已启用",
        offBadge: String = "未启用",
        hint: String = "确定勾选",
        firstItemFocusRequester: FocusRequester? = null,
        onCommit: (String) -> Unit,
    ) {
        items.forEachIndexed { idx, (name, desc) ->
            val isOn = selectedCheck(name)
            CheckOption(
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

