package app.cineark.tv.feature.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryPosterGridSection(
    displayed: List<LibraryItem>,
    gridState: LazyGridState,
    fixedCols: Int?,
    profile: ArkUiProfile,
    isCompactMobile: Boolean,
    navBarBottom: Dp,
    returnFocusItemId: String?,
    scopeKey: Triple<String?, String?, String?>,
    loadingMore: Boolean,
    showCardWatchIndicators: Boolean,
    showCardRatings: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onReturnFocusConsumed: (() -> Unit)?,
    onItemClicked: (LibraryItem) -> Unit,
    onOpenOptionsPanel: () -> Unit,
) {
    val dimens = LocalArkDimens.current
    var gridFocused by remember { mutableStateOf(false) }
    val firstGridCardFocus = remember { FocusRequester() }
    val returnCardFocus = remember { FocusRequester() }
    // 保留本页记住的回焦目标 ID（不在落焦后清空），避免刚获焦的卡片立即移除 FocusRequester 导致节点链抖动丢焦。
    var activeReturnId by remember(scopeKey) { mutableStateOf(returnFocusItemId) }
    LaunchedEffect(returnFocusItemId) {
        if (returnFocusItemId != null) {
            activeReturnId = returnFocusItemId
            onReturnFocusConsumed?.invoke()
        }
    }
    val targetFocusIdx = remember(displayed, activeReturnId) {
        if (!activeReturnId.isNullOrBlank()) displayed.indexOfFirst { it.id == activeReturnId } else -1
    }
    val entryFallbackIdx = remember(gridState, displayed.size) {
        derivedStateOf { gridState.firstVisibleItemIndex.coerceIn(0, (displayed.size - 1).coerceAtLeast(0)) }
    }.value
    val gridContent: @Composable () -> Unit = {
        LazyVerticalGrid(
            state = gridState,
            columns = if (fixedCols != null) GridCells.Fixed(fixedCols) else GridCells.Adaptive(minSize = dimens.libraryMinCellWidth),
            modifier = Modifier
                .fillMaxSize()
                .horizontalDisplayCutoutPadding()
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
    gridContent()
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
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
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
