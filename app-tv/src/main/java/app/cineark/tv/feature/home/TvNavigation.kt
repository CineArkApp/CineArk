package app.cineark.tv.feature.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalExpandedGridTarget

@Composable
internal fun BoxScope.DashboardTopAndBottomChrome(
    selectedTab: DashboardTab,
    effectiveListState: LazyListState,
    personalExpandedGrid: PersonalExpandedGridTarget?,
    hasModal: Boolean,
    trailerImmersive: Boolean = false,
    hubTargetTab: DashboardTab = DashboardTab.HISTORY,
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
    val latestTopBarFocused by rememberUpdatedState(topBarFocused)
    val latestRequestingTopBarFocus by rememberUpdatedState(requestingTopBarFocus)
    val showTopBar by remember(selectedTab, effectiveListState) {
        derivedStateOf {
            shouldShowDashboardTopBar(
                selectedTab = selectedTab,
                firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                topBarFocused = latestTopBarFocused,
            )
        }
    }
    val topBarCanFocus by remember(selectedTab, effectiveListState, hasModal, blockTopBarForBodyReturn) {
        derivedStateOf {
            !hasModal && !blockTopBarForBodyReturn && canDashboardTopBarAcceptFocus(
                selectedTab = selectedTab,
                firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                topBarFocused = latestTopBarFocused,
                requestingTopBarFocus = latestRequestingTopBarFocus,
            )
        }
    }
    val showChrome = showTopBar && personalExpandedGrid == null && !trailerImmersive
    val topBarAlphaState = animateFloatAsState(
        targetValue = if (showChrome) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (trailerImmersive) 420 else 150,
            easing = FastOutSlowInEasing,
        ),
        label = "dashboardTopBarAlpha",
    )
    val topBarTranslationYState = animateFloatAsState(
        targetValue = if (showTopBar && personalExpandedGrid == null) 0f else with(LocalDensity.current) { -55.dp.toPx() },
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "dashboardTopBarTranslateY",
    )
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .height(96.dp)
            .graphicsLayer {
                alpha = topBarAlphaState.value
                translationY = topBarTranslationYState.value
            }
            .background(TopBarScrimBrush),
    )
    DashboardTopBar(
        selectedTab = selectedTab,
        onTabSelected = { tab ->
            onReturnFocusConsumed?.invoke()
            onTabSelected(tab)
        },
        onSearchClick = {
            val fallbackIdx = if (isDashboardHubTab(selectedTab)) TOPBAR_IDX_HUB else TOPBAR_IDX_HOME
            onSaveTopBarFocus(fallbackIdx)
            onSearchClick()
        },
        onSettingsClick = {
            onSaveTopBarFocus(TOPBAR_IDX_SETTINGS)
            onSettingsClick()
        },
        onAccountClick = {
            onSaveTopBarFocus(TOPBAR_IDX_ACCOUNT)
            onAccountClick()
        },
        hubTargetTab = hubTargetTab,
        accountLabel = accountLabel,
        accountAvatarUrl = accountAvatarUrl,
        canFocus = topBarCanFocus,
        itemFocusRequesters = topBarRequesters,
        onItemFocused = onTopBarItemFocused,
        onFocusChanged = onTopBarFocusChanged,
        modifier = Modifier
            .align(Alignment.TopStart)
            .fillMaxWidth()
            .padding(horizontal = dimens.pageMarginHorizontal, vertical = 18.dp)
            .graphicsLayer {
                alpha = topBarAlphaState.value
                translationY = topBarTranslationYState.value
            },
    )
}
