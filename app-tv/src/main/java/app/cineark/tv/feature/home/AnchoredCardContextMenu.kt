package app.cineark.tv.feature.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassDivider
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBg
import app.cineark.tv.core.ui.theme.CinemaDangerFocusBorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import kotlin.math.roundToInt

/**
 * TV 卡片长按锚点坐标注册表：
 * - 卡片在 `onLongClick` 时写入自身按目标缩放倍率计算的窗口边界与 `activeMenuKey`，
 *   浮层打开期间持续保持该卡片的聚焦放大态，避免菜单夺焦导致卡片突然缩回 `1.0×` 或金框错位。
 */
internal class CardMenuAnchorRegistry {
    var rootOriginInWindow: Offset = Offset.Zero
    var lastAnchorBoundsInWindow: Rect? = null
    var lastSpotlightOutsetDp: Float = 6.5f
    var lastSpotlightCornerRadiusDp: Float = 20.5f
    var activeMenuKey by mutableStateOf<Any?>(null)

    fun captureAnchor(
        coords: LayoutCoordinates?,
        scale: Float = 1f,
        menuKey: Any? = null,
        ringOutsetDp: Float = 6.0f,
        cornerRadiusDp: Float = ArkCardMetrics.CardCornerRadius.value,
    ) {
        val attached = coords?.takeIf { it.isAttached }
        val resolvedScale = scale.coerceAtLeast(1f)
        lastAnchorBoundsInWindow = if (attached != null && attached.size.width > 0 && attached.size.height > 0) {
            val center = attached.localToWindow(
                Offset(attached.size.width / 2f, attached.size.height / 2f),
            )
            val halfW = (attached.size.width * resolvedScale) / 2f
            val halfH = (attached.size.height * resolvedScale) / 2f
            Rect(
                left = center.x - halfW,
                top = center.y - halfH,
                right = center.x + halfW,
                bottom = center.y + halfH,
            )
        } else {
            attached?.boundsInWindow()
        }
        val extraBufferDp = 0.5f
        lastSpotlightOutsetDp = ringOutsetDp * resolvedScale + extraBufferDp
        lastSpotlightCornerRadiusDp = (cornerRadiusDp + ringOutsetDp) * resolvedScale + extraBufferDp
        if (menuKey != null) {
            activeMenuKey = menuKey
        }
    }

    fun clearActiveMenuKey(menuKey: Any? = null) {
        if (menuKey == null || activeMenuKey == menuKey) {
            activeMenuKey = null
        }
    }

    fun snapshotLocalAnchor(): Rect? {
        val r = lastAnchorBoundsInWindow ?: return null
        if (r.width <= 0f || r.height <= 0f) return null
        return Rect(
            left = r.left - rootOriginInWindow.x,
            top = r.top - rootOriginInWindow.y,
            right = r.right - rootOriginInWindow.x,
            bottom = r.bottom - rootOriginInWindow.y,
        )
    }
}

internal val LocalCardMenuAnchorRegistry = compositionLocalOf<CardMenuAnchorRegistry?> { null }

@Immutable
internal data class AnchoredCardMenuAction(
    val label: String,
    val icon: ImageVector,
    val destructive: Boolean = false,
    val dismissOnClick: Boolean = true,
    val onClick: () -> Unit,
)

private val TvAnchoredMenuShape = RoundedCornerShape(16.dp)
private val TvAnchoredRowShape = RoundedCornerShape(10.dp)
private val TvAnchoredSpotlightShape = RoundedCornerShape(14.dp)

