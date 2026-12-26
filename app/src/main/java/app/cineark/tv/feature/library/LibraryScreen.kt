package app.cineark.tv.feature.library

import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveLibraryGridColumns
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.TopBarPillBg
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.LibraryUiState
import app.cineark.tv.core.ui.theme.placeholderColor

/**
 * 媒体库网格页。
 *
 * - 6 列 2:3 竖版海报网格 + Coil 封面加载 + 无图渐变首字兜底。
 * - 顶栏「筛选 / 排序 / 媒体库选项」均接入右侧 280dp 悬空面板，支持真实重排与多维过滤。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    libraryState: LibraryUiState,
    activeServer: MediaServer?,
    fallbackItems: List<LibraryItem> = emptyList(),
    loading: Boolean = false,
    error: String? = null,
    onItemClicked: (LibraryItem) -> Unit,
    onBack: () -> Unit,
    onSearch: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    onReloadOptions: ((sortByApi: String, descending: Boolean, collapseCollections: Boolean, filterApi: String?, typeFilter: ItemType?) -> Unit)? = null,
    initialTypeFilter: ItemType? = null,
    titleOverride: String? = null,
    defaultSortSetting: String = "添加日期",
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    externalGridState: androidx.compose.foundation.lazy.grid.LazyGridState? = null,
    externalSortBy: LibrarySortBy? = null,
    externalDescending: Boolean? = null,
    externalStatusFilter: LibraryStatusFilter? = null,
    externalTypeFilter: ItemType? = null,
    externalCollapseCollections: Boolean? = null,
    onOptionsChanged: ((LibrarySortBy, Boolean, LibraryStatusFilter, ItemType?, Boolean) -> Unit)? = null,
    returnFocusItemId: String? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    libraryViews: List<MediaLibraryView> = emptyList(),
    activeLibraryViewId: String? = null,
    onSelectLibraryView: ((MediaLibraryView) -> Unit)? = null,
    unpinLeftFocus: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val (initialSort, initialDesc) = remember(defaultSortSetting) {
        LibrarySortBy.fromSetting(defaultSortSetting)
    }
    var localSortBy by remember(defaultSortSetting) { mutableStateOf(initialSort) }
    var localDescending by remember(defaultSortSetting) { mutableStateOf(initialDesc) }
    var localStatusFilter by remember { mutableStateOf(LibraryStatusFilter.ALL) }
    var localTypeFilter by remember(initialTypeFilter) { mutableStateOf(initialTypeFilter) }
    var localCollapseCollections by remember { mutableStateOf(false) }
    val sortBy = externalSortBy ?: localSortBy
    val descending = externalDescending ?: localDescending
    val statusFilter = externalStatusFilter ?: localStatusFilter
    val typeFilter = externalTypeFilter ?: localTypeFilter
    val collapseCollections = externalCollapseCollections ?: localCollapseCollections
    fun updateOptions(
        nextSort: LibrarySortBy = sortBy,
        nextDesc: Boolean = descending,
        nextStatus: LibraryStatusFilter = statusFilter,
        nextType: ItemType? = typeFilter,
        nextCollapse: Boolean = collapseCollections,
    ) {
        localSortBy = nextSort
        localDescending = nextDesc
        localStatusFilter = nextStatus
        localTypeFilter = nextType
        localCollapseCollections = nextCollapse
        onOptionsChanged?.invoke(nextSort, nextDesc, nextStatus, nextType, nextCollapse)
    }
    var openPanel by remember { mutableStateOf<LibrarySidePanel?>(null) }
    var panelCameFromOptions by remember { mutableStateOf(false) }

    // 面板打开时：若从「媒体库选项」钻入排序/筛选，按返回退回「媒体库选项」；否则直接关闭面板。
    ArkBackHandler(enabled = openPanel != null) {
        if (panelCameFromOptions && openPanel != LibrarySidePanel.OPTIONS) {
            openPanel = LibrarySidePanel.OPTIONS
        } else {
            openPanel = null
            panelCameFromOptions = false
        }
    }

    fun dispatchServerReload(
        nextSort: LibrarySortBy = sortBy,
        nextDesc: Boolean = descending,
        nextCollapse: Boolean = collapseCollections,
        nextStatus: LibraryStatusFilter = statusFilter,
        nextType: ItemType? = typeFilter,
    ) {
        onReloadOptions?.invoke(
            nextSort.apiValue,
            nextDesc,
            nextCollapse,
            nextStatus.apiFilter,
            nextType,
        )
    }

    val sourceItems = libraryState.libraryViewItems ?: fallbackItems
    val displayed = remember(sourceItems, sortBy, descending, statusFilter, typeFilter, onReloadOptions != null) {
        if (onReloadOptions != null) {
            sourceItems
        } else {
            LibraryQuery.apply(
                items = sourceItems,
                sortBy = sortBy,
                descending = descending,
                status = statusFilter,
                typeFilter = typeFilter,
            )
        }
    }

    val internalGridState = rememberLazyGridState()
    val gridState = externalGridState ?: internalGridState
    val nearBottom by remember(displayed.size, libraryState.libraryHasMore) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            libraryState.libraryHasMore && displayed.isNotEmpty() && lastVisible >= displayed.size - 12
        }
    }
    LaunchedEffect(nearBottom, displayed.size) {
        if (nearBottom && !libraryState.libraryLoadingMore) onLoadMore()
    }

    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val navBarBottom = if (!profile.isTv) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    val fixedCols = resolveLibraryGridColumns(profile)
    val headerTitle = titleOverride ?: activeServer?.name ?: "媒体库"

    val filterSummary = remember(statusFilter, typeFilter) {
        val parts = buildList {
            typeFilter?.let { add(itemTypeLabel(it)) }
            if (statusFilter != LibraryStatusFilter.ALL) add(statusFilter.label)
        }
        if (parts.isEmpty()) "筛选" else "筛选：${parts.joinToString("·")}"
    }

    var screenHasFocus by remember { mutableStateOf(false) }
    val headerFirstFocus = remember { FocusRequester() }
    LaunchedEffect(displayed.isEmpty(), openPanel, profile.isTv, screenHasFocus) {
        if (profile.isTv && displayed.isEmpty() && openPanel == null && !screenHasFocus) {
            for (attempt in 0 until 8) {
                yield()
                runCatching { headerFirstFocus.requestFocus() }
                yield()
                if (screenHasFocus) break
                delay(25)
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(LibraryBg)
            .onFocusChanged { screenHasFocus = it.hasFocus },
    ) {
        Column(modifier.fillMaxSize()) {
            LibraryHeaderRow(
                libraryName = headerTitle,
                filterLabel = filterSummary,
                sortLabel = "排序：${sortBy.label}",
                descending = descending,
                showBackButton = resolveShouldShowPageBackButton(profile),
                compact = isCompactMobile,
                firstFocusRequester = headerFirstFocus,
                onBack = onBack,
                onFilterClick = { panelCameFromOptions = false; openPanel = LibrarySidePanel.FILTER },
                onSortClick = { panelCameFromOptions = false; openPanel = LibrarySidePanel.SORT },
                onOptionsClick = { panelCameFromOptions = false; openPanel = LibrarySidePanel.OPTIONS },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                    .padding(
                        start = dimens.pageMarginHorizontal,
                        end = dimens.pageMarginHorizontal,
                        top = if (profile.isTv) 34.dp else if (isCompactMobile) rememberCompactTopSafePadding(extra = 6.dp) else 18.dp,
                        bottom = if (isCompactMobile) 10.dp else 16.dp,
                    ),
            )
            when {
                loading && sourceItems.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LibraryFg)
                }
                error != null && sourceItems.isEmpty() -> Box(
                    Modifier.fillMaxSize().padding(horizontal = 40.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(error, color = CineArkError, style = MaterialTheme.typography.bodyLarge)
                }
                displayed.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (sourceItems.isEmpty()) "暂无内容或加载失败" else "无匹配内容",
                        color = LibrarySubFg,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                else -> {
                    var gridFocused by remember { mutableStateOf(false) }
                    val firstGridCardFocus = remember { FocusRequester() }
                    val returnCardFocus = remember { FocusRequester() }
                    var initialGridFocused by remember(titleOverride, activeLibraryViewId, activeServer?.id) {
                        mutableStateOf(false)
                    }
                    var pendingReturnId by remember(titleOverride, activeLibraryViewId, activeServer?.id) {
                        mutableStateOf(returnFocusItemId)
                    }
                    if (returnFocusItemId != null && returnFocusItemId != pendingReturnId) {
                        pendingReturnId = returnFocusItemId
                        initialGridFocused = false
                    }
                    val targetFocusIdx = remember(displayed, pendingReturnId) {
                        if (!pendingReturnId.isNullOrBlank()) displayed.indexOfFirst { it.id == pendingReturnId } else -1
                    }
                    val entryFallbackIdx = remember(gridState, displayed.size) {
                        derivedStateOf { gridState.firstVisibleItemIndex.coerceIn(0, (displayed.size - 1).coerceAtLeast(0)) }
                    }.value
                    LaunchedEffect(
                        displayed.firstOrNull()?.id,
                        displayed.size,
                        openPanel,
                        targetFocusIdx,
                        profile.isTv,
                        screenHasFocus,
                    ) {
                        if (profile.isTv && displayed.isNotEmpty() && openPanel == null && (!initialGridFocused || !screenHasFocus)) {
                            val req = if (targetFocusIdx >= 0) returnCardFocus else firstGridCardFocus
                            val needInitialGridFocus = !initialGridFocused
                            for (attempt in 0 until 14) {
                                yield()
                                if (targetFocusIdx >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.index == targetFocusIdx }) {
                                    gridState.scrollToItem(targetFocusIdx)
                                    delay(16)
                                    continue
                                }
                                runCatching { req.requestFocus() }
                                yield()
                                val landed = if (needInitialGridFocus) gridFocused else (gridFocused || screenHasFocus)
                                if (landed) {
                                    initialGridFocused = true
                                    if (targetFocusIdx >= 0) {
                                        pendingReturnId = null
                                        onReturnFocusConsumed?.invoke()
                                    }
                                    break
                                }
                                delay(30)
                            }
                            if (!screenHasFocus) {
                                runCatching { headerFirstFocus.requestFocus() }
                            }
                        }
                    }
                    val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
                    val gridContent: @Composable () -> Unit = {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = if (fixedCols != null) {
                                GridCells.Fixed(fixedCols)
                            } else {
                                GridCells.Adaptive(minSize = dimens.libraryMinCellWidth)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                                .arkHorizontalKeyThrottle()
                                .onFocusChanged { gridFocused = it.hasFocus },
                            contentPadding = PaddingValues(
                                start = dimens.pageMarginHorizontal,
                                end = dimens.pageMarginHorizontal,
                                top = if (isCompactMobile) 6.dp else 22.dp,
                                bottom = (if (isCompactMobile) 28.dp else 64.dp) + navBarBottom,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(dimens.portraitSpacing),
                            verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 12.dp else 30.dp),
                        ) {
                            itemsIndexed(displayed, key = { _, it -> it.id }) { idx, item ->
                                LibraryPosterCard(
                                    item = item,
                                    gridFocused = gridFocused,
                                    showCardWatchIndicators = showCardWatchIndicators,
                                    showCardRatings = showCardRatings,
                                    cardGlowEnabled = cardGlowEnabled,
                                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                                    cardFocusRequester = when {
                                        targetFocusIdx == idx -> returnCardFocus
                                        targetFocusIdx < 0 && idx == entryFallbackIdx -> firstGridCardFocus
                                        else -> null
                                    },
                                    onClick = { onItemClicked(item) },
                                    onLongClick = { openPanel = LibrarySidePanel.OPTIONS },
                                )
                            }
                            if (libraryState.libraryLoadingMore) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 18.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(color = LibraryFg, modifier = Modifier.size(28.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (profile.usePivotScroll) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) {
                            gridContent()
                        }
                    } else {
                        gridContent()
                    }
                }
            }
        }
        GlobalHintText(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 24.dp),
            text = "长按确定更多选项",
        )

        val panel = openPanel
        if (panel != null) {
            val panelTitle = when (panel) {
                LibrarySidePanel.FILTER -> "筛选"
                LibrarySidePanel.SORT -> "排序"
                LibrarySidePanel.OPTIONS -> "媒体库选项"
            }
            val onDismissPanel: () -> Unit = {
                openPanel = null
                panelCameFromOptions = false
            }
            val filterSummaryLabel = if (filterSummary == "筛选") "未筛选" else filterSummary.removePrefix("筛选：")
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(
                    visible = true,
                    onDismiss = onDismissPanel,
                    title = panelTitle,
                ) {
                    LibraryPanelContent(
                        panel = panel,
                        sortBy = sortBy,
                        descending = descending,
                        statusFilter = statusFilter,
                        typeFilter = typeFilter,
                        collapseCollections = collapseCollections,
                        filterSummaryText = filterSummaryLabel,
                        firstFocus = null,
                        onSelectSort = {
                            updateOptions(nextSort = it)
                            dispatchServerReload(nextSort = it)
                        },
                        onToggleDirection = {
                            val next = !descending
                            updateOptions(nextDesc = next)
                            dispatchServerReload(nextDesc = next)
                        },
                        onSelectStatus = {
                            val next = if (statusFilter == it) LibraryStatusFilter.ALL else it
                            updateOptions(nextStatus = next)
                            dispatchServerReload(nextStatus = next)
                        },
                        onSelectType = {
                            updateOptions(nextType = it)
                            dispatchServerReload(nextType = it)
                        },
                        onToggleCollapseCollections = { next ->
                            updateOptions(nextCollapse = next)
                            dispatchServerReload(nextCollapse = next)
                        },
                        onSwitchPanel = { next ->
                            panelCameFromOptions = (panel == LibrarySidePanel.OPTIONS)
                            openPanel = next
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(
                            if (!profile.isTv) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onDismissPanel,
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    LibraryRightPanel(
                        panel = panel,
                        sortBy = sortBy,
                        descending = descending,
                        statusFilter = statusFilter,
                        typeFilter = typeFilter,
                        collapseCollections = collapseCollections,
                        filterSummaryText = filterSummaryLabel,
                        onSelectSort = {
                            updateOptions(nextSort = it)
                            dispatchServerReload(nextSort = it)
                        },
                        onToggleDirection = {
                            val next = !descending
                            updateOptions(nextDesc = next)
                            dispatchServerReload(nextDesc = next)
                        },
                        onSelectStatus = {
                            val next = if (statusFilter == it) LibraryStatusFilter.ALL else it
                            updateOptions(nextStatus = next)
                            dispatchServerReload(nextStatus = next)
                        },
                        onSelectType = {
                            updateOptions(nextType = it)
                            dispatchServerReload(nextType = it)
                        },
                        onToggleCollapseCollections = { next ->
                            updateOptions(nextCollapse = next)
                            dispatchServerReload(nextCollapse = next)
                        },
                        onSwitchPanel = { next ->
                            panelCameFromOptions = (panel == LibrarySidePanel.OPTIONS)
                            openPanel = next
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
    }
}

internal val LibraryBg = ArkBgDeep
internal val LibraryFg = ArkTextPrimary
internal val LibrarySubFg = ArkTextSecondary
internal val LibraryPillBg = TopBarPillBg
internal val LibraryFocusBg = ArkFocusBg
internal val LibraryFocusFg = ArkFocusText
internal val LibraryPillShape = RoundedCornerShape(50)
internal val LibraryPanelShape = RoundedCornerShape(17.dp)
internal val LibraryRowShape = RoundedCornerShape(10.dp)
internal val LIBRARY_STATUS_FILTERS = listOf(
    LibraryStatusFilter.PLAYED,
    LibraryStatusFilter.UNPLAYED,
    LibraryStatusFilter.RESUMABLE,
    LibraryStatusFilter.FAVORITE,
)
internal val LIBRARY_TYPE_FILTERS = listOf(ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE, ItemType.MUSIC)
internal val LIBRARY_PLACEHOLDER_BRUSHES: Map<ItemType, Brush> = ItemType.entries.associateWith { type ->
    val base = placeholderColor(type)
    Brush.linearGradient(listOf(base.copy(alpha = 0.55f), base.copy(alpha = 0.18f)))
}

