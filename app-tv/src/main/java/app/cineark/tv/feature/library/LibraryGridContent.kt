package app.cineark.tv.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryPosterGridSection(
    displayed: List<LibraryItem>,
    gridState: LazyGridState,
    fixedCols: Int?,
    profile: ArkUiProfile,
    isCompactMobile: Boolean,
    navBarBottom: Dp,
    openPanel: LibrarySidePanel?,
    screenHasFocus: Boolean,
    headerFirstFocus: FocusRequester,
    returnFocusItemId: String?,
    scopeKey: Triple<String?, String?, String?>,
    loadingMore: Boolean,
    showCardWatchIndicators: Boolean,
    showCardRatings: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onGridFocusSettled: () -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onItemClicked: (LibraryItem) -> Unit,
    onOpenOptionsPanel: () -> Unit,
) {
    val dimens = LocalArkDimens.current
    var gridFocused by remember { mutableStateOf(false) }
    var focusedItemId by remember { mutableStateOf<String?>(null) }
    val latestGridFocused by rememberUpdatedState(gridFocused)
    val latestFocusedItemId by rememberUpdatedState(focusedItemId)
    val latestScreenHasFocus by rememberUpdatedState(screenHasFocus)
    val firstGridCardFocus = remember { FocusRequester() }
    val returnCardFocus = remember { FocusRequester() }
    var initialGridFocused by remember(scopeKey) { mutableStateOf(false) }
    // 保留本页记住的回焦目标 ID（不在落焦后清空），避免刚获焦的卡片立即移除 FocusRequester 导致节点链抖动丢焦。
    var activeReturnId by remember(scopeKey) { mutableStateOf(returnFocusItemId) }
    var returnFocusConsumedLocal by remember(scopeKey) { mutableStateOf(false) }
    LaunchedEffect(returnFocusItemId) {
        if (returnFocusItemId != null) {
            activeReturnId = returnFocusItemId
            returnFocusConsumedLocal = false
            initialGridFocused = false
        }
    }
    val targetFocusIdx = remember(displayed, activeReturnId) {
        if (!activeReturnId.isNullOrBlank()) displayed.indexOfFirst { it.id == activeReturnId } else -1
    }
    val needsReturnFocus = !activeReturnId.isNullOrBlank() && !returnFocusConsumedLocal
    val entryFallbackIdx = remember(gridState, displayed.size) {
        derivedStateOf { gridState.firstVisibleItemIndex.coerceIn(0, (displayed.size - 1).coerceAtLeast(0)) }
    }.value
    LaunchedEffect(displayed.firstOrNull()?.id, displayed.size, openPanel, targetFocusIdx, needsReturnFocus, profile.isTv) {
        if (!profile.isTv || displayed.isEmpty() || openPanel != null) return@LaunchedEffect
        if (initialGridFocused && !needsReturnFocus) return@LaunchedEffect
        val desiredTargetIdx = if (needsReturnFocus && targetFocusIdx >= 0) targetFocusIdx else -1
        val desiredTargetId = if (desiredTargetIdx >= 0) displayed[desiredTargetIdx].id else null
        val req = if (desiredTargetIdx >= 0) returnCardFocus else firstGridCardFocus
        // 至少等待一帧，确保 LazyVerticalGrid 完成重新挂载后的首帧测量与子组合（避免命中 detach 前的旧 layoutInfo）。
        withFrameNanos { }
        var landed = false
        for (attempt in 0 until 40) {
            if (desiredTargetIdx >= 0) {
                val visible = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == desiredTargetIdx }
                if (visible == null) {
                    gridState.scrollToItem(desiredTargetIdx)
                    withFrameNanos { }
                    continue
                }
            }
            val requested = runCatching { req.requestFocus() }.isSuccess
            withFrameNanos { }
            val hit = if (desiredTargetId != null) {
                latestGridFocused && latestFocusedItemId == desiredTargetId
            } else {
                latestGridFocused
            }
            if (requested && hit) {
                // 再跨一帧确认焦点稳驻目标卡片，防止路由返回尾帧把焦点拉回顶栏。
                withFrameNanos { }
                val stillHit = if (desiredTargetId != null) {
                    latestGridFocused && latestFocusedItemId == desiredTargetId
                } else {
                    latestGridFocused
                }
                if (stillHit) {
                    landed = true
                    break
                }
            }
            if (attempt >= 12) delay(16)
        }
        initialGridFocused = true
        if (needsReturnFocus) {
            returnFocusConsumedLocal = true
            onReturnFocusConsumed?.invoke()
        }
        onGridFocusSettled()
        if (!landed && !latestGridFocused && !latestScreenHasFocus) {
            withFrameNanos { }
            runCatching { headerFirstFocus.requestFocus() }
        }
    }
    val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
    val gridContent: @Composable () -> Unit = {
        LazyVerticalGrid(
            state = gridState,
            columns = if (fixedCols != null) GridCells.Fixed(fixedCols) else GridCells.Adaptive(minSize = dimens.libraryMinCellWidth),
            modifier = Modifier
                .fillMaxSize()
                .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                .arkHorizontalKeyThrottle()
                .onFocusChanged { gridFocused = it.hasFocus },
            contentPadding = PaddingValues(
                start = dimens.pageMarginHorizontal,
                end = dimens.pageMarginHorizontal,
                top = if (isCompactMobile) 6.dp else 22.dp,
                bottom = (if (isCompactMobile) 28.dp else 64.dp) + navBarBottom,
            ),
            horizontalArrangement = Arrangement.spacedBy(dimens.portraitSpacing),
            verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 12.dp else 30.dp),
        ) {
            itemsIndexed(displayed, key = { _, it -> it.id }) { idx, item ->
                LibraryPosterCard(
                    item = item, gridFocused = gridFocused,
                    showCardWatchIndicators = showCardWatchIndicators,
                    showCardRatings = showCardRatings,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    cardFocusRequester = if (idx == entryFallbackIdx) firstGridCardFocus else null,
                    secondaryFocusRequester = if (targetFocusIdx == idx) returnCardFocus else null,
                    onClick = { onItemClicked(item) },
                    onLongClick = onOpenOptionsPanel,
                    modifier = Modifier.onFocusChanged {
                        if (it.isFocused || it.hasFocus) focusedItemId = item.id
                    },
                )
            }
            if (loadingMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LibraryFg, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
    }
    if (profile.usePivotScroll) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) { gridContent() }
    } else {
        gridContent()
    }
}