/**
 * TV 端锚定式卡片上下文浮层菜单：
 * - 紧贴被长按卡片右侧弹出（最右列自动翻转至左侧），消除跨越整屏看最右侧抽屉的割裂感；
 * - 保留被选卡片琥珀描边，首项自动聚焦，焦点锁定在菜单内部防止左右键误跳出，按返回键无缝关闭。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AnchoredCardContextMenu(
    anchorRect: Rect?,
    actions: List<AnchoredCardMenuAction>,
    onDismiss: () -> Unit,
    title: String = "",
    focusKey: Any = Unit,
    modifier: Modifier = Modifier,
) {
    if (actions.isEmpty()) return
    ArkBackHandler(enabled = true, onBack = onDismiss)

    val anchorRegistry = LocalCardMenuAnchorRegistry.current
    DisposableEffect(anchorRegistry, focusKey) {
        if (anchorRegistry != null && focusKey != Unit) {
            anchorRegistry.activeMenuKey = focusKey
        }
        onDispose {
            if (focusKey != Unit) {
                anchorRegistry?.clearActiveMenuKey(focusKey)
            }
        }
    }

    val density = LocalDensity.current
    val gapPx = with(density) { 12.dp.roundToPx() }
    val marginHPx = with(density) { 58.dp.roundToPx() }
    val topSafePx = with(density) { 36.dp.roundToPx() }
    val bottomSafePx = with(density) { 36.dp.roundToPx() }
    val fallbackSpotlightPadPx = with(density) { 3.dp.roundToPx() }

    val effectiveAnchorRect = remember(anchorRect) {
        anchorRect?.takeIf { it.width > 0f && it.height > 0f }
    }
    val anchorStaysHighlighted = anchorRegistry != null && focusKey != Unit && anchorRegistry.activeMenuKey == focusKey
    val spotlightOutsetPx = with(density) {
        if (anchorStaysHighlighted) {
            anchorRegistry.lastSpotlightOutsetDp.dp.toPx()
        } else {
            fallbackSpotlightPadPx.toFloat()
        }
    }
    val spotlightCornerPx = with(density) {
        if (anchorStaysHighlighted) {
            anchorRegistry.lastSpotlightCornerRadiusDp.dp.toPx()
        } else {
            14.dp.toPx()
        }
    }
    val spotlightRect = remember(effectiveAnchorRect, spotlightOutsetPx) {
        effectiveAnchorRect?.let { r ->
            Rect(
                left = r.left - spotlightOutsetPx,
                top = r.top - spotlightOutsetPx,
                right = r.right + spotlightOutsetPx,
                bottom = r.bottom + spotlightOutsetPx,
            )
        }
    }
    val spotlightCutoutPath = remember(spotlightRect, spotlightCornerPx) {
        spotlightRect?.let { rect ->
            Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = rect,
                        cornerRadius = CornerRadius(spotlightCornerPx, spotlightCornerPx),
                    ),
                )
            }
        }
    }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    val animProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "tvAnchoredCardMenuEnter",
    )
    var pivotState by remember { mutableStateOf(TransformOrigin(0f, 0.18f)) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(60f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val scrimAlpha = 0.44f * animProgress
                    if (scrimAlpha <= 0.001f) return@drawBehind
                    val scrimColor = Color.Black.copy(alpha = scrimAlpha)
                    if (anchorStaysHighlighted && spotlightCutoutPath != null) {
                        clipPath(spotlightCutoutPath, clipOp = ClipOp.Difference) {
                            drawRect(scrimColor)
                        }
                    } else {
                        drawRect(scrimColor)
                    }
                }
                .focusProperties { canFocus = false }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )

        // 当调用方未接入实时卡片放大态时，使用精确锚点尺寸绘制兜底琥珀描边；
        // 已接入实时保持放大态的卡片则通过上方挖孔遮罩直接透出原生放大卡片与焦点金框，避免双重描边与缩小错位。
        if (!anchorStaysHighlighted && effectiveAnchorRect != null) {
            val frameWidthDp = with(density) { (effectiveAnchorRect.width + fallbackSpotlightPadPx * 2).toDp() }
            val frameHeightDp = with(density) { (effectiveAnchorRect.height + fallbackSpotlightPadPx * 2).toDp() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = effectiveAnchorRect.left.roundToInt() - fallbackSpotlightPadPx,
                            y = effectiveAnchorRect.top.roundToInt() - fallbackSpotlightPadPx,
                        )
                    }
                    .size(width = frameWidthDp, height = frameHeightDp)
                    .graphicsLayer { alpha = animProgress }
                    .background(CineArkGoldLight.copy(alpha = 0.05f), TvAnchoredSpotlightShape)
                    .border(2.dp, CineArkGoldLight.copy(alpha = 0.85f), TvAnchoredSpotlightShape),
            )
        }

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Column(
                    modifier = Modifier
                        .width(240.dp)
                        .graphicsLayer {
                            alpha = animProgress
                            val s = 0.94f + 0.06f * animProgress
                            scaleX = s
                            scaleY = s
                            transformOrigin = pivotState
                        }
                        .shadow(
                            elevation = 24.dp,
                            shape = TvAnchoredMenuShape,
                            ambientColor = Color.Black.copy(alpha = 0.72f),
                            spotColor = Color.Black.copy(alpha = 0.82f),
                        )
                        .clip(TvAnchoredMenuShape)
                        .background(CineArkGlassFillStrong.copy(alpha = 0.98f), TvAnchoredMenuShape)
                        .border(1.dp, CineArkGlassBorder, TvAnchoredMenuShape)
                        .onPreviewKeyEvent { ev ->
                            ev.type == KeyEventType.KeyDown &&
                                (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)
                        }
                        .focusProperties { exit = { FocusRequester.Cancel } }
                        .focusGroup()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 13.5.sp,
                                lineHeight = 18.sp,
                            ),
                            fontWeight = FontWeight.Medium,
                            color = ArkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp)
                                .height(0.8.dp)
                                .background(CineArkGlassDivider),
                        )
                    }
                    actions.forEachIndexed { idx, action ->
                        if (action.destructive && idx > 0 && !actions[idx - 1].destructive) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .height(1.dp)
                                    .background(CineArkGlassDivider),
                            )
                        }
                        TvAnchoredMenuRow(
                            label = action.label,
                            icon = action.icon,
                            destructive = action.destructive,
                            autoFocus = idx == 0,
                            focusKey = focusKey,
                            onClick = {
                                if (action.dismissOnClick) onDismiss()
                                action.onClick()
                            },
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val placeable = measurables.first().measure(
                constraints.copy(minWidth = 0, minHeight = 0),
            )
            val refRect = spotlightRect ?: effectiveAnchorRect
            val placement = computeAnchoredCardMenuPlacement(
                anchorLeft = refRect?.left?.roundToInt() ?: 0,
                anchorTop = refRect?.top?.roundToInt() ?: 0,
                anchorRight = refRect?.right?.roundToInt() ?: 0,
                anchorBottom = refRect?.bottom?.roundToInt() ?: 0,
                menuWidth = placeable.width,
                menuHeight = placeable.height,
                containerWidth = constraints.maxWidth,
                containerHeight = constraints.maxHeight,
                gapPx = gapPx,
                horizontalMarginPx = marginHPx,
                topSafeMarginPx = topSafePx,
                bottomSafeMarginPx = bottomSafePx,
                preferSidePlacement = true,
            )
            val nextOrigin = TransformOrigin(placement.pivotX, placement.pivotY)
            if (pivotState != nextOrigin) pivotState = nextOrigin
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeable.placeRelative(placement.x, placement.y)
            }
        }
    }
}

@Composable
private fun TvAnchoredMenuRow(
    label: String,
    icon: ImageVector,
    destructive: Boolean,
    autoFocus: Boolean,
    focusKey: Any,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(focusKey) {
            for (attempt in 0 until 8) {
                yield()
                runCatching { firstFocus.requestFocus() }
                yield()
                if (focused) break
                delay(16)
            }
        }
    }
    val tint = when {
        focused && destructive -> Color.White
        destructive -> CineArkError
        else -> CineArkGoldLight
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .then(
                when {
                    focused && destructive -> Modifier
                        .background(CinemaDangerFocusBg, TvAnchoredRowShape)
                        .border(2.dp, CinemaDangerFocusBorder, TvAnchoredRowShape)
                    focused -> Modifier
                        .background(ArkFocusBg, TvAnchoredRowShape)
                        .border(2.dp, CineArkGoldLight, TvAnchoredRowShape)
                    else -> Modifier.background(Color.Transparent, TvAnchoredRowShape)
                },
            )
            .then(if (autoFocus) Modifier.focusRequester(firstFocus) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 15.sp,
                lineHeight = 20.sp,
            ),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused && destructive -> Color.White
                focused -> ArkFocusText
                destructive -> CineArkError
                else -> ArkTextPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
