package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveLibraryGridColumns
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.TopBarPillBg
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView

/** 媒体库排序维度（Emby/Jellyfin SortBy API 排序项）。 */
enum class LibrarySortBy(val label: String, val apiValue: String) {
    NAME("名称", "SortName"),
    ADDED("添加日期", "DateCreated"),
    PREMIERE("首播日期", "PremiereDate"),
    COMMUNITY_RATING("社区评分", "CommunityRating"),
    CRITIC_RATING("媒体评分", "CriticRating"),
    LAST_PLAYED("上次播放", "DatePlayed"),
    DURATION("时长", "Runtime"),
    ;

    companion object {
        /** 将设置项「媒体库默认排序」映射为排序字段与默认升降序。 */
        fun fromSetting(label: String): Pair<LibrarySortBy, Boolean> = when (label.trim()) {
            "名称" -> NAME to false
            "年份", "首播日期" -> PREMIERE to true
            "时长" -> DURATION to true
            else -> ADDED to true
        }
    }
}

/** 媒体库状态筛选（API Filters 状态筛选项）。 */
enum class LibraryStatusFilter(val label: String, val apiFilter: String?) {
    ALL("全部", null),
    PLAYED("已播放", "IsPlayed"),
    UNPLAYED("未播放", "IsUnplayed"),
    RESUMABLE("可恢复播放", "IsResumable"),
    FAVORITE("我的最爱", "IsFavorite"),
}

private enum class LibrarySidePanel { FILTER, SORT, OPTIONS }

/** 纯逻辑筛选与排序器（供本地测试或离线兜底）。 */
internal object LibraryQuery {
    fun apply(
        items: List<LibraryItem>,
        sortBy: LibrarySortBy = LibrarySortBy.ADDED,
        descending: Boolean = true,
        status: LibraryStatusFilter = LibraryStatusFilter.ALL,
        typeFilter: ItemType? = null,
        onlyWithPoster: Boolean = false,
    ): List<LibraryItem> {
        val unfiltered = typeFilter == null && !onlyWithPoster && status == LibraryStatusFilter.ALL
        val filtered = if (unfiltered) items else items.filter { item ->
            val typeOk = typeFilter == null || item.type == typeFilter
            val posterOk = !onlyWithPoster || !item.imageTag.isNullOrBlank()
            val statusOk = when (status) {
                LibraryStatusFilter.ALL -> true
                LibraryStatusFilter.PLAYED -> item.userDataPlayed
                LibraryStatusFilter.UNPLAYED -> !item.userDataPlayed
                LibraryStatusFilter.RESUMABLE -> !item.userDataPlayed && (item.playbackPositionTicks ?: 0L) > 0L
                LibraryStatusFilter.FAVORITE -> false
            }
            typeOk && posterOk && statusOk
        }
        return when (sortBy) {
            LibrarySortBy.ADDED,
            LibrarySortBy.COMMUNITY_RATING,
            LibrarySortBy.CRITIC_RATING,
            LibrarySortBy.LAST_PLAYED -> if (descending) filtered else filtered.reversed()
            LibrarySortBy.NAME -> if (descending) {
                filtered.sortedByDescending { it.name.lowercase() }
            } else {
                filtered.sortedBy { it.name.lowercase() }
            }
            LibrarySortBy.PREMIERE -> if (descending) {
                filtered.sortedByDescending { it.year ?: Int.MIN_VALUE }
            } else {
                filtered.sortedBy { it.year ?: Int.MAX_VALUE }
            }
            LibrarySortBy.DURATION -> if (descending) {
                filtered.sortedByDescending { it.runTicks ?: 0L }
            } else {
                filtered.sortedBy { it.runTicks ?: Long.MAX_VALUE }
            }
        }
    }
}