@Composable
internal fun LibrarySidePanelOverlay(
    panel: LibrarySidePanel,
    profile: ArkUiProfile,
    filterSummary: String,
    sortBy: LibrarySortBy,
    descending: Boolean,
    statusFilter: LibraryStatusFilter,
    typeFilter: ItemType?,
    collapseCollections: Boolean,
    onDismiss: () -> Unit,
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
) {
    val panelTitle = when (panel) {
        LibrarySidePanel.FILTER -> "筛选"
        LibrarySidePanel.SORT -> "排序"
        LibrarySidePanel.OPTIONS -> "媒体库选项"
    }
    val filterSummaryLabel = if (filterSummary == "筛选") "未筛选" else filterSummary.removePrefix("筛选：")
    if (profile.useBottomSheetForPanels) {
        ArkAdaptiveSheet(visible = true, onDismiss = onDismiss, title = panelTitle) {
            LibraryPanelContent(
                panel = panel, sortBy = sortBy, descending = descending,
                statusFilter = statusFilter, typeFilter = typeFilter,
                collapseCollections = collapseCollections, filterSummaryText = filterSummaryLabel,
                firstFocus = null,
                onSelectSort = onSelectSort, onToggleDirection = onToggleDirection,
                onSelectStatus = onSelectStatus, onSelectType = onSelectType,
                onToggleCollapseCollections = onToggleCollapseCollections, onSwitchPanel = onSwitchPanel,
            )
        }
        return
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(CineArkScrimMedium)
            .then(
                if (!profile.isTv) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                } else Modifier,
            ),
    ) {
        LibraryRightPanel(
            panel = panel, sortBy = sortBy, descending = descending,
            statusFilter = statusFilter, typeFilter = typeFilter,
            collapseCollections = collapseCollections, filterSummaryText = filterSummaryLabel,
            onSelectSort = onSelectSort, onToggleDirection = onToggleDirection,
            onSelectStatus = onSelectStatus, onSelectType = onSelectType,
            onToggleCollapseCollections = onToggleCollapseCollections, onSwitchPanel = onSwitchPanel,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}
