package app.cineark.tv.feature.search

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.feature.home.TOPBAR_ITEM_COUNT
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.SearchUiState
import app.cineark.tv.feature.state.formatSearchWarning
import app.cineark.tv.feature.state.personalServers

internal val SearchFieldShape = RoundedCornerShape(10.dp)
internal val SearchPillShape = RoundedCornerShape(50)
internal val SearchServerBadgeShape = RoundedCornerShape(6.dp)
internal val SearchFocusScaleSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 700f,
)

internal fun shouldShowSearchMultiServerRow(servers: List<MediaServer>): Boolean =
    servers.size > 1

internal fun shouldShowSearchCardServerBadge(
    servers: List<MediaServer>,
    crossServerSearch: Boolean,
    searchServerScopeId: String?,
): Boolean = servers.size > 1 && crossServerSearch && searchServerScopeId == null

/**
 * 媒体搜索页。
 * 数据消费 SearchUiState / AccountUiState 领域切片，避免跨领域无关重组。
 */
@Composable
fun SearchScreen(
    searchState: SearchUiState,
    accountState: AccountUiState,
    onSearch: (String) -> Unit,
    onQueryEdited: (String) -> Unit,
    onCancelSearch: () -> Unit,
    modifier: Modifier = Modifier,
    onClearSearch: () -> Unit = {},
    onRemoveSearchHistory: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    onPick: (TmdbProvider.SearchHit) -> Unit,
    onPickLibraryItem: (LibraryItem) -> Unit = {},
    onPickCrossServerItem: (MediaServer, LibraryItem) -> Unit = { _, item -> onPickLibraryItem(item) },
    onBack: () -> Unit,
    onTabSelected: (DashboardTab) -> Unit = { onBack() },
    onSettingsClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    hasExternalOverlay: Boolean = false,
    crossServerSearch: Boolean = false,
    onToggleCrossServerSearch: (Boolean) -> Unit = {},
    onSelectSearchServerScope: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    externalQuery: String? = null,
    onQueryChange: ((String) -> Unit)? = null,
    resultsListState: LazyListState? = null,
    rowListStates: MutableMap<String, LazyListState>? = null,
    returnFocus: SearchReturnFocus? = null,
    onSaveReturnFocus: ((SearchReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val showMobileBottomDock = !imeVisible
    var localQuery by remember { mutableStateOf("") }
    val query = externalQuery ?: localQuery
    val setQuery: (String) -> Unit = { next ->
        if (next != query) onReturnFocusConsumed?.invoke()
        localQuery = next
        onQueryChange?.invoke(next)
    }
    val internalResultsListState = rememberLazyListState()
    val effectiveResultsListState = resultsListState ?: internalResultsListState
    val internalRowListStates = remember { mutableMapOf<String, LazyListState>() }
    val effectiveRowListStates = rowListStates ?: internalRowListStates
    val searchServers = remember(accountState.activeServer, accountState.servers, accountState.isolatedAccountMode) {
        accountState.personalServers()
    }
    val showMultiServerControls = shouldShowSearchMultiServerRow(searchServers)
    val showCardServerBadge = shouldShowSearchCardServerBadge(searchServers, crossServerSearch, searchState.searchServerScopeId)
    val focusRequester = remember { FocusRequester() }
    val searchControlsFirstFocus = remember { FocusRequester() }
    val firstHistoryFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val topBarRequesters = remember { List(TOPBAR_ITEM_COUNT) { FocusRequester() } }
    var topBarFocused by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val submitSearch: () -> Unit = {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) { keyboardController?.hide(); onSearch(trimmed) }
    }
    val hasInitialResults = searchState.serverSearchResults.isNotEmpty() || searchState.searchResults.isNotEmpty()
    // 从详情页返回重建且已有搜索结果时，跳过首次挂载自动触发的 onQueryEdited，避免 320ms 后误重搜重置列表。
    var skippedInitialRemountSearch by remember { mutableStateOf(false) }
    LaunchedEffect(query.trim()) {
        if (!skippedInitialRemountSearch) {
            skippedInitialRemountSearch = true
            if (query.trim().isNotEmpty() && hasInitialResults) return@LaunchedEffect
        }
        onQueryEdited(query)
    }
    DisposableEffect(Unit) { onDispose { onCancelSearch() } }
    Box(modifier.fillMaxSize().background(ArkBgDeep)) {
        Column(Modifier.fillMaxSize()) {
            val trimmedQuery = query.trim()
            val hasResults = searchState.serverSearchResults.isNotEmpty() || searchState.searchResults.isNotEmpty()
            val hasSearchHistory = trimmedQuery.isEmpty() && searchState.searchHistory.isNotEmpty()
            val isSearchingCurrent = searchState.searchLoading || (trimmedQuery.isNotEmpty() && trimmedQuery != searchState.lastSearchQuery)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalDisplayCutoutPadding().padding(
                    start = dimens.pageMarginHorizontal, end = dimens.pageMarginHorizontal,
                    top = rememberCompactTopSafePadding(extra = 8.dp), bottom = if (showMultiServerControls) 8.dp else 10.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (resolveShouldShowPageBackButton(profile) || profile.isMobileLayout || profile.formFactor == ArkFormFactor.TABLET) ArkCompactBackButton(onClick = onBack)
                ArkSearchField(
                    query = query, searching = searchState.searchLoading, focusRequester = focusRequester,
                    onValueChange = setQuery, onSearch = submitSearch,
                    onClear = { setQuery(""); onClearSearch() },
                    modifier = Modifier.weight(1f),
                )
            }
            if (showMultiServerControls) {
                SearchMultiServerControlRow(
                    servers = searchServers, activeServerId = accountState.activeServer?.id,
                    crossServerSearch = crossServerSearch, selectedServerScopeId = searchState.searchServerScopeId,
                    failedServerIds = if (trimmedQuery.isNotEmpty() && !isSearchingCurrent) searchState.failedSearchServers.toSet() else emptySet(),
                    firstControlFocus = searchControlsFirstFocus,
                    onToggleCrossServer = { onToggleCrossServerSearch(!crossServerSearch) },
                    onSelectScope = onSelectSearchServerScope,
                    onMoveUp = { runCatching { focusRequester.requestFocus() } },
                    onMoveDown = {
                        when {
                            hasResults -> runCatching { firstResultFocus.requestFocus() }
                            hasSearchHistory -> runCatching { firstHistoryFocus.requestFocus() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                        .horizontalDisplayCutoutPadding()
                        .padding(top = 2.dp, bottom = 8.dp),
                )
            } else {
                Spacer(Modifier.height(10.dp))
            }
            if (trimmedQuery.isNotEmpty() && !isSearchingCurrent && searchState.searchError == null) {
                formatSearchWarning(accountState.servers, searchState.failedSearchServers)?.let { warning ->
                    Text(
                        warning,
                        modifier = Modifier.padding(horizontal = dimens.pageMarginHorizontal, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = ArkAccentGold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SearchResultsContentBody(
                searchState = searchState, trimmedQuery = trimmedQuery, hasResults = hasResults,
                isSearchingCurrent = isSearchingCurrent, isCompactMobile = true,
                showMultiServerControls = showMultiServerControls, showCardServerBadge = showCardServerBadge,
                showMobileBottomDock = showMobileBottomDock, navBarBottom = navBarBottom,
                firstHistoryFocus = firstHistoryFocus, firstResultFocus = firstResultFocus,
                resultsListState = effectiveResultsListState,
                rowListStates = effectiveRowListStates,
                returnFocus = returnFocus,
                onSaveReturnFocus = onSaveReturnFocus,
                onReturnFocusConsumed = onReturnFocusConsumed,
                showCardWatchIndicators = showCardWatchIndicators, showCardRatings = showCardRatings,
                cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                unpinLeftFocus = unpinLeftFocus,
                onSelectHistory = { term -> setQuery(term); keyboardController?.hide(); onSearch(term) },
                onRemoveHistory = onRemoveSearchHistory,
                onClearHistory = onClearSearchHistory,
                onMoveUpFromHistoryHeader = {
                    runCatching { (if (showMultiServerControls) searchControlsFirstFocus else focusRequester).requestFocus() }
                },
                onPick = onPick, onPickLibraryItem = onPickLibraryItem, onPickCrossServerItem = onPickCrossServerItem,
            )
        }
        SearchNavigation(
            accountState, !hasExternalOverlay, topBarRequesters,
            { topBarFocused = it }, focusRequester, onTabSelected, onSettingsClick,
            onAccountClick, showMobileBottomDock,
        )
    }
}
