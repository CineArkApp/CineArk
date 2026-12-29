package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkPivotScrollAnimationSpec
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

@Stable
internal data class DashboardHomeData(
    val items: List<LibraryItem>,
    val heroItems: List<LibraryItem>,
    val heroMetadata: AggregatedMetadata?,
    val heroTrailerUrl: String?,
    val heroMetadataFlow: StateFlow<AggregatedMetadata?>?,
    val heroTrailerUrlFlow: StateFlow<String?>?,
    val heroTrailerAuthUrl: String? = null,
    val heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    val trailerAudioEnabled: Boolean = false,
    val showHero: Boolean,
    val heroIndex: Int,
    val heroVisible: Boolean,
    val resumeItems: List<LibraryItem>,
    val nextUpItems: List<LibraryItem> = emptyList(),
    val libraryViews: List<MediaLibraryView>,
    val homeCharts: List<HomeChartRow>,
    val librarySections: List<HomeLibrarySection>,
    val loading: Boolean,
)

@Immutable
internal data class DashboardHomeDisplayConfig(
    val cardAppearance: DashboardCardAppearance,
    val landscapePoster: Boolean,
    val homeChartLayouts: String,
    val ratingSources: String,
    val unpinLeftFocus: Boolean,
    val isCompactChrome: Boolean,
    val isLandscape: Boolean,
)

