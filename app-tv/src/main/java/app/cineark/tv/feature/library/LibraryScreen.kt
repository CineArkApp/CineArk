package app.cineark.tv.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveLibraryGridColumns
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.GlobalHintText
import app.cineark.tv.core.ui.theme.TopBarPillBg
import app.cineark.tv.core.ui.theme.TvHintSafeBottomPadding
import app.cineark.tv.core.ui.theme.TvHintSafeEndPadding
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.LibraryUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

private enum class LibraryPanelTrigger { FILTER, SORT, OPTIONS, GRID_CARD }

/**
 * 媒体库网格页。
 * - 6 列 2:3 竖版海报网格 + Coil 封面加载 + 无图渐变首字兜底。
 * - 顶栏「筛选 / 排序 / 媒体库选项」均接入右侧 280dp 悬空面板，支持真实重排与多维过滤。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(
    libraryState: LibraryUiState,
    activeServer: MediaServer?,
    modifier: Modifier = Modifier,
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
    externalGridState: LazyGridState? = null,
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
) {
    val isPlaylistContainer = libraryState.activeContainerIsPlaylist
    val isBoxSetContainer = libraryState.activeContainerIsBoxSet
    val scopeKey = remember(
        titleOverride,
        activeLibraryViewId,
        activeServer?.id,
        isPlaylistContainer,
        isBoxSetContainer,
    ) {
        listOf(titleOverride, activeLibraryViewId, activeServer?.id, isPlaylistContainer, isBoxSetContainer)
    }
    val (initialSort, initialDesc) = remember(
        defaultSortSetting,
        isPlaylistContainer,
        isBoxSetContainer,
        libraryState.activeContainerTitle,
    ) {
        when {
            isPlaylistContainer -> LibrarySortBy.PLAYLIST_ORDER to false
            isBoxSetContainer -> LibrarySortBy.PREMIERE to false
            !libraryState.activeContainerTitle.isNullOrBlank() -> LibrarySortBy.NAME to false
            else -> LibrarySortBy.fromSetting(defaultSortSetting)
        }
    }
    var localSortBy by remember(scopeKey, defaultSortSetting, initialSort, initialDesc) { mutableStateOf(initialSort) }
    var localDescending by remember(scopeKey, defaultSortSetting, initialSort, initialDesc) { mutableStateOf(initialDesc) }
    var localStatusFilter by remember(scopeKey) { mutableStateOf(LibraryStatusFilter.ALL) }
    var localTypeFilter by remember(scopeKey, initialTypeFilter) { mutableStateOf(initialTypeFilter) }
    var localCollapseCollections by remember(scopeKey) { mutableStateOf(false) }
    val sortBy = externalSortBy ?: localSortBy
    val descending = externalDescending ?: localDescending
    val statusFilter = externalStatusFilter ?: localStatusFilter
    val typeFilter = externalTypeFilter ?: localTypeFilter
    val collapseCollections = externalCollapseCollections ?: localCollapseCollections
    fun updateOptions(
        nextSort: LibrarySortBy = sortBy, nextDesc: Boolean = descending,
        nextStatus: LibraryStatusFilter = statusFilter, nextType: ItemType? = typeFilter,
        nextCollapse: Boolean = collapseCollections,
    ) {
        localSortBy = nextSort; localDescending = nextDesc
        localStatusFilter = nextStatus; localTypeFilter = nextType; localCollapseCollections = nextCollapse
        onOptionsChanged?.invoke(nextSort, nextDesc, nextStatus, nextType, nextCollapse)
    }
    var openPanel by remember { mutableStateOf<LibrarySidePanel?>(null) }
    var panelTrigger by remember { mutableStateOf<LibraryPanelTrigger?>(null) }
    var panelReturnCardId by remember { mutableStateOf<String?>(null) }

    ArkBackHandler(enabled = openPanel != null) {
        openPanel = null
    }

    fun dispatchServerReload(
        nextSort: LibrarySortBy = sortBy, nextDesc: Boolean = descending,
        nextCollapse: Boolean = collapseCollections, nextStatus: LibraryStatusFilter = statusFilter,
        nextType: ItemType? = typeFilter,
    ) {
        onReloadOptions?.invoke(nextSort.apiValue, nextDesc, nextCollapse, nextStatus.apiFilter, nextType)
    }

    val sourceItems = libraryState.libraryViewItems ?: fallbackItems
    val displayed = remember(sourceItems, sortBy, descending, statusFilter, typeFilter, onReloadOptions != null) {
        if (onReloadOptions != null) sourceItems
        else LibraryQuery.apply(sourceItems, sortBy, descending, statusFilter, typeFilter)
    }

    val internalGridState = rememberLazyGridState()
    val gridState = externalGridState ?: internalGridState
    // 仅在用户主动切换排序/方向/筛选/合集折叠时滚回顶部；跳过首次挂载，避免从详情页返回时丢失原浏览位置。
    var didInitOptions by remember(scopeKey) { mutableStateOf(false) }
    LaunchedEffect(scopeKey, sortBy, descending, statusFilter, typeFilter, collapseCollections) {
        if (!didInitOptions) {
            didInitOptions = true
        } else {
            gridState.scrollToItem(0)
        }
    }
    val nearBottom by remember(gridState, displayed.size, libraryState.libraryHasMore) {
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
    val isCompactMobile = false
    val navBarBottom = 0.dp
    val headerTitle = titleOverride ?: activeServer?.name ?: "媒体库"
    val filterSummary = remember(statusFilter, typeFilter) {
        val parts = buildList {
            typeFilter?.let { add(itemTypeLabel(it)) }
            if (statusFilter != LibraryStatusFilter.ALL) add(statusFilter.label)
        }
        if (parts.isEmpty()) "筛选" else "筛选：${parts.joinToString("·")}"
    }

    val filterActive = statusFilter != LibraryStatusFilter.ALL || typeFilter != null
    val optionsHighlighted = collapseCollections
    val canReset = filterActive || collapseCollections || sortBy != initialSort || descending != initialDesc
    val displayTotalCount = libraryState.libraryTotalCount?.takeIf { it >= displayed.size } ?: displayed.size
    var screenHasFocus by remember { mutableStateOf(false) }
    var gridHasFocus by remember { mutableStateOf(false) }
    val latestScreenHasFocus by rememberUpdatedState(screenHasFocus)
    var gridFocusSettled by remember(scopeKey) { mutableStateOf(false) }
    val effectiveReturnItemId = returnFocusItemId ?: panelReturnCardId
    LaunchedEffect(effectiveReturnItemId) {
        if (effectiveReturnItemId != null) gridFocusSettled = false
    }
    val awaitingGridFocus = profile.isTv && openPanel == null && displayed.isNotEmpty() && (!gridFocusSettled || effectiveReturnItemId != null)
    val headerFirstFocus = rememberTrackedFocusRequester()
    val headerSortFocus = rememberTrackedFocusRequester()
    val headerOptionsFocus = rememberTrackedFocusRequester()
    val gridFirstCardFocus = rememberTrackedFocusRequester()
    val gridReturnCardFocus = rememberTrackedFocusRequester()
    val panelReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = openPanel != null) {
        when (panelTrigger) {
            LibraryPanelTrigger.GRID_CARD -> when {
                displayed.isEmpty() -> headerFirstFocus
                gridReturnCardFocus.isAttached -> gridReturnCardFocus
                gridFirstCardFocus.isAttached -> gridFirstCardFocus
                else -> headerFirstFocus
            }
            LibraryPanelTrigger.SORT -> headerSortFocus
            LibraryPanelTrigger.OPTIONS -> headerOptionsFocus
            LibraryPanelTrigger.FILTER, null -> headerFirstFocus
        }
    }
    LaunchedEffect(displayed.isEmpty(), loading, openPanel, profile.isTv) {
        if (profile.isTv && !loading && displayed.isEmpty() && openPanel == null && !latestScreenHasFocus) {
            for (attempt in 0 until 8) {
                withFrameNanos { }
                runCatching { headerFirstFocus.requester.requestFocus() }
                withFrameNanos { }
                if (latestScreenHasFocus) break
                delay(25)
            }
        }
    }
    var hadOpenPanel by remember { mutableStateOf(false) }
    LaunchedEffect(openPanel, profile.isTv) {
        if (openPanel != null) {
            hadOpenPanel = true
        } else if (hadOpenPanel && profile.isTv) {
            val returnEpoch = panelReturnGate.currentEpoch()
            hadOpenPanel = false
            val trigger = panelTrigger
            if (trigger == LibraryPanelTrigger.GRID_CARD) {
                if (displayed.isEmpty()) {
                    panelReturnCardId = null
                    panelTrigger = null
                    panelReturnGate.disarmReturn(returnEpoch)
                }
            } else {
                try {
                    gridFocusSettled = true
                    panelReturnCardId = null
                    val targetHeader = when (trigger) {
                        LibraryPanelTrigger.SORT -> headerSortFocus.requester
                        LibraryPanelTrigger.OPTIONS -> headerOptionsFocus.requester
                        else -> headerFirstFocus.requester
                    }
                    for (attempt in 0 until 8) {
                        withFrameNanos { }
                        if (runCatching { targetHeader.requestFocus() }.isSuccess && latestScreenHasFocus) break
                        delay(20)
                    }
                    if (!latestScreenHasFocus) {
                        panelReturnGate.disarmReturn(returnEpoch)
                        runCatching { headerFirstFocus.requester.requestFocus() }
                    }
                } finally {
                    panelTrigger = null
                    panelReturnGate.disarmReturn(returnEpoch)
                }
            }
        }
    }

    Box(modifier.fillMaxSize().background(LibraryBg).onFocusChanged { screenHasFocus = it.hasFocus }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties {
                    enter = { panelReturnGate.resolveEnter(openPanel != null) }
                }
                .focusGroup(),
        ) {
            LibraryHeaderRow(
                libraryName = headerTitle,
                filterLabel = filterSummary,
                sortLabel = "排序：${sortBy.label}",
                descending = descending,
                itemCount = displayTotalCount,
                filterActive = filterActive,
                optionsHighlighted = optionsHighlighted,
                hintText = if (gridHasFocus && openPanel == null) "长按确定更多选项" else null,
                showBackButton = false,
                compact = isCompactMobile,
                canFocus = !awaitingGridFocus,
                firstFocusRequester = headerFirstFocus,
                sortFocusRequester = headerSortFocus,
                optionsFocusRequester = headerOptionsFocus,
                onBack = onBack,
                onFilterClick = {
                    gridFocusSettled = true
                    panelTrigger = LibraryPanelTrigger.FILTER
                    panelReturnCardId = null
                    openPanel = LibrarySidePanel.FILTER
                },
                onSortClick = {
                    gridFocusSettled = true
                    panelTrigger = LibraryPanelTrigger.SORT
                    panelReturnCardId = null
                    openPanel = LibrarySidePanel.SORT
                },
                onOptionsClick = {
                    gridFocusSettled = true
                    panelTrigger = LibraryPanelTrigger.OPTIONS
                    panelReturnCardId = null
                    openPanel = LibrarySidePanel.OPTIONS
                },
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
                error != null && sourceItems.isEmpty() -> Box(Modifier.fillMaxSize().padding(horizontal = 40.dp), contentAlignment = Alignment.CenterStart) {
                    Text(error, color = CineArkError, style = MaterialTheme.typography.bodyLarge)
                }
                displayed.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (sourceItems.isEmpty() && !filterActive) "暂无内容或加载失败" else "无匹配内容", color = LibrarySubFg, style = MaterialTheme.typography.bodyLarge)
                }
                else -> LibraryPosterGridSection(
                    displayed = displayed, gridState = gridState, fixedCols = resolveLibraryGridColumns(profile),
                    profile = profile, isCompactMobile = isCompactMobile, navBarBottom = navBarBottom,
                    openPanel = openPanel, screenHasFocus = screenHasFocus, headerFirstFocus = headerFirstFocus.requester,
                    firstGridCardFocus = gridFirstCardFocus,
                    returnCardFocus = gridReturnCardFocus,
                    panelReturnGate = panelReturnGate,
                    gridFocusSettled = gridFocusSettled,
                    returnFocusItemId = effectiveReturnItemId,
                    loading = loading,
                    scopeKey = scopeKey,
                    loadingMore = libraryState.libraryLoadingMore,
                    showCardWatchIndicators = showCardWatchIndicators, showCardRatings = showCardRatings,
                    cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    onGridFocusSettled = { gridFocusSettled = true },
                    onGridFocusChanged = { gridHasFocus = it },
                    onReturnFocusConsumed = {
                        panelReturnCardId = null
                        panelTrigger = null
                        onReturnFocusConsumed?.invoke()
                    },
                    onItemClicked = onItemClicked,
                    onOpenOptionsPanel = { itemId ->
                        panelTrigger = LibraryPanelTrigger.GRID_CARD
                        panelReturnCardId = itemId
                        openPanel = LibrarySidePanel.OPTIONS
                    },
                )
            }
        }
        val panel = openPanel
        if (panel != null) {
            LibrarySidePanelOverlay(
                panel = panel,
                profile = profile,
                filterSummary = filterSummary,
                sortBy = sortBy,
                descending = descending,
                statusFilter = statusFilter,
                typeFilter = typeFilter,
                collapseCollections = collapseCollections,
                itemCount = displayTotalCount,
                canReset = canReset,
                isPlaylistContainer = isPlaylistContainer,
                playlistLocalSortTruncated = libraryState.playlistLocalSortTruncated,
                onDismiss = { openPanel = null },
                onSelectSort = { updateOptions(nextSort = it); dispatchServerReload(nextSort = it) },
                onToggleDirection = { val next = !descending; updateOptions(nextDesc = next); dispatchServerReload(nextDesc = next) },
                onSelectStatus = {
                    val next = if (statusFilter == it) LibraryStatusFilter.ALL else it
                    updateOptions(nextStatus = next); dispatchServerReload(nextStatus = next)
                },
                onSelectType = { updateOptions(nextType = it); dispatchServerReload(nextType = it) },
                onToggleCollapseCollections = { next -> updateOptions(nextCollapse = next); dispatchServerReload(nextCollapse = next) },
                onSwitchPanel = { next -> openPanel = next },
                onClearFilters = {
                    updateOptions(nextStatus = LibraryStatusFilter.ALL, nextType = null)
                    dispatchServerReload(nextStatus = LibraryStatusFilter.ALL, nextType = null)
                },
                onResetAll = {
                    updateOptions(
                        nextSort = initialSort,
                        nextDesc = initialDesc,
                        nextStatus = LibraryStatusFilter.ALL,
                        nextType = null,
                        nextCollapse = false,
                    )
                    dispatchServerReload(
                        nextSort = initialSort,
                        nextDesc = initialDesc,
                        nextCollapse = false,
                        nextStatus = LibraryStatusFilter.ALL,
                        nextType = null,
                    )
                },
            )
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
internal val LibraryPanelShape = RoundedCornerShape(22.dp)
internal val LibraryRowShape = RoundedCornerShape(13.dp)
internal val LIBRARY_STATUS_FILTERS = listOf(
    LibraryStatusFilter.PLAYED, LibraryStatusFilter.UNPLAYED,
    LibraryStatusFilter.RESUMABLE, LibraryStatusFilter.FAVORITE,
)
internal val LIBRARY_TYPE_FILTERS = listOf(ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE, ItemType.MUSIC)
private fun placeholderColor(t: ItemType): Color = when (t) {
    ItemType.MOVIE -> CineArkPalette.MediaPlaceholders.Movie
    ItemType.EPISODE -> CineArkPalette.MediaPlaceholders.Episode
    ItemType.SEASON -> CineArkPalette.MediaPlaceholders.Season
    ItemType.SERIES -> CineArkPalette.MediaPlaceholders.Series
    ItemType.MUSIC -> CineArkPalette.MediaPlaceholders.Music
    ItemType.OTHER -> CineArkPalette.MediaPlaceholders.Other
}

internal val LIBRARY_PLACEHOLDER_BRUSHES: Map<ItemType, Brush> = ItemType.entries.associateWith { type ->
    val base = placeholderColor(type)
    Brush.linearGradient(listOf(base.copy(alpha = 0.55f), base.copy(alpha = 0.18f)))
}
