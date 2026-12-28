package app.cineark.tv.core.ui.adaptive

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkScrimMedium

private val AdaptiveSidePanelShape = RoundedCornerShape(20.dp)
private val AdaptiveBottomSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/**
 * 统一自适应浮层容器：
 * - 手机竖屏（`useBottomSheetForPanels == true`）：同窗口页内毛玻璃底部抽屉（不新建 Dialog 窗口，彻底避免唤醒系统状态栏）
 * - TV / Desktop / 横屏大屏：右侧毛玻璃浮层（TV 保持左键拦截防跳焦，非 TV 支持点击蒙层关闭）
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ArkAdaptiveSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    sidePanelWidth: Dp = LocalArkDimens.current.sidePanelWidth,
    horizontalPadding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    val profile = LocalArkUiProfile.current
    ArkBackHandler(enabled = true, onBack = onDismiss)
    val scrimInteraction = remember { MutableInteractionSource() }

    if (profile.useBottomSheetForPanels) {
        val density = LocalDensity.current
        val dismissThresholdPx = with(density) { 72.dp.toPx() }
        var entered by remember { mutableStateOf(false) }
        var dragOffsetPx by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(Unit) { entered = true }

        val scrimAlpha by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = tween(durationMillis = 180),
            label = "arkSheetScrimAlpha",
        )
        val slideFraction by animateFloatAsState(
            targetValue = if (entered) 0f else 1f,
            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
            label = "arkSheetSlide",
        )
        val dragState = rememberDraggableState { delta ->
            dragOffsetPx = (dragOffsetPx + delta).coerceAtLeast(0f)
        }

        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .zIndex(50f),
        ) {
            val maxSheetHeight = maxHeight * 0.78f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimAlpha }
                    .background(CineArkScrimMedium)
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .graphicsLayer {
                        translationY = slideFraction * 420f + dragOffsetPx
                    }
                    .clip(AdaptiveBottomSheetShape)
                    .background(CineArkGlassFillStrong, AdaptiveBottomSheetShape)
                    .border(1.dp, CineArkGlassBorder, AdaptiveBottomSheetShape)
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                // 顶部把手与标题区：支持下拉手势关闭，且不抢占内容区纵向滚动。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = dragState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity ->
                                if (dragOffsetPx > dismissThresholdPx || velocity > 900f) {
                                    onDismiss()
                                } else {
                                    dragOffsetPx = 0f
                                }
                            },
                        )
                        .padding(horizontal = horizontalPadding, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(40.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.28f)),
                    )
                    if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = CineArkOnDark,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(horizontal = horizontalPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content()
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium)
                    .then(
                        if (!profile.isTv) {
                            Modifier.clickable(
                                interactionSource = scrimInteraction,
                                indication = null,
                                onClick = onDismiss,
                            )
                        } else {
                            Modifier
                        },
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .then(if (!profile.isTv) Modifier.displayCutoutPadding().navigationBarsPadding() else Modifier)
                    .width(sidePanelWidth)
                    .fillMaxHeight()
                    .padding(if (profile.isPhone) 14.dp else 24.dp)
                    .clip(AdaptiveSidePanelShape)
                    .background(if (profile.isTv) CineArkGlassFillStrong.copy(alpha = 1f) else CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorder, AdaptiveSidePanelShape)
                    .pointerInput(Unit) { detectTapGestures {} }
                    .then(
                        if (profile.isTv) {
                            Modifier.onPreviewKeyEvent { ev ->
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft
                            }
                        } else {
                            Modifier
                        },
                    )
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup()
                    .padding(horizontal = horizontalPadding, vertical = 22.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = CineArkOnDark,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                content()
            }
        }
    }
}
