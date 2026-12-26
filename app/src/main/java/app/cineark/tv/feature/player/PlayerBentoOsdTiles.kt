package app.cineark.tv.feature.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import kotlinx.coroutines.delay

@Composable
internal fun BentoTileContainer(
    active: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    onKeyEvent: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null,
    onClick: () -> Unit,
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && LocalArkUiProfile.current.useFocusZoom) 1.028f else 1f,
        animationSpec = BentoScaleSpring,
        label = "bentoScale",
    )
    val bgBrush = when {
        active && focused -> BentoTileActiveFocusBrush
        active -> BentoTileActiveBrush
        focused -> BentoTileFocusBrush
        else -> BentoTileIdleBrush
    }
    val borderColor = when {
        focused -> CineArkOnDark.copy(alpha = 0.92f)
        active -> CineArkGoldLight.copy(alpha = 0.60f)
        else -> CineArkGlassBorder
    }
    val borderWidth = if (focused) 1.5.dp else 1.dp

    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(BentoTileShape)
            .background(bgBrush)
            .border(borderWidth, borderColor, BentoTileShape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (onKeyEvent != null && onKeyEvent(event)) return@onPreviewKeyEvent true
                when (event.key) {
                    Key.DirectionUp -> if (onMoveUp != null) { onMoveUp(); true } else false
                    Key.DirectionLeft -> if (onMoveLeft != null) { onMoveLeft(); true } else false
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        content(focused)
    }
}

@Composable
internal fun BentoOpacitySliderTile(
    opacity: Float,
    onAdjust: (Float) -> Unit,
) {
    val pct = (opacity.coerceIn(0.2f, 1.0f) * 100).toInt()
    val frac = opacity.coerceIn(0.2f, 1.0f)
    BentoTileContainer(
        active = false,
        onKeyEvent = { event ->
            when (event.key) {
                Key.DirectionLeft -> {
                    onAdjust(stepBentoOpacity(opacity, -1))
                    true
                }
                Key.DirectionRight -> {
                    onAdjust(stepBentoOpacity(opacity, +1))
                    true
                }
                else -> false
            }
        },
        onClick = {
            val next = if (opacity >= 0.99f) 0.2f else stepBentoOpacity(opacity, +1)
            onAdjust(next)
        },
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "不透明度",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = CineArkOnDark.copy(alpha = 0.88f),
                )
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(BentoTrackShape)
                    .background(CineArkGlassHighlightStrong),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .clip(BentoTrackShape)
                        .background(BentoOpacityFillBrush),
                )
            }
        }
    }
}

@Composable
internal fun BentoCompactValueTile(
    title: String,
    value: String,
    stepTotal: Int,
    stepIndex: Int,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    onStep: (Int) -> Unit,
) {
    BentoTileContainer(
        active = false,
        onClick = { onStep(+1) },
        modifier = modifier.height(84.dp),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = ArkTextSecondary,
                maxLines = 1,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                leadingIcon?.invoke()
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
            BentoStepDots(total = stepTotal, activeIndex = stepIndex)
        }
    }
}

@Composable
internal fun BentoStepDots(total: Int, activeIndex: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { i ->
            val isActive = i == activeIndex
            Box(
                modifier = Modifier
                    .width(if (isActive) 12.dp else 4.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (isActive) Color.White else CineArkGlassHighlightStrong),
            )
        }
    }
}

@Composable
internal fun BentoMiniTvAreaIcon(fillFraction: Float, tint: Color) {
    Canvas(modifier = Modifier.size(width = 18.dp, height = 13.dp)) {
        val stroke = 1.3.dp.toPx()
        drawRoundRect(
            color = tint.copy(alpha = 0.85f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke),
        )
        val innerH = (size.height - stroke * 3f).coerceAtLeast(2f)
        val fillH = (innerH * fillFraction.coerceIn(0.18f, 1f)).coerceAtLeast(2f)
        drawRoundRect(
            color = tint.copy(alpha = 0.9f),
            topLeft = Offset(stroke * 1.5f, stroke * 1.5f),
            size = Size(size.width - stroke * 3f, fillH),
            cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx()),
        )
    }
}

