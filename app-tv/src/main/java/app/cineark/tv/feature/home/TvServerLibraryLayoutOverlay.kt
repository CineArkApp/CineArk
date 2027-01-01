package app.cineark.tv.feature.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusSubText
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CinemaGlassPanelBrush
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaModalBackdropScrim
import app.cineark.tv.core.ui.theme.CinemaPillShape
import app.cineark.tv.core.ui.theme.CinemaRowShape
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.core.ui.theme.CinemaWarmText
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.core.ui.theme.TvCinemaFocusScaleSpec
import app.cineark.tv.core.ui.theme.TvCinemaSecondaryButton
import app.cineark.tv.core.ui.theme.arkVerticalEdgeFade
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.settings.rememberTvSettings
import app.cineark.tv.feature.settings.setTvServerLibraryLayouts
import kotlinx.coroutines.launch

data class TvLibraryLayoutServerOption(
    val serverId: String,
    val serverName: String,
    val views: List<MediaLibraryView>,
)

internal enum class TvLibraryLayoutRowKeyAction {
    NONE,
    CONSUME_ONLY,
    ENTER_REORDER,
    MOVE_UP,
    MOVE_DOWN,
    EXIT_REORDER,
}

internal fun resolveTvLibraryLayoutRowKeyAction(
    key: Key,
    isReordering: Boolean,
    canReorder: Boolean,
): TvLibraryLayoutRowKeyAction = if (isReordering) {
    when (key) {
        Key.DirectionUp -> TvLibraryLayoutRowKeyAction.MOVE_UP
        Key.DirectionDown -> TvLibraryLayoutRowKeyAction.MOVE_DOWN
        Key.DirectionLeft, Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Escape ->
            TvLibraryLayoutRowKeyAction.EXIT_REORDER
        Key.DirectionRight, Key.Tab, Key.PageUp, Key.PageDown, Key.MoveHome, Key.MoveEnd ->
            TvLibraryLayoutRowKeyAction.CONSUME_ONLY
        else -> TvLibraryLayoutRowKeyAction.NONE
    }
} else {
    when (key) {
        Key.DirectionRight -> if (canReorder) TvLibraryLayoutRowKeyAction.ENTER_REORDER else TvLibraryLayoutRowKeyAction.NONE
        else -> TvLibraryLayoutRowKeyAction.NONE
    }
}

private val TvLayoutDrawerShape = RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp)