/**
 * 媒体库网格页。
 *
 * - 6 列 2:3 竖版海报网格 + Coil 封面加载 + 无图渐变首字兜底。
 * - 顶栏「筛选 / 排序 / 媒体库选项」均接入右侧 280dp 悬空面板，支持真实重排与多维过滤。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    state: MainUiState,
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

    val sourceItems = state.libraryViewItems ?: state.items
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
    val nearBottom by remember(displayed.size, state.libraryHasMore) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            state.libraryHasMore && displayed.isNotEmpty() && lastVisible >= displayed.size - 12
        }
    }
    LaunchedEffect(nearBottom, displayed.size) {
        if (nearBottom && !state.libraryLoadingMore) onLoadMore()
    }

    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val navBarBottom = if (!profile.isTv) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    val fixedCols = resolveLibraryGridColumns(profile)
    val headerTitle = titleOverride ?: state.activeServer?.name ?: "媒体库"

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
                state.loading && sourceItems.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LibraryFg)
                }
                state.error != null && sourceItems.isEmpty() -> Box(
                    Modifier.fillMaxSize().padding(horizontal = 40.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(state.error!!, color = CineArkError, style = MaterialTheme.typography.bodyLarge)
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
                    var initialGridFocused by remember(titleOverride, activeLibraryViewId, state.activeServer?.id) {
                        mutableStateOf(false)
                    }
                    var pendingReturnId by remember(titleOverride, activeLibraryViewId, state.activeServer?.id) {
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
                            if (state.libraryLoadingMore) {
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

private val LibraryBg = ArkBgDeep
private val LibraryFg = ArkTextPrimary
private val LibrarySubFg = ArkTextSecondary
private val LibraryPillBg = TopBarPillBg
private val LibraryFocusBg = ArkFocusBg
private val LibraryFocusFg = ArkFocusText
private val LibraryPillShape = RoundedCornerShape(50)
private val LibraryPanelShape = RoundedCornerShape(17.dp)
private val LibraryRowShape = RoundedCornerShape(10.dp)
private val LIBRARY_STATUS_FILTERS = listOf(
    LibraryStatusFilter.PLAYED,
    LibraryStatusFilter.UNPLAYED,
    LibraryStatusFilter.RESUMABLE,
    LibraryStatusFilter.FAVORITE,
)
private val LIBRARY_TYPE_FILTERS = listOf(ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE, ItemType.MUSIC)
private val LIBRARY_PLACEHOLDER_BRUSHES: Map<ItemType, Brush> = ItemType.entries.associateWith { type ->
    val base = placeholderColor(type)
    Brush.linearGradient(listOf(base.copy(alpha = 0.55f), base.copy(alpha = 0.18f)))
}

private fun itemTypeLabel(t: ItemType): String = when (t) {
    ItemType.MOVIE -> "电影"
    ItemType.SERIES -> "剧集"
    ItemType.EPISODE -> "单集"
    ItemType.SEASON -> "剧季"
    ItemType.MUSIC -> "音乐"
    ItemType.OTHER -> "其他"
}

/** 顶部行：大标题（媒体库名）+ 筛选/排序/选项按钮组（手机竖屏自动切换双行紧凑头）。 */
@Composable
private fun LibraryHeaderRow(
    libraryName: String,
    filterLabel: String,
    sortLabel: String,
    descending: Boolean,
    showBackButton: Boolean = false,
    compact: Boolean = false,
    firstFocusRequester: FocusRequester? = null,
    onBack: () -> Unit = {},
    onFilterClick: () -> Unit,
    onSortClick: () -> Unit,
    onOptionsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (compact) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showBackButton) {
                    ArkCompactBackButton(onClick = onBack)
                }
                Text(
                    text = libraryName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = LibraryFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                LibraryIconButton(onClick = onOptionsClick)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryPillButton(
                    text = filterLabel,
                    leadingIcon = { tint ->
                        Icon(
                            imageVector = Icons.Filled.FilterList,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = onFilterClick,
                )
                LibraryPillButton(
                    text = sortLabel,
                    trailingIcon = { tint ->
                        Icon(
                            imageVector = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                            contentDescription = if (descending) "降序" else "升序",
                            tint = tint,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = onSortClick,
                )
            }
        }
        return
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (showBackButton) {
                ArkCompactBackButton(onClick = onBack)
            }
            Text(
                text = libraryName,
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp),
                fontWeight = FontWeight.Bold,
                color = LibraryFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.size(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LibraryPillButton(
                text = filterLabel,
                modifier = if (firstFocusRequester != null) Modifier.focusRequester(firstFocusRequester) else Modifier,
                leadingIcon = { tint ->
                    Icon(
                        imageVector = Icons.Filled.FilterList,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = onFilterClick,
            )
            LibraryPillButton(
                text = sortLabel,
                trailingIcon = { tint ->
                    Icon(
                        imageVector = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                        contentDescription = if (descending) "降序" else "升序",
                        tint = tint,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = onSortClick,
            )
            LibraryIconButton(onClick = onOptionsClick)
        }
    }
}

@Composable
private fun LibraryPanelContent(
    panel: LibrarySidePanel,
    sortBy: LibrarySortBy,
    descending: Boolean,
    statusFilter: LibraryStatusFilter,
    typeFilter: ItemType?,
    collapseCollections: Boolean,
    filterSummaryText: String,
    firstFocus: FocusRequester?,
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
) {
    when (panel) {
        LibrarySidePanel.SORT -> {
            LibraryPanelRow(
                label = "排序方向",
                subtitle = if (descending) "降序" else "升序",
                focusRequester = firstFocus,
                onClick = onToggleDirection,
            )
            LibrarySortBy.entries.forEach { option ->
                LibraryPanelRow(
                    label = option.label,
                    selected = sortBy == option,
                    onClick = { onSelectSort(option) },
                )
            }
        }
        LibrarySidePanel.FILTER -> {
            Text("状态", style = MaterialTheme.typography.labelLarge, color = LibrarySubFg)
            LIBRARY_STATUS_FILTERS.forEachIndexed { idx, st ->
                LibraryPanelRow(
                    label = st.label,
                    checkedBox = statusFilter == st,
                    focusRequester = if (idx == 0) firstFocus else null,
                    onClick = { onSelectStatus(st) },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("类型", style = MaterialTheme.typography.labelLarge, color = LibrarySubFg)
            LibraryPanelRow(
                label = "全部类型",
                selected = typeFilter == null,
                onClick = { onSelectType(null) },
            )
            LIBRARY_TYPE_FILTERS.forEach { t ->
                LibraryPanelRow(
                    label = itemTypeLabel(t),
                    selected = typeFilter == t,
                    onClick = { onSelectType(t) },
                )
            }
        }
        LibrarySidePanel.OPTIONS -> {
            LibraryPanelRow(
                label = "排序",
                subtitle = "${sortBy.label} · ${if (descending) "降序" else "升序"}",
                trailing = ">",
                focusRequester = firstFocus,
                onClick = { onSwitchPanel(LibrarySidePanel.SORT) },
            )
            LibraryPanelRow(
                label = "筛选",
                subtitle = filterSummaryText,
                trailing = ">",
                onClick = { onSwitchPanel(LibrarySidePanel.FILTER) },
            )
            LibraryPanelToggleRow(
                label = "归组合集",
                subtitle = "折叠同合集影片",
                checked = collapseCollections,
                onToggle = onToggleCollapseCollections,
            )
        }
    }
}

/** 右侧悬空面板（宽 280dp）。 */
@Composable
private fun LibraryRightPanel(
    panel: LibrarySidePanel,
    sortBy: LibrarySortBy,
    descending: Boolean,
    statusFilter: LibraryStatusFilter,
    typeFilter: ItemType?,
    collapseCollections: Boolean,
    filterSummaryText: String,
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(panel) { runCatching { firstFocus.requestFocus() } }
    val title = when (panel) {
        LibrarySidePanel.FILTER -> "筛选"
        LibrarySidePanel.SORT -> "排序"
        LibrarySidePanel.OPTIONS -> "媒体库选项"
    }
    Column(
        modifier
            .width(304.dp)
            .fillMaxHeight()
            .padding(24.dp)
            .clip(LibraryPanelShape)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, LibraryPanelShape)
            .clickable(enabled = false) {}
            .padding(horizontal = 20.dp, vertical = 22.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = LibraryFg)
        Spacer(Modifier.height(4.dp))
        LibraryPanelContent(
            panel = panel,
            sortBy = sortBy,
            descending = descending,
            statusFilter = statusFilter,
            typeFilter = typeFilter,
            collapseCollections = collapseCollections,
            filterSummaryText = filterSummaryText,
            firstFocus = firstFocus,
            onSelectSort = onSelectSort,
            onToggleDirection = onToggleDirection,
            onSelectStatus = onSelectStatus,
            onSelectType = onSelectType,
            onToggleCollapseCollections = onToggleCollapseCollections,
            onSwitchPanel = onSwitchPanel,
        )
    }
}

@Composable
private fun LibraryPanelRow(
    label: String,
    subtitle: String? = null,
    selected: Boolean = false,
    checkedBox: Boolean? = null,
    trailing: String? = null,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(LibraryRowShape)
            .background(if (focused) ArkFocusBg else Color.Transparent)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (focused) LibraryFocusFg else LibraryFg,
                maxLines = 1,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkTextOnFocusMuted else LibrarySubFg,
                    maxLines = 1,
                )
            }
        }
        val rightMark = when {
            checkedBox == true -> "☑"
            checkedBox == false -> "□"
            selected -> "✓"
            trailing != null -> trailing
            else -> ""
        }
        if (rightMark.isNotEmpty()) {
            Text(
                rightMark,
                style = MaterialTheme.typography.bodyLarge,
                color = if (focused) LibraryFocusFg else LibraryFg,
            )
        }
    }
}

@Composable
private fun LibraryPanelToggleRow(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(LibraryRowShape)
            .background(if (focused) ArkFocusBg else Color.Transparent)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onToggle(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (focused) LibraryFocusFg else LibraryFg,
                maxLines = 1,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkTextOnFocusMuted else LibrarySubFg,
                    maxLines = 1,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ArkFocusText,
                checkedTrackColor = ArkAccentGold,
                uncheckedThumbColor = ArkTextSecondary,
                uncheckedTrackColor = CineArkControlHover,
            ),
        )
    }
}

