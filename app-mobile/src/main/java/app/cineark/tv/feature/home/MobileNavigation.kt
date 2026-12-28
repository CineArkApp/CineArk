package app.cineark.tv.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalExpandedGridTarget

@Composable
internal fun BoxScope.DashboardTopAndBottomChrome(
    selectedTab: DashboardTab,
    effectiveListState: LazyListState,
    personalExpandedGrid: PersonalExpandedGridTarget?,
    hasModal: Boolean,
    blockTopBarForBodyReturn: Boolean = false,
    topBarFocused: Boolean,
    requestingTopBarFocus: Boolean,
    topBarRequesters: List<FocusRequester>,
    accountLabel: String?,
    accountAvatarUrl: String?,
    onTabSelected: (DashboardTab) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAccountClick: () -> Unit,
    onSaveTopBarFocus: (Int) -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onTopBarItemFocused: (Int) -> Unit,
    onTopBarFocusChanged: (Boolean) -> Unit,
) {
    val dimens = LocalArkDimens.current
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val collapseAfter = with(LocalDensity.current) { 24.dp.roundToPx() }
    val showCompactBar by remember(selectedTab, effectiveListState, collapseAfter) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME ||
                effectiveListState.lastScrolledBackward ||
                (effectiveListState.firstVisibleItemIndex == 0 &&
                    effectiveListState.firstVisibleItemScrollOffset < collapseAfter)
        }
    }
    AnimatedVisibility(
        visible = showCompactBar && personalExpandedGrid == null,
        modifier = Modifier.align(Alignment.TopStart),
        enter = slideInVertically(tween(200)) { -it } + fadeIn(tween(160)),
        exit = slideOutVertically(tween(160)) { -it } + fadeOut(tween(140)),
    ) {
        DashboardCompactTopBar(
            accountLabel = accountLabel,
            accountAvatarUrl = accountAvatarUrl,
            onAccountClick = {
                onSaveTopBarFocus(TOPBAR_IDX_ACCOUNT)
                onAccountClick()
            },
            onSettingsClick = {
                onSaveTopBarFocus(TOPBAR_IDX_SETTINGS)
                onSettingsClick()
            },
            modifier = Modifier
                .fillMaxWidth()
                .background(MobileTopBarScrimBrush)
                .horizontalDisplayCutoutPadding()
                .padding(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = compactTopSafe,
                    bottom = 16.dp,
                ),
        )
    }
    if (personalExpandedGrid == null) {
        DashboardMobileBottomBar(
            selectedTab = selectedTab,
            onTabSelected = { tab ->
                onReturnFocusConsumed?.invoke()
                onTabSelected(tab)
            },
            onSearchClick = {
                onSaveTopBarFocus(TOPBAR_IDX_SEARCH)
                onSearchClick()
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
