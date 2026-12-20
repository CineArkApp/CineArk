package app.cineark.tv.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.MutableInteractionSource

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardCaption
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardRatingText
import app.cineark.tv.core.ui.theme.ArkCardWatchBadge
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkBorderStrong
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkControlIdle
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkCardFocus
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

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
    onClearSearch: () -> Unit = {},
    onPick: (TmdbProvider.SearchHit) -> Unit,
    onPickLibraryItem: (LibraryItem) -> Unit = {},
    onPickCrossServerItem: (MediaServer, LibraryItem) -> Unit = { _, item -> onPickLibraryItem(item) },
    onBack: () -> Unit,
    onTabSelected: (DashboardTab) -> Unit = { onBack() },
    onLibraryClick: (() -> Unit)? = null,
    onSettingsClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    externalQuery: String? = null,
    onQueryChange: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var localQuery by remember { mutableStateOf("") }
    val query = externalQuery ?: localQuery
    val setQuery: (String) -> Unit = { next ->
        localQuery = next
        onQueryChange?.invoke(next)
    }
    val focusRequester = remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val topBarRequesters = remember { List(TOPBAR_ITEM_COUNT) { FocusRequester() } }
    val keyboardController = LocalSoftwareKeyboardController.current
    val submitSearch: () -> Unit = {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            keyboardController?.hide()
            onSearch(trimmed)
        }
    }
    // 实时防抖搜索：输入每个字后 320ms 自动检索，不抢焦点、不收起输入法。
    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onClearSearch()
            return@LaunchedEffect
        }
        val hasExisting = state.serverSearchResults.isNotEmpty() || state.searchResults.isNotEmpty()
        if (trimmed == state.lastSearchQuery && hasExisting) return@LaunchedEffect
        delay(320L)
        onSearch(trimmed)
    }
    // 首次进入无结果时聚焦输入框；从详情页返回且已有结果时保留焦点落在结果区域。
    LaunchedEffect(Unit) {
        if (query.isBlank() || (state.serverSearchResults.isEmpty() && state.searchResults.isEmpty())) {
            runCatching { focusRequester.requestFocus() }
        } else {
            runCatching { firstResultFocus.requestFocus() }
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(ArkBgDeep),
    ) {
        // 共享三段式无框影院顶栏（右侧搜索胶囊呈高亮选中态）。
        DashboardTopBar(
            selectedTab = null,
            searchSelected = true,
            accountLabel = state.activeServer?.name?.takeIf { it.isNotBlank() },
            accountAvatarUrl = state.activeServer?.avatarUrl,
            onTabSelected = onTabSelected,
            onLibraryClick = onLibraryClick,
            onSearchClick = { runCatching { focusRequester.requestFocus() } },
            onSettingsClick = onSettingsClick,
            onAccountClick = onAccountClick,
            itemFocusRequesters = topBarRequesters,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 58.dp, vertical = 18.dp)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                        runCatching { focusRequester.requestFocus() }.isSuccess
                    } else false
                },
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 110.dp),
        ) {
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
                onMoveDown = {
                    keyboardController?.hide()
                    runCatching { firstResultFocus.requestFocus() }
                },
                modifier = Modifier.padding(horizontal = 58.dp),
            )
            Spacer(Modifier.height(26.dp))
            val trimmedQuery = query.trim()
            val hasResults = state.serverSearchResults.isNotEmpty() || state.searchResults.isNotEmpty()
            val isSearchingCurrent = state.searchLoading || (trimmedQuery.isNotEmpty() && trimmedQuery != state.lastSearchQuery)
            when {
                trimmedQuery.isEmpty() -> SearchEmptyState()
                state.searchLoading && !hasResults -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArkAccentGold)
                }
                state.error != null && !hasResults -> Box(Modifier.fillMaxSize().padding(horizontal = 58.dp), contentAlignment = Alignment.Center) {
                    Text(state.error!!, style = MaterialTheme.typography.bodyMedium, color = CineArkError)
                }
                !hasResults && isSearchingCurrent -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArkAccentGold)
                }
                !hasResults -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = CineArkBorderSubtle,
                            modifier = Modifier.size(72.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "未找到相关结果",
                            style = MaterialTheme.typography.bodyLarge,
                            color = ArkHintGrey,
                        )
                    }
                }
                else -> {
                    val showServerPrefix = state.crossServerSearchGroups.size > 1 ||
                        state.crossServerSearchGroups.firstOrNull()?.server?.id != state.activeServer?.id
                    val librarySections = remember(state.crossServerSearchGroups, state.serverSearchResults, showServerPrefix) {
                        buildList {
                            if (state.crossServerSearchGroups.isNotEmpty()) {
                                state.crossServerSearchGroups.forEach { group ->
                                    val prefix = if (showServerPrefix) "${group.server.name} · " else ""
                                    val movies = group.items.filter { it.type == ItemType.MOVIE }
                                    val shows = group.items.filter { it.type == ItemType.SERIES || it.type == ItemType.EPISODE }
                                    val others = group.items.filterNot {
                                        it.type == ItemType.MOVIE || it.type == ItemType.SERIES || it.type == ItemType.EPISODE
                                    }
                                    if (movies.isNotEmpty()) {
                                        add(SearchPosterRowModel("srv_${group.server.id}_movie", "${prefix}电影", movies.map { it.toSearchCardModel(group.server) }))
                                    }
                                    if (shows.isNotEmpty()) {
                                        add(SearchPosterRowModel("srv_${group.server.id}_show", "${prefix}剧集", shows.map { it.toSearchCardModel(group.server) }))
                                    }
                                    if (others.isNotEmpty()) {
                                        val label = if (showServerPrefix) "${group.server.name} · 其他" else "媒体库其他"
                                        add(SearchPosterRowModel("srv_${group.server.id}_other", label, others.map { it.toSearchCardModel(group.server) }))
                                    }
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
                    val allRows = librarySections + externalSections
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 32.dp),
                    ) {
                        itemsIndexed(allRows, key = { _, row -> row.key }) { rowIdx, row ->
                            SearchPosterBookshelfRow(
                                title = row.title,
                                cards = row.cards,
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

    BackHandler(enabled = editing) { exitEditing() }

    LaunchedEffect(editing) {
        if (editing) {
            yield()
            runCatching { inputFocus.requestFocus() }
            keyboardController?.show()
        }
    }

    val highlighted = editing || containerFocused
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(47.dp)
            .clip(shape)
            .background(if (highlighted) CineArkControlHover else CineArkControlIdle)
            .border(
                width = if (highlighted) 2.dp else 1.dp,
                color = when {
                    editing -> ArkAccentGold
                    containerFocused -> ArkFocusBg
                    else -> CineArkBorderStrong
                },
                shape = shape,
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
                .clickable(enabled = !editing) { editing = true }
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
                if (containerFocused) {
                    Text(
                        text = "按确认键输入",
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
            Box(
                Modifier
                    .padding(start = 6.dp)
                    .height(30.dp)
                    .scale(if (searchBtnFocused) 1.06f else 1f)
                    .clip(RoundedCornerShape(50))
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
                    .clickable(onClick = {
                        keyboardController?.hide()
                        onSearch()
                    })
                    .focusable()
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
            Box(
                Modifier
                    .padding(horizontal = 6.dp)
                    .size(30.dp)
                    .scale(if (clearFocused) 1.10f else 1f)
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
                    .clickable(onClick = onClear)
                    .focusable(),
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
private fun SearchEmptyState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
    onCardClick: (SearchPosterCardModel) -> Unit,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    firstCardFocus: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    var rowFocused by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
    ) {
        ArkSectionTitle(
            title = title,
            rowFocused = rowFocused,
            modifier = Modifier.padding(horizontal = 58.dp),
        )
        val searchPivot = rememberArkPivotBringIntoViewSpec(
            pivotOffsetDp = 58.dp,
            keepWithinBounds = unpinLeftFocus,
            boundsPaddingDp = 58.dp,
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides searchPivot) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(ArkCardMetrics.PortraitSpacing),
                contentPadding = PaddingValues(
                    start = ArkCardMetrics.PageMarginHorizontal,
                    end = ArkCardMetrics.PageMarginHorizontal,
                    top = ArkCardMetrics.RowTopPadding,
                    bottom = ArkCardMetrics.RowBottomPadding,
                ),
                modifier = Modifier
                    .arkHorizontalKeyThrottle()
                    .onFocusChanged { rowFocused = it.hasFocus },
            ) {
                itemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
                    SearchPosterCardItem(
                        card = card,
                        onClick = { onCardClick(card) },
                        rowFocused = rowFocused,
                        showCardWatchIndicators = showCardWatchIndicators,
                        showCardRatings = showCardRatings,
                        cardGlowEnabled = cardGlowEnabled,
                        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                        cardFocusRequester = if (idx == 0) firstCardFocus else null,
                    )
                }
            }
        }
    }
}

/** 2:3 竖版海报卡：聚焦=缩放 + 外描边环 + 光晕，懒加载与统一角标。 */
@Composable
private fun SearchPosterCardItem(
    card: SearchPosterCardModel,
    onClick: () -> Unit,
    rowFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    cardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ArkCardMetrics.CardCornerRadius)
    Column(
        modifier = modifier
            .width(ArkCardMetrics.PortraitWidth)
            .zIndex(if (focused) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .then(if (cardFocusRequester != null) Modifier.focusRequester(cardFocusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                )
                .arkCardFocus(
                    focused = focused,
                    scale = ArkCardMetrics.DefaultCardScale,
                    shape = shape,
                    imageUrl = card.imageUrl,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(CardIdleBg, shape)
                .clip(shape),
            contentAlignment = Alignment.Center,
        ) {
            var imgLoaded by remember(card.imageUrl) { mutableStateOf(false) }
            if (!imgLoaded) {
                Text(
                    text = card.title.take(1),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (focused) CineArkGoldLight else CineArkTextDim,
                    textAlign = TextAlign.Center,
                )
            }
            if (!card.imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = card.imageUrl,
                    contentDescription = card.title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    onSuccess = { success ->
                        imgLoaded = true
                        ImagePaletteExtractor.cacheFromCoilImageAsync(card.imageUrl, success.result.image)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val showWatch = card.showWatchBadge && showCardWatchIndicators
            if (showWatch || showCardRatings) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.36f)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, CineArkBg.copy(alpha = 0.48f)),
                            ),
                        ),
                )
            }
            if (showWatch) {
                ArkCardWatchBadge(
                    played = card.played,
                    unplayedCount = card.unplayedCount,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
            if (showCardRatings) {
                ArkCardRatingText(
                    rating = card.rating,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        }
        ArkCardCaption(
            title = card.title,
            subtitle = card.subtitle,
            rowFocused = rowFocused,
            cardFocused = focused,
            twoLines = true,
        )
    }
}
