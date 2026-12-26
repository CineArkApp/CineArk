package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private val SearchFieldShape = RoundedCornerShape(10.dp)
private val SearchPillShape = RoundedCornerShape(50)
private val SearchServerBadgeShape = RoundedCornerShape(6.dp)
private val SearchFocusScaleSpec = spring<Float>(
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
 * 数据消费 MainUiState.searchResults/loading/error，签名不变。
 */
@Composable
fun SearchScreen(
    state: MainUiState,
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
    val searchServers = remember(state.activeServer, state.servers, state.isolatedAccountMode) { state.personalServers() }
    val showMultiServerControls = shouldShowSearchMultiServerRow(searchServers)
    val showCardServerBadge = shouldShowSearchCardServerBadge(
        servers = searchServers,
        crossServerSearch = crossServerSearch,
        searchServerScopeId = state.searchServerScopeId,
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
        if (query.isBlank() || (state.serverSearchResults.isEmpty() && state.searchResults.isEmpty())) {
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
                accountLabel = state.activeServer?.name?.takeIf { it.isNotBlank() },
                accountAvatarUrl = state.activeServer?.avatarUrl,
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
            val hasResults = state.serverSearchResults.isNotEmpty() || state.searchResults.isNotEmpty()
            val hasSearchHistory = trimmedQuery.isEmpty() && state.searchHistory.isNotEmpty()
            val isSearchingCurrent = state.searchLoading || (trimmedQuery.isNotEmpty() && trimmedQuery != state.lastSearchQuery)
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
                        searching = state.searchLoading,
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
                    searching = state.searchLoading,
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
                    activeServerId = state.activeServer?.id,
                    crossServerSearch = crossServerSearch,
                    selectedServerScopeId = state.searchServerScopeId,
                    failedServerIds = if (trimmedQuery.isNotEmpty() && !isSearchingCurrent) {
                        state.failedSearchServers.toSet()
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
            if (trimmedQuery.isNotEmpty() && !isSearchingCurrent && state.searchError == null) {
                state.searchWarning(state.failedSearchServers)?.let { warning ->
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
                trimmedQuery.isEmpty() && state.searchHistory.isNotEmpty() -> SearchHistorySection(
                    history = state.searchHistory,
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
                        val removingLast = state.searchHistory.size <= 1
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
                state.searchLoading && !hasResults -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArkAccentGold)
                }
                !hasResults && isSearchingCurrent -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArkAccentGold)
                }
                state.searchError != null && !hasResults -> Box(Modifier.fillMaxSize().padding(horizontal = dimens.pageMarginHorizontal), contentAlignment = Alignment.Center) {
                    Text(state.searchError!!, style = MaterialTheme.typography.bodyMedium, color = CineArkError)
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
                            if (state.failedSearchServers.isEmpty()) "无匹配结果" else "已响应的服务器中无匹配结果",
                            style = MaterialTheme.typography.bodyLarge,
                            color = ArkHintGrey,
                        )
                    }
                }
                else -> {
                    val librarySections = remember(state.crossServerSearchGroups, state.serverSearchResults) {
                        buildList {
                            if (state.crossServerSearchGroups.isNotEmpty()) {
                                val movies = state.crossServerSearchGroups.flatMap { group ->
                                    group.items.filter { it.type == ItemType.MOVIE }.map { it.toSearchCardModel(group.server) }
                                }
                                val shows = state.crossServerSearchGroups.flatMap { group ->
                                    group.items.filter { it.type == ItemType.SERIES || it.type == ItemType.EPISODE }
                                        .map { it.toSearchCardModel(group.server) }
                                }
                                val others = state.crossServerSearchGroups.flatMap { group ->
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
                                val movies = state.serverSearchResults.filter { it.type == ItemType.MOVIE }
                                val shows = state.serverSearchResults.filter { it.type == ItemType.SERIES || it.type == ItemType.EPISODE }
                                val others = state.serverSearchResults.filterNot {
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
                    val externalSections = remember(state.searchResults, state.serverSearchResults.isNotEmpty()) {
                        buildList {
                            val hasLib = state.serverSearchResults.isNotEmpty()
                            val movies = state.searchResults.filter { it.mediaType != "tv" }
                            val tvs = state.searchResults.filter { it.mediaType == "tv" }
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
private fun SearchMultiServerControlRow(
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
private fun SearchScopePill(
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
private fun SearchCardServerBadge(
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

/** 两段式全宽搜索输入框：浏览态不弹输入法，按确认键进入编辑态并唤起输入法；支持右侧搜索/清除按钮。 */
@Composable
private fun ArkSearchField(
    query: String,
    searching: Boolean = false,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val useDeferred = LocalArkUiProfile.current.useDeferredTextInput
    val inputFocus = remember { FocusRequester() }
    var containerFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var inputEverFocused by remember(editing) { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    fun exitEditing(afterExit: (() -> Unit)? = null) {
        editing = false
        keyboardController?.hide()
        scope.launch {
            yield()
            runCatching {
                if (afterExit != null) afterExit() else focusRequester.requestFocus()
            }
        }
    }

    if (!useDeferred) {
        Row(
            modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(SearchFieldShape)
                .background(if (containerFocused) CineArkControlHover else CineArkControlIdle)
                .border(
                    width = if (containerFocused) 1.5.dp else 1.dp,
                    color = if (containerFocused) ArkAccentGold else CineArkBorderStrong,
                    shape = SearchFieldShape,
                )
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = if (containerFocused) ArkAccentGold else ArkTextSecondary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = onValueChange,
                singleLine = true,
                cursorBrush = SolidColor(ArkAccentGold),
                textStyle = MaterialTheme.typography.titleMedium.copy(color = ArkTextPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { onSearch() },
                    onDone = { onSearch() },
                ),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                "搜索电影、剧集...",
                                style = MaterialTheme.typography.titleMedium,
                                color = CineArkTextDim,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { containerFocused = it.isFocused },
            )
            if (searching) {
                CircularProgressIndicator(
                    color = ArkAccentGold,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .size(16.dp),
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(CineArkBorderStrong)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClear,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "清除",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        return
    }

    ArkBackHandler(enabled = editing) { exitEditing() }

    LaunchedEffect(editing) {
        if (editing) {
            yield()
            runCatching { inputFocus.requestFocus() }
            keyboardController?.show()
        }
    }

    val highlighted = editing || containerFocused
    Row(
        modifier
            .fillMaxWidth()
            .height(47.dp)
            .clip(SearchFieldShape)
            .background(if (highlighted) CineArkControlHover else CineArkControlIdle)
            .border(
                width = if (highlighted) 2.dp else 1.dp,
                color = when {
                    editing -> ArkAccentGold
                    containerFocused -> ArkFocusBg
                    else -> CineArkBorderStrong
                },
                shape = SearchFieldShape,
            )
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = if (highlighted) ArkAccentGold else ArkTextSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Row(
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .onFocusChanged { containerFocused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (!editing && event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                editing = true
                                true
                            }
                            Key.DirectionUp -> {
                                onMoveUp()
                                true
                            }
                            Key.DirectionDown -> {
                                onMoveDown()
                                true
                            }
                            else -> false
                        }
                    } else false
                }
                .clickable(
                    enabled = !editing,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { editing = true }
                .focusable(enabled = !editing),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!editing) {
                Text(
                    text = query.ifEmpty { "搜索电影、剧集..." },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (query.isEmpty()) CineArkTextDim else ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (containerFocused && LocalArkUiProfile.current.isTv) {
                    Text(
                        text = "确定输入",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkHintGrey,
                    )
                }
            } else {
                BasicTextField(
                    value = query,
                    onValueChange = onValueChange,
                    singleLine = true,
                    cursorBrush = SolidColor(ArkAccentGold),
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = ArkTextPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { exitEditing(afterExit = onSearch) },
                        onDone = { exitEditing(afterExit = onSearch) },
                    ),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    "搜索电影、剧集...",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CineArkTextDim,
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(inputFocus)
                        .onFocusChanged { st ->
                            if (st.isFocused) {
                                inputEverFocused = true
                            } else if (inputEverFocused) {
                                editing = false
                                keyboardController?.hide()
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                (event.key == Key.Enter || event.key == Key.NumPadEnter) && query.isNotBlank() -> {
                                    exitEditing(afterExit = onSearch)
                                    true
                                }
                                event.key == Key.DirectionUp -> {
                                    exitEditing(afterExit = onMoveUp)
                                    true
                                }
                                event.key == Key.DirectionDown -> {
                                    exitEditing(afterExit = onMoveDown)
                                    true
                                }
                                event.key == Key.Escape -> {
                                    exitEditing()
                                    true
                                }
                                else -> false
                            }
                        },
                )
            }
        }
        if (searching) {
            CircularProgressIndicator(
                color = ArkAccentGold,
                strokeWidth = 2.dp,
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .size(16.dp),
            )
        }
        if (query.isNotEmpty()) {
            var searchBtnFocused by remember { mutableStateOf(false) }
            val searchBtnScaleState = animateFloatAsState(
                targetValue = if (searchBtnFocused) 1.06f else 1f,
                animationSpec = SearchFocusScaleSpec,
                label = "searchBtnScale",
            )
            Box(
                Modifier
                    .padding(start = 6.dp)
                    .height(30.dp)
                    .graphicsLayer {
                        val s = searchBtnScaleState.value
                        scaleX = s
                        scaleY = s
                    }
                    .clip(SearchPillShape)
                    .background(if (searchBtnFocused) ArkFocusBg else CineArkControlHover)
                    .onFocusChanged { searchBtnFocused = it.isFocused || it.hasFocus }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            when (ev.key) {
                                Key.DirectionUp -> { onMoveUp(); true }
                                Key.DirectionDown -> { onMoveDown(); true }
                                else -> false
                            }
                        } else false
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            keyboardController?.hide()
                            onSearch()
                        },
                    )
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "搜索",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (searchBtnFocused) FontWeight.Bold else FontWeight.Medium,
                    color = if (searchBtnFocused) ArkFocusText else ArkTextPrimary,
                )
            }
            var clearFocused by remember { mutableStateOf(false) }
            val clearScaleState = animateFloatAsState(
                targetValue = if (clearFocused) 1.10f else 1f,
                animationSpec = SearchFocusScaleSpec,
                label = "searchClearScale",
            )
            Box(
                Modifier
                    .padding(horizontal = 6.dp)
                    .size(30.dp)
                    .graphicsLayer {
                        val s = clearScaleState.value
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(if (clearFocused) ArkFocusBg else CineArkBorderStrong)
                    .onFocusChanged { clearFocused = it.isFocused || it.hasFocus }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) {
                            when (ev.key) {
                                Key.DirectionUp -> { onMoveUp(); true }
                                Key.DirectionDown -> { onMoveDown(); true }
                                else -> false
                            }
                        } else false
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClear,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "清除",
                    tint = if (clearFocused) ArkFocusText else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 空态：正中大号暗灰放大镜 + 提示文字。 */
@Composable
private fun SearchEmptyState(bottomPadding: androidx.compose.ui.unit.Dp = 0.dp) {
    Box(Modifier.fillMaxSize().padding(bottom = bottomPadding), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = CineArkBorderSubtle,
                modifier = Modifier.size(96.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                "搜索电影、剧集...",
                style = MaterialTheme.typography.titleMedium,
                color = CineArkTextDim,
            )
        }
    }
}

/** 空态下的共享搜索历史区：展示最近确认搜索的关键词，支持点击重搜、单条删除与一键清空。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistorySection(
    history: List<String>,
    isCompactMobile: Boolean,
    isTv: Boolean,
    firstItemFocus: FocusRequester,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: () -> Unit,
    onMoveUpFromHeader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val scope = rememberCoroutineScope()
    val itemFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    DisposableEffect(history) {
        itemFocusRequesters.keys.retainAll(history.toSet())
        onDispose {}
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .then(if (isCompactMobile) Modifier.horizontalDisplayCutoutPadding() else Modifier)
            .padding(
                start = dimens.pageMarginHorizontal,
                end = dimens.pageMarginHorizontal,
                bottom = bottomPadding,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    tint = ArkTextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "搜索历史",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextSecondary,
                )
                if (isTv) {
                    Text(
                        text = "长按删除",
                        style = MaterialTheme.typography.labelSmall,
                        color = CineArkTextDim,
                    )
                }
            }
            SearchHistoryClearButton(
                onClick = onClearAll,
                onMoveUp = onMoveUpFromHeader,
                onMoveDown = { runCatching { firstItemFocus.requestFocus() } },
            )
        }
        Spacer(Modifier.height(if (isCompactMobile) 12.dp else 14.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (isCompactMobile) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 8.dp else 10.dp),
        ) {
            history.forEachIndexed { index, term ->
                val chipFocus = if (index == 0) {
                    firstItemFocus
                } else {
                    itemFocusRequesters.getOrPut(term) { FocusRequester() }
                }
                SearchHistoryChip(
                    term = term,
                    isTv = isTv,
                    focusRequester = chipFocus,
                    onClick = { onSelect(term) },
                    onRemove = {
                        val nextTarget = if (isTv) {
                            val remaining = history.filterNot { it == term }
                            val nextTerm = remaining.getOrNull(index.coerceAtMost(remaining.lastIndex))
                            if (nextTerm != null) {
                                if (remaining.firstOrNull() == nextTerm) firstItemFocus
                                else itemFocusRequesters[nextTerm]
                            } else null
                        } else null
                        onRemove(term)
                        if (nextTarget != null) {
                            scope.launch {
                                yield()
                                runCatching { nextTarget.requestFocus() }
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchHistoryClearButton(
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = SearchFocusScaleSpec,
        label = "searchHistoryClearScale",
    )
    Row(
        modifier = modifier
            .height(30.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(SearchPillShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill, SearchPillShape)
            .border(1.dp, if (focused) Color.White else CineArkGlassBorder, SearchPillShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionUp -> { onMoveUp(); true }
                        Key.DirectionDown -> { onMoveDown(); true }
                        else -> false
                    }
                } else false
            }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.DeleteOutline,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextSecondary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "清空",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextSecondary,
        )
    }
}

@Composable
private fun SearchHistoryChip(
    term: String,
    isTv: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = SearchFocusScaleSpec,
        label = "searchHistoryChipScale",
    )
    if (isTv) {
        Row(
            modifier = modifier
                .height(36.dp)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                }
                .clip(SearchPillShape)
                .background(if (focused) ArkFocusBg else CineArkGlassFill, SearchPillShape)
                .border(1.dp, if (focused) Color.White else CineArkGlassBorder, SearchPillShape)
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.Delete) {
                        onRemove()
                        true
                    } else false
                }
                .arkInteractive(
                    onClick = onClick,
                    onLongClick = onRemove,
                    onLongClickLabel = "删除搜索历史",
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = term,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
        }
        return
    }

    Row(
        modifier = modifier
            .height(34.dp)
            .clip(SearchPillShape)
            .background(CineArkGlassFill, SearchPillShape)
            .border(1.dp, CineArkGlassBorder, SearchPillShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .focusRequester(focusRequester)
                .arkInteractive(
                    onClick = onClick,
                    onLongClick = onRemove,
                    onLongClickLabel = "删除搜索历史",
                )
                .padding(start = 13.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = term,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp),
            )
        }
        Box(
            modifier = Modifier
                .padding(end = 5.dp)
                .size(24.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onRemove,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "删除 $term",
                tint = ArkHintGrey,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

private data class SearchPosterCardModel(
    val key: String,
    val title: String,
    val subtitle: String?,
    val imageUrl: String?,
    val rating: Double?,
    val played: Boolean = false,
    val unplayedCount: Int? = null,
    val showWatchBadge: Boolean = false,
    val server: MediaServer? = null,
    val libraryItem: LibraryItem? = null,
    val searchHit: TmdbProvider.SearchHit? = null,
)

private data class SearchPosterRowModel(
    val key: String,
    val title: String,
    val cards: List<SearchPosterCardModel>,
)

private fun LibraryItem.toSearchCardModel(server: MediaServer?): SearchPosterCardModel = SearchPosterCardModel(
    key = "${server?.id ?: "local"}:$id",
    title = cardTitleText(),
    subtitle = cardSubtitleText(),
    imageUrl = imageTag,
    rating = communityRating,
    played = userDataPlayed,
    unplayedCount = unplayedItemCount,
    showWatchBadge = true,
    server = server,
    libraryItem = this,
)

private fun TmdbProvider.SearchHit.toSearchCardModel(): SearchPosterCardModel = SearchPosterCardModel(
    key = "ext:$mediaType:$id:$title",
    title = title,
    subtitle = year?.toString(),
    imageUrl = posterUrl,
    rating = tmdbRating,
    showWatchBadge = false,
    searchHit = this,
)

/** 统一懒加载 2:3 搜索海报书架行（合并站内与外部推荐渲染，支持左枢轴固定焦点）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchPosterBookshelfRow(
    title: String,
    cards: List<SearchPosterCardModel>,
    showCardServerBadge: Boolean = false,
    onCardClick: (SearchPosterCardModel) -> Unit,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    firstCardFocus: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val searchPivot = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = dimens.pageMarginHorizontal,
        keepWithinBounds = unpinLeftFocus,
        boundsPaddingDp = dimens.pageMarginHorizontal,
    )
    ArkMediaBookshelfRow(
        title = title,
        items = cards,
        itemKey = { it.key },
        modifier = modifier,
        spacing = dimens.portraitSpacing,
        topPadding = 6.dp,
        pivotSpec = searchPivot,
        firstCardFocusRequester = firstCardFocus,
    ) { _, card, rowFocused, entryReq, _ ->
        val serverBadgeName = if (showCardServerBadge) {
            card.server?.let { it.name.ifBlank { it.type.name } }
        } else null
        ArkMediaCard(
            title = card.title,
            subtitle = card.subtitle,
            imageUrl = card.imageUrl,
            aspectRatio = 2f / 3f,
            cardWidth = dimens.portraitCardWidth,
            placeholderColor = CardIdleBg,
            optimizeMaxWidth = 400,
            played = card.played,
            unplayedCount = card.unplayedCount,
            rating = card.rating,
            showWatchIndicators = card.showWatchBadge && showCardWatchIndicators,
            showRatings = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            onClick = { onCardClick(card) },
            overlayContent = if (serverBadgeName != null) {
                {
                    SearchCardServerBadge(
                        serverName = serverBadgeName,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    )
                }
            } else null,
        )
    }
}
