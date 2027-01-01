package app.cineark.tv.feature.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CinemaFloatingCardBgBottom
import app.cineark.tv.core.ui.theme.CinemaFloatingCardBgMid
import app.cineark.tv.core.ui.theme.CinemaFloatingCardBgTop
import kotlin.math.roundToInt

/**
 * 卡片/胶囊锚点坐标注册表：触发元素在交互时实时读取 `LayoutCoordinates.boundsInWindow()`，
 * 根部浮层据此将悬浮操作卡片或下拉选单精准定位在目标正下方或正上方。
 */
internal class CardMenuAnchorRegistry {
    var rootOriginInWindow: Offset = Offset.Zero
    var lastAnchorCoordinates: LayoutCoordinates? = null
    var lastAnchorBoundsInWindow: Rect? = null
    var lastTouchPositionInRoot: Offset? = null

    fun snapshotLocalAnchor(): Rect? {
        val r = lastAnchorCoordinates?.takeIf { it.isAttached }?.boundsInWindow()
            ?: lastAnchorBoundsInWindow
            ?: return null
        if (r.width <= 0f || r.height <= 0f) return null
        return Rect(
            left = r.left - rootOriginInWindow.x,
            top = r.top - rootOriginInWindow.y,
            right = r.right - rootOriginInWindow.x,
            bottom = r.bottom - rootOriginInWindow.y,
        )
    }

    fun snapshotTouchPoint(): Offset? = lastTouchPositionInRoot
}

/**
 * 被动记录根容器内最后一次手指按压坐标（不消费任何事件、零滚动/点击干扰），
 * 供手机端长按卡片时直接从手指按压点呼出浮窗卡片。
 */
internal fun Modifier.trackCardMenuTouchOrigin(registry: CardMenuAnchorRegistry): Modifier =
    this.pointerInput(registry) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val primary = event.changes.firstOrNull { it.pressed }
                if (primary != null) {
                    registry.lastTouchPositionInRoot = primary.position
                }
            }
        }
    }

internal val LocalCardMenuAnchorRegistry = compositionLocalOf<CardMenuAnchorRegistry?> { null }

@Immutable
internal data class AnchoredCardMenuAction(
    val label: String,
    val icon: ImageVector,
    val destructive: Boolean = false,
    val dismissOnClick: Boolean = true,
    val activeTint: Boolean = false,
    val trailingChevron: Boolean = false,
    val badgeText: String? = null,
    val onClick: () -> Unit,
)

internal enum class AnchoredDropdownAlignment {
    START,
    END,
    FULL_WIDTH,
}

// —— CineArk 曜石琥珀金悬浮卡片设计令牌（长按菜单与各类就地下拉选单统一复用）——
internal val CineArkFloatingCardShape = RoundedCornerShape(18.dp)
internal val CineArkFloatingCardBgBrush = Brush.verticalGradient(
    colors = listOf(
        CinemaFloatingCardBgTop,
        CinemaFloatingCardBgMid,
        CinemaFloatingCardBgBottom,
    ),
)
internal val CineArkFloatingCardTopGlowBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to CineArkPrimary.copy(alpha = 0.10f),
        0.34f to CineArkPrimary.copy(alpha = 0.02f),
        1.0f to Color.Transparent,
    ),
)
internal val CineArkFloatingCardBorderBrush = Brush.verticalGradient(
    colors = listOf(
        CineArkGoldLight.copy(alpha = 0.32f),
        CineArkPrimary.copy(alpha = 0.14f),
        CineArkBorderSubtle.copy(alpha = 0.55f),
    ),
)
internal val CineArkFloatingCardDividerColor = Color.White.copy(alpha = 0.07f)

private val AnchoredRowShape = RoundedCornerShape(12.dp)
private val AnchoredIconBadgeShape = RoundedCornerShape(8.dp)
private val AnchoredCountBadgeShape = RoundedCornerShape(6.dp)

private class TransformOriginHolder(var value: TransformOrigin)

/**
 * 移动端卡片就地锚定悬浮操作卡片（CineArk 曜石琥珀金风格）：
 * - 不新建 Dialog 窗口，避免唤醒系统状态栏；
 * - 触控端不绘制生硬的 TV 式焦点外框，避免半露卡片出现断边残框，改以轻触感反馈 + 柔暗背板 + 紧凑锚定浮窗表达层级；
 * - 背板拦截一切滑动与点击穿透，确保底层横滑/纵滑列表在浮窗展开期间绝对静止不漂移；
 * - 极简纯操作项列表（不显示冗余标题/副标题区块）。
 */
