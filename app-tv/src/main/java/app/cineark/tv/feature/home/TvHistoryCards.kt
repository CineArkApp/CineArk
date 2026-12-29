package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import kotlinx.coroutines.delay
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalHistoryServerSection

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DeviceHistoryCards(
    section: PersonalHistoryServerSection,
    loading: Boolean,
    topPadding: Dp,
    bottomPadding: Dp,
    historyListState: LazyListState,
    historyGridState: LazyGridState,
    contentFocusRequester: FocusRequester,
    returnCardFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    activeReturnFocus: DashboardReturnFocus?,
    cardAppearance: DashboardCardAppearance,
    onClearActiveReturnFocus: () -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val sectionKey = "history_single_${section.server.id}"
    val cards = section.cards
    val profile = LocalArkUiProfile.current
    val gridCols = 4
    val gridState = historyGridState
    var gridFocused by remember { mutableStateOf(false) }
    var focusedCardKey by remember { mutableStateOf<String?>(null) }
    val latestGridFocused by rememberUpdatedState(gridFocused)
    val latestFocusedCardKey by rememberUpdatedState(focusedCardKey)
    val targetIdx = remember(cards, activeReturnFocus) {
        val pending = activeReturnFocus ?: return@remember -1
        val exact = cards.indexOfFirst { it.key == pending.itemKey }
        if (exact >= 0) exact else pending.fallbackIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
    }
    LaunchedEffect(returnFocus, loading, cards) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (cards.isEmpty()) {
            if (!loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        if (loading && cards.none { it.key == pending.itemKey }) {
            return@LaunchedEffect
        }
        val idx = cards.indexOfFirst { it.key == pending.itemKey }
            .takeIf { it >= 0 }
            ?: pending.fallbackIndex.coerceIn(0, cards.lastIndex)
        val desiredKey = cards[idx].key
        awaitComposeFrameOrYield()
        var landed = false
        for (attempt in 0 until 36) {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                gridState.scrollToItem(idx)
                awaitComposeFrameOrYield()
                continue
            }
            if (attempt == 3 || attempt == 10) {
                gridState.scrollToItem(idx)
                awaitComposeFrameOrYield()
            }
            val requested = runCatching { returnCardFocusRequester.requestFocus() }.isSuccess
            awaitComposeFrameOrYield()
            if (requested && latestGridFocused && latestFocusedCardKey == desiredKey) {
                awaitComposeFrameOrYield()
                if (latestGridFocused && latestFocusedCardKey == desiredKey) {
                    landed = true
                    break
                }
            }
            if (attempt >= 12) delay(16)
        }
        if (!landed) {
            onClearActiveReturnFocus()
            runCatching { contentFocusRequester.requestFocus() }
        }
        onReturnFocusConsumed?.invoke()
    }

    val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
    Column(modifier = modifier.fillMaxSize().padding(top = topPadding)) {
        ArkSectionTitle(
            title = "继续观看",
            rowFocused = if (profile.useFocusZoom) gridFocused else true,
            modifier = Modifier.padding(horizontal = dimens.pageMarginHorizontal),
        )
        Spacer(Modifier.height(12.dp))
        val gridBody: @Composable () -> Unit = {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(gridCols),
                contentPadding = PaddingValues(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = dimens.rowTopPadding,
                    bottom = bottomPadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged {
                        gridFocused = it.hasFocus
                        if (!it.hasFocus) focusedCardKey = null
                    },
            ) {
                gridItemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
                    val isFirstInRow = idx % gridCols == 0
                    val isLastInRow = idx % gridCols == gridCols - 1 || idx == cards.lastIndex
                    val topRowUpMod = if (idx < gridCols) {
                        Modifier.onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                onNavigateUpToTopBar()
                                true
                            } else false
                        }
                    } else Modifier
                    PersonalResumeCard(
                        card = card,
                        cardWidth = null,
                        rowFocused = gridFocused,
                        cardAppearance = cardAppearance,
                        cardFocusRequester = if (idx == 0) contentFocusRequester else null,
                        secondaryFocusRequester = if (idx == targetIdx) returnCardFocusRequester else null,
                        focusModifier = topRowUpMod,
                        onClick = {
                            onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, idx))
                            onItemClick(card)
                        },
                        onMoreClick = {
                            onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, idx))
                            onItemMoreClick(card)
                        },
                        onCardFocused = onBodyCardFocused,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                if (nowFocused) focusedCardKey = card.key
                                else if (focusedCardKey == card.key) focusedCardKey = null
                            }
                            .arkHorizontalRowBoundaryTrap(isFirst = isFirstInRow, isLast = isLastInRow),
                    )
                }
            }
        }
        if (profile.usePivotScroll) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) { gridBody() }
        } else {
            gridBody()
        }
    }
}