/** 药丸按钮（高 48dp，全圆角）：聚焦高对比反白。 */
@Composable
private fun LibraryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    trailingIcon: (@Composable (Color) -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val contentColor = if (focused) LibraryFocusFg else LibraryFg
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(LibraryPillShape)
            .background(if (focused) LibraryFocusBg else LibraryPillBg)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leadingIcon?.invoke(contentColor)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
        )
        trailingIcon?.invoke(if (focused) LibraryFocusFg else LibrarySubFg)
    }
}

/** 圆形图标按钮（库选项，48×48dp）：聚焦高对比反白。 */
@Composable
private fun LibraryIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(LibraryPillShape)
            .background(if (focused) LibraryFocusBg else LibraryPillBg)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = "媒体库选项",
            tint = if (focused) LibraryFocusFg else LibraryFg,
            modifier = Modifier.size(26.dp),
        )
    }
}

/** 海报卡（2:3 比例，5 列）：Coil 海报加载 + 角标/评分 + 聚光灯聚焦描边缩放；下方居中片名 + 年份。 */
@Composable
private fun LibraryPosterCard(
    item: LibraryItem,
    gridFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    cardFocusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    ArkMediaCard(
        title = item.cardTitleText(),
        subtitle = item.cardSubtitleText(),
        imageUrl = item.imageTag,
        aspectRatio = 2f / 3f,
        cardWidth = null,
        placeholderBrush = LIBRARY_PLACEHOLDER_BRUSHES.getValue(item.type),
        optimizeMaxWidth = 400,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        rowFocused = gridFocused,
        alwaysShowCaption = true,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "媒体库选项",
        modifier = modifier,
    )
}

private fun placeholderColor(t: ItemType): Color = when (t) {
    ItemType.MOVIE -> CineArkPalette.MediaPlaceholders.Movie
    ItemType.EPISODE -> CineArkPalette.MediaPlaceholders.Episode
    ItemType.SEASON -> CineArkPalette.MediaPlaceholders.Season
    ItemType.SERIES -> CineArkPalette.MediaPlaceholders.Series
    ItemType.MUSIC -> CineArkPalette.MediaPlaceholders.Music
    ItemType.OTHER -> CineArkPalette.MediaPlaceholders.Other
}
