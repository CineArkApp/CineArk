package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkWindowSize
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkSurfaceWarm
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import app.cineark.tv.feature.state.PersonalHistoryShelf

internal const val PERSONAL_HISTORY_TV_ROW_LIMIT = 12
internal const val PERSONAL_HISTORY_MOBILE_ROW_LIMIT = 6
internal const val PERSONAL_FAVORITES_TV_ROW_LIMIT = 12
internal const val PERSONAL_FAVORITES_MOBILE_ROW_LIMIT = 8

internal val PersonalWarmGlassIdleBrush = Brush.linearGradient(
    listOf(
        CineArkSurfaceWarm.copy(alpha = 0.84f),
        CineArkSurfaceElevated.copy(alpha = 0.80f),
    ),
)
internal val PersonalWarmGlassFocusBrush = Brush.linearGradient(
    listOf(
        CineArkGlassFillWarm,
        CineArkSurfaceWarm,
    ),
)
internal val PersonalRetryPillShape = RoundedCornerShape(percent = 50)
internal val PersonalMobileRowCardShape = RoundedCornerShape(12.dp)

internal fun personalServerDisplayName(server: MediaServer, cards: List<PersonalCard> = emptyList()): String =
    cards.firstOrNull()?.serverLabel?.trim()?.takeIf { it.isNotEmpty() }
        ?: server.name.trim().ifBlank { server.baseUrl.trim().ifBlank { server.type.name } }

internal fun personalSectionErrorText(errorMessage: String?): String {
    val clean = errorMessage?.trim().orEmpty()
    if (clean.isEmpty() || clean.length > 16) return "连接超时"
    return if (clean.any { it in '\u4e00'..'\u9fff' }) clean else "连接超时"
}

internal fun formatHistoryResumeSubtitle(item: LibraryItem): String? {
    val ep = item.cardSubtitleText()
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val remaining = if (run > 0L && pos in 1L until run) {
        val remainSec = ((run - pos) / 10_000_000L).coerceAtLeast(1L)
        val remainMin = ((remainSec + 30L) / 60L).coerceAtLeast(1L)
        if (remainMin >= 60L) {
            val h = remainMin / 60L
            val m = remainMin % 60L
            if (m > 0L) "剩余 ${h}小时${m}分" else "剩余 ${h}小时"
        } else {
            "剩余 ${remainMin}分钟"
        }
    } else if (run > 0L && pos > 0L) {
        val pct = ((pos.toDouble() / run.toDouble()) * 100.0).toInt().coerceIn(1, 99)
        "已看 $pct%"
    } else {
        null
    }
    return listOfNotNull(ep, remaining).joinToString(" · ").ifBlank { null }
}

internal suspend fun focusPersonalVerticalSection(
    verticalListState: LazyListState,
    horizontalListState: LazyListState?,
    targetColumnIndex: Int,
    targetRequester: FocusRequester,
) {
    val info = verticalListState.layoutInfo
    val visible = info.visibleItemsInfo
    val firstItem = visible.firstOrNull()
    val lastItem = visible.lastOrNull()
    val lastVis = lastItem?.index ?: -1
    val firstVis = firstItem?.index ?: 0
    when {
        targetColumnIndex == lastVis + 1 && lastItem != null -> {
            val overhang = (lastItem.offset + lastItem.size + info.mainAxisItemSpacing - info.viewportEndOffset)
                .coerceAtLeast(0)
            verticalListState.scroll { scrollBy(overhang.toFloat() + 12f) }
        }
        targetColumnIndex == firstVis - 1 && firstItem != null -> {
            val overhang = (info.viewportStartOffset - firstItem.offset + info.mainAxisItemSpacing)
                .coerceAtLeast(0)
            verticalListState.scroll { scrollBy(-(overhang.toFloat() + 12f)) }
        }
        visible.none { it.index == targetColumnIndex } -> {
            verticalListState.scrollToItem(index = targetColumnIndex, scrollOffset = 0)
        }
    }
    yield()
    for (attempt in 0 until 10) {
        val rowVis = verticalListState.layoutInfo.visibleItemsInfo.any { it.index == targetColumnIndex }
        if (!rowVis && attempt >= 1) {
            verticalListState.scrollToItem(index = targetColumnIndex, scrollOffset = 0)
            delay(16)
            continue
        }
        val horizontalReady = horizontalListState == null ||
            horizontalListState.layoutInfo.visibleItemsInfo.isNotEmpty()
        if (rowVis && horizontalReady && runCatching { targetRequester.requestFocus() }.isSuccess) {
            break
        }
        delay(16)
    }
}

