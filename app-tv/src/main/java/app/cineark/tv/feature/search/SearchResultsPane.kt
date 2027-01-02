package app.cineark.tv.feature.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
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
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.SearchUiState
import kotlinx.coroutines.delay

internal const val SEARCH_RESULTS_BOTTOM_SAFE_MARGIN_DP = 26f
internal const val SEARCH_CARD_CAPTION_TOP_GAP_DP = 8f
internal const val SEARCH_CARD_CAPTION_TITLE_LINE_SP = 20f
internal const val SEARCH_CARD_CAPTION_SUBTITLE_GAP_DP = 2f
internal const val SEARCH_CARD_CAPTION_SUBTITLE_LINE_SP = 15f
internal const val SEARCH_CARD_CAPTION_FOCUS_SHIFT_DP = 12f
internal const val SEARCH_SECTION_TITLE_LINE_SP = 26f
internal const val SEARCH_MIN_TOP_FOCUS_CLEARANCE_DP = 18f

internal data class SearchVerticalBoundsSpec(
    val startPaddingDp: Dp,
    val minStartPaddingDp: Dp,
    val endPaddingDp: Dp,
    val listBottomContentPaddingDp: Dp,
)

/**
 * 计算搜索结果纵向滚动边界留白：
 * - 焦点绑定在 2:3 海报 Box 上，下方标题与年份在聚焦时会额外下移 12dp（且随字体缩放增长）；
 * - 底部优先保留「聚焦后标题+年份延伸高度 + 26dp 底部安全区」，并确保末行有足够底部可滚余量；
 * - 顶部预留分栏标题与聚焦放大顶边距，视口紧凑（多服筛选/告警栏）时优先保障下方标题、年份与安全区完整可见。
 */
