package app.cineark.tv.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.OverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkVerticalEdgeFade
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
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
    firstGridCardFocus: TrackedFocusRequester = rememberTrackedFocusRequester(),
    returnCardFocus: TrackedFocusRequester = rememberTrackedFocusRequester(),
    panelReturnGate: OverlayReturnFocusGate? = null,
    gridFocusSettled: Boolean,
    returnFocusItemId: String?,
    loading: Boolean = false,
    scopeKey: Triple<String?, String?, String?>,
    loadingMore: Boolean,
    showCardWatchIndicators: Boolean,
    showCardRatings: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onGridFocusSettled: () -> Unit,
    onGridFocusChanged: (Boolean) -> Unit = {},
    onReturnFocusConsumed: (() -> Unit)?,
    onItemClicked: (LibraryItem) -> Unit,
    onOpenOptionsPanel: (String) -> Unit,
) {
    val dimens = LocalArkDimens.current
    var gridFocused by remember { mutableStateOf(false) }
    var focusedItemId by remember { mutableStateOf<String?>(null) }
    var lastFocusedIdx by remember(scopeKey) { mutableIntStateOf(0) }
    val latestGridFocused by rememberUpdatedState(gridFocused)
    val latestFocusedItemId by rememberUpdatedState(focusedItemId)
    val latestScreenHasFocus by rememberUpdatedState(screenHasFocus)
    // 保留本页记住的回焦目标 ID（不在落焦后清空），避免刚获焦的卡片立即移除 FocusRequester 导致节点链抖动丢焦。
    var activeReturnId by remember(scopeKey) { mutableStateOf(returnFocusItemId) }
    var returnFocusConsumedLocal by remember(scopeKey) { mutableStateOf(false) }
    LaunchedEffect(returnFocusItemId) {
        if (returnFocusItemId != null) {
            activeReturnId = returnFocusItemId
            returnFocusConsumedLocal = false
        } else {
            returnFocusConsumedLocal = true
        }
    }
    val effectiveActiveReturnId = returnFocusItemId ?: activeReturnId
    val targetFocusIdx = remember(displayed, effectiveActiveReturnId) {
        if (!effectiveActiveReturnId.isNullOrBlank()) displayed.indexOfFirst { it.id == effectiveActiveReturnId } else -1
    }
    val needsReturnFocus = !activeReturnId.isNullOrBlank() && !returnFocusConsumedLocal
    val entryFallbackIdx = remember(gridState, displayed.size, lastFocusedIdx) {
        derivedStateOf {
            if (displayed.isEmpty()) 0
            else {
                val clampedLast = lastFocusedIdx.coerceIn(0, displayed.lastIndex)
                val visible = gridState.layoutInfo.visibleItemsInfo
                if (visible.any { it.index == clampedLast }) clampedLast
                else gridState.firstVisibleItemIndex.coerceIn(0, displayed.lastIndex)
            }
        }
    }.value
    LaunchedEffect(displayed.firstOrNull()?.id, displayed.size, loading, openPanel, targetFocusIdx, needsReturnFocus, gridFocusSettled, profile.isTv) {
        if (!profile.isTv || displayed.isEmpty() || openPanel != null) return@LaunchedEffect
        if (needsReturnFocus && targetFocusIdx < 0 && loading) return@LaunchedEffect
        if (gridFocusSettled && !needsReturnFocus) return@LaunchedEffect
        val returnEpoch = panelReturnGate?.currentEpoch() ?: 0
        try {
            val desiredTargetIdx = if (needsReturnFocus && targetFocusIdx >= 0) targetFocusIdx else -1
            val desiredTargetId = if (desiredTargetIdx >= 0) displayed[desiredTargetIdx].id else null
            val req = if (desiredTargetIdx >= 0) returnCardFocus.requester else firstGridCardFocus.requester
            if (desiredTargetId != null && latestGridFocused && latestFocusedItemId == desiredTargetId) {
                returnFocusConsumedLocal = true
                onReturnFocusConsumed?.invoke()
                onGridFocusSettled()
                return@LaunchedEffect
            }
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
                    if (attempt == 3 || attempt == 10) {
                        gridState.scrollToItem(desiredTargetIdx)
                        withFrameNanos { }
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
            if (needsReturnFocus) {
                returnFocusConsumedLocal = true
                onReturnFocusConsumed?.invoke()
            }
            onGridFocusSettled()
            if (!landed && !latestGridFocused && !latestScreenHasFocus) {
                panelReturnGate?.disarmReturn(returnEpoch)
                withFrameNanos { }
                runCatching { headerFirstFocus.requestFocus() }
            }
        } finally {
            panelReturnGate?.disarmReturn(returnEpoch)
        }
    }
    // 后台修订刷新（例如从详情页标记已看后返回触发重拉）移除了原聚焦项时，自动兜底归位至当前可见首卡。
    LaunchedEffect(displayed, loading, openPanel, gridFocusSettled, profile.isTv) {
        if (!profile.isTv || loading || openPanel != null || displayed.isEmpty() || !gridFocusSettled || needsReturnFocus) {
            return@LaunchedEffect
        }
        withFrameNanos { }
        withFrameNanos { }
        if (!latestGridFocused && !latestScreenHasFocus) {
            val fallbackIdx = lastFocusedIdx.coerceIn(0, displayed.lastIndex)
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == fallbackIdx }) {
                gridState.scrollToItem(fallbackIdx)
                withFrameNanos { }
            }
            runCatching { firstGridCardFocus.requester.requestFocus() }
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
                .focusProperties {
                    enter = { direction ->
                        if (profile.isTv && openPanel == null &&
                            (direction == FocusDirection.Down || direction == FocusDirection.Up) &&
                            panelReturnGate?.isAwaitingReturn != true &&
                            !needsReturnFocus &&
                            firstGridCardFocus.isAttached
                        ) {
                            firstGridCardFocus.requester
                        } else {
                            FocusRequester.Default
                        }
                    }
                }
                .focusGroup()
                .arkHorizontalKeyThrottle()
                .onFocusChanged {
                    gridFocused = it.hasFocus
                    onGridFocusChanged(it.hasFocus)
                    if (!it.hasFocus) focusedItemId = null
                },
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
                val isEntryTarget = idx == entryFallbackIdx
                LibraryPosterCard(
                    item = item, gridFocused = gridFocused,
                    showCardWatchIndicators = showCardWatchIndicators,
                    showCardRatings = showCardRatings,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    cardFocusRequester = if (isEntryTarget) firstGridCardFocus.requester else null,
                    secondaryFocusRequester = if (targetFocusIdx == idx) returnCardFocus.requester else null,
                    onClick = { onItemClicked(item) },
                    onLongClick = { onOpenOptionsPanel(item.id) },
                    modifier = Modifier
                        .then(if (isEntryTarget) Modifier.trackFocusAttachment(firstGridCardFocus.attachment) else Modifier)
                        .then(if (targetFocusIdx == idx) Modifier.trackFocusAttachment(returnCardFocus.attachment) else Modifier)
                        .onFocusChanged {
                        val nowFocused = it.isFocused || it.hasFocus
                        if (nowFocused) {
                            focusedItemId = item.id
                            lastFocusedIdx = idx
                        } else if (focusedItemId == item.id) {
                            focusedItemId = null
                        }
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
    Box(
        modifier = Modifier
            .fillMaxSize()
            .arkVerticalEdgeFade(
                topFadeHeight = 22.dp,
                showTopFade = gridState.canScrollBackward,
            ),
    ) {
        if (profile.usePivotScroll) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) { gridContent() }
        } else {
            gridContent()
        }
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
    itemCount: Int = 0,
    canReset: Boolean = false,
    isPlaylistContainer: Boolean = false,
    playlistLocalSortTruncated: Boolean = false,
    onDismiss: () -> Unit,
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
    onClearFilters: () -> Unit = {},
    onResetAll: () -> Unit = {},
) {
    val filterSummaryLabel = if (filterSummary == "筛选") "未筛选" else filterSummary.removePrefix("筛选：")
    Box(
        Modifier
            .fillMaxSize()
            .background(CineArkScrimMedium),
    ) {
        LibraryRightPanel(
            panel = panel,
            sortBy = sortBy,
            descending = descending,
            statusFilter = statusFilter,
            typeFilter = typeFilter,
            collapseCollections = collapseCollections,
            filterSummaryText = filterSummaryLabel,
            itemCount = itemCount,
            canReset = canReset,
            isPlaylistContainer = isPlaylistContainer,
            playlistLocalSortTruncated = playlistLocalSortTruncated,
            onSelectSort = onSelectSort,
            onToggleDirection = onToggleDirection,
            onSelectStatus = onSelectStatus,
            onSelectType = onSelectType,
            onToggleCollapseCollections = onToggleCollapseCollections,
            onSwitchPanel = onSwitchPanel,
            onClearFilters = onClearFilters,
            onResetAll = onResetAll,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}
