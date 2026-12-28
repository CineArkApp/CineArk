package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.theme.ArkSectionTitle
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
    LaunchedEffect(returnFocus) {
        if (returnFocus != null) {
            onClearActiveReturnFocus()
            onReturnFocusConsumed?.invoke()
        }
    }
    LazyColumn(
        state = historyListState,
        modifier = modifier.fillMaxSize().padding(top = topPadding),
        contentPadding = PaddingValues(
            start = dimens.pageMarginHorizontal,
            end = dimens.pageMarginHorizontal,
            top = 4.dp,
            bottom = bottomPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "single_history_header") {
            ArkSectionTitle(
                title = "继续观看",
                rowFocused = true,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        itemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
            MobileHistoryListCard(
                card = card,
                onClick = {
                    onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, idx))
                    onItemClick(card)
                },
                onMoreClick = { onItemMoreClick(card) },
            )
        }
    }
}
