package app.cineark.tv.core.ui.adaptive

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextMuted

private val AdaptiveSidePanelShape = RoundedCornerShape(22.dp)
private val AdaptiveBottomSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val AdaptiveSheetSurfaceBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF171C28).copy(alpha = 0.995f),
        Color(0xFF10131C).copy(alpha = 0.998f),
    ),
)
private val AdaptiveSheetHairlineBorder = Color.White.copy(alpha = 0.09f)
private val AdaptiveSheetDividerColor = Color.White.copy(alpha = 0.07f)
private val AdaptiveSheetScrimColor = Color.Black.copy(alpha = 0.62f)

/**
 * 移动端统一自适应影院抽屉/面板容器：
 * - 手机竖屏（`useBottomSheetForPanels == true`）：高质感不透字底部抽屉（不新建 Dialog 窗口，避免唤醒系统状态栏）
 * - 平板 / 横屏大屏：右侧 22dp 圆角悬浮面板
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ArkAdaptiveSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    onNavigateBack: (() -> Unit)? = null,
    sidePanelWidth: Dp = LocalArkDimens.current.sidePanelWidth,
    horizontalPadding: Dp = 18.dp,
    headerActions: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!visible) return
    val profile = LocalArkUiProfile.current
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    ArkBackHandler(enabled = true, onBack = onNavigateBack ?: { latestOnDismiss() })
    val hasHeader = !title.isNullOrBlank() || !subtitle.isNullOrBlank() || onNavigateBack != null || headerActions != null

    if (profile.useBottomSheetForPanels) {
        val density = LocalDensity.current
        val dismissThresholdPx = with(density) { 72.dp.toPx() }
        val dismissVelocityPx = with(density) { 360.dp.toPx() }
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
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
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
            val maxSheetHeight = maxHeight * 0.82f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = scrimAlpha }
                    .background(AdaptiveSheetScrimColor)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val up = waitForUpOrCancellation()
                            if (up != null) {
                                up.consume()
                                latestOnDismiss()
                            }
                        }
                    },
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .imePadding()
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .graphicsLayer {
                        translationY = slideFraction * 360f + dragOffsetPx
                    }
                    .clip(AdaptiveBottomSheetShape)
                    .background(AdaptiveSheetSurfaceBrush, AdaptiveBottomSheetShape)
                    .border(0.8.dp, AdaptiveSheetHairlineBorder, AdaptiveBottomSheetShape)
                    .pointerInput(Unit) { detectTapGestures {} },
            ) {
                // 顶部把手与标题栏：支持下拉关闭
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = dragState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity ->
                                if (dragOffsetPx > dismissThresholdPx || velocity > dismissVelocityPx) {
                                    onDismiss()
                                } else {
                                    dragOffsetPx = 0f
                                }
                            },
                        )
                        .padding(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = 10.dp,
                            bottom = if (hasHeader) 12.dp else 6.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f)),
                    )
                    if (hasHeader) {
                        ArkSheetHeaderBar(
                            title = title,
                            subtitle = subtitle,
                            onNavigateBack = onNavigateBack,
                            headerActions = headerActions,
                            onDismiss = onDismiss,
                        )
                    }
                }
                if (hasHeader) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.6.dp)
                            .background(AdaptiveSheetDividerColor),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = if (hasHeader) 12.dp else 6.dp,
                            bottom = 16.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content()
                }
            }
        }
    } else {
        Box(modifier = modifier.fillMaxSize().zIndex(50f)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AdaptiveSheetScrimColor)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val up = waitForUpOrCancellation()
                            if (up != null) {
                                up.consume()
                                latestOnDismiss()
                            }
                        }
                    },
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .statusBarsPadding()
                    .displayCutoutPadding().navigationBarsPadding().imePadding()
                    .width(sidePanelWidth)
                    .fillMaxHeight()
                    .padding(if (profile.isPhone) 14.dp else 20.dp)
                    .clip(AdaptiveSidePanelShape)
                    .background(AdaptiveSheetSurfaceBrush, AdaptiveSidePanelShape)
                    .border(0.8.dp, AdaptiveSheetHairlineBorder, AdaptiveSidePanelShape)
                    .pointerInput(Unit) { detectTapGestures {} }
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup(),
            ) {
                if (hasHeader) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding, vertical = 16.dp),
                    ) {
                        ArkSheetHeaderBar(
                            title = title,
                            subtitle = subtitle,
                            onNavigateBack = onNavigateBack,
                            headerActions = headerActions,
                            onDismiss = onDismiss,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.6.dp)
                            .background(AdaptiveSheetDividerColor),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = horizontalPadding, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun ArkSheetHeaderBar(
    title: String?,
    subtitle: String?,
    onNavigateBack: (() -> Unit)?,
    headerActions: (@Composable () -> Unit)?,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onNavigateBack != null) {
            ArkSheetChromeButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                onClick = onNavigateBack,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        lineHeight = 23.sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = CineArkOnDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                    ),
                    color = CineArkTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            headerActions?.invoke()
            ArkSheetChromeButton(
                icon = Icons.Rounded.Close,
                contentDescription = "关闭",
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun ArkSheetChromeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(32.dp)
            .height(32.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f), CircleShape)
            .border(0.6.dp, Color.White.copy(alpha = 0.10f), CircleShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = CineArkTextBody,
            modifier = Modifier.width(17.dp).height(17.dp),
        )
    }
}