@Composable
internal fun BentoListCard(
    title: String,
    subtitle: String? = null,
    badges: List<String> = emptyList(),
    badgeRight: String? = null,
    selected: Boolean,
    useSapphireActive: Boolean = false,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    subtitleContent: (@Composable (focused: Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = useSapphireActive && selected,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onMoveLeft = onMoveLeft,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitleContent != null) {
                    subtitleContent(focused)
                } else if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            badges.forEach { b ->
                Box(
                    modifier = Modifier
                        .clip(BentoBadgeShape)
                        .background(CineArkGlassHighlight)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(b, fontSize = 10.sp, color = CineArkOnDark.copy(alpha = 0.88f), maxLines = 1)
                }
            }
            when {
                !badgeRight.isNullOrBlank() -> Box(
                    modifier = Modifier
                        .clip(BentoPillShape)
                        .background(if (selected) ArkFocusBg else CineArkGlassBorder)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        badgeRight,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) ArkFocusText else Color.White,
                    )
                }
                selected -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = CineArkPrimary,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
internal fun BentoActionValueTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = false,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onClick = onClick,
        modifier = modifier.height(64.dp),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = CineArkOnDark.copy(alpha = 0.65f), maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
        }
    }
}

@Composable
internal fun BentoBackTile(
    label: String,
    onClick: () -> Unit,
) {
    BentoTileContainer(
        active = false,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 12.5.sp,
                color = CineArkGoldLight,
            )
        }
    }
}

@Composable
internal fun BentoOffsetStepperTile(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
) {
    BentoTileContainer(
        active = offsetMs != 0L,
        onKeyEvent = { event ->
            when (event.key) {
                Key.DirectionLeft -> {
                    onAdjust(-DANMAKU_OFFSET_FINE_STEP_MS)
                    true
                }
                Key.DirectionRight -> {
                    onAdjust(+DANMAKU_OFFSET_FINE_STEP_MS)
                    true
                }
                else -> false
            }
        },
        onClick = onReset,
        modifier = Modifier.fillMaxWidth(),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "时间偏移",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = CineArkOnDark.copy(alpha = 0.88f),
                )
                Text(
                    text = formatDanmakuOffsetLabel(offsetMs),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (offsetMs == 0L) Color.White else CineArkGoldLight,
                )
            }
            Text(
                text = "← 提前 0.5s  ·  确定归零  ·  延后 0.5s →",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun BentoMiniPillButton(
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BentoTileContainer(
        active = highlighted,
        onClick = onClick,
        modifier = modifier.height(36.dp),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) CineArkGoldLight else Color.White,
                maxLines = 1,
            )
        }
    }
}

/**
 * TV 两段式弹幕搜索输入框：
 * - 浏览态：仅聚焦外层容器，不主动弹出软键盘；按确定切入编辑态。
 * - 编辑态：聚焦 BasicTextField 并唤起输入法；按搜索/完成触发查询，按返回仅退出编辑态。
 */
@Composable
internal fun BentoDanmakuSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalArkUiProfile.current.isTv
    var editing by remember { mutableStateOf(!isTv) }
    var focused by remember { mutableStateOf(false) }
    val innerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(editing) {
        if (editing && isTv) {
            delay(32)
            runCatching { innerFocus.requestFocus() }
            keyboard?.show()
        }
    }

    Box(
        modifier = modifier
            .height(42.dp)
            .clip(BentoTileShape)
            .background(if (focused || editing) BentoTileFocusBrush else BentoTileIdleBrush)
            .border(
                width = if (focused || editing) 1.5.dp else 1.dp,
                color = if (focused || editing) CineArkOnDark.copy(alpha = 0.92f) else CineArkGlassBorder,
                shape = BentoTileShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { st ->
                focused = st.isFocused || st.hasFocus
                if (!st.hasFocus && isTv && editing) {
                    editing = false
                    keyboard?.hide()
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (editing && isTv) {
                    when (event.key) {
                        Key.Back, Key.Escape -> {
                            editing = false
                            keyboard?.hide()
                            focusRequester?.let { runCatching { it.requestFocus() } }
                            true
                        }
                        else -> false
                    }
                } else {
                    when (event.key) {
                        Key.DirectionUp -> if (onMoveUp != null) { onMoveUp(); true } else false
                        Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                            editing = true
                            true
                        }
                        else -> false
                    }
                }
            }
            .then(
                if (!editing) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { editing = true },
                    )
                } else Modifier,
            )
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = if (focused || editing) CineArkGoldLight else ArkTextSecondary,
                modifier = Modifier.size(16.dp),
            )
            if (!editing) {
                Text(
                    text = value.ifBlank { "按确定输入片名" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.sp,
                    color = if (value.isBlank()) ArkTextSecondary else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    cursorBrush = SolidColor(CineArkGoldLight),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        color = Color.White,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (isTv) editing = false
                            keyboard?.hide()
                            onSubmit()
                        },
                        onDone = {
                            if (isTv) editing = false
                            keyboard?.hide()
                            onSubmit()
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(innerFocus),
                )
            }
        }
    }
}
