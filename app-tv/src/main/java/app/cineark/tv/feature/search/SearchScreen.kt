package app.cineark.tv.feature.search

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.feature.home.TOPBAR_IDX_ACCOUNT
import app.cineark.tv.feature.home.TOPBAR_IDX_SEARCH
import app.cineark.tv.feature.home.TOPBAR_IDX_SETTINGS
import app.cineark.tv.feature.home.TOPBAR_ITEM_COUNT
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.SearchUiState
import app.cineark.tv.feature.state.formatSearchWarning
import app.cineark.tv.feature.state.personalServers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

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
    val hasInitialResults = searchState.serverSearchResults.isNotEmpty() || searchState.searchResults.isNotEmpty()
    val isTopBarReturn = returnFocus?.rowKey == SEARCH_RETURN_TOPBAR_ROW_KEY
    var resultReturnPending by remember {
        mutableStateOf(profile.isTv && returnFocus != null && !isTopBarReturn && hasInitialResults)
    }
    LaunchedEffect(returnFocus, hasInitialResults) {
        if (returnFocus == null || returnFocus.rowKey == SEARCH_RETURN_TOPBAR_ROW_KEY || !hasInitialResults) {
            resultReturnPending = false
        }
    }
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
    var focusedTopBarIndex by remember { mutableStateOf<Int?>(null) }
    var resultsPaneFocused by remember { mutableStateOf(false) }
    val latestTopBarFocused by rememberUpdatedState(topBarFocused)
    val latestFocusedTopBarIndex by rememberUpdatedState(focusedTopBarIndex)
    val latestResultsPaneFocused by rememberUpdatedState(resultsPaneFocused)
    var pendingHistoryAutoFocusQuery by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(topBarFocused) {
        if (topBarFocused) pendingHistoryAutoFocusQuery = null
    }
    var wasExternalOverlay by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val submitSearch: () -> Unit = {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) { keyboardController?.hide(); onSearch(trimmed) }
    }
    // 从详情页返回已有结果的搜索页时，跳过首帧重复 scheduleSearch，防止取消过在途搜索或某离线服失败时 320ms 后重刷冲掉返回焦点。
    val initialQueryWithResults = remember { if (hasInitialResults) query.trim() else null }
    var skippedInitialRemountSearch by remember { mutableStateOf(false) }
    LaunchedEffect(query.trim()) {
        val trimmed = query.trim()
        if (!skippedInitialRemountSearch && initialQueryWithResults != null && trimmed == initialQueryWithResults) {
            skippedInitialRemountSearch = true
            return@LaunchedEffect
        }
        skippedInitialRemountSearch = true
        onQueryEdited(query)
    }
    DisposableEffect(Unit) { onDispose { onCancelSearch() } }
    LaunchedEffect(profile.isTv, hasExternalOverlay) {
        if (!profile.isTv || hasExternalOverlay) return@LaunchedEffect
        if (returnFocus != null &&
            (returnFocus.rowKey == SEARCH_RETURN_TOPBAR_ROW_KEY ||
                searchState.serverSearchResults.isNotEmpty() || searchState.searchResults.isNotEmpty())
        ) {
            return@LaunchedEffect
        }
        withFrameNanos { }
        if (query.isBlank() || (searchState.serverSearchResults.isEmpty() && searchState.searchResults.isEmpty())) {
            runCatching { focusRequester.requestFocus() }
        } else {
            for (attempt in 0 until 16) {
                val ok = runCatching { firstResultFocus.requestFocus() }.isSuccess
                withFrameNanos { }
                if (ok && latestResultsPaneFocused) break
                if (attempt >= 5) delay(16)
            }
        }
    }
    LaunchedEffect(returnFocus, hasExternalOverlay, profile.isTv) {
        if (!profile.isTv || hasExternalOverlay) return@LaunchedEffect
        val pending = returnFocus?.takeIf { it.rowKey == SEARCH_RETURN_TOPBAR_ROW_KEY } ?: return@LaunchedEffect
        val idx = pending.cardKey.toIntOrNull()?.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
            ?: pending.fallbackIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
        for (attempt in 0 until 16) {
            withFrameNanos { }
            runCatching { topBarRequesters[idx].requestFocus() }
            withFrameNanos { }
            if (latestTopBarFocused && latestFocusedTopBarIndex == idx) break
            delay(24)
        }
        onReturnFocusConsumed?.invoke()
    }
    LaunchedEffect(hasExternalOverlay, profile.isTv) {
        if (hasExternalOverlay) { wasExternalOverlay = true; return@LaunchedEffect }
        if (wasExternalOverlay) {
            wasExternalOverlay = false
            if (profile.isTv && returnFocus?.rowKey != SEARCH_RETURN_TOPBAR_ROW_KEY) {
                for (attempt in 0 until 10) {
                    withFrameNanos { }
                    runCatching { topBarRequesters[TOPBAR_IDX_ACCOUNT].requestFocus() }
                    withFrameNanos { }
                    if (latestTopBarFocused && latestFocusedTopBarIndex == TOPBAR_IDX_ACCOUNT) return@LaunchedEffect
                    delay(25)
                }
                runCatching { focusRequester.requestFocus() }
            }
        }
    }
    Box(modifier.fillMaxSize().background(ArkBgDeep)) {
        Column(Modifier.fillMaxSize().padding(top = 94.dp)) {
            val trimmedQuery = query.trim()
            val hasResults = searchState.serverSearchResults.isNotEmpty() || searchState.searchResults.isNotEmpty()
            val hasSearchHistory = trimmedQuery.isEmpty() && searchState.searchHistory.isNotEmpty()
            val isSearchingCurrent = searchState.searchLoading || (trimmedQuery.isNotEmpty() && trimmedQuery != searchState.lastSearchQuery)
            LaunchedEffect(
                pendingHistoryAutoFocusQuery,
                searchState.searchLoading,
                searchState.lastSearchQuery,
                searchState.searchError,
                hasResults,
                profile.isTv,
            ) {
                val pending = pendingHistoryAutoFocusQuery ?: return@LaunchedEffect
                if (trimmedQuery != pending) {
                    pendingHistoryAutoFocusQuery = null
                    return@LaunchedEffect
                }
                if (searchState.lastSearchQuery != pending) return@LaunchedEffect
                // 多服并行搜索时，一旦快服已发布首批结果即立刻落焦首卡（不必苦等慢/离线服超时结束 searchLoading）；
                // 若尚无结果则继续等待全部服务器结束，无结果或报错时稳留搜索框。
                if (!hasResults && searchState.searchLoading) return@LaunchedEffect
                if (!profile.isTv || !hasResults || searchState.searchError != null || latestTopBarFocused) {
                    pendingHistoryAutoFocusQuery = null
                    return@LaunchedEffect
                }
                // 必须在 requestFocus() 完成后再清空 pendingHistoryAutoFocusQuery，
                // 否则提前改动 LaunchedEffect 自身 Key 会在下帧 withFrameNanos 处直接取消协程。
                var focused = false
                for (attempt in 0 until 20) {
                    withFrameNanos { }
                    if (latestTopBarFocused) break
                    val ok = runCatching { firstResultFocus.requestFocus() }.isSuccess
                    withFrameNanos { }
                    if (ok && latestResultsPaneFocused) {
                        focused = true
                        break
                    }
                    if (attempt >= 6) delay(16)
                }
                if (focused || latestTopBarFocused || !searchState.searchLoading) {
                    pendingHistoryAutoFocusQuery = null
                }
            }
            val moveDownFromSearchField: () -> Unit = {
                keyboardController?.hide()
                when {
                    showMultiServerControls -> runCatching { searchControlsFirstFocus.requestFocus() }
                    hasResults -> runCatching { firstResultFocus.requestFocus() }
                    hasSearchHistory -> runCatching { firstHistoryFocus.requestFocus() }
                }
            }
            ArkSearchField(
                query = query, searching = searchState.searchLoading, focusRequester = focusRequester,
                onValueChange = setQuery, onSearch = submitSearch,
                onClear = {
                    if (profile.isTv) runCatching { focusRequester.requestFocus() }
                    setQuery("")
                    onClearSearch()
                    if (profile.isTv) {
                        scope.launch {
                            withFrameNanos { }
                            runCatching { focusRequester.requestFocus() }
                        }
                    }
                },
                onMoveUp = { keyboardController?.hide(); runCatching { topBarRequesters[TOPBAR_IDX_SEARCH].requestFocus() } },
                onMoveDown = moveDownFromSearchField,
                modifier = Modifier.padding(horizontal = dimens.pageMarginHorizontal),
            )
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
                        .padding(top = 12.dp, bottom = 14.dp),
                )
            } else {
                Spacer(Modifier.height(26.dp))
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
                isSearchingCurrent = isSearchingCurrent, isTv = profile.isTv,
                showMultiServerControls = showMultiServerControls, showCardServerBadge = showCardServerBadge,
                firstHistoryFocus = firstHistoryFocus, firstResultFocus = firstResultFocus,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                resultsListState = effectiveResultsListState,
                rowListStates = effectiveRowListStates,
                returnFocus = returnFocus,
                onSaveReturnFocus = onSaveReturnFocus,
                onReturnFocusConsumed = onReturnFocusConsumed,
                onResultsFocusSettled = { resultReturnPending = false },
                onResultsFocusChanged = { resultsPaneFocused = it },
                onFallbackToSearchField = { runCatching { focusRequester.requestFocus() } },
                showCardWatchIndicators = showCardWatchIndicators, showCardRatings = showCardRatings,
                cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                unpinLeftFocus = unpinLeftFocus,
                onSelectHistory = { term ->
                    val normalized = term.trim()
                    if (profile.isTv) {
                        // 在 SearchHistorySection 卸载前同步交接焦点给搜索框，彻底阻断焦点逃逸回顶栏「账号」
                        runCatching { focusRequester.requestFocus() }
                    }
                    setQuery(term)
                    pendingHistoryAutoFocusQuery = if (profile.isTv && normalized.isNotEmpty()) normalized else null
                    keyboardController?.hide()
                    onSearch(term)
                },
                onRemoveHistory = { term ->
                    val removingLast = searchState.searchHistory.size <= 1
                    onRemoveSearchHistory(term)
                    if (profile.isTv && removingLast) scope.launch { yield(); runCatching { focusRequester.requestFocus() } }
                },
                onClearHistory = {
                    onClearSearchHistory()
                    if (profile.isTv) scope.launch { yield(); runCatching { focusRequester.requestFocus() } }
                },
                onMoveUpFromHistoryHeader = {
                    runCatching { (if (showMultiServerControls) searchControlsFirstFocus else focusRequester).requestFocus() }
                },
                onPick = onPick, onPickLibraryItem = onPickLibraryItem, onPickCrossServerItem = onPickCrossServerItem,
            )
        }
        SearchNavigation(
            accountState = accountState,
            canFocus = !hasExternalOverlay && !resultReturnPending,
            topBarRequesters = topBarRequesters,
            onItemFocused = { focusedTopBarIndex = it },
            onFocusChanged = {
                topBarFocused = it
                if (!it) focusedTopBarIndex = null
            },
            focusRequester = focusRequester,
            onTabSelected = onTabSelected,
            onSettingsClick = {
                onSaveReturnFocus?.invoke(
                    SearchReturnFocus(SEARCH_RETURN_TOPBAR_ROW_KEY, TOPBAR_IDX_SETTINGS.toString(), TOPBAR_IDX_SETTINGS),
                )
                onSettingsClick()
            },
            onAccountClick = {
                onSaveReturnFocus?.invoke(
                    SearchReturnFocus(SEARCH_RETURN_TOPBAR_ROW_KEY, TOPBAR_IDX_ACCOUNT.toString(), TOPBAR_IDX_ACCOUNT),
                )
                onAccountClick()
            },
        )
    }
}
