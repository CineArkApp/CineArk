package app.cineark.tv.feature.settings

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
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
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CinemaGoldButtonBrush
import app.cineark.tv.core.ui.theme.CinemaPrimaryFocusBorder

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
                checkedTrackColor = accent,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = ArkTextSecondary,
                uncheckedTrackColor = CineArkControlIdle,
                uncheckedBorderColor = CineArkGlassBorder,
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
                                        active -> accent
                                        focused -> SettingsDeckPalette.RowFocusText.copy(alpha = 0.24f)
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
                        .background(accent.copy(alpha = if (focused) 0.24f else 0.16f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (focused) CineArkGoldLight else accent,
                        maxLines = 1,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = if (focused) CineArkGoldLight else SettingsDeckPalette.TextSecondary,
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
                    .background(accent.copy(alpha = if (focused) 0.22f else 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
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
                            statusHighlight -> SettingsDeckPalette.StatusGreen.copy(alpha = if (focused) 0.24f else 0.16f)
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
                        statusHighlight -> SettingsDeckPalette.StatusGreen
                        focused -> SettingsDeckPalette.RowFocusText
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
            tint = if (focused) CineArkGoldLight else SettingsDeckPalette.TextMuted,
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
                checked -> accent
                focused -> SettingsDeckPalette.RowFocusSubText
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
    val borderColor = when {
        focused && primary -> CinemaPrimaryFocusBorder
        focused -> SettingsDeckPalette.RowFocusBorder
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
            .then(
                when {
                    focused && primary -> Modifier.background(CinemaGoldButtonBrush)
                    focused -> Modifier.background(SettingsDeckPalette.RowFocusBg)
                    primary -> Modifier.background(accent.copy(alpha = 0.20f))
                    else -> Modifier.background(CineArkControlIdle)
                },
            )
            .border(if (focused) 2.dp else 1.dp, borderColor, SettingCompactBtnShape)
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
                focused && primary -> ArkTextOnGold
                focused -> CineArkGoldLight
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
            color = when {
                focused && primary -> ArkTextOnGold
                focused -> SettingsDeckPalette.RowFocusText
                else -> SettingsDeckPalette.TextPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!badge.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    focused && primary -> ArkTextOnGold.copy(alpha = 0.80f)
                    focused -> SettingsDeckPalette.RowFocusSubText
                    else -> SettingsDeckPalette.TextSecondary
                },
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