/**
 * 首页主列表区：按顺序渲染推荐 Hero、继续观看、媒体库入口、公共榜单、分库或类型书架与底部留白。
 * 首页自身的垂直跳转作用域、在途任务与返回目标恢复保留在首页分支的组合生命周期内；
 * 滚动状态、焦点请求器与 Hero 同步标志仍由父级 DashboardContent 持有。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardHomeList(
    data: DashboardHomeData,
    display: DashboardHomeDisplayConfig,
    verticalPivotSpec: BringIntoViewSpec,
    horizontalPivotSpec: BringIntoViewSpec,
    listState: LazyListState,
    heroStripListState: LazyListState,
    rowListState: (String) -> LazyListState,
    contentFocusRequester: FocusRequester,
    sectionEntryRequester: (String) -> FocusRequester,
    modifier: Modifier = Modifier,
    bindSectionEntryRequester: (String, FocusRequester) -> Unit = { _, _ -> },
    returnCardFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    activeReturnFocus: DashboardReturnFocus?,
    onHeroIndexChange: (Int) -> Unit,
    onHeroFocusChanged: (LibraryItem) -> Unit,
    onHeroTrailerError: (String) -> Unit = {},
    onHeroFocusStateUpdate: (Boolean) -> Unit,
    onMarkInitialHeroLanded: () -> Unit,
    onClearActiveReturnFocus: () -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (LibraryItem) -> Unit,
    onChartWorkClick: (ChartWork) -> Unit,
    onOpenLibrary: (ItemType?, String?) -> Unit,
    onLibraryViewClick: (MediaLibraryView) -> Unit,
    onResumeLongPress: (Int, LibraryItem) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
) {
    val distinctLibrarySections = remember(data.librarySections) {
        data.librarySections.distinctBy { it.view.id }
    }
    val groups = remember(data.items, distinctLibrarySections.isEmpty()) {
        groupHomeDashboardItems(data.items, useTypeGroups = distinctLibrarySections.isEmpty())
    }
    val orderedTypes = remember(groups) { orderHomeDashboardTypes(groups) }
    val firstSectionKey = resolveFirstHomeBodySectionKey(
        resumeItems = data.resumeItems,
        libraryViews = data.libraryViews,
        homeCharts = data.homeCharts,
        librarySections = distinctLibrarySections,
        orderedTypes = orderedTypes,
        nextUpItems = data.nextUpItems,
    )
    val hasBodyRows = firstSectionKey != null
    val coroutineScope = rememberCoroutineScope()
    var verticalNavJob by remember { mutableStateOf<Job?>(null) }
    var pendingHomeSectionIdx by remember { mutableStateOf<Int?>(null) }
    val latestShowHero by rememberUpdatedState(data.showHero)
    val latestHeroItems by rememberUpdatedState(data.heroItems)
    val latestHeroIndex by rememberUpdatedState(data.heroIndex)
    val navigateUpToHero: () -> Unit = {
        verticalNavJob?.cancel()
        pendingHomeSectionIdx = 0
        val job = coroutineScope.launch(start = CoroutineStart.LAZY) {
            try {
                val layoutInfo = listState.layoutInfo
                val heroVis = layoutInfo.visibleItemsInfo.any { it.index == 0 }
                val targetIdx = latestHeroIndex.coerceIn(0, (latestHeroItems.size - 1).coerceAtLeast(0))
                if (!heroVis) {
                    val firstVis = layoutInfo.visibleItemsInfo.firstOrNull()
                    val lastVis = layoutInfo.visibleItemsInfo.lastOrNull()
                    val revealDelta = if (firstVis != null && lastVis != null) {
                        computeRevealAdjacentSectionScrollPx(
                            targetColumnIndex = 0,
                            firstVisibleIndex = firstVis.index,
                            firstVisibleOffset = firstVis.offset,
                            lastVisibleIndex = lastVis.index,
                            lastVisibleEndOffset = lastVis.offset + lastVis.size,
                            viewportStartOffset = layoutInfo.viewportStartOffset,
                            viewportEndOffset = layoutInfo.viewportEndOffset,
                            mainAxisItemSpacing = layoutInfo.mainAxisItemSpacing,
                        )
                    } else null
                    if (revealDelta != null) listState.scroll { scrollBy(revealDelta) }
                    else listState.scrollToItem(index = 0, scrollOffset = 0)
                    yield()
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == 0 }) {
                        listState.scrollToItem(index = 0, scrollOffset = 0)
                    }
                }
                if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                    heroStripListState.scrollToItem(targetIdx)
                }
                yield()
                if (runCatching { contentFocusRequester.requestFocus() }.isFailure) {
                    for (attempt in 0 until 8) {
                        delay(20)
                        if (runCatching { contentFocusRequester.requestFocus() }.isSuccess) break
                    }
                }
                if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 0) {
                    listState.animateScrollBy(-listState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
                }
            } finally {
                if (verticalNavJob === coroutineContext[Job]) pendingHomeSectionIdx = null
            }
        }
        verticalNavJob = job
        job.start()
    }
    val homeSectionEntries = remember(
        data.showHero, data.heroItems, data.resumeItems, data.nextUpItems, data.libraryViews,
        data.homeCharts, distinctLibrarySections, orderedTypes, groups,
    ) {
        buildHomeDashboardSectionEntries(
            showHero = data.showHero, heroItems = data.heroItems, resumeItems = data.resumeItems,
            libraryViews = data.libraryViews, homeCharts = data.homeCharts,
            librarySections = distinctLibrarySections, orderedTypes = orderedTypes, groups = groups,
            nextUpItems = data.nextUpItems,
        )
    }
    val homeSectionIndexMap = remember(homeSectionEntries) { indexDashboardSections(homeSectionEntries) }
    val latestHomeEntries by rememberUpdatedState(homeSectionEntries)
    val latestHomeIndexMap by rememberUpdatedState(homeSectionIndexMap)
    val navigateToHomeSection: (Int) -> Unit = { targetIdx ->
        val target = latestHomeEntries.getOrNull(targetIdx)
        if (target != null) {
            if (target.sectionKey == DASHBOARD_RETURN_HERO_SECTION) {
                navigateUpToHero()
            } else {
                verticalNavJob?.cancel()
                onHeroFocusStateUpdate(false)
                val hState = rowListState(target.sectionKey)
                val req = if (!latestShowHero && targetIdx == 0) contentFocusRequester else sectionEntryRequester(target.sectionKey)
                val rowVisNow = listState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
                if (rowVisNow && hState.layoutInfo.visibleItemsInfo.isNotEmpty() && runCatching { req.requestFocus() }.isSuccess) {
                    pendingHomeSectionIdx = null
                } else {
                    pendingHomeSectionIdx = targetIdx
                    val job = coroutineScope.launch(start = CoroutineStart.LAZY) {
                        try {
                            focusHomeLazySection(listState, hState, target.columnIndex, req)
                        } finally {
                            if (verticalNavJob === coroutineContext[Job]) pendingHomeSectionIdx = null
                        }
                    }
                    verticalNavJob = job
                    job.start()
                }
            }
        }
    }
    val navigateDownFromHero: () -> Unit = {
        if (latestHomeEntries.size > 1) navigateToHomeSection(1)
    }
    @Suppress("UNUSED_EXPRESSION")
    bindSectionEntryRequester
    fun bodyRowFocusRequester(sectionKey: String): FocusRequester {
        val entryPos = homeSectionIndexMap[sectionKey] ?: -1
        return if (!data.showHero && entryPos == 0) contentFocusRequester else sectionEntryRequester(sectionKey)
    }
    fun bodyRowNavModifier(sectionKey: String, topPadding: Boolean = false): Modifier {
        val entryPos = homeSectionIndexMap[sectionKey] ?: -1
        val base = if (topPadding && data.showHero && sectionKey == firstSectionKey) Modifier.padding(top = 26.dp) else Modifier
        if (entryPos < 0) return base
        return base.onPreviewKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val livePos = latestHomeIndexMap[sectionKey] ?: entryPos
            val curPos = if (verticalNavJob?.isActive == true) pendingHomeSectionIdx ?: livePos else livePos
            val totalCount = latestHomeEntries.size
            when (ev.key) {
                Key.DirectionDown -> {
                    resolveVerticalSectionStep(curPos, totalCount, directionDown = true)?.let(navigateToHomeSection)
                    true
                }
                Key.DirectionUp -> {
                    val prevIdx = resolveVerticalSectionStep(curPos, totalCount, directionDown = false)
                    if (prevIdx != null) navigateToHomeSection(prevIdx) else onNavigateUpToTopBar()
                    true
                }
                else -> false
            }
        }
    }
    val firstRowRequester: FocusRequester = firstSectionKey?.let(::bodyRowFocusRequester) ?: contentFocusRequester
    var homeListFocused by remember { mutableStateOf(false) }
    var focusedHomeTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val latestHomeListFocused by rememberUpdatedState(homeListFocused)
    val latestFocusedHomeTarget by rememberUpdatedState(focusedHomeTarget)
    val resolvedHomeReturn = remember(activeReturnFocus, homeSectionEntries) {
        activeReturnFocus?.let { resolveDashboardReturnTarget(it, homeSectionEntries) }
    }
    LaunchedEffect(returnFocus, data.loading, homeSectionEntries) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (homeSectionEntries.isEmpty()) {
            if (!data.loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        if (data.loading && homeSectionEntries.none { it.sectionKey == pending.sectionKey || pending.itemKey in it.itemKeys }) {
            return@LaunchedEffect
        }
        val target = resolveDashboardReturnTarget(pending, homeSectionEntries)
        if (target == null) {
            onClearActiveReturnFocus()
            onReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        val desiredItemKey = resolveDashboardReturnItemKey(target, homeSectionEntries)
        if (target.isHero) {
            if (data.heroIndex != target.itemIndex) onHeroIndexChange(target.itemIndex)
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) listState.scrollToItem(0, 0)
        }
        val focusedOk = restoreDashboardSectionReturnFocus(
            verticalListState = listState,
            horizontalListState = rowListState(target.sectionKey),
            target = target,
            returnCardFocusRequester = returnCardFocusRequester,
            isTargetFocused = {
                latestHomeListFocused &&
                    (desiredItemKey == null || latestFocusedHomeTarget == (target.sectionKey to desiredItemKey))
            },
        )
        if (focusedOk) {
            onMarkInitialHeroLanded()
        } else {
            onClearActiveReturnFocus()
            val fallbackReq = if (!target.isHero && hasBodyRows) firstRowRequester else contentFocusRequester
            runCatching { fallbackReq.requestFocus() }
        }
        // 成功落焦后仅消费导航级 returnFocus，保留局部 activeReturnFocus 避免刚获焦卡片立即移除 FocusRequester 抖动丢焦。
        onReturnFocusConsumed?.invoke()
    }
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalPivotSpec) {
        LazyColumn(
            state = listState,
            modifier = modifier.onFocusChanged {
                homeListFocused = it.hasFocus
                if (!it.hasFocus) focusedHomeTarget = null
            },
            contentPadding = PaddingValues(
                top = if (data.showHero) 0.dp else if (display.isCompactChrome) compactTopSafe + 56.dp else 92.dp,
                bottom = 0.dp,
            ),
        ) {
            dashboardHomeBodyItems(
                data = data,
                display = display,
                cardAppearance = display.cardAppearance,
                distinctLibrarySections = distinctLibrarySections,
                orderedTypes = orderedTypes,
                groups = groups,
                hasBodyRows = hasBodyRows,
                horizontalPivotSpec = horizontalPivotSpec,
                heroStripListState = heroStripListState,
                rowListState = rowListState,
                contentFocusRequester = contentFocusRequester,
                bodyRowFocusRequester = ::bodyRowFocusRequester,
                bodyRowNavModifier = ::bodyRowNavModifier,
                returnCardFocusRequester = returnCardFocusRequester,
                resolvedHomeReturn = resolvedHomeReturn,
                navBarBottom = navBarBottom,
                onHeroIndexChange = onHeroIndexChange,
                onHeroFocusChanged = onHeroFocusChanged,
                onHeroTrailerError = onHeroTrailerError,
                onHeroFocusStateUpdate = onHeroFocusStateUpdate,
                onSaveReturnFocus = onSaveReturnFocus,
                onItemClick = onItemClick,
                onChartWorkClick = onChartWorkClick,
                onOpenLibrary = onOpenLibrary,
                onLibraryViewClick = onLibraryViewClick,
                onResumeLongPress = onResumeLongPress,
                onBodyCardFocused = onBodyCardFocused,
                onCardTargetFocusChanged = { secKey, itemKey, nowFocused ->
                    val pair = secKey to itemKey
                    if (nowFocused) focusedHomeTarget = pair
                    else if (focusedHomeTarget == pair) focusedHomeTarget = null
                },
                onNavigateUpToTopBar = onNavigateUpToTopBar,
                navigateDownFromHero = navigateDownFromHero,
            )
        }
    }
}
