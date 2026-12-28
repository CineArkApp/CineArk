package app.cineark.tv.core.ui.adaptive

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkPrimary

/**
 * 移动端点击/长按/外接鼠键交互修饰符：
 * - TOUCH（手机/平板）：`combinedClickable` + Material 3 `ripple()` 涟漪反馈
 * - POINTER_KEYBOARD（平板外接鼠键）：左键单击 + 右键触发 `onLongClick` + 手型悬停光标
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.arkInteractive(
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
): Modifier {
    val inputMode = LocalArkUiProfile.current.inputMode
    return if (inputMode == ArkInputMode.POINTER_KEYBOARD) {
        val currentOnLongClick by rememberUpdatedState(onLongClick)
        val secondaryClickModifier = if (onLongClick != null && enabled) {
            Modifier.pointerInput(enabled) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                            event.changes.forEach { it.consume() }
                            currentOnLongClick?.invoke()
                        }
                    }
                }
            }
        } else {
            Modifier
        }
        this
            .hoverable(interactionSource = interactionSource, enabled = enabled)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .then(secondaryClickModifier)
            .combinedClickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
            )
    } else {
        this.combinedClickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = ripple(),
            onClick = onClick,
            onLongClick = onLongClick,
            onLongClickLabel = onLongClickLabel,
        )
    }
}

private val TouchPressScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 1200f,
)

/**
 * 移动端卡片反馈修饰符：
 * - TOUCH：按压微缩（0.97f）与细描边，无 TV 聚焦放大/呼吸光晕
 * - POINTER_KEYBOARD（平板外接鼠键）：悬停/聚焦轻量描边提示
 */
@Composable
fun Modifier.arkCardHighlight(
    focused: Boolean,
    hovered: Boolean = false,
    pressed: Boolean = false,
    scale: Float? = null,
    ringWidth: Dp = 2.dp,
    shape: Shape = RoundedCornerShape(LocalArkDimens.current.cardCornerRadius),
    imageUrl: String? = null,
    glowColor: Color? = null,
    enableGlow: Boolean = false,
    enableBreathing: Boolean = false,
    gapWidth: Dp = 0.dp,
    dimmed: Boolean = false,
): Modifier {
    val profile = LocalArkUiProfile.current
    if (profile.useHoverEffects) {
        val active = focused || hovered
        val hoverScale by animateFloatAsState(
            targetValue = if (active) (scale ?: 1.02f).coerceAtMost(1.04f) else 1f,
            animationSpec = TouchPressScaleSpec,
            label = "arkPointerCardScale",
        )
        return this
            .graphicsLayer {
                scaleX = hoverScale
                scaleY = hoverScale
            }
            .border(
                width = if (active) ringWidth.coerceAtMost(2.dp) else 1.dp,
                color = if (active) CineArkPrimary.copy(alpha = 0.85f) else CineArkBorderSubtle.copy(alpha = 0.55f),
                shape = shape,
            )
    }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = TouchPressScaleSpec,
        label = "arkTouchCardScale",
    )
    return this
        .graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
        }
        .border(
            width = 1.dp,
            color = CineArkBorderSubtle.copy(alpha = 0.55f),
            shape = shape,
        )
}
