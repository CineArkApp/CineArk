package app.cineark.tv.feature.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import app.cineark.tv.feature.home.DashboardMobileBottomBar
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import androidx.compose.foundation.layout.BoxScope

@Composable
internal fun BoxScope.SearchNavigation(
    accountState: AccountUiState,
    canFocus: Boolean,
    topBarRequesters: List<FocusRequester>,
    onFocusChanged: (Boolean) -> Unit,
    focusRequester: FocusRequester,
    onTabSelected: (DashboardTab) -> Unit,
    onSettingsClick: () -> Unit,
    onAccountClick: () -> Unit,
    showMobileBottomDock: Boolean,
) {
    if (showMobileBottomDock) {
        DashboardMobileBottomBar(
            selectedTab = null,
            searchSelected = true,
            onTabSelected = onTabSelected,
            onSearchClick = { runCatching { focusRequester.requestFocus() } },
            onSettingsClick = onSettingsClick,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
