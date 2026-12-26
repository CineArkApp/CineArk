package app.cineark.tv.feature.search

import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import app.cineark.tv.feature.home.DashboardMobileBottomBar
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.home.DashboardTopBar
import app.cineark.tv.feature.state.SearchUiState
import app.cineark.tv.feature.home.TOPBAR_IDX_ACCOUNT
import app.cineark.tv.feature.home.TOPBAR_IDX_SEARCH
import app.cineark.tv.feature.home.TOPBAR_ITEM_COUNT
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
 *
 * 布局说明：
 * - 全宽输入框（左右安全距 58dp，高 47dp，圆角 10dp）：
 *   失焦使用 CineArk 深色控件底与细描边；聚焦提亮并切换为语义焦点描边；
 *   有输入文字后右侧出现 22dp 圆形清除 × 按钮。
 * - 空态：屏幕正中大号暗灰放大镜 + "搜索电影、剧集..."。
 * - 结果态：按类型分组的横向 2:3 海报书架（每行 6 张 248×372px≈124×186dp + 第 7 张探头，
 *   聚焦行才展开片名）。
 * 数据消费 SearchUiState / AccountUiState 领域切片，避免跨领域无关重组。
 */
@Composable
fun SearchScreen(
    searchState: SearchUiState,
    accountState: AccountUiState,
    onSearch: (String) -> Unit,
    onQueryEdited: (String) -> Unit,
    onCancelSearch: () -> Unit,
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
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val showMobileBottomDock = isCompactMobile && !imeVisible
    var localQuery by remember { mutableStateOf("") }
    val query = externalQuery ?: localQuery
    val setQuery: (String) -> Unit = { next ->
        localQuery = next
        onQueryChange?.invoke(next)
    }
    val searchServers = remember(accountState.activeServer, accountState.servers, accountState.isolatedAccountMode) { accountState.personalServers() }
    val showMultiServerControls = shouldShowSearchMultiServerRow(searchServers)
    val showCardServerBadge = shouldShowSearchCardServerBadge(
        servers = searchServers,
        crossServerSearch = crossServerSearch,
        searchServerScopeId = searchState.searchServerScopeId,
    )
    val focusRequester = remember { FocusRequester() }
    val searchControlsFirstFocus = remember { FocusRequester() }
    val firstHistoryFocus = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val topBarRequesters = remember { List(TOPBAR_ITEM_COUNT) { FocusRequester() } }
    var topBarFocused by remember { mutableStateOf(false) }
    var wasExternalOverlay by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val submitSearch: () -> Unit = {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            keyboardController?.hide()
            onSearch(trimmed)
        }
    }
    LaunchedEffect(query.trim()) { onQueryEdited(query) }
    DisposableEffect(Unit) { onDispose { onCancelSearch() } }
    // 首次进入无结果时仅在 TV 端自动聚焦输入框；触屏端由用户点击直输避免突然弹键盘。
    LaunchedEffect(profile.isTv) {
        if (!profile.isTv || hasExternalOverlay) return@LaunchedEffect
        if (query.isBlank() || (searchState.serverSearchResults.isEmpty() && searchState.searchResults.isEmpty())) {
            runCatching { focusRequester.requestFocus() }
        } else {
            runCatching { firstResultFocus.requestFocus() }
        }
    }
    LaunchedEffect(hasExternalOverlay, profile.isTv, isCompactMobile) {
        if (hasExternalOverlay) {
            wasExternalOverlay = true
            return@LaunchedEffect
        }
        if (wasExternalOverlay) {
            wasExternalOverlay = false
            if (profile.isTv && !isCompactMobile) {
                for (attempt in 0 until 10) {
                    yield()
                    runCatching { topBarRequesters[TOPBAR_IDX_ACCOUNT].requestFocus() }
                    yield()
                    if (topBarFocused) return@LaunchedEffect
                    delay(25)
                }
                runCatching { focusRequester.requestFocus() }
            }
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep),
    ) {
        if (!isCompactMobile) {
            // 共享三段式无框影院顶栏（右侧搜索胶囊呈高亮选中态）。
            DashboardTopBar(
                selectedTab = null,
                searchSelected = true,
                accountLabel = accountState.activeServer?.name?.takeIf { it.isNotBlank() },
                accountAvatarUrl = accountState.activeServer?.avatarUrl,
                canFocus = !hasExternalOverlay,
                onTabSelected = onTabSelected,
                onSearchClick = { runCatching { focusRequester.requestFocus() } },
                onSettingsClick = onSettingsClick,
                onAccountClick = onAccountClick,
                itemFocusRequesters = topBarRequesters,
                onFocusChanged = { topBarFocused = it },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = dimens.pageMarginHorizontal, vertical = 18.dp)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                            runCatching { focusRequester.requestFocus() }.isSuccess
                        } else false
                    },
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = if (isCompactMobile) 0.dp else 110.dp),
        ) {
            val trimmedQuery = query.trim()
            val hasResults = searchState.serverSearchResults.isNotEmpty() || searchState.searchResults.isNotEmpty()
            val hasSearchHistory = trimmedQuery.isEmpty() && searchState.searchHistory.isNotEmpty()
            val isSearchingCurrent = searchState.searchLoading || (trimmedQuery.isNotEmpty() && trimmedQuery != searchState.lastSearchQuery)
            val moveDownFromSearchField: () -> Unit = {
                keyboardController?.hide()
                when {
                    showMultiServerControls -> runCatching { searchControlsFirstFocus.requestFocus() }
                    hasResults -> runCatching { firstResultFocus.requestFocus() }
                    hasSearchHistory -> runCatching { firstHistoryFocus.requestFocus() }
                }
            }
            if (isCompactMobile) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalDisplayCutoutPadding()
                        .padding(
                            start = dimens.pageMarginHorizontal,
                            end = dimens.pageMarginHorizontal,
                            top = rememberCompactTopSafePadding(extra = 8.dp),
                            bottom = if (showMultiServerControls) 8.dp else 10.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (resolveShouldShowPageBackButton(profile)) {
                        ArkCompactBackButton(onClick = onBack)
                    }
                    ArkSearchField(
                        query = query,
                        searching = searchState.searchLoading,
                        focusRequester = focusRequester,
                        onValueChange = setQuery,
                        onSearch = submitSearch,
                        onClear = {
                            setQuery("")
                            onClearSearch()
                        },
                        onMoveUp = {},
                        onMoveDown = moveDownFromSearchField,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                ArkSearchField(
                    query = query,
                    searching = searchState.searchLoading,
                    focusRequester = focusRequester,
                    onValueChange = setQuery,
                    onSearch = submitSearch,
                    onClear = {
                        setQuery("")
                        onClearSearch()
                    },
                    onMoveUp = {
                        keyboardController?.hide()
                        runCatching { topBarRequesters[TOPBAR_IDX_SEARCH].requestFocus() }
                    },
                    onMoveDown = moveDownFromSearchField,
                    modifier = Modifier.padding(horizontal = dimens.pageMarginHorizontal),
                )
            }
            if (showMultiServerControls) {
                SearchMultiServerControlRow(
                    servers = searchServers,
                    activeServerId = accountState.activeServer?.id,
                    crossServerSearch = crossServerSearch,
                    selectedServerScopeId = searchState.searchServerScopeId,
                    failedServerIds = if (trimmedQuery.isNotEmpty() && !isSearchingCurrent) {
                        searchState.failedSearchServers.toSet()
                    } else {
                        emptySet()
                    },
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isCompactMobile) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                        .padding(
                            top = if (isCompactMobile) 2.dp else 12.dp,
                            bottom = if (isCompactMobile) 8.dp else 14.dp,
                        ),
                )
            } else {
                Spacer(Modifier.height(if (isCompactMobile) 10.dp else 26.dp))
            }
            if (trimmedQuery.isNotEmpty() && !isSearchingCurrent && searchState.searchError == null) {
                formatSearchWarning(accountState.servers, searchState.failedSearchServers)?.let { warning ->
                    Text(
                        warning,
                        modifier = Modifier.padding(horizontal = dimens.pageMarginHorizontal, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkAccentGold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when {
                trimmedQuery.isEmpty() && searchState.searchHistory.isNotEmpty() -> SearchHistorySection(
                    history = searchState.searchHistory,
                    isCompactMobile = isCompactMobile,
                    isTv = profile.isTv,
                    firstItemFocus = firstHistoryFocus,
                    bottomPadding = if (showMobileBottomDock) 112.dp + navBarBottom else 32.dp,
                    onSelect = { term ->
                        setQuery(term)
                        keyboardController?.hide()
                        onSearch(term)
                    },
                    onRemove = { term ->
                        val removingLast = searchState.searchHistory.size <= 1
                        onRemoveSearchHistory(term)
                        if (profile.isTv && removingLast) {
                            scope.launch {
                                yield()
                                runCatching { focusRequester.requestFocus() }
                            }
                        }
                    },
                    onClearAll = {
                        onClearSearchHistory()
                        if (profile.isTv) {
                            scope.launch {
                                yield()
                                runCatching { focusRequester.requestFocus() }
                            }
                        }
                    },
                    onMoveUpFromHeader = {
                        if (showMultiServerControls) {
                            runCatching { searchControlsFirstFocus.requestFocus() }
                        } else {
                            runCatching { focusRequester.requestFocus() }
                        }
                    },
                )
                trimmedQuery.isEmpty() -> SearchEmptyState(bottomPadding = if (showMobileBottomDock) 94.dp + navBarBottom else 0.dp)
                searchState.searchLoading && !hasResults -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArkAccentGold)
                }
                !hasResults && isSearchingCurrent -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArkAccentGold)
                }
                searchState.searchError != null && !hasResults -> Box(Modifier.fillMaxSize().padding(horizontal = dimens.pageMarginHorizontal), contentAlignment = Alignment.Center) {
                    Text(searchState.searchError, style = MaterialTheme.typography.bodyMedium, color = CineArkError)
                }
                !hasResults -> Box(
                    Modifier
                        .fillMaxSize()
                        .padding(bottom = if (showMobileBottomDock) 94.dp + navBarBottom else 0.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = CineArkBorderSubtle,
                            modifier = Modifier.size(72.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (searchState.failedSearchServers.isEmpty()) "无匹配结果" else "已响应的服务器中无匹配结果",
                            style = MaterialTheme.typography.bodyLarge,
                            color = ArkHintGrey,
                        )
                    }
                }
                else -> {
                    val librarySections = remember(searchState.crossServerSearchGroups, searchState.serverSearchResults) {
                        buildList {
                            if (searchState.crossServerSearchGroups.isNotEmpty()) {
                                val movies = searchState.crossServerSearchGroups.flatMap { group ->
                                    group.items.filter { it.type == ItemType.MOVIE }.map { it.toSearchCardModel(group.server) }
                                }
                                val shows = searchState.crossServerSearchGroups.flatMap { group ->
                                    group.items.filter { it.type == ItemType.SERIES || it.type == ItemType.EPISODE }
                                        .map { it.toSearchCardModel(group.server) }
                                }
                                val others = searchState.crossServerSearchGroups.flatMap { group ->
                                    group.items.filterNot {
                                        it.type == ItemType.MOVIE || it.type == ItemType.SERIES || it.type == ItemType.EPISODE
                                    }.map { it.toSearchCardModel(group.server) }
                                }
                                if (movies.isNotEmpty()) {
                                    add(SearchPosterRowModel("lib_movie", "电影", movies))
                                }
                                if (shows.isNotEmpty()) {
                                    add(SearchPosterRowModel("lib_show", "剧集", shows))
                                }
                                if (others.isNotEmpty()) {
                                    add(SearchPosterRowModel("lib_other", "媒体库其他", others))
                                }
                            } else {
                                val movies = searchState.serverSearchResults.filter { it.type == ItemType.MOVIE }
                                val shows = searchState.serverSearchResults.filter { it.type == ItemType.SERIES || it.type == ItemType.EPISODE }
                                val others = searchState.serverSearchResults.filterNot {
                                    it.type == ItemType.MOVIE || it.type == ItemType.SERIES || it.type == ItemType.EPISODE
                                }
                                if (movies.isNotEmpty()) {
                                    add(SearchPosterRowModel("local_movie", "电影", movies.map { it.toSearchCardModel(null) }))
                                }
                                if (shows.isNotEmpty()) {
                                    add(SearchPosterRowModel("local_show", "剧集", shows.map { it.toSearchCardModel(null) }))
                                }
                                if (others.isNotEmpty()) {
                                    add(SearchPosterRowModel("local_other", "媒体库其他", others.map { it.toSearchCardModel(null) }))
                                }
                            }
                        }
                    }
                    val externalSections = remember(searchState.searchResults, searchState.serverSearchResults.isNotEmpty()) {
                        buildList {
                            val hasLib = searchState.serverSearchResults.isNotEmpty()
                            val movies = searchState.searchResults.filter { it.mediaType != "tv" }
                            val tvs = searchState.searchResults.filter { it.mediaType == "tv" }
                            if (movies.isNotEmpty()) {
                                add(SearchPosterRowModel("ext_movie", if (hasLib) "外部推荐 · 电影" else "电影", movies.map { it.toSearchCardModel() }))
                            }
                            if (tvs.isNotEmpty()) {
                                add(SearchPosterRowModel("ext_tv", if (hasLib) "外部推荐 · 剧集" else "剧集", tvs.map { it.toSearchCardModel() }))
                            }
                        }
                    }
                    val allRows = remember(librarySections, externalSections) { librarySections + externalSections }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = if (showMobileBottomDock) 112.dp + navBarBottom else 32.dp),
                    ) {
                        itemsIndexed(allRows, key = { _, row -> row.key }) { rowIdx, row ->
                            SearchPosterBookshelfRow(
                                title = row.title,
                                cards = row.cards,
                                showCardServerBadge = showCardServerBadge,
                                onCardClick = { card ->
                                    when {
                                        card.libraryItem != null && card.server != null ->
                                            onPickCrossServerItem(card.server, card.libraryItem)
                                        card.libraryItem != null ->
                                            onPickLibraryItem(card.libraryItem)
                                        card.searchHit != null ->
                                            onPick(card.searchHit)
                                    }
                                },
                                showCardWatchIndicators = showCardWatchIndicators,
                                showCardRatings = showCardRatings,
                                cardGlowEnabled = cardGlowEnabled,
                                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                                unpinLeftFocus = unpinLeftFocus,
                                firstCardFocus = if (rowIdx == 0) firstResultFocus else null,
                            )
                        }
                    }
                }
            }
        }
        if (showMobileBottomDock) {
            DashboardMobileBottomBar(
                selectedTab = null,
                searchSelected = true,
                onTabSelected = onTabSelected,
                onSearchClick = { runCatching { focusRequester.requestFocus() } },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** 多服务器模式下搜索框下方的紧凑磨砂控制行：跨服开关 + 服务器范围胶囊（单服模式隐藏）。 */
@Composable
internal fun SearchMultiServerControlRow(
    servers: List<MediaServer>,
    activeServerId: String?,
    crossServerSearch: Boolean,
    selectedServerScopeId: String?,
    failedServerIds: Set<String>,
    firstControlFocus: FocusRequester,
    onToggleCrossServer: () -> Unit,
    onSelectScope: (String?) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val allServersSelected = crossServerSearch && selectedServerScopeId == null
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = dimens.pageMarginHorizontal)
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionUp -> { onMoveUp(); true }
                        Key.DirectionDown -> { onMoveDown(); true }
                        else -> false
                    }
                } else false
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SearchScopePill(
            text = if (crossServerSearch) "跨服: 开" else "跨服: 关",
            selected = crossServerSearch,
            showRetryIcon = false,
            focusRequester = firstControlFocus,
            onClick = onToggleCrossServer,
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(16.dp)
                .background(CineArkGlassBorder),
        )
        SearchScopePill(
            text = "全部服务器",
            selected = allServersSelected,
            showRetryIcon = allServersSelected && failedServerIds.isNotEmpty(),
            onClick = { onSelectScope(null) },
        )
        servers.forEach { server ->
            val selected = selectedServerScopeId == server.id ||
                (!crossServerSearch && selectedServerScopeId == null && server.id == activeServerId)
            val label = server.name.ifBlank { server.type.name }
            SearchScopePill(
                text = label,
                selected = selected,
                showRetryIcon = server.id in failedServerIds,
                onClick = { onSelectScope(server.id) },
            )
        }
    }
}