@Composable
internal fun AnchoredCardContextMenu(
    anchorRect: Rect?,
    actions: List<AnchoredCardMenuAction>,
    onDismiss: () -> Unit,
    touchPoint: Offset? = null,
    modifier: Modifier = Modifier,
) {
    if (actions.isEmpty()) return
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    ArkBackHandler(enabled = true, onBack = { latestOnDismiss() })

    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gapPx = with(density) { 10.dp.roundToPx() }
    val fingerInsetPx = with(density) { 18.dp.roundToPx() }
    val marginHPx = with(density) { 14.dp.roundToPx() }
    val topSafePx = with(density) { (statusTopDp + 12.dp).roundToPx() }
    val bottomSafePx = with(density) { (navBottomDp + 18.dp).roundToPx() }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        entered = true
    }

    val animProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "anchoredCardMenuEnter",
    )
    val pivotHolder = remember { TransformOriginHolder(TransformOrigin(0.5f, 0f)) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .zIndex(60f),
    ) {
        val containerWidthPx = constraints.maxWidth.toFloat()
        val containerHeightPx = constraints.maxHeight.toFloat()

        // 曜石柔暗背板：拦截全部滑动与点击穿透，轻触空白关闭
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = animProgress }
                .background(CineArkScrimSolid.copy(alpha = 0.46f))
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

        val clampedAnchor = if (anchorRect != null && anchorRect.width > 0f && anchorRect.height > 0f) {
            val l = anchorRect.left.coerceIn(0f, containerWidthPx)
            val t = anchorRect.top.coerceIn(0f, containerHeightPx)
            val r = anchorRect.right.coerceIn(l, containerWidthPx)
            val b = anchorRect.bottom.coerceIn(t, containerHeightPx)
            if (r - l > 12f && b - t > 12f) Rect(l, t, r, b) else null
        } else null

        // 自定义 Layout 首帧实测菜单宽高并精准锚定到卡片正下方/正上方，零首帧跳变
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Box(
                    modifier = Modifier
                        .width(194.dp)
                        .graphicsLayer {
                            alpha = animProgress
                            val s = 0.92f + 0.08f * animProgress
                            scaleX = s
                            scaleY = s
                            transformOrigin = pivotHolder.value
                        }
                        .shadow(
                            elevation = 24.dp,
                            shape = CineArkFloatingCardShape,
                            ambientColor = Color.Black.copy(alpha = 0.74f),
                            spotColor = Color.Black.copy(alpha = 0.84f),
                        )
                        .clip(CineArkFloatingCardShape)
                        .background(CineArkFloatingCardBgBrush, CineArkFloatingCardShape)
                        .background(CineArkFloatingCardTopGlowBrush, CineArkFloatingCardShape)
                        .border(0.9.dp, CineArkFloatingCardBorderBrush, CineArkFloatingCardShape)
                        .pointerInput(Unit) { detectTapGestures {} },
                ) {
                    Column(
                        modifier = Modifier.padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        actions.forEachIndexed { idx, action ->
                            if (idx > 0) {
                                val isDestructiveSplit = action.destructive && !actions[idx - 1].destructive
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = if (isDestructiveSplit) 8.dp else 12.dp,
                                            vertical = if (isDestructiveSplit) 3.dp else 1.dp,
                                        )
                                        .height(0.6.dp)
                                        .background(
                                            if (isDestructiveSplit) Color.White.copy(alpha = 0.11f)
                                            else CineArkFloatingCardDividerColor,
                                        ),
                                )
                            }
                            val iconBadgeBg = when {
                                action.destructive -> CineArkError.copy(alpha = 0.14f)
                                action.activeTint -> CineArkPrimary.copy(alpha = 0.22f)
                                else -> CineArkPrimary.copy(alpha = 0.11f)
                            }
                            val iconTint = when {
                                action.destructive -> CineArkError
                                action.activeTint -> CineArkGoldLight
                                else -> CineArkGoldLight.copy(alpha = 0.90f)
                            }
                            val labelColor = when {
                                action.destructive -> CineArkError
                                action.activeTint -> CineArkGoldLight
                                else -> CineArkOnDark
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(AnchoredRowShape)
                                    .arkInteractive(onClick = {
                                        if (action.dismissOnClick) onDismiss()
                                        action.onClick()
                                    })
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(AnchoredIconBadgeShape)
                                        .background(iconBadgeBg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = action.icon,
                                        contentDescription = action.label,
                                        tint = iconTint,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = action.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        lineHeight = 18.sp,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    color = labelColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!action.badgeText.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(AnchoredCountBadgeShape)
                                            .background(CineArkGlassFillWarm)
                                            .border(0.6.dp, CineArkPrimary.copy(alpha = 0.34f), AnchoredCountBadgeShape)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = action.badgeText,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                lineHeight = 13.sp,
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = CineArkGoldLight,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                if (action.trailingChevron) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = ArkTextSecondary.copy(alpha = 0.70f),
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        ) { measurables, layoutConstraints ->
            val placeable = measurables.first().measure(
                layoutConstraints.copy(minWidth = 0, minHeight = 0),
            )
            val cw = layoutConstraints.maxWidth
            val ch = layoutConstraints.maxHeight
            val placement = if (touchPoint != null) {
                val tx = touchPoint.x.roundToInt().coerceIn(0, cw)
                val ty = touchPoint.y.roundToInt().coerceIn(0, ch)
                val maxX = (cw - placeable.width - marginHPx).coerceAtLeast(marginHPx)
                val x = if (tx <= cw / 2) {
                    (tx - fingerInsetPx).coerceIn(marginHPx, maxX)
                } else {
                    (tx - placeable.width + fingerInsetPx).coerceIn(marginHPx, maxX)
                }
                val bottomLimit = (ch - bottomSafePx).coerceAtLeast(topSafePx)
                val maxY = (bottomLimit - placeable.height).coerceAtLeast(topSafePx)
                val belowY = ty + gapPx
                val aboveY = ty - placeable.height - gapPx
                val fitsBelow = belowY + placeable.height <= bottomLimit
                val fitsAbove = aboveY >= topSafePx
                val placedBelow = when {
                    fitsBelow -> true
                    fitsAbove -> false
                    else -> (bottomLimit - ty) >= (ty - topSafePx)
                }
                val y = (if (placedBelow) belowY else aboveY).coerceIn(topSafePx, maxY)
                val pivotX = ((tx - x).toFloat() / placeable.width.coerceAtLeast(1)).coerceIn(0.06f, 0.94f)
                val pivotY = if (placedBelow) 0f else 1f
                AnchoredCardMenuPlacement(x = x, y = y, pivotX = pivotX, pivotY = pivotY)
            } else {
                computeAnchoredCardMenuPlacement(
                    anchorLeft = clampedAnchor?.left?.roundToInt() ?: 0,
                    anchorTop = clampedAnchor?.top?.roundToInt() ?: 0,
                    anchorRight = clampedAnchor?.right?.roundToInt() ?: 0,
                    anchorBottom = clampedAnchor?.bottom?.roundToInt() ?: 0,
                    menuWidth = placeable.width,
                    menuHeight = placeable.height,
                    containerWidth = cw,
                    containerHeight = ch,
                    gapPx = gapPx,
                    horizontalMarginPx = marginHPx,
                    topSafeMarginPx = topSafePx,
                    bottomSafeMarginPx = bottomSafePx,
                    preferSidePlacement = false,
                )
            }
            val nextOrigin = TransformOrigin(placement.pivotX, placement.pivotY)
            if (pivotHolder.value != nextOrigin) pivotHolder.value = nextOrigin
            layout(cw, ch) {
                placeable.placeRelative(placement.x, placement.y)
            }
        }
    }
}

