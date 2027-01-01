package app.cineark.tv.feature.home

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalExpandedGridTarget

@Composable
internal fun BoxScope.DashboardTopAndBottomChrome(
    selectedTab: DashboardTab,
    effectiveListState: LazyListState,
    personalExpandedGrid: PersonalExpandedGridTarget?,
    hasModal: Boolean,
    showCompactBar: Boolean = false,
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
    // 移动端已彻底移除首页顶部悬浮服务器/设置栏，海报 0 遮挡；全部入口收口到底部 4 键胶囊坞。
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
            onSettingsClick = {
                onSaveTopBarFocus(TOPBAR_IDX_SETTINGS)
                onSettingsClick()
            },
            hubTargetTab = hubTargetTab,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
