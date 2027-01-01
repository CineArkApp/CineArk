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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.trackFocusAttachment

@Composable
internal fun BentoTileContainer(
    active: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    focusAttachment: FocusAttachmentCounter? = null,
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
        focused -> CineArkGoldLight
        active -> CineArkPrimary.copy(alpha = 0.55f)
        else -> Color.Transparent
    }
    val borderWidth = if (focused) 2.dp else 1.dp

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
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(borderWidth, borderColor, BentoTileShape)
                } else {
                    Modifier
                },
            )
            .then(if (focusAttachment != null) Modifier.trackFocusAttachment(focusAttachment) else Modifier)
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
internal fun BentoHorizontalMetricTile(
    icon: ImageVector,
    title: String,
    value: String,
    active: Boolean = false,
    iconTint: Color = CineArkGoldLight,
    valueColor: Color = Color.White,
    titlePrimary: Boolean = false,
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BentoTileContainer(
        active = active,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onMoveLeft = onMoveLeft,
        onClick = onClick,
        modifier = modifier.height(50.dp),
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused && !active) CineArkGoldLight else iconTint,
                modifier = Modifier.size(18.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = title,
                    style = if (titlePrimary) MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp) else MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    fontWeight = if (titlePrimary) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (titlePrimary) Color.White else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = if (titlePrimary) MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp) else MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                    fontWeight = if (titlePrimary) FontWeight.Medium else FontWeight.SemiBold,
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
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
                    .height(6.dp)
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
    focusRequester: FocusRequester? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveLeft: (() -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    onStep: (Int) -> Unit,
) {
    BentoTileContainer(
        active = false,
        focusRequester = focusRequester,
        onMoveUp = onMoveUp,
        onMoveLeft = onMoveLeft,
        onClick = { onStep(+1) },
        modifier = modifier.height(56.dp),
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 10.dp, vertical = 6.dp),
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
