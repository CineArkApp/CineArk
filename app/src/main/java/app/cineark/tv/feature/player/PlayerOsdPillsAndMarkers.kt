package app.cineark.tv.feature.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment

/** 停靠在进度条右上方的瞬态「跳过片头/片尾」胶囊（32dp 紧凑暖琥珀描边）。 */
@Composable
internal fun OsdDockedSkipPill(
    label: String,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "osdDockedSkipScale",
    )
    Row(
        modifier = Modifier
            .height(32.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else CineArkGlassFillWarm)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else OsdAccentGold.copy(alpha = 0.78f),
                shape = PlayerPillShape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged {
                val f = it.isFocused || it.hasFocus
                focused = f
                if (f) onFocused()
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> { onMoveUp(); true }
                    Key.DirectionDown -> { onMoveDown(); true }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = label,
            tint = if (focused) OsdCircleIconOnFocus else CineArkGoldLight,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
            maxLines = 1,
        )
    }
}

/** 播控栏图文胶囊（V2 紧凑提亮版）：统一 34dp 高、76dp 最小宽，去黄底去圆点，开关态靠图标语义与透明度表达。 */
@Composable
internal fun OsdActionPill(
    icon: ImageVector,
    label: String,
    offState: Boolean = false,
    speedHint: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "osdPillScale",
    )
    val contentTint = when {
        focused -> OsdCircleIconOnFocus
        speedHint -> CineArkGoldLight
        offState -> Color.White.copy(alpha = 0.74f)
        else -> Color.White
    }
    Row(
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 76.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(
                when {
                    focused -> OsdCircleFocus
                    offState -> Color.White.copy(alpha = 0.08f)
                    else -> Color.White.copy(alpha = 0.15f)
                },
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    offState -> Color.White.copy(alpha = 0.13f)
                    else -> Color.White.copy(alpha = 0.22f)
                },
                shape = PlayerPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                val f = it.isFocused || it.hasFocus
                focused = f
                if (f) onFocused()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentTint,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.5.sp,
                fontFeatureSettings = "tnum",
            ),
            fontWeight = when {
                focused -> FontWeight.Bold
                speedHint -> FontWeight.SemiBold
                else -> FontWeight.Medium
            },
            color = contentTint,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ProgressBarIntroMarkers(
    segments: List<IntroSegment>,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val ranges = remember(segments, durationMs) { computeSegmentMarkerRanges(segments, durationMs) }
    if (ranges.isEmpty()) return
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        ranges.forEach { r ->
            val left = r.startFrac * w
            val segW = ((r.endFrac - r.startFrac) * w).coerceAtLeast(3f)
            val fillColor = if (r.kind == IntroKind.OP) CineArkInfo.copy(alpha = 0.80f) else CineArkWarning.copy(alpha = 0.80f)
            val edgeColor = if (r.kind == IntroKind.OP) CineArkInfoSoft else CineArkWarningSoft
            drawRect(color = fillColor, topLeft = Offset(left, 0f), size = Size(segW, h))
            drawLine(color = edgeColor, start = Offset(left, 0f), end = Offset(left, h), strokeWidth = 2f)
            drawLine(color = edgeColor, start = Offset(left + segW, 0f), end = Offset(left + segW, h), strokeWidth = 2f)
        }
    }
}
