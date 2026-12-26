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
    onReturnFocusConsumed: (() -> Unit)?,
    onItemClicked: (LibraryItem) -> Unit,
    onOpenOptionsPanel: () -> Unit,
) {
    val dimens = LocalArkDimens.current
    var gridFocused by remember { mutableStateOf(false) }
    val firstGridCardFocus = remember { FocusRequester() }
    val returnCardFocus = remember { FocusRequester() }
    var initialGridFocused by remember(scopeKey) { mutableStateOf(false) }
    var pendingReturnId by remember(scopeKey) { mutableStateOf(returnFocusItemId) }
    if (returnFocusItemId != null && returnFocusItemId != pendingReturnId) {
        pendingReturnId = returnFocusItemId
        initialGridFocused = false
    }
    val targetFocusIdx = remember(displayed, pendingReturnId) {
        if (!pendingReturnId.isNullOrBlank()) displayed.indexOfFirst { it.id == pendingReturnId } else -1
    }
    val entryFallbackIdx = remember(gridState, displayed.size) {
        derivedStateOf { gridState.firstVisibleItemIndex.coerceIn(0, (displayed.size - 1).coerceAtLeast(0)) }
    }.value
    LaunchedEffect(displayed.firstOrNull()?.id, displayed.size, openPanel, targetFocusIdx, profile.isTv, screenHasFocus) {
        if (profile.isTv && displayed.isNotEmpty() && openPanel == null && (!initialGridFocused || !screenHasFocus)) {
            val req = if (targetFocusIdx >= 0) returnCardFocus else firstGridCardFocus
            val needInitialGridFocus = !initialGridFocused
            for (attempt in 0 until 14) {
                yield()
                if (targetFocusIdx >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == targetFocusIdx }) {
                    gridState.scrollToItem(targetFocusIdx)
                    delay(16)
                    continue
                }
                runCatching { req.requestFocus() }
                yield()
                val landed = if (needInitialGridFocus) gridFocused else (gridFocused || screenHasFocus)
                if (landed) {
                    initialGridFocused = true
                    if (targetFocusIdx >= 0) {
                        pendingReturnId = null
                        onReturnFocusConsumed?.invoke()
                    }
                    break
                }
                delay(30)
            }
            if (!screenHasFocus) runCatching { headerFirstFocus.requestFocus() }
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
                    cardFocusRequester = when {
                        targetFocusIdx == idx -> returnCardFocus
                        targetFocusIdx < 0 && idx == entryFallbackIdx -> firstGridCardFocus
                        else -> null
                    },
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