/**
 * TV 端按服务器隐藏与重排首页媒体库右侧抽屉（纯遥控器 D-Pad 设计）：
 * - 普通态：按确定键切换显示/隐藏；按方向右键进入当前行的排序移动模式；
 * - 排序态：行高亮为琥珀金，按 ↑↓ 实时移动顺序并持久化，按确定/←/返回退出排序态；
 * - 顶部支持多服务器切换，底部支持一键恢复默认顺序与显示。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvServerLibraryLayoutOverlay(
    visible: Boolean,
    initialServerId: String?,
    serverOptions: List<TvLibraryLayoutServerOption>,
    settingsStore: AppSettingsStore?,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val tvSettings = rememberTvSettings(settingsStore)
    val rawLayouts = tvSettings.serverLibraryLayouts

    var selectedServerId by remember(visible, initialServerId) {
        mutableStateOf(
            serverOptions.firstOrNull { it.serverId == initialServerId }?.serverId
                ?: serverOptions.firstOrNull()?.serverId
                ?: initialServerId.orEmpty(),
        )
    }
    LaunchedEffect(visible, serverOptions) {
        if (visible && serverOptions.isNotEmpty() && serverOptions.none { it.serverId == selectedServerId }) {
            selectedServerId = serverOptions.firstOrNull { it.serverId == initialServerId }?.serverId
                ?: serverOptions.first().serverId
        }
    }
    val currentServer = serverOptions.firstOrNull { it.serverId == selectedServerId }
        ?: serverOptions.firstOrNull()
    val effectiveServerId = currentServer?.serverId.orEmpty()
    val allViews = currentServer?.views.orEmpty()
    val config = remember(rawLayouts, effectiveServerId) {
        resolveServerLibraryLayout(rawLayouts, effectiveServerId)
    }
    val orderedViews = remember(allViews, config.orderedIds) {
        applyServerLibraryOrder(allViews, config.orderedIds)
    }

    var reorderingViewId by remember(effectiveServerId) { mutableStateOf<String?>(null) }
    var pendingResetFocus by remember(effectiveServerId) { mutableStateOf(false) }
    val rowRequesters = remember(effectiveServerId, orderedViews.map { it.id }) {
        orderedViews.associate { it.id to FocusRequester() }
    }
    val serverTabRequesters = remember(serverOptions) {
        serverOptions.associate { it.serverId to FocusRequester() }
    }
    val serverRowState = rememberLazyListState()
    val listState = rememberLazyListState()
    val closeBtnFocus = remember { FocusRequester() }
    val coroutineScope = rememberCoroutineScope()

    ArkBackHandler(enabled = true) {
        if (reorderingViewId != null) {
            reorderingViewId = null
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(visible, effectiveServerId, orderedViews.isEmpty()) {
        reorderingViewId = null
        withFrameNanos { }
        val firstId = orderedViews.firstOrNull()?.id
        if (firstId != null) {
            runCatching { rowRequesters[firstId]?.requestFocus() }
        } else {
            runCatching { closeBtnFocus.requestFocus() }
        }
    }

    // 点击「恢复默认顺序与显示」后，按钮本身会随 isCustomized=false 卸载，且 orderedViews 重排后 rowRequesters 会重建；
    // 通过状态驱动在重组拿到最新 rowRequesters 后滚回顶部并落焦首项，避免捕获旧 FocusRequester 或离屏丢焦。
    LaunchedEffect(pendingResetFocus, effectiveServerId, orderedViews.map { it.id }) {
        if (!pendingResetFocus) return@LaunchedEffect
        pendingResetFocus = false
        listState.scrollToItem(0)
        val firstId = orderedViews.firstOrNull()?.id
        for (attempt in 0 until 8) {
            withFrameNanos { }
            val ok = if (firstId != null) {
                runCatching { rowRequesters[firstId]?.requestFocus() }.isSuccess
            } else {
                runCatching { closeBtnFocus.requestFocus() }.isSuccess
            }
            if (ok) break
        }
    }

    // 排序模式移动条目位置后，确保焦点继续锁定在被移动的条目上，同时保留上方至少 1 行上下文避免顶出视野
    LaunchedEffect(reorderingViewId, orderedViews.map { it.id }) {
        val movingId = reorderingViewId ?: return@LaunchedEffect
        val idx = orderedViews.indexOfFirst { it.id == movingId }
        if (idx >= 0) {
            val visible = listState.layoutInfo.visibleItemsInfo
            val firstVisibleIdx = visible.firstOrNull()?.index ?: 0
            val lastVisibleIdx = visible.lastOrNull()?.index ?: 0
            val visibleCount = visible.size.coerceAtLeast(1)
            val targetScrollIdx = when {
                idx <= 1 -> 0
                idx <= firstVisibleIdx -> (idx - 1).coerceAtLeast(0)
                idx >= lastVisibleIdx -> (idx - visibleCount + 2).coerceAtLeast(0)
                else -> null
            }
            if (targetScrollIdx != null && targetScrollIdx != listState.firstVisibleItemIndex) {
                listState.animateScrollToItem(targetScrollIdx)
            }
            withFrameNanos { }
            runCatching { rowRequesters[movingId]?.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(72f)
            .background(CinemaModalBackdropScrim),
    ) {
        // 遮罩仅用于视觉衬托，绝不成为 D-Pad 焦点
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties { canFocus = false }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (reorderingViewId != null) reorderingViewId = null else onDismiss()
                    },
                ),
        )

        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(440.dp)
                .fillMaxHeight()
                .background(CinemaGlassPanelBrush, TvLayoutDrawerShape)
                .border(1.dp, CineArkGlassBorder, TvLayoutDrawerShape)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        if (reorderingViewId != null) reorderingViewId = null else onDismiss()
                        true
                    } else {
                        false
                    }
                }
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CinemaIconBadge(icon = Icons.Rounded.Layers, size = 38.dp, iconSize = 20.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "首页媒体库栏目管理",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            currentServer?.serverName?.takeIf { it.isNotBlank() }?.let {
                                append(it)
                                append(" · ")
                            }
                            append(formatServerLibraryLayoutSummary(rawLayouts, effectiveServerId, allViews.size))
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = ArkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (serverOptions.size > 1) {
                LazyRow(
                    state = serverRowState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    itemsIndexed(serverOptions, key = { _, opt -> opt.serverId }) { _, opt ->
                        val selected = opt.serverId == effectiveServerId
                        val serverPillReq = serverTabRequesters.getValue(opt.serverId)
                        var pillFocused by remember { mutableStateOf(false) }
                        val pillScale = animateFloatAsState(
                            targetValue = if (pillFocused) 1.04f else 1f,
                            animationSpec = TvCinemaFocusScaleSpec,
                            label = "layoutServerPillScale",
                        )
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .zIndex(if (pillFocused) 1f else 0f)
                                .focusRequester(serverPillReq)
                                .graphicsLayer {
                                    scaleX = pillScale.value
                                    scaleY = pillScale.value
                                }
                                .then(
                                    when {
                                        pillFocused -> Modifier
                                            .background(ArkFocusBg, CinemaPillShape)
                                            .border(2.dp, CineArkGoldLight, CinemaPillShape)
                                        selected -> Modifier
                                            .background(CinemaGlassWarmBrush, CinemaPillShape)
                                            .border(1.dp, CinemaGlassWarmBorder, CinemaPillShape)
                                        else -> Modifier
                                            .background(CineArkGlassHighlight, CinemaPillShape)
                                            .border(1.dp, CineArkGlassBorder, CinemaPillShape)
                                    },
                                )
                                .onFocusChanged { pillFocused = it.isFocused || it.hasFocus }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        reorderingViewId = null
                                        selectedServerId = opt.serverId
                                    },
                                )
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = opt.serverName,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                fontWeight = if (pillFocused || selected) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    pillFocused -> ArkFocusText
                                    selected -> CinemaWarmText
                                    else -> ArkTextPrimary
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 操作指引提示条
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (reorderingViewId != null) CinemaGlassWarmBrush else CinemaGlassPanelBrush,
                        CinemaRowShape,
                    )
                    .border(
                        1.dp,
                        if (reorderingViewId != null) CinemaGlassWarmBorder else CineArkGlassBorder,
                        CinemaRowShape,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = if (reorderingViewId != null) {
                        "排序模式：↑↓ 移动顺序 · 确定 / ← / 返回 退出排序"
                    } else {
                        "确定：隐藏/显示 · → 调整排序 · 返回：保存退出"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    fontWeight = FontWeight.Medium,
                    color = if (reorderingViewId != null) CinemaWarmText else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (orderedViews.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "当前服务器暂无可管理的媒体库",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = ArkTextSecondary,
                        )
                        TvCinemaSecondaryButton(
                            text = "返回",
                            onClick = onDismiss,
                            modifier = Modifier.focusRequester(closeBtnFocus),
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .arkVerticalEdgeFade(
                            topFadeHeight = 18.dp,
                            showTopFade = listState.canScrollBackward,
                        ),
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                    itemsIndexed(orderedViews, key = { _, v -> v.id }) { index, view ->
                        val hidden = view.id in config.hiddenIds
                        val isReordering = reorderingViewId == view.id
                        val requester = rowRequesters.getValue(view.id)
                        TvLibraryLayoutItemRow(
                            index = index,
                            total = orderedViews.size,
                            view = view,
                            hidden = hidden,
                            reordering = isReordering,
                            modifier = Modifier
                                .focusRequester(requester)
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    if (!isReordering && index == 0 && event.key == Key.DirectionUp) {
                                        if (serverOptions.size > 1) {
                                            val activeServerIdx = serverOptions.indexOfFirst { it.serverId == effectiveServerId }.coerceAtLeast(0)
                                            coroutineScope.launch {
                                                if (serverRowState.layoutInfo.visibleItemsInfo.none { it.index == activeServerIdx }) {
                                                    serverRowState.scrollToItem(activeServerIdx)
                                                    withFrameNanos { }
                                                }
                                                runCatching { serverTabRequesters[effectiveServerId]?.requestFocus() }
                                            }
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                    when (
                                        resolveTvLibraryLayoutRowKeyAction(
                                            key = event.key,
                                            isReordering = isReordering,
                                            canReorder = orderedViews.size > 1,
                                        )
                                    ) {
                                        TvLibraryLayoutRowKeyAction.MOVE_UP -> {
                                            if (index > 0 && effectiveServerId.isNotBlank()) {
                                                val next = moveServerLibraryInOrder(
                                                    rawLayouts, effectiveServerId, allViews, view.id, delta = -1,
                                                )
                                                settingsStore?.setTvServerLibraryLayouts(next)
                                            }
                                            true
                                        }
                                        TvLibraryLayoutRowKeyAction.MOVE_DOWN -> {
                                            if (index < orderedViews.lastIndex && effectiveServerId.isNotBlank()) {
                                                val next = moveServerLibraryInOrder(
                                                    rawLayouts, effectiveServerId, allViews, view.id, delta = +1,
                                                )
                                                settingsStore?.setTvServerLibraryLayouts(next)
                                            }
                                            true
                                        }
                                        TvLibraryLayoutRowKeyAction.EXIT_REORDER -> {
                                            reorderingViewId = null
                                            true
                                        }
                                        TvLibraryLayoutRowKeyAction.ENTER_REORDER -> {
                                            reorderingViewId = view.id
                                            true
                                        }
                                        TvLibraryLayoutRowKeyAction.CONSUME_ONLY -> true
                                        TvLibraryLayoutRowKeyAction.NONE -> false
                                    }
                                },
                            onClick = {
                                if (isReordering) {
                                    reorderingViewId = null
                                } else if (effectiveServerId.isNotBlank()) {
                                    val next = toggleServerLibraryHidden(rawLayouts, effectiveServerId, view.id)
                                    settingsStore?.setTvServerLibraryLayouts(next)
                                }
                            },
                        )
                    }
                    }
                }

                if (config.isCustomized) {
                    Spacer(Modifier.height(2.dp))
                    TvCinemaSecondaryButton(
                        text = "恢复默认顺序与显示",
                        leadingIcon = Icons.Rounded.RestartAlt,
                        warm = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            reorderingViewId = null
                            if (effectiveServerId.isNotBlank()) {
                                val next = resetServerLibraryLayout(rawLayouts, effectiveServerId)
                                settingsStore?.setTvServerLibraryLayouts(next)
                                pendingResetFocus = true
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TvLibraryLayoutItemRow(
    index: Int,
    total: Int,
    view: MediaLibraryView,
    hidden: Boolean,
    reordering: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(
        targetValue = if (focused || reordering) 1.03f else 1f,
        animationSpec = TvCinemaFocusScaleSpec,
        label = "tvLayoutRowScale",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .zIndex(if (focused || reordering) 1f else 0f)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .then(
                when {
                    reordering -> Modifier
                        .background(TvCinemaFocusGlassBrush, CinemaRowShape)
                        .border(2.dp, CineArkGoldLight, CinemaRowShape)
                    focused -> Modifier
                        .background(ArkFocusBg, CinemaRowShape)
                        .border(2.dp, CineArkGoldLight, CinemaRowShape)
                    hidden -> Modifier
                        .background(Color.White.copy(alpha = 0.025f), CinemaRowShape)
                    else -> Modifier
                        .background(Color.White.copy(alpha = 0.04f), CinemaRowShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = String.format(java.util.Locale.ROOT, "%02d", index + 1),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
            fontWeight = FontWeight.Bold,
            color = when {
                reordering -> CineArkGoldLight
                focused -> ArkFocusSubText
                else -> CineArkTextDim
            },
        )
        Icon(
            imageVector = when {
                reordering -> Icons.Rounded.SwapVert
                hidden -> Icons.Rounded.VisibilityOff
                else -> Icons.Rounded.Visibility
            },
            contentDescription = null,
            tint = when {
                reordering -> CineArkGoldLight
                focused -> CineArkGoldLight
                hidden -> CineArkTextDim
                else -> CineArkGoldLight
            },
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = view.name,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            fontWeight = if (reordering || focused || !hidden) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                reordering -> ArkFocusText
                focused -> ArkFocusText
                hidden -> CineArkTextDim
                else -> ArkTextPrimary
            },
            textDecoration = if (hidden && !reordering) TextDecoration.LineThrough else TextDecoration.None,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (reordering) {
            CinemaStatusPill(
                text = when {
                    index == 0 && total > 1 -> "↓ 移动"
                    index == total - 1 && total > 1 -> "↑ 移动"
                    else -> "↑↓ 移动"
                },
                tint = CineArkGoldLight,
                containerColor = CineArkGoldLight.copy(alpha = 0.16f),
                borderColor = CineArkGoldLight.copy(alpha = 0.48f),
            )
        } else {
            CinemaStatusPill(
                text = if (hidden) "已隐藏" else "显示",
                tint = when {
                    hidden -> if (focused) ArkFocusSubText else CineArkTextDim
                    else -> CineArkSuccess
                },
                containerColor = when {
                    hidden -> Color.White.copy(alpha = if (focused) 0.10f else 0.06f)
                    else -> CineArkSuccess.copy(alpha = if (focused) 0.22f else 0.16f)
                },
                borderColor = when {
                    hidden -> CineArkGlassBorder
                    else -> CineArkSuccess.copy(alpha = if (focused) 0.52f else 0.42f)
                },
            )
        }
    }
}