/**
 * 移动端通用就地下拉卡片浮层（CineArk 曜石琥珀金风格，供服务器筛选、多片源选择、选季下拉等复用）：
 * - 优先紧贴触发胶囊正下方展开，底部空间不足时自动向上翻转至胶囊正上方；
 * - 拦截穿透滑动，不新建 Dialog 窗口避免唤醒状态栏。
 */
@Composable
internal fun CineArkAnchoredDropdownOverlay(
    anchorRect: Rect?,
    onDismiss: () -> Unit,
    alignment: AnchoredDropdownAlignment = AnchoredDropdownAlignment.START,
    minWidth: Dp = 186.dp,
    maxWidth: Dp = 260.dp,
    maxHeight: Dp = 296.dp,
    horizontalMargin: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    ArkBackHandler(enabled = true, onBack = { latestOnDismiss() })
    val density = LocalDensity.current
    val statusTopDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gapPx = with(density) { 8.dp.roundToPx() }
    val marginHPx = with(density) { horizontalMargin.roundToPx() }
    val topSafePx = with(density) { (statusTopDp + 12.dp).roundToPx() }
    val bottomSafePx = with(density) { (navBottomDp + 20.dp).roundToPx() }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val animProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "cineArkDropdownEnter",
    )
    val pivotHolder = remember {
        TransformOriginHolder(
            TransformOrigin(
                pivotFractionX = when (alignment) {
                    AnchoredDropdownAlignment.END -> 0.92f
                    AnchoredDropdownAlignment.START -> 0.14f
                    AnchoredDropdownAlignment.FULL_WIDTH -> 0.22f
                },
                pivotFractionY = 0f,
            ),
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(58f),
    ) {
        val fullWidthDp = (this.maxWidth - horizontalMargin * 2).coerceAtLeast(minWidth)
        val effectiveMaxWidth = maxWidth.coerceAtMost(fullWidthDp).coerceAtLeast(minWidth)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = animProgress }
                .background(CineArkScrimSolid.copy(alpha = 0.30f))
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

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                val widthMod = if (alignment == AnchoredDropdownAlignment.FULL_WIDTH) {
                    Modifier.width(fullWidthDp)
                } else {
                    Modifier
                        .widthIn(min = minWidth, max = effectiveMaxWidth)
                        .width(IntrinsicSize.Max)
                }
                Box(
                    modifier = widthMod
                        .graphicsLayer {
                            alpha = animProgress
                            val s = 0.93f + 0.07f * animProgress
                            scaleX = s
                            scaleY = s
                            transformOrigin = pivotHolder.value
                        }
                        .shadow(
                            elevation = 22.dp,
                            shape = CineArkFloatingCardShape,
                            ambientColor = Color.Black.copy(alpha = 0.72f),
                            spotColor = Color.Black.copy(alpha = 0.82f),
                        )
                        .clip(CineArkFloatingCardShape)
                        .background(CineArkFloatingCardBgBrush, CineArkFloatingCardShape)
                        .background(CineArkFloatingCardTopGlowBrush, CineArkFloatingCardShape)
                        .border(0.9.dp, CineArkFloatingCardBorderBrush, CineArkFloatingCardShape)
                        .pointerInput(Unit) { detectTapGestures {} },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxHeight)
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        content = content,
                    )
                }
            },
        ) { measurables, layoutConstraints ->
            val placeable = measurables.first().measure(
                layoutConstraints.copy(minWidth = 0, minHeight = 0),
            )
            val cw = layoutConstraints.maxWidth
            val ch = layoutConstraints.maxHeight
            val maxX = (cw - placeable.width - marginHPx).coerceAtLeast(marginHPx)
            val validAnchor = anchorRect?.takeIf { it.width > 0f && it.height > 0f }
            val x = when (alignment) {
                AnchoredDropdownAlignment.FULL_WIDTH -> marginHPx.coerceAtMost(maxX)
                AnchoredDropdownAlignment.END -> {
                    if (validAnchor != null) {
                        (validAnchor.right.roundToInt() - placeable.width).coerceIn(marginHPx, maxX)
                    } else maxX
                }
                AnchoredDropdownAlignment.START -> {
                    if (validAnchor != null) {
                        validAnchor.left.roundToInt().coerceIn(marginHPx, maxX)
                    } else marginHPx
                }
            }

            val bottomLimit = (ch - bottomSafePx).coerceAtLeast(topSafePx)
            val maxY = (bottomLimit - placeable.height).coerceAtLeast(topSafePx)
            val y: Int
            val placedBelow: Boolean
            if (validAnchor != null) {
                val belowY = validAnchor.bottom.roundToInt() + gapPx
                val aboveY = validAnchor.top.roundToInt() - placeable.height - gapPx
                val fitsBelow = belowY + placeable.height <= bottomLimit
                val fitsAbove = aboveY >= topSafePx
                when {
                    fitsBelow -> {
                        y = belowY.coerceIn(topSafePx, maxY)
                        placedBelow = true
                    }
                    fitsAbove -> {
                        y = aboveY.coerceIn(topSafePx, maxY)
                        placedBelow = false
                    }
                    else -> {
                        val spaceBelow = bottomLimit - validAnchor.bottom.roundToInt()
                        val spaceAbove = validAnchor.top.roundToInt() - topSafePx
                        if (spaceBelow >= spaceAbove) {
                            y = belowY.coerceIn(topSafePx, maxY)
                            placedBelow = true
                        } else {
                            y = aboveY.coerceIn(topSafePx, maxY)
                            placedBelow = false
                        }
                    }
                }
            } else {
                y = ((ch - placeable.height) / 2).coerceIn(topSafePx, maxY)
                placedBelow = true
            }

            val pivotX = when (alignment) {
                AnchoredDropdownAlignment.END -> 0.92f
                AnchoredDropdownAlignment.START -> 0.14f
                AnchoredDropdownAlignment.FULL_WIDTH -> {
                    if (validAnchor != null && placeable.width > 0) {
                        (((validAnchor.left + validAnchor.right) * 0.5f - x) / placeable.width.toFloat())
                            .coerceIn(0.12f, 0.88f)
                    } else 0.22f
                }
            }
            val nextOrigin = TransformOrigin(pivotX, if (placedBelow) 0f else 1f)
            if (pivotHolder.value != nextOrigin) pivotHolder.value = nextOrigin
            layout(cw, ch) {
                placeable.placeRelative(x, y)
            }
        }
    }
}
