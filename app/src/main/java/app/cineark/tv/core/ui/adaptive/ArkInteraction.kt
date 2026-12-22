package app.cineark.tv.core.ui.adaptive

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import app.cineark.tv.core.ui.theme.arkCardFocus
import app.cineark.tv.core.ui.theme.tvClickable

/**
 * 三端统一点击/长按/右键交互修饰符：
 * - DPAD（TV）：复用 `tvClickable`（物理 OK 长按状态机 + Menu 键 + 防误触守卫）
 * - TOUCH（手机/平板）：`combinedClickable` + Material 3 `ripple()` 涟漪反馈
 * - POINTER_KEYBOARD（Windows/外接鼠键）：左键单击 + 右键触发 `onLongClick` + 手型悬停光标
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
    return when (inputMode) {
        ArkInputMode.DPAD -> {
            if (onLongClick != null) {
                this.tvClickable(
                    enabled = enabled,
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onLongClickLabel = onLongClickLabel,
                )
            } else {
                this.clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                )
            }
        }
        ArkInputMode.TOUCH -> {
            this.combinedClickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
            )
        }
        ArkInputMode.POINTER_KEYBOARD -> {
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
        }
    }
}

private val TouchPressScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 1200f,
)

/**
 * 三端统一卡片高亮修饰符：
 * - DPAD：沿用完整 `arkCardFocus`（1.11x 缩放 + 呼吸琥珀金框 + 9-patch 光晕 + 同排压暗）
 * - POINTER_KEYBOARD：基于 `focused || hovered` 提供轻量微抬 + 柔和金边 + 光晕（不呼吸、不压暗）
 * - TOUCH：无聚焦放大与呼吸框，仅保留轻按压态缩放（0.97f）与细描边
 */
@Composable
fun Modifier.arkCardHighlight(
    focused: Boolean,
    hovered: Boolean = false,
    pressed: Boolean = false,
    scale: Float? = null,
    ringWidth: Dp = 2.5.dp,
    shape: Shape = RoundedCornerShape(LocalArkDimens.current.cardCornerRadius),
    imageUrl: String? = null,
    glowColor: Color? = null,
    enableGlow: Boolean = true,
    enableBreathing: Boolean = true,
    gapWidth: Dp = 3.5.dp,
    dimmed: Boolean = false,
): Modifier {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    return when {
        profile.useFocusZoom -> {
            this.arkCardFocus(
                focused = focused,
                scale = scale ?: dimens.defaultCardScale,
                ringWidth = ringWidth,
                shape = shape,
                imageUrl = imageUrl,
                glowColor = glowColor,
                enableGlow = enableGlow,
                enableBreathing = enableBreathing,
                gapWidth = gapWidth,
                dimmed = dimmed,
            )
        }
        profile.useHoverEffects -> {
            val active = focused || hovered
            this.arkCardFocus(
                focused = active,
                scale = scale ?: dimens.defaultCardScale,
                ringWidth = 2.dp,
                shape = shape,
                imageUrl = imageUrl,
                glowColor = glowColor,
                enableGlow = enableGlow,
                enableBreathing = false,
                gapWidth = 2.5.dp,
                dimmed = false,
            )
        }
        else -> {
            val pressScale by animateFloatAsState(
                targetValue = if (pressed) 0.97f else 1f,
                animationSpec = TouchPressScaleSpec,
                label = "arkTouchCardScale",
            )
            this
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
    }
}