/** 紧凑磨砂范围胶囊（纯文案+可选低调重试图标，零彩色圆点）。 */
@Composable
internal fun SearchScopePill(
    text: String,
    selected: Boolean,
    showRetryIcon: Boolean,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = SearchFocusScaleSpec,
        label = "searchScopePillScale",
    )
    val bgColor = when {
        focused -> ArkFocusBg
        selected -> CineArkGlassFillWarm
        else -> CineArkGlassFill
    }
    val borderColor = when {
        focused -> Color.White
        selected -> CineArkPrimary.copy(alpha = 0.55f)
        else -> CineArkGlassBorder
    }
    val textColor = when {
        focused -> ArkFocusText
        selected -> CineArkGoldLight
        else -> ArkTextSecondary
    }
    Row(
        modifier = modifier
            .height(32.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(SearchPillShape)
            .background(bgColor, SearchPillShape)
            .border(1.dp, borderColor, SearchPillShape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 136.dp),
        )
        if (showRetryIcon) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = "重试",
                tint = if (focused) ArkFocusText else ArkAccentGold,
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

/** 跨服全部结果卡片左上角磨砂纯文字服务器徽标（仅展示服务器名，零彩色圆点）。 */
@Composable
internal fun SearchCardServerBadge(
    serverName: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(SearchServerBadgeShape)
            .background(CineArkGlassFillStrong)
            .border(0.75.dp, CineArkGlassBorder, SearchServerBadgeShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = serverName,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontWeight = FontWeight.Medium,
            color = ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 96.dp),
        )
    }
}

