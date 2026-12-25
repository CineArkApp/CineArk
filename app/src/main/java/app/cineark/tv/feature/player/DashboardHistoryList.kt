package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkWindowSize
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkCardBottomVignette
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkSurfaceWarm
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import coil3.compose.AsyncImage
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

internal const val PERSONAL_HISTORY_TV_ROW_LIMIT = 12
internal const val PERSONAL_HISTORY_MOBILE_ROW_LIMIT = 6
internal const val PERSONAL_FAVORITES_TV_ROW_LIMIT = 12
internal const val PERSONAL_FAVORITES_MOBILE_ROW_LIMIT = 8

private val PersonalWarmGlassIdleBrush = Brush.linearGradient(
    listOf(
        CineArkSurfaceWarm.copy(alpha = 0.84f),
        CineArkSurfaceElevated.copy(alpha = 0.80f),
    ),
)
private val PersonalWarmGlassFocusBrush = Brush.linearGradient(
    listOf(
        CineArkGlassFillWarm,
        CineArkSurfaceWarm,
    ),
)
private val PersonalRetryPillShape = RoundedCornerShape(percent = 50)
private val PersonalMobileRowCardShape = RoundedCornerShape(12.dp)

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
private fun SingleServerHistoryContent(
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MultiServerHistoryContent(
    sections: List<PersonalHistoryServerSection>,
    loading: Boolean,
    isCompactChrome: Boolean,
    topPadding: Dp,
    bottomPadding: Dp,
    horizontalPivotSpec: BringIntoViewSpec,
    historyListState: LazyListState,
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
    val scope = rememberCoroutineScope()
    val dimens = LocalArkDimens.current
    val rowLimit = if (isCompactChrome) PERSONAL_HISTORY_MOBILE_ROW_LIMIT else PERSONAL_HISTORY_TV_ROW_LIMIT
    var navJob by remember { mutableStateOf<Job?>(null) }
    var pendingIdx by remember { mutableStateOf<Int?>(null) }

    val sectionEntries = remember(sections, rowLimit) {
        sections.mapIndexed { index, sec ->
            val key = "history_srv_${sec.server.id}"
            val visibleCards = if (sec.isError) emptyList() else sec.cards.take(rowLimit)
            DashboardSectionEntry(
                sectionKey = key,
                columnIndex = index,
                itemKeys = visibleCards.map { it.key },
                hasViewAllTail = !sec.isError && sec.cards.size > rowLimit,
            )
        }
    }

    val navigateToSection: (Int) -> Unit = navigate@{ targetIdx ->
        val target = sectionEntries.getOrNull(targetIdx) ?: return@navigate
        val sec = sections.getOrNull(targetIdx) ?: return@navigate
        navJob?.cancel()
        val hState = if (sec.isError) null else rowListState(target.sectionKey)
        val req = if (targetIdx == 0) contentFocusRequester else sectionEntryRequester(target.sectionKey)
        val rowVisNow = historyListState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
        val hReady = hState == null || hState.layoutInfo.visibleItemsInfo.isNotEmpty()
        if (rowVisNow && hReady && runCatching { req.requestFocus() }.isSuccess) {
            pendingIdx = null
            return@navigate
        }
        pendingIdx = targetIdx
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                focusPersonalVerticalSection(historyListState, hState, target.columnIndex, req)
            } finally {
                if (navJob === coroutineContext[Job]) pendingIdx = null
            }
        }
        navJob = job
        job.start()
    }

    val resolvedReturn = remember(activeReturnFocus, sectionEntries) {
        activeReturnFocus?.let { resolveDashboardReturnTarget(it, sectionEntries) }
    }
    LaunchedEffect(returnFocus, loading, sectionEntries) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (loading && sectionEntries.none { pending.itemKey in it.itemKeys || it.sectionKey == pending.sectionKey }) {
            return@LaunchedEffect
        }
        val target = resolveDashboardReturnTarget(pending, sectionEntries)
        if (target == null) {
            if (!loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val focusedOk = restoreDashboardSectionReturnFocus(
            verticalListState = historyListState,
            horizontalListState = rowListState(target.sectionKey),
            target = target,
            returnCardFocusRequester = returnCardFocusRequester,
        )
        if (!focusedOk) {
            runCatching { contentFocusRequester.requestFocus() }
        }
        onClearActiveReturnFocus()
        onReturnFocusConsumed?.invoke()
    }

    val pivotSpec = rememberArkPivotBringIntoViewSpec(38.dp)
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
        LazyColumn(
            state = historyListState,
            modifier = modifier.fillMaxSize().padding(top = topPadding),
            contentPadding = PaddingValues(bottom = bottomPadding),
        ) {
            itemsIndexed(sections, key = { _, sec -> "history_srv_${sec.server.id}" }) { idx, sec ->
                val sectionKey = "history_srv_${sec.server.id}"
                val serverName = personalServerDisplayName(sec.server, sec.cards)
                val entryReq = if (idx == 0) contentFocusRequester else sectionEntryRequester(sectionKey)
                val rowNavMod = Modifier.dashboardSectionVerticalNav(
                    entryPos = idx,
                    totalCount = sectionEntries.size,
                    effectivePosition = {
                        if (navJob?.isActive == true) pendingIdx ?: idx else idx
                    },
                    onNavigateToSection = navigateToSection,
                    onNavigateUpToTopBar = onNavigateUpToTopBar,
                )
                val hasOverflow = !sec.isError && sec.cards.size > rowLimit
                val visibleCards = remember(sec.cards, rowLimit) { sec.cards.take(rowLimit) }
                Column(modifier = rowNavMod.fillMaxWidth()) {
                    PersonalServerHeaderRow(
                        serverName = serverName,
                        showDivider = idx > 0,
                        isCompactChrome = isCompactChrome,
                        isError = sec.isError,
                        errorMessage = sec.errorMessage,
                        retrying = sec.retrying,
                        retryFocusRequester = if (sec.isError) entryReq else null,
                        onRetry = { onRetryServer(sec.server.id) },
                        showMobileViewAll = isCompactChrome && hasOverflow,
                        onViewAll = {
                            onSaveReturnFocus?.invoke(
                                DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, visibleCards.size),
                            )
                            onOpenExpandedGrid(sec.server, PersonalFeed.RESUME, null, "$serverName · 继续观看")
                        },
                    )
                    if (!sec.isError) {
                        val hState = rowListState(sectionKey)
                        val returnTargetIdx = resolvedReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex
                        val entryFocusIdxState = remember(hState, visibleCards.size) {
                            derivedStateOf {
                                hState.firstVisibleItemIndex.coerceIn(0, (visibleCards.size - 1).coerceAtLeast(0))
                            }
                        }
                        var rowFocused by remember { mutableStateOf(false) }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                            LazyRow(
                                state = hState,
                                horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                                contentPadding = PaddingValues(
                                    start = dimens.pageMarginHorizontal,
                                    end = dimens.pageMarginHorizontal,
                                    top = if (isCompactChrome) 6.dp else dimens.rowTopPadding * 0.65f,
                                    bottom = if (isCompactChrome) 8.dp else dimens.rowBottomPadding * 0.75f,
                                ),
                                modifier = Modifier
                                    .arkHorizontalKeyThrottle()
                                    .onFocusChanged { rowFocused = it.hasFocus },
                            ) {
                                itemsIndexed(visibleCards, key = { _, card -> card.key }) { cardIdx, card ->
                                    val cardEntryReq = if (cardIdx == entryFocusIdxState.value) entryReq else null
                                    val cardReturnReq = if (cardIdx == returnTargetIdx) returnCardFocusRequester else null
                                    val isFirst = cardIdx == 0
                                    val isLast = !hasOverflow && cardIdx == visibleCards.lastIndex
                                    var itemFocused by remember { mutableStateOf(false) }
                                    Box(
                                        modifier = Modifier
                                            .zIndex(if (itemFocused) 1f else 0f)
                                            .onFocusChanged { itemFocused = it.hasFocus }
                                            .arkHorizontalRowBoundaryTrap(isFirst = isFirst, isLast = isLast),
                                    ) {
                                        PersonalResumeCard(
                                            card = card,
                                            cardWidth = dimens.landscapeCardWidth,
                                            rowFocused = rowFocused,
                                            cardAppearance = cardAppearance,
                                            cardFocusRequester = cardEntryReq,
                                            secondaryFocusRequester = cardReturnReq,
                                            onClick = {
                                                onSaveReturnFocus?.invoke(
                                                    DashboardReturnFocus(sectionKey, card.key, cardIdx),
                                                )
                                                onItemClick(card)
                                            },
                                            onMoreClick = {
                                                onSaveReturnFocus?.invoke(
                                                    DashboardReturnFocus(sectionKey, card.key, cardIdx),
                                                )
                                                onItemMoreClick(card)
                                            },
                                            onCardFocused = onBodyCardFocused,
                                        )
                                    }
                                }
                                if (hasOverflow) {
                                    item(key = "history_all_${sec.server.id}") {
                                        val tailReturnReq = if (returnTargetIdx == visibleCards.size) {
                                            returnCardFocusRequester
                                        } else null
                                        var tailFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .zIndex(if (tailFocused) 1f else 0f)
                                                .onFocusChanged { tailFocused = it.hasFocus }
                                                .arkHorizontalRowBoundaryTrap(isFirst = visibleCards.isEmpty(), isLast = true),
                                        ) {
                                            PersonalViewAllCard(
                                                label = "查看全部 ›",
                                                countLabel = "共 ${sec.cards.size} 项",
                                                isPortrait = false,
                                                rowFocused = rowFocused,
                                                cardGlowEnabled = cardAppearance.cardGlowEnabled,
                                                cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                                                cardFocusRequester = tailReturnReq,
                                                onClick = {
                                                    onSaveReturnFocus?.invoke(
                                                        DashboardReturnFocus(
                                                            sectionKey,
                                                            DASHBOARD_RETURN_VIEW_ALL_KEY,
                                                            visibleCards.size,
                                                        ),
                                                    )
                                                    onOpenExpandedGrid(
                                                        sec.server,
                                                        PersonalFeed.RESUME,
                                                        null,
                                                        "$serverName · 继续观看",
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 纯文本服务器标题行（供历史与收藏多服分组共用）：
 * - 在线服：仅纯文本服务器名（零头像/Emoji、零「当前」徽标、零数量、零彩点）
 * - 超时服：服务器名旁低饱和「连接超时」+ 右侧磨砂「重试」按钮
 * - 手机端溢出时右侧可选静默「全部 ›」
 */
@Composable
internal fun PersonalServerHeaderRow(
    serverName: String,
    showDivider: Boolean,
    isCompactChrome: Boolean,
    isError: Boolean = false,
    errorMessage: String? = null,
    retrying: Boolean = false,
    retryFocusRequester: FocusRequester? = null,
    onRetry: (() -> Unit)? = null,
    showMobileViewAll: Boolean = false,
    onViewAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val margin = LocalArkDimens.current.pageMarginHorizontal
    Column(modifier = modifier.fillMaxWidth()) {
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = margin)
                    .padding(top = if (isCompactChrome) 6.dp else 10.dp, bottom = if (isCompactChrome) 10.dp else 14.dp)
                    .height(0.8.dp)
                    .background(CineArkGlassBorder.copy(alpha = 0.42f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = margin,
                    end = margin,
                    top = if (!showDivider) (if (isCompactChrome) 4.dp else 6.dp) else 0.dp,
                    bottom = if (isError) (if (isCompactChrome) 10.dp else 14.dp) else (if (isCompactChrome) 4.dp else 6.dp),
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = serverName,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = if (isCompactChrome) 17.sp else 20.sp,
                        lineHeight = if (isCompactChrome) 22.sp else 26.sp,
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isError) {
                    Text(
                        text = personalSectionErrorText(errorMessage),
                        style = MaterialTheme.typography.bodySmall,
                        color = ArkTextSecondary.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                }
            }
            if (isError && onRetry != null) {
                Spacer(Modifier.width(12.dp))
                PersonalFrostedRetryButton(
                    retrying = retrying,
                    focusRequester = retryFocusRequester,
                    onClick = onRetry,
                )
            } else if (showMobileViewAll && onViewAll != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "全部 ›",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = CineArkGoldLight.copy(alpha = 0.90f),
                    modifier = Modifier
                        .clip(PersonalRetryPillShape)
                        .arkInteractive(onClick = onViewAll)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
internal fun PersonalFrostedRetryButton(
    retrying: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> ArkFocusBg
        else -> CineArkGlassFill
    }
    val fg = if (focused) ArkFocusText else ArkTextPrimary
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(PersonalRetryPillShape)
            .background(bg, PersonalRetryPillShape)
            .border(
                width = 1.dp,
                color = if (focused) CineArkGoldLight else CineArkGlassBorder,
                shape = PersonalRetryPillShape,
            )
            .arkInteractive(enabled = !retrying, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = "重试",
            tint = if (focused) ArkFocusText else CineArkGoldLight,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = if (retrying) "重试中…" else "重试",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

/**
 * 16:9 历史/续播卡片（零左上角服务器角标，纯剧照 + 琥珀进度条 + 标题 + 集数/剩余时间；
 * 手机端右上角提供轻磨砂 ⋮ 按钮，TV/手机均支持长按弹起操作面板）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonalResumeCard(
    card: PersonalCard,
    cardWidth: Dp?,
    rowFocused: Boolean,
    cardAppearance: DashboardCardAppearance,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    onCardFocused: (String?) -> Unit = {},
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val item = card.item
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0L) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val mainTitle = item.cardTitleText()
    val subtitle = remember(item) { formatHistoryResumeSubtitle(item) }

    ArkMediaCard(
        title = mainTitle,
        subtitle = subtitle,
        alwaysShowCaption = true,
        imageUrl = item.backdropUrl ?: item.imageTag,
        aspectRatio = 16f / 9f,
        cardWidth = cardWidth,
        placeholderText = mainTitle.take(1),
        optimizeMaxWidth = ArkCardMetrics.LandscapeImageMaxWidth,
        played = false,
        unplayedCount = null,
        rating = item.communityRating,
        showWatchIndicators = false,
        showRatings = cardAppearance.showRatings,
        showBottomVignette = true,
        strongVignette = true,
        ratingBottomPadding = if (progress > 0f) 10.dp else 0.dp,
        rowFocused = rowFocused,
        cardGlowEnabled = cardAppearance.cardGlowEnabled,
        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        focusModifier = focusModifier,
        onClick = onClick,
        onLongClick = onMoreClick,
        onLongClickLabel = "继续观看选项",
        onFocused = onCardFocused,
        modifier = modifier,
    ) { focused ->
        if (!profile.isTv) {
            PersonalCardMoreButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            )
        }
        val pillAlphaState = animateFloatAsState(
            targetValue = if (focused && profile.useFocusZoom) 1f else 0f,
            animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
            label = "historyResumePillAlpha",
        )
        if (progress > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(3.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 14.dp)
                .graphicsLayer { alpha = pillAlphaState.value }
                .background(CineArkBg.copy(alpha = 0.86f), ResumePillShape)
                .border(1.dp, CineArkPrimary.copy(alpha = 0.72f), ResumePillShape)
                .padding(start = 6.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "继续播放",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
        }
    }
}

/**
 * 2:3 收藏海报卡（零左上角服务器角标；手机端左下提供轻磨砂 ⋮ 按钮，避开右上观看角标与右下评分）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonalFavoritePosterCard(
    card: PersonalCard,
    cardWidth: Dp?,
    rowFocused: Boolean,
    cardAppearance: DashboardCardAppearance,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    onCardFocused: (String?) -> Unit = {},
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val item = card.item
    ArkMediaCard(
        title = item.cardTitleText(),
        subtitle = item.cardSubtitleText(),
        imageUrl = item.imageTag ?: item.backdropUrl,
        aspectRatio = 2f / 3f,
        cardWidth = cardWidth,
        placeholderText = item.name.take(1),
        optimizeMaxWidth = ArkCardMetrics.PortraitImageMaxWidth,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = cardAppearance.showWatchIndicators,
        showRatings = cardAppearance.showRatings,
        showBottomVignette = true,
        rowFocused = rowFocused,
        cardGlowEnabled = cardAppearance.cardGlowEnabled,
        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        focusModifier = focusModifier,
        onClick = onClick,
        onLongClick = onMoreClick,
        onLongClickLabel = "收藏选项",
        onFocused = onCardFocused,
        modifier = modifier,
    ) {
        if (!profile.isTv) {
            PersonalCardMoreButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            )
        }
    }
}

@Composable
private fun PersonalCardMoreButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(CineArkBg.copy(alpha = 0.72f), CircleShape)
            .border(0.8.dp, CineArkGlassBorder, CircleShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = "更多操作",
            tint = ArkTextPrimary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 手机端单服「继续观看」简洁竖向列表项（16:9 封面+琥珀进度条 + 标题/集数与剩余时间 + 右侧 ⋮）。 */
@Composable
private fun MobileHistoryListCard(
    card: PersonalCard,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = card.item
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0L) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val imageUrl = remember(item.backdropUrl, item.imageTag) {
        optimizeCardImageUrl(item.backdropUrl ?: item.imageTag, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    val title = item.cardTitleText()
    val subtitle = remember(item) { formatHistoryResumeSubtitle(item) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(PersonalMobileRowCardShape)
            .background(CineArkGlassFill, PersonalMobileRowCardShape)
            .border(0.8.dp, CineArkGlassBorder, PersonalMobileRowCardShape)
            .arkInteractive(onClick = onClick, onLongClick = onMoreClick, onLongClickLabel = "继续观看选项")
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .width(132.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(DashboardLibraryTileBrush),
            contentAlignment = Alignment.Center,
        ) {
            if (!imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    onSuccess = { success ->
                        ImagePaletteExtractor.cacheFromCoilImageAsync(imageUrl, success.result.image)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = title.take(1),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextSecondary,
                )
            }
            CineArkCardBottomVignette(modifier = Modifier.align(Alignment.BottomCenter), strong = true)
            if (progress > 0f) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 5.dp)
                        .height(3.dp)
                        .clip(ResumePillShape)
                        .background(CineArkOnDark.copy(alpha = 0.24f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .height(3.dp)
                            .clip(ResumePillShape)
                            .background(CineArkBeamBrush),
                    )
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PersonalCardMoreButton(onClick = onMoreClick)
    }
}

/** 行末暖玻璃「全部」卡（匹配 16:9 或 2:3 尺寸，带焦点高亮与底部等高占位，避免与同行卡错位）。 */
@Composable
internal fun PersonalViewAllCard(
    label: String,
    countLabel: String,
    isPortrait: Boolean,
    rowFocused: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onClick: () -> Unit,
    cardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val ratio = if (isPortrait) 2f / 3f else 16f / 9f
    val captionReserve = if (profile.isCompact && !profile.isTv) 44.dp else 62.dp

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .then(if (cardFocusRequester != null) Modifier.focusRequester(cardFocusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .arkInteractive(
                    onClick = onClick,
                    interactionSource = interactionSource,
                )
                .arkCardHighlight(
                    focused = focused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = dimens.defaultCardScale,
                    shape = ArkCardShape,
                    glowColor = CineArkPrimary,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(
                    if (focused) PersonalWarmGlassFocusBrush else PersonalWarmGlassIdleBrush,
                    ArkCardShape,
                )
                .border(
                    width = 1.dp,
                    color = if (focused) CineArkGoldLight.copy(alpha = 0.65f) else CineArkGlassBorder,
                    shape = ArkCardShape,
                )
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isPortrait) 42.dp else 36.dp)
                        .clip(CircleShape)
                        .then(
                            if (focused) {
                                Modifier.background(CineArkGoldBrush, CircleShape)
                            } else {
                                Modifier
                                    .background(CineArkPrimary.copy(alpha = 0.16f), CircleShape)
                                    .border(1.dp, CineArkPrimary.copy(alpha = 0.45f), CircleShape)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = label,
                        tint = if (focused) ArkFocusText else CineArkGoldLight,
                        modifier = Modifier.size(if (isPortrait) 20.dp else 18.dp),
                    )
                }
                Spacer(Modifier.height(if (isPortrait) 12.dp else 8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkGoldLight else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(captionReserve))
    }
}

/**
 * 历史/收藏卡片长按（TV）或点 ⋮（手机）弹出的自适应操作面板（ArkAdaptiveSheet）。
 */
@Composable
internal fun PersonalCardActionSheet(
    card: PersonalCard?,
    feed: PersonalFeed,
    onDismiss: () -> Unit,
    onPlay: (PersonalCard) -> Unit,
    onOpenDetails: (PersonalCard) -> Unit,
    onRemove: (PersonalCard) -> Unit,
) {
    if (card == null) return
    val profile = LocalArkUiProfile.current
    val autoFocusFirst = !profile.useBottomSheetForPanels && profile.isTv
    val serverName = card.serverLabel.trim().ifBlank { card.server.name.ifBlank { card.server.baseUrl } }
    val canDirectPlay = card.item.type != ItemType.SERIES && card.item.type != ItemType.SEASON
    val primaryLabel = if (feed == PersonalFeed.RESUME) "继续播放" else "立即观看"
    val removeLabel = if (feed == PersonalFeed.RESUME) {
        "移出「$serverName」继续观看"
    } else {
        "取消「$serverName」收藏"
    }
    val removeIcon = if (feed == PersonalFeed.RESUME) Icons.Filled.DeleteOutline else Icons.Filled.FavoriteBorder

    ArkAdaptiveSheet(
        visible = true,
        onDismiss = onDismiss,
        title = card.item.cardTitleText(),
    ) {
        if (canDirectPlay) {
            PersonalSheetActionRow(
                label = primaryLabel,
                icon = Icons.Rounded.PlayArrow,
                autoFocus = autoFocusFirst,
                focusKey = card.key,
                onClick = {
                    onDismiss()
                    onPlay(card)
                },
            )
        }
        PersonalSheetActionRow(
            label = "进入详情页",
            icon = Icons.AutoMirrored.Filled.OpenInNew,
            autoFocus = autoFocusFirst && !canDirectPlay,
            focusKey = card.key,
            onClick = {
                onDismiss()
                onOpenDetails(card)
            },
        )
        PersonalSheetActionRow(
            label = removeLabel,
            icon = removeIcon,
            destructive = true,
            onClick = {
                onDismiss()
                onRemove(card)
            },
        )
    }
}

@Composable
private fun PersonalSheetActionRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    destructive: Boolean = false,
    autoFocus: Boolean = false,
    focusKey: Any = Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(focusKey) {
            for (attempt in 0 until 8) {
                yield()
                runCatching { firstFocus.requestFocus() }
                yield()
                if (focused) break
                delay(16)
            }
        }
    }
    val tint = when {
        focused -> ArkFocusText
        destructive -> CineArkError
        else -> CineArkGoldLight
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(ResumeActionShape)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (autoFocus) Modifier.focusRequester(firstFocus) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) ArkFocusText else if (destructive) CineArkError else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 行末「全部」全屏多列网格（同时支持收藏 2:3 海报网格与历史 16:9 续播网格；返回键平滑退出）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonalExpandedGridOverlay(
    target: PersonalExpandedGridTarget,
    cards: List<PersonalCard>,
    cardAppearance: DashboardCardAppearance,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onBack: () -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
    focusBlocked: Boolean = false,
    returnFocusCardKey: String? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    ArkBackHandler(enabled = true, onBack = onBack)
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val topSafe = if (isCompactMobile) rememberCompactTopSafePadding(extra = 10.dp) else 24.dp
    val isPortrait = target.feed == PersonalFeed.FAVORITES
    val cols = if (isPortrait) {
        when {
            profile.isTv -> 5
            profile.isCompact -> 3
            profile.windowSize == ArkWindowSize.MEDIUM -> 4
            else -> 6
        }
    } else {
        when {
            profile.isTv -> 4
            profile.isCompact -> 2
            profile.windowSize == ArkWindowSize.MEDIUM -> 3
            else -> 4
        }
    }
    val backFocus = remember { FocusRequester() }
    val firstCardFocus = remember { FocusRequester() }
    val returnCardFocus = remember { FocusRequester() }
    var gridFocused by remember { mutableStateOf(false) }
    val returnTargetIdx = remember(cards, returnFocusCardKey) {
        if (returnFocusCardKey.isNullOrBlank()) -1 else cards.indexOfFirst { it.key == returnFocusCardKey }
    }

    LaunchedEffect(target, cards.isEmpty(), profile.isTv, returnFocusCardKey, focusBlocked) {
        if (focusBlocked) return@LaunchedEffect
        if (!profile.isTv) {
            if (returnFocusCardKey != null) onReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        val restoreIdx = if (returnTargetIdx >= 0) returnTargetIdx else -1
        for (attempt in 0 until 10) {
            yield()
            if (restoreIdx >= 0) {
                if (gridState.layoutInfo.visibleItemsInfo.none { it.index == restoreIdx }) {
                    gridState.scrollToItem(restoreIdx)
                    delay(16)
                    continue
                }
                if (runCatching { returnCardFocus.requestFocus() }.isSuccess) break
            } else {
                val req = if (cards.isNotEmpty()) firstCardFocus else backFocus
                if (runCatching { req.requestFocus() }.isSuccess) break
            }
            delay(24)
        }
        if (returnFocusCardKey != null) onReturnFocusConsumed?.invoke()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DashboardBg)
            .pointerInput(Unit) { detectTapGestures { } }
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = topSafe,
                    bottom = if (isCompactMobile) 12.dp else 18.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PersonalGridBackButton(
                onClick = onBack,
                focusRequester = backFocus,
                onDown = if (cards.isNotEmpty()) {
                    { runCatching { firstCardFocus.requestFocus() } }
                } else null,
            )
            Text(
                text = target.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = if (isCompactMobile) 19.sp else 23.sp,
                ),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        if (cards.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (isPortrait) "暂无收藏" else "暂无观看历史",
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
            }
            return@Column
        }

        val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
        val lastRowStart = remember(cards.size, cols) { ((cards.size - 1) / cols) * cols }
        val gridContent: @Composable () -> Unit = {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = if (isCompactMobile) 6.dp else 14.dp,
                    bottom = if (isCompactMobile) 32.dp else 56.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(
                    if (isPortrait) dimens.portraitSpacing else dimens.landscapeSpacing,
                ),
                verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 14.dp else 22.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { gridFocused = it.hasFocus },
            ) {
                gridItemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
                    val isFirstInRow = idx % cols == 0
                    val isLastInRow = idx % cols == cols - 1 || idx == cards.lastIndex
                    val isTopRow = idx < cols
                    val isBottomRow = idx >= lastRowStart
                    val edgeNavMod = if (isTopRow || isBottomRow) {
                        Modifier.onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                isTopRow && ev.key == Key.DirectionUp -> {
                                    runCatching { backFocus.requestFocus() }
                                    true
                                }
                                isBottomRow && ev.key == Key.DirectionDown -> true
                                else -> false
                            }
                        }
                    } else Modifier
                    val cardModifier = Modifier
                        .fillMaxWidth()
                        .arkHorizontalRowBoundaryTrap(isFirst = isFirstInRow, isLast = isLastInRow)
                    if (isPortrait) {
                        PersonalFavoritePosterCard(
                            card = card,
                            cardWidth = null,
                            rowFocused = gridFocused,
                            cardAppearance = cardAppearance,
                            cardFocusRequester = if (idx == 0) firstCardFocus else null,
                            secondaryFocusRequester = if (idx == returnTargetIdx) returnCardFocus else null,
                            focusModifier = edgeNavMod,
                            onClick = { onItemClick(card) },
                            onMoreClick = { onItemMoreClick(card) },
                            onCardFocused = onBodyCardFocused,
                            modifier = cardModifier,
                        )
                    } else {
                        PersonalResumeCard(
                            card = card,
                            cardWidth = null,
                            rowFocused = gridFocused,
                            cardAppearance = cardAppearance,
                            cardFocusRequester = if (idx == 0) firstCardFocus else null,
                            secondaryFocusRequester = if (idx == returnTargetIdx) returnCardFocus else null,
                            focusModifier = edgeNavMod,
                            onClick = { onItemClick(card) },
                            onMoreClick = { onItemMoreClick(card) },
                            onCardFocused = onBodyCardFocused,
                            modifier = cardModifier,
                        )
                    }
                }
            }
        }
        if (profile.usePivotScroll) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) { gridContent() }
        } else {
            gridContent()
        }
    }
}

@Composable
private fun PersonalGridBackButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    onDown: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(40.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight -> true
                    Key.DirectionDown -> {
                        onDown?.invoke()
                        true
                    }
                    else -> false
                }
            }
            .clip(CircleShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill, CircleShape)
            .border(1.dp, if (focused) CineArkGoldLight else CineArkGlassBorder, CircleShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}