internal fun resolveSearchVerticalBoundsSpec(
    fontScale: Float,
    portraitRowTopPadding: Dp,
    rowTopPadding: Dp = SearchRowTopPadding,
    rowBottomPadding: Dp = SearchRowBottomPadding,
    captionMinHeight: Dp = 54.dp,
): SearchVerticalBoundsSpec {
    val clampedFont = fontScale.coerceIn(0.90f, 1.15f)
    val captionTextBottomDp = SEARCH_CARD_CAPTION_TOP_GAP_DP +
        SEARCH_CARD_CAPTION_TITLE_LINE_SP * clampedFont +
        SEARCH_CARD_CAPTION_SUBTITLE_GAP_DP +
        SEARCH_CARD_CAPTION_SUBTITLE_LINE_SP * clampedFont
    val focusedCaptionExtentDp = captionTextBottomDp + SEARCH_CARD_CAPTION_FOCUS_SHIFT_DP
    val endPaddingDp = (focusedCaptionExtentDp + SEARCH_RESULTS_BOTTOM_SAFE_MARGIN_DP).dp
    val startPaddingDp = rowTopPadding + (SEARCH_SECTION_TITLE_LINE_SP * clampedFont).dp + portraitRowTopPadding
    val rowLayoutBelowPoster = maxOf(captionMinHeight, captionTextBottomDp.dp) + rowBottomPadding
    val listBottomContentPaddingDp = (endPaddingDp - rowLayoutBelowPoster + 16.dp).coerceAtLeast(44.dp)
    return SearchVerticalBoundsSpec(
        startPaddingDp = startPaddingDp,
        minStartPaddingDp = SEARCH_MIN_TOP_FOCUS_CLEARANCE_DP.dp,
        endPaddingDp = endPaddingDp,
        listBottomContentPaddingDp = listBottomContentPaddingDp,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchResultsContentBody(
    searchState: SearchUiState,
    trimmedQuery: String,
    hasResults: Boolean,
    isSearchingCurrent: Boolean,
    isTv: Boolean,
    showMultiServerControls: Boolean,
    showCardServerBadge: Boolean,
    firstHistoryFocus: FocusRequester,
    firstResultFocus: FocusRequester,
    modifier: Modifier = Modifier,
    resultsListState: LazyListState = rememberLazyListState(),
    rowListStates: MutableMap<String, LazyListState> = remember { mutableMapOf() },
    returnFocus: SearchReturnFocus? = null,
    onSaveReturnFocus: ((SearchReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    onResultsFocusSettled: () -> Unit = {},
    onResultsFocusChanged: ((Boolean) -> Unit)? = null,
    onFallbackToSearchField: (() -> Unit)? = null,
    showCardWatchIndicators: Boolean,
    showCardRatings: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    unpinLeftFocus: Boolean,
    onSelectHistory: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onMoveUpFromHistoryHeader: () -> Unit,
    onPick: (TmdbProvider.SearchHit) -> Unit,
    onPickLibraryItem: (LibraryItem) -> Unit,
    onPickCrossServerItem: (MediaServer, LibraryItem) -> Unit,
) {
    val dimens = LocalArkDimens.current
    Box(modifier = modifier) {
        when {
            trimmedQuery.isEmpty() && searchState.searchHistory.isNotEmpty() -> SearchHistorySection(
                history = searchState.searchHistory,
                isTv = isTv,
                firstItemFocus = firstHistoryFocus,
                bottomPadding = 32.dp,
                onSelect = onSelectHistory,
                onRemove = onRemoveHistory,
                onClearAll = onClearHistory,
                onMoveUpFromHeader = onMoveUpFromHistoryHeader,
            )
            trimmedQuery.isEmpty() -> SearchEmptyState(bottomPadding = 0.dp)
            (searchState.searchLoading || isSearchingCurrent) && !hasResults -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ArkAccentGold)
            }
            searchState.searchError != null && !hasResults -> Box(
                Modifier.fillMaxSize().padding(horizontal = dimens.pageMarginHorizontal),
                contentAlignment = Alignment.Center,
            ) {
                Text(searchState.searchError.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = CineArkError)
            }
            !hasResults -> Box(
                Modifier.fillMaxSize().padding(bottom = 0.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = CineArkBorderSubtle, modifier = Modifier.size(72.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(
                        if (searchState.failedSearchServers.isEmpty()) "无匹配结果" else "可用服务器中无匹配结果",
                        style = MaterialTheme.typography.bodyLarge,
                        color = ArkHintGrey,
                    )
                }
            }
            else -> {
                val allRows = remember(searchState.crossServerSearchGroups, searchState.serverSearchResults, searchState.searchResults) {
                    buildSearchPosterRows(searchState)
                }
                val resultReturnFocus = returnFocus?.takeUnless { it.rowKey == SEARCH_RETURN_TOPBAR_ROW_KEY }
                val returnCardFocus = remember { FocusRequester() }
                var activeReturn by remember { mutableStateOf(resultReturnFocus) }
                LaunchedEffect(resultReturnFocus) {
                    if (resultReturnFocus != null) activeReturn = resultReturnFocus
                }
                var resultsFocused by remember { mutableStateOf(false) }
                var focusedCardKey by remember { mutableStateOf<String?>(null) }
                val latestResultsFocused by rememberUpdatedState(resultsFocused)
                val latestFocusedCardKey by rememberUpdatedState(focusedCardKey)
                LaunchedEffect(resultsFocused) {
                    onResultsFocusChanged?.invoke(resultsFocused)
                }
                val resolvedReturn = remember(activeReturn, allRows) {
                    val target = activeReturn ?: return@remember null
                    val rowIdx = allRows.indexOfFirst { it.key == target.rowKey }
                    if (rowIdx < 0) return@remember null
                    val row = allRows[rowIdx]
                    if (row.cards.isEmpty()) return@remember null
                    val cardIdx = row.cards.indexOfFirst { it.key == target.cardKey }
                        .takeIf { it >= 0 }
                        ?: target.fallbackIndex.coerceIn(0, row.cards.lastIndex)
                    Triple(rowIdx, row.key, cardIdx)
                }
                LaunchedEffect(resultReturnFocus, allRows.size, isTv) {
                    val pending = resultReturnFocus ?: return@LaunchedEffect
                    if (!isTv) {
                        onResultsFocusSettled()
                        onReturnFocusConsumed?.invoke()
                        return@LaunchedEffect
                    }
                    val rowIdx = allRows.indexOfFirst { it.key == pending.rowKey }
                    if (rowIdx < 0 || allRows[rowIdx].cards.isEmpty()) {
                        withFrameNanos { }
                        if (allRows.isNotEmpty()) {
                            resultsListState.scrollToItem(0)
                            withFrameNanos { }
                            if (runCatching { firstResultFocus.requestFocus() }.isFailure) {
                                onFallbackToSearchField?.invoke()
                            }
                        } else {
                            onFallbackToSearchField?.invoke()
                        }
                        onResultsFocusSettled()
                        onReturnFocusConsumed?.invoke()
                        return@LaunchedEffect
                    }
                    val row = allRows[rowIdx]
                    val cardIdx = row.cards.indexOfFirst { it.key == pending.cardKey }
                        .takeIf { it >= 0 }
                        ?: pending.fallbackIndex.coerceIn(0, row.cards.lastIndex)
                    val desiredKey = row.cards[cardIdx].key
                    val hState = rowListStates.getOrPut(row.key) { LazyListState() }
                    withFrameNanos { }
                    var landed = false
                    for (attempt in 0 until 36) {
                        if (resultsListState.layoutInfo.visibleItemsInfo.none { it.index == rowIdx }) {
                            resultsListState.scrollToItem(rowIdx)
                            withFrameNanos { }
                            continue
                        }
                        if (hState.layoutInfo.visibleItemsInfo.none { it.index == cardIdx }) {
                            hState.scrollToItem(cardIdx)
                            withFrameNanos { }
                            continue
                        }
                        if (attempt == 3 || attempt == 10) {
                            resultsListState.scrollToItem(rowIdx)
                            hState.scrollToItem(cardIdx)
                            withFrameNanos { }
                        }
                        val requested = runCatching { returnCardFocus.requestFocus() }.isSuccess
                        withFrameNanos { }
                        if (requested && latestResultsFocused && latestFocusedCardKey == desiredKey) {
                            withFrameNanos { }
                            if (latestResultsFocused && latestFocusedCardKey == desiredKey) {
                                landed = true
                                break
                            }
                        }
                        if (attempt >= 12) delay(16)
                    }
                    if (!landed) {
                        if (allRows.isNotEmpty()) {
                            resultsListState.scrollToItem(0)
                            withFrameNanos { }
                            val ok = runCatching { firstResultFocus.requestFocus() }.isSuccess
                            withFrameNanos { }
                            if (!ok || !latestResultsFocused) {
                                onFallbackToSearchField?.invoke()
                            }
                        } else {
                            onFallbackToSearchField?.invoke()
                        }
                    }
                    onResultsFocusSettled()
                    onReturnFocusConsumed?.invoke()
                }
                val density = LocalDensity.current
                val verticalBounds = remember(density.fontScale, dimens.portraitRowTopPadding) {
                    resolveSearchVerticalBoundsSpec(
                        fontScale = density.fontScale,
                        portraitRowTopPadding = dimens.portraitRowTopPadding,
                    )
                }
                val searchVerticalBringIntoViewSpec = rememberArkPivotBringIntoViewSpec(
                    pivotOffsetDp = verticalBounds.startPaddingDp,
                    keepWithinBounds = true,
                    boundsPaddingDp = verticalBounds.startPaddingDp,
                    endBoundsPaddingDp = verticalBounds.endPaddingDp,
                    prioritizeEndPadding = true,
                    minStartPaddingDp = verticalBounds.minStartPaddingDp,
                )
                CompositionLocalProvider(LocalBringIntoViewSpec provides searchVerticalBringIntoViewSpec) {
                    LazyColumn(
                        state = resultsListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onFocusChanged {
                                resultsFocused = it.hasFocus
                                if (!it.hasFocus) focusedCardKey = null
                            },
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = verticalBounds.listBottomContentPaddingDp),
                    ) {
                        itemsIndexed(allRows, key = { _, row -> row.key }) { rowIdx, row ->
                            val hState = remember(row.key, rowListStates) {
                                rowListStates.getOrPut(row.key) { LazyListState() }
                            }
                            SearchPosterBookshelfRow(
                                title = row.title,
                                cards = row.cards,
                                showCardServerBadge = showCardServerBadge,
                                onCardClick = { cardIdx, card ->
                                    onSaveReturnFocus?.invoke(SearchReturnFocus(row.key, card.key, cardIdx))
                                    when {
                                        card.libraryItem != null && card.server != null -> onPickCrossServerItem(card.server, card.libraryItem)
                                        card.libraryItem != null -> onPickLibraryItem(card.libraryItem)
                                        card.searchHit != null -> onPick(card.searchHit)
                                    }
                                },
                                showCardWatchIndicators = showCardWatchIndicators,
                                showCardRatings = showCardRatings,
                                cardGlowEnabled = cardGlowEnabled,
                                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                                unpinLeftFocus = unpinLeftFocus,
                                listState = hState,
                                firstCardFocus = if (rowIdx == 0) firstResultFocus else null,
                                returnFocusTargetIndex = resolvedReturn?.takeIf { it.second == row.key }?.third,
                                returnCardFocusRequester = returnCardFocus,
                                onCardFocusChanged = { key, nowFocused ->
                                    if (nowFocused) focusedCardKey = key
                                    else if (focusedCardKey == key) focusedCardKey = null
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun buildSearchPosterRows(searchState: SearchUiState): List<SearchPosterRowModel> = buildList {
    if (searchState.crossServerSearchGroups.isNotEmpty()) {
        val movies = searchState.crossServerSearchGroups.flatMap { group ->
            group.items.filter { it.type == ItemType.MOVIE }.map { it.toSearchCardModel(group.server) }
        }
        val shows = searchState.crossServerSearchGroups.flatMap { group ->
            group.items.filter { it.type == ItemType.SERIES || it.type == ItemType.EPISODE }.map { it.toSearchCardModel(group.server) }
        }
        val others = searchState.crossServerSearchGroups.flatMap { group ->
            group.items.filterNot { it.type == ItemType.MOVIE || it.type == ItemType.SERIES || it.type == ItemType.EPISODE }
                .map { it.toSearchCardModel(group.server) }
        }
        if (movies.isNotEmpty()) add(SearchPosterRowModel("lib_movie", "电影", movies))
        if (shows.isNotEmpty()) add(SearchPosterRowModel("lib_show", "剧集", shows))
        if (others.isNotEmpty()) add(SearchPosterRowModel("lib_other", "媒体库其他", others))
    } else {
        val movies = searchState.serverSearchResults.filter { it.type == ItemType.MOVIE }
        val shows = searchState.serverSearchResults.filter { it.type == ItemType.SERIES || it.type == ItemType.EPISODE }
        val others = searchState.serverSearchResults.filterNot {
            it.type == ItemType.MOVIE || it.type == ItemType.SERIES || it.type == ItemType.EPISODE
        }
        if (movies.isNotEmpty()) add(SearchPosterRowModel("local_movie", "电影", movies.map { it.toSearchCardModel(null) }))
        if (shows.isNotEmpty()) add(SearchPosterRowModel("local_show", "剧集", shows.map { it.toSearchCardModel(null) }))
        if (others.isNotEmpty()) add(SearchPosterRowModel("local_other", "媒体库其他", others.map { it.toSearchCardModel(null) }))
    }
    val hasLib = searchState.serverSearchResults.isNotEmpty()
    val extMovies = searchState.searchResults.filter { it.mediaType != "tv" }
    val extTvs = searchState.searchResults.filter { it.mediaType == "tv" }
    if (extMovies.isNotEmpty()) add(SearchPosterRowModel("ext_movie", if (hasLib) "外部推荐 · 电影" else "电影", extMovies.map { it.toSearchCardModel() }))
    if (extTvs.isNotEmpty()) add(SearchPosterRowModel("ext_tv", if (hasLib) "外部推荐 · 剧集" else "剧集", extTvs.map { it.toSearchCardModel() }))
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
            selected = crossServerSearch, showRetryIcon = false,
            focusRequester = firstControlFocus, onClick = onToggleCrossServer,
        )
        Box(modifier = Modifier.width(1.dp).height(16.dp).background(CineArkGlassBorder))
        SearchScopePill(
            text = "全部服务器", selected = allServersSelected,
            showRetryIcon = allServersSelected && failedServerIds.isNotEmpty(),
            onClick = { onSelectScope(null) },
        )
        servers.forEach { server ->
            val selected = selectedServerScopeId == server.id ||
                (!crossServerSearch && selectedServerScopeId == null && server.id == activeServerId)
            SearchScopePill(
                text = server.name.ifBlank { server.type.name }, selected = selected,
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
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = SearchFocusScaleSpec,
        label = "searchScopePillScale",
    )
    val bgColor = when { focused -> ArkFocusBg; selected -> CineArkGlassFillWarm; else -> CineArkGlassFill }
    val borderColor = when { focused -> CineArkGoldLight; selected -> CineArkPrimary.copy(alpha = 0.55f); else -> CineArkGlassBorder }
    val textColor = when { focused -> ArkFocusText; selected -> CineArkGoldLight; else -> ArkTextSecondary }
    Row(
        modifier = modifier
            .height(32.dp)
            .graphicsLayer { val s = scaleState.value; scaleX = s; scaleY = s }
            .clip(SearchPillShape)
            .background(bgColor, SearchPillShape)
            .border(if (focused) 2.dp else 1.dp, borderColor, SearchPillShape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = text, style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = textColor, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 136.dp),
        )
        if (showRetryIcon) {
            Icon(
                imageVector = Icons.Filled.Refresh, contentDescription = "重试",
                tint = if (focused) CineArkGoldLight else ArkAccentGold, modifier = Modifier.size(13.dp),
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
            fontWeight = FontWeight.Medium, color = ArkTextPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 96.dp),
        )
    }
}
