package app.cineark.tv.feature.search

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.feature.home.DashboardTopBar
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import androidx.compose.foundation.layout.BoxScope

@Composable
internal fun BoxScope.SearchNavigation(
    accountState: AccountUiState,
    canFocus: Boolean,
    topBarRequesters: List<FocusRequester>,
    onItemFocused: (Int) -> Unit = {},
    onFocusChanged: (Boolean) -> Unit,
    focusRequester: FocusRequester,
    onTabSelected: (DashboardTab) -> Unit,
    onSettingsClick: () -> Unit,
    onAccountClick: () -> Unit,
) {
    val dimens = LocalArkDimens.current
    DashboardTopBar(
        selectedTab = null, searchSelected = true,
        accountLabel = accountState.activeServer?.name?.takeIf { it.isNotBlank() },
        accountAvatarUrl = accountState.activeServer?.avatarUrl,
        canFocus = canFocus, onTabSelected = onTabSelected,
        onSearchClick = { runCatching { focusRequester.requestFocus() } },
        onSettingsClick = onSettingsClick, onAccountClick = onAccountClick,
        itemFocusRequesters = topBarRequesters,
        onItemFocused = onItemFocused,
        onFocusChanged = onFocusChanged,
        modifier = Modifier.align(Alignment.TopStart).fillMaxWidth()
            .padding(horizontal = dimens.pageMarginHorizontal, vertical = 18.dp)
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                    runCatching { focusRequester.requestFocus() }.isSuccess
                } else false
            },
    )
}