/**
 * 「历史」标签页：严格仅展示未看完/续播条目（绝不展示已播完条目）。
 * - 多服务器模式：按服务器垂直分组（当前服置顶；空在线服自动隐藏；纯文本服务器名标题，零图标/徽标/数量/彩点；超时服显示「连接超时」+「重试」），
 *   每组下方横向 16:9 续播卡（TV >12 / 手机 >6 时末尾追加磨砂「全部」卡进全屏多列网格）。
 * - 单服务器模式：不套多余服务器标题，展示纯「继续观看」标题 + TV 4 列网格 / 手机竖排列表。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardHistoryList(
    shelf: PersonalHistoryShelf,
    isCompactChrome: Boolean,
    horizontalPivotSpec: BringIntoViewSpec,
    historyListState: LazyListState,
    historyGridState: LazyGridState = rememberLazyGridState(),
    rowListState: (String) -> LazyListState,
    contentFocusRequester: FocusRequester,
    sectionEntryRequester: (String) -> FocusRequester,
    returnCardFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    activeReturnFocus: DashboardReturnFocus?,
    cardAppearance: DashboardCardAppearance,
    onClearActiveReturnFocus: () -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onRetryServer: (String) -> Unit,
    onOpenExpandedGrid: (server: MediaServer, feed: PersonalFeed, itemType: ItemType?, title: String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val top = if (isCompactChrome) rememberCompactTopSafePadding(extra = 10.dp) + 56.dp else 94.dp
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPad = if (isCompactChrome) 104.dp + navBarBottom else 56.dp

    if (shelf.sections.isEmpty()) {
        LaunchedEffect(returnFocus, shelf.loading) {
            if (!shelf.loading && returnFocus != null) {
                onNavigateUpToTopBar()
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(
            modifier = modifier.fillMaxSize().padding(top = top, bottom = bottomPad),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (shelf.loading) "正在加载…" else "暂无观看历史",
                style = MaterialTheme.typography.bodyLarge,
                color = ArkTextSecondary,
            )
        }
        return
    }

    if (!shelf.isMultiServer) {
        SingleServerHistoryContent(
            section = shelf.sections.first(),
            loading = shelf.loading,
            isCompactChrome = isCompactChrome,
            topPadding = top,
            bottomPadding = bottomPad,
            historyListState = historyListState,
            historyGridState = historyGridState,
            contentFocusRequester = contentFocusRequester,
            returnCardFocusRequester = returnCardFocusRequester,
            returnFocus = returnFocus,
            activeReturnFocus = activeReturnFocus,
            cardAppearance = cardAppearance,
            onClearActiveReturnFocus = onClearActiveReturnFocus,
            onReturnFocusConsumed = onReturnFocusConsumed,
            onSaveReturnFocus = onSaveReturnFocus,
            onItemClick = onItemClick,
            onItemMoreClick = onItemMoreClick,
            onRetryServer = onRetryServer,
            onBodyCardFocused = onBodyCardFocused,
            onNavigateUpToTopBar = onNavigateUpToTopBar,
            modifier = modifier,
        )
        return
    }

    MultiServerHistoryContent(
        sections = shelf.sections,
        loading = shelf.loading,
        isCompactChrome = isCompactChrome,
        topPadding = top,
        bottomPadding = bottomPad,
        horizontalPivotSpec = horizontalPivotSpec,
        historyListState = historyListState,
        rowListState = rowListState,
        contentFocusRequester = contentFocusRequester,
        sectionEntryRequester = sectionEntryRequester,
        returnCardFocusRequester = returnCardFocusRequester,
        returnFocus = returnFocus,
        activeReturnFocus = activeReturnFocus,
        cardAppearance = cardAppearance,
        onClearActiveReturnFocus = onClearActiveReturnFocus,
        onReturnFocusConsumed = onReturnFocusConsumed,
        onSaveReturnFocus = onSaveReturnFocus,
        onItemClick = onItemClick,
        onItemMoreClick = onItemMoreClick,
        onRetryServer = onRetryServer,
        onOpenExpandedGrid = onOpenExpandedGrid,
        onBodyCardFocused = onBodyCardFocused,
        onNavigateUpToTopBar = onNavigateUpToTopBar,
        modifier = modifier,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SingleServerHistoryContent(
    section: PersonalHistoryServerSection,
    loading: Boolean,
    isCompactChrome: Boolean,
    topPadding: Dp,
    bottomPadding: Dp,
    historyListState: LazyListState,
    historyGridState: LazyGridState,
    contentFocusRequester: FocusRequester,
    returnCardFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    activeReturnFocus: DashboardReturnFocus?,
    cardAppearance: DashboardCardAppearance,
    onClearActiveReturnFocus: () -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onRetryServer: (String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val profile = LocalArkUiProfile.current
    val sectionKey = "history_single_${section.server.id}"

    if (section.isError) {
        LaunchedEffect(returnFocus, loading) {
            if (!loading && returnFocus != null) {
                runCatching { contentFocusRequester.requestFocus() }
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
        }
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(top = topPadding, bottom = bottomPadding)
                .padding(horizontal = dimens.pageMarginHorizontal),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ArkSectionTitle(title = "继续观看", rowFocused = true)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                            onNavigateUpToTopBar()
                            true
                        } else false
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = personalSectionErrorText(section.errorMessage),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ArkTextSecondary,
                )
                PersonalFrostedRetryButton(
                    retrying = section.retrying,
                    focusRequester = contentFocusRequester,
                    onClick = { onRetryServer(section.server.id) },
                )
            }
        }
        return
    }

    val cards = section.cards
    if (isCompactChrome) {
        LaunchedEffect(returnFocus) {
            if (returnFocus != null) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
        }
        LazyColumn(
            state = historyListState,
            modifier = modifier.fillMaxSize().padding(top = topPadding),
            contentPadding = PaddingValues(
                start = dimens.pageMarginHorizontal,
                end = dimens.pageMarginHorizontal,
                top = 4.dp,
                bottom = bottomPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "single_history_header") {
                ArkSectionTitle(
                    title = "继续观看",
                    rowFocused = true,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            itemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
                MobileHistoryListCard(
                    card = card,
                    onClick = {
                        onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, idx))
                        onItemClick(card)
                    },
                    onMoreClick = { onItemMoreClick(card) },
                )
            }
        }
        return
    }

    val gridCols = if (profile.isTv) 4 else if (profile.windowSize == ArkWindowSize.MEDIUM) 3 else 4
    val gridState = historyGridState
    val targetIdx = remember(cards, activeReturnFocus) {
        val pending = activeReturnFocus ?: return@remember -1
        val exact = cards.indexOfFirst { it.key == pending.itemKey }
        if (exact >= 0) exact else pending.fallbackIndex.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
    }
    LaunchedEffect(returnFocus, loading, cards.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (cards.isEmpty()) {
            if (!loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val idx = cards.indexOfFirst { it.key == pending.itemKey }
            .takeIf { it >= 0 }
            ?: pending.fallbackIndex.coerceIn(0, cards.lastIndex)
        for (attempt in 0 until 12) {
            yield()
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                gridState.scrollToItem(idx)
                delay(16)
                continue
            }
            if (runCatching { returnCardFocusRequester.requestFocus() }.isSuccess) break
            delay(28)
        }
        onClearActiveReturnFocus()
        onReturnFocusConsumed?.invoke()
    }

    var gridFocused by remember { mutableStateOf(false) }
    val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
    Column(modifier = modifier.fillMaxSize().padding(top = topPadding)) {
        ArkSectionTitle(
            title = "继续观看",
            rowFocused = if (profile.useFocusZoom) gridFocused else true,
            modifier = Modifier.padding(horizontal = dimens.pageMarginHorizontal),
        )
        Spacer(Modifier.height(12.dp))
        val gridBody: @Composable () -> Unit = {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(gridCols),
                contentPadding = PaddingValues(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = dimens.rowTopPadding,
                    bottom = bottomPadding,
                ),
                horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { gridFocused = it.hasFocus },
            ) {
                gridItemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
                    val isFirstInRow = idx % gridCols == 0
                    val isLastInRow = idx % gridCols == gridCols - 1 || idx == cards.lastIndex
                    val topRowUpMod = if (idx < gridCols) {
                        Modifier.onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                onNavigateUpToTopBar()
                                true
                            } else false
                        }
                    } else Modifier
                    PersonalResumeCard(
                        card = card,
                        cardWidth = null,
                        rowFocused = gridFocused,
                        cardAppearance = cardAppearance,
                        cardFocusRequester = if (idx == 0) contentFocusRequester else null,
                        secondaryFocusRequester = if (idx == targetIdx) returnCardFocusRequester else null,
                        focusModifier = topRowUpMod,
                        onClick = {
                            onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, idx))
                            onItemClick(card)
                        },
                        onMoreClick = {
                            onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, idx))
                            onItemMoreClick(card)
                        },
                        onCardFocused = onBodyCardFocused,
                        modifier = Modifier
                            .fillMaxWidth()
                            .arkHorizontalRowBoundaryTrap(isFirst = isFirstInRow, isLast = isLastInRow),
                    )
                }
            }
        }
        if (profile.usePivotScroll) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) { gridBody() }
        } else {
            gridBody()
        }
    }
}


