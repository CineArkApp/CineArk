package app.cineark.tv.feature.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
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
    val heroTrailerAuthHost: String? = null,
    val heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    val showHero: Boolean,
    val heroIndex: Int,
    val heroVisible: Boolean,
    val resumeItems: List<LibraryItem>,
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
    bindSectionEntryRequester: (String, FocusRequester) -> Unit,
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
    onResumeLongPress: (LibraryItem) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 首页第一屏全屏仅展示每日推荐 Hero；向下按方向键再平滑切入第二屏首行内容。
    val groups = remember(data.items, data.librarySections.isEmpty()) {
        groupHomeDashboardItems(data.items, useTypeGroups = data.librarySections.isEmpty())
    }
    val orderedTypes = remember(groups) { orderHomeDashboardTypes(groups) }
    val firstSectionKey = resolveFirstHomeBodySectionKey(
        resumeItems = data.resumeItems,
        libraryViews = data.libraryViews,
        homeCharts = data.homeCharts,
        librarySections = data.librarySections,
        orderedTypes = orderedTypes,
    )
    val hasBodyRows = firstSectionKey != null
    val coroutineScope = rememberCoroutineScope()
    var verticalNavJob by remember { mutableStateOf<Job?>(null) }
    var pendingHomeSectionIdx by remember { mutableStateOf<Int?>(null) }
    val navigateUpToHero: () -> Unit = {
        verticalNavJob?.cancel()
        pendingHomeSectionIdx = 0
        val job = coroutineScope.launch(start = CoroutineStart.LAZY) {
            try {
                val heroVis = listState.firstVisibleItemIndex == 0
                val targetIdx = data.heroIndex.coerceIn(0, (data.heroItems.size - 1).coerceAtLeast(0))
                if (!heroVis) {
                    if (listState.firstVisibleItemIndex == 1) {
                        listState.scroll { scrollBy(-4f) }
                    } else {
                        listState.scrollToItem(index = 0, scrollOffset = 0)
                    }
                }
                if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                    heroStripListState.scrollToItem(targetIdx)
                }
                yield()
                if (runCatching { contentFocusRequester.requestFocus() }.isFailure) {
                    for (attempt in 0 until 5) {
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
        data.showHero,
        data.heroItems,
        data.resumeItems,
        data.libraryViews,
        data.homeCharts,
        data.librarySections,
        orderedTypes,
        groups,
    ) {
        buildHomeDashboardSectionEntries(
            showHero = data.showHero,
            heroItems = data.heroItems,
            resumeItems = data.resumeItems,
            libraryViews = data.libraryViews,
            homeCharts = data.homeCharts,
            librarySections = data.librarySections,
            orderedTypes = orderedTypes,
            groups = groups,
        )
    }
    val homeSectionIndexMap = remember(homeSectionEntries) {
        indexDashboardSections(homeSectionEntries)
    }
    val navigateToHomeSection: (Int) -> Unit = { targetIdx ->
        val target = homeSectionEntries.getOrNull(targetIdx)
        if (target != null) {
            if (target.sectionKey == DASHBOARD_RETURN_HERO_SECTION) {
                navigateUpToHero()
            } else {
                verticalNavJob?.cancel()
                onHeroFocusStateUpdate(false)
                val hState = rowListState(target.sectionKey)
                val req = if (!data.showHero && targetIdx == 0) {
                    contentFocusRequester
                } else {
                    sectionEntryRequester(target.sectionKey)
                }
                val rowVisNow = listState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
                if (rowVisNow && hState.layoutInfo.visibleItemsInfo.isNotEmpty() && runCatching { req.requestFocus() }.isSuccess) {
                    pendingHomeSectionIdx = null
                    // 目标行已在视口内：0ms 同步交接焦点，交由 verticalPivotSpec 单次弹簧到位。
                } else {
                    pendingHomeSectionIdx = targetIdx
                    // 目标已可见时请求焦点可能同步完成，必须先登记任务再执行 finally。
                    val job = coroutineScope.launch(start = CoroutineStart.LAZY) {
                        try {
                            focusDashboardLazySection(
                                verticalListState = listState,
                                horizontalListState = hState,
                                targetColumnIndex = target.columnIndex,
                                targetRequester = req,
                            )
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
        if (homeSectionEntries.size > 1) {
            navigateToHomeSection(1)
        }
    }
    fun bodyRowFocusRequester(sectionKey: String): FocusRequester {
        val entryPos = homeSectionIndexMap[sectionKey] ?: -1
        return if (!data.showHero && entryPos == 0) {
            bindSectionEntryRequester(sectionKey, contentFocusRequester)
            contentFocusRequester
        } else {
            sectionEntryRequester(sectionKey)
        }
    }
    fun bodyRowNavModifier(sectionKey: String, topPadding: Boolean = false): Modifier {
        val entryPos = homeSectionIndexMap[sectionKey] ?: -1
        val base = if (topPadding && data.showHero && sectionKey == firstSectionKey) {
            Modifier.padding(top = 26.dp)
        } else Modifier
        if (entryPos < 0) return base
        return base.dashboardSectionVerticalNav(
            entryPos = entryPos,
            totalCount = homeSectionEntries.size,
            effectivePosition = {
                if (verticalNavJob?.isActive == true) pendingHomeSectionIdx ?: entryPos else entryPos
            },
            onNavigateToSection = navigateToHomeSection,
            onNavigateUpToTopBar = onNavigateUpToTopBar,
        )
    }
    val firstRowRequester: FocusRequester = firstSectionKey?.let(::bodyRowFocusRequester) ?: contentFocusRequester
    val resolvedHomeReturn = remember(activeReturnFocus, homeSectionEntries) {
        activeReturnFocus?.let { resolveDashboardReturnTarget(it, homeSectionEntries) }
    }
    LaunchedEffect(returnFocus, data.loading, homeSectionEntries.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (homeSectionEntries.isEmpty()) {
            if (!data.loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val target = resolveDashboardReturnTarget(pending, homeSectionEntries)
        if (target == null) {
            onClearActiveReturnFocus()
            onReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        if (target.isHero) {
            if (data.heroIndex != target.itemIndex) {
                onHeroIndexChange(target.itemIndex)
            }
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                listState.scrollToItem(0, 0)
            }
        }
        val focusedOk = restoreDashboardSectionReturnFocus(
            verticalListState = listState,
            horizontalListState = rowListState(target.sectionKey),
            target = target,
            returnCardFocusRequester = returnCardFocusRequester,
        )
        if (focusedOk && target.isHero) {
            onMarkInitialHeroLanded()
        } else if (!focusedOk) {
            val fallbackReq = if (!target.isHero && hasBodyRows) firstRowRequester else contentFocusRequester
            runCatching { fallbackReq.requestFocus() }
        }
        onClearActiveReturnFocus()
        onReturnFocusConsumed?.invoke()
    }
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cardAppearance = display.cardAppearance
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalPivotSpec) {
        LazyColumn(
            state = listState,
            modifier = modifier,
            // 底部留白改为末尾 Spacer 项，避免 contentPadding(bottom) 缩小 fillParentMaxHeight 导致第一屏露底。
            contentPadding = PaddingValues(
                top = if (data.showHero) 0.dp else if (display.isCompactChrome) compactTopSafe + 56.dp else 92.dp,
                bottom = 0.dp,
            ),
        ) {
            if (data.showHero) {
                item(key = DASHBOARD_RETURN_HERO_SECTION) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (display.isCompactChrome && !display.isLandscape) Modifier.height(448.dp) else Modifier.fillParentMaxHeight(),
                            )
                            .onFocusChanged {
                                onHeroFocusStateUpdate(it.hasFocus)
                            },
                    ) {
                        DashboardHero(
                            items = data.heroItems,
                            heroMetadata = data.heroMetadata,
                            heroTrailerUrl = data.heroTrailerUrl,
                            heroMetadataFlow = data.heroMetadataFlow,
                            heroTrailerUrlFlow = data.heroTrailerUrlFlow,
                            heroTrailerAuthHost = data.heroTrailerAuthHost,
                            heroTrailerAuthHeaders = data.heroTrailerAuthHeaders,
                            onHeroActiveItemVisible = onHeroFocusChanged,
                            onHeroTrailerError = onHeroTrailerError,
                            heroVisible = data.heroVisible,
                            modifier = Modifier.fillMaxSize(),
                            heroIndex = data.heroIndex,
                            stripListState = heroStripListState,
                            onHeroSelected = { idx ->
                                if (data.heroIndex != idx) {
                                    onHeroIndexChange(idx)
                                    data.heroItems.getOrNull(idx)?.let(onHeroFocusChanged)
                                }
                            },
                            onHeroItemClick = { idx, item ->
                                onHeroIndexChange(idx)
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(DASHBOARD_RETURN_HERO_SECTION, item.id, idx))
                                onItemClick(item)
                            },
                            firstCardFocusRequester = contentFocusRequester,
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.isHero }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            onNavigateUpToTopBar = onNavigateUpToTopBar,
                            hasBodyRows = hasBodyRows,
                            onNavigateDownFromHero = navigateDownFromHero,
                            showCardRatings = cardAppearance.showRatings,
                            ratingSources = display.ratingSources,
                            cardGlowEnabled = cardAppearance.cardGlowEnabled,
                            cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                            unpinLeftFocus = display.unpinLeftFocus,
                        )
                    }
                }
            }
            // 第 1 栏目「继续观看」：16:9 卡 + 底缘进度条（由 /Items/Resume 拉取，有续播才显示）。
            if (data.resumeItems.isNotEmpty()) {
                item(key = DASHBOARD_RESUME_SECTION_KEY) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardResumeRow(
                            modifier = bodyRowNavModifier(DASHBOARD_RESUME_SECTION_KEY, topPadding = true),
                            listState = rowListState(DASHBOARD_RESUME_SECTION_KEY),
                            firstCardFocusRequester = bodyRowFocusRequester(DASHBOARD_RESUME_SECTION_KEY),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == DASHBOARD_RESUME_SECTION_KEY }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            items = data.resumeItems,
                            showCardWatchIndicators = cardAppearance.showWatchIndicators,
                            showCardRatings = cardAppearance.showRatings,
                            cardGlowEnabled = cardAppearance.cardGlowEnabled,
                            cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                            onItemClick = { idx, item ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(DASHBOARD_RESUME_SECTION_KEY, item.id, idx))
                                onItemClick(item)
                            },
                            onItemLongPress = onResumeLongPress,
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            // 第 2 栏目「媒体库」：2:1 宽卡 392×196px（由 /Users/{uid}/Views 拉取，聚焦行展开库名）。
            if (data.libraryViews.isNotEmpty()) {
                item(key = DASHBOARD_VIEWS_SECTION_KEY) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardLibrariesRow(
                            modifier = bodyRowNavModifier(DASHBOARD_VIEWS_SECTION_KEY, topPadding = true),
                            listState = rowListState(DASHBOARD_VIEWS_SECTION_KEY),
                            firstCardFocusRequester = bodyRowFocusRequester(DASHBOARD_VIEWS_SECTION_KEY),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == DASHBOARD_VIEWS_SECTION_KEY }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            views = data.libraryViews,
                            cardGlowEnabled = cardAppearance.cardGlowEnabled,
                            cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                            onViewClick = { idx, view ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(DASHBOARD_VIEWS_SECTION_KEY, view.id, idx))
                                onLibraryViewClick(view)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            // 公共外部榜单聚合行（TMDB / 豆瓣热门与高分榜单）。
            if (data.homeCharts.isNotEmpty()) {
                items(data.homeCharts, key = { dashboardChartSectionKey(it.key) }) { chart ->
                    val sectionKey = dashboardChartSectionKey(chart.key)
                    val effectiveIsLandscape = HomeChartLayoutPolicy.resolveIsLandscape(
                        chartKey = chart.key,
                        sourceIsLandscape = chart.isLandscape,
                        raw = display.homeChartLayouts,
                    )
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardChartRow(
                            modifier = bodyRowNavModifier(sectionKey, topPadding = true),
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = bodyRowFocusRequester(sectionKey),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            chart = chart,
                            effectiveIsLandscape = effectiveIsLandscape,
                            showCardRatings = cardAppearance.showRatings,
                            cardGlowEnabled = cardAppearance.cardGlowEnabled,
                            cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                            onWorkClick = { idx, work ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, work.id, idx))
                                onChartWorkClick(work)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            if (data.librarySections.isNotEmpty()) {
                itemsIndexed(data.librarySections, key = { _, sec -> dashboardLibrarySectionKey(sec.view.id) }) { _, sec ->
                    val sectionKey = dashboardLibrarySectionKey(sec.view.id)
                    val rowMod = bodyRowNavModifier(sectionKey, topPadding = true)
                    val cardReq = bodyRowFocusRequester(sectionKey)
                    val targetIdx = resolvedHomeReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex
                    val onSecItemClick: (Int, LibraryItem) -> Unit = { idx, item ->
                        onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, item.id, idx))
                        onItemClick(item)
                    }
                    val onSecViewAll: () -> Unit = {
                        onSaveReturnFocus?.invoke(
                            DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, sec.items.size),
                        )
                        onLibraryViewClick(sec.view)
                    }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardLibraryBookshelfRow(
                            modifier = rowMod,
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = cardReq,
                            returnFocusTargetIndex = targetIdx,
                            returnCardFocusRequester = returnCardFocusRequester,
                            title = sec.view.name,
                            items = sec.items,
                            isPortrait = !display.landscapePoster,
                            showCardWatchIndicators = cardAppearance.showWatchIndicators,
                            showCardRatings = cardAppearance.showRatings,
                            cardGlowEnabled = cardAppearance.cardGlowEnabled,
                            cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                            onItemClick = onSecItemClick,
                            onViewAll = onSecViewAll,
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            } else if (orderedTypes.isNotEmpty()) {
                items(orderedTypes, key = { dashboardTypeSectionKey(it) }) { type ->
                    val label = typeGroupLabel(type)
                    val sectionKey = dashboardTypeSectionKey(type)
                    val groupItems = groups[type] ?: emptyList()
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardLibraryBookshelfRow(
                            modifier = bodyRowNavModifier(sectionKey, topPadding = true),
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = bodyRowFocusRequester(sectionKey),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            title = label,
                            items = groupItems,
                            isPortrait = false,
                            showCardWatchIndicators = cardAppearance.showWatchIndicators,
                            showCardRatings = cardAppearance.showRatings,
                            cardGlowEnabled = cardAppearance.cardGlowEnabled,
                            cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                            onItemClick = { idx, item ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, item.id, idx))
                                onItemClick(item)
                            },
                            onViewAll = {
                                onSaveReturnFocus?.invoke(
                                    DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, groupItems.size),
                                )
                                onOpenLibrary(type, label)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            item(key = DASHBOARD_BOTTOM_SPACER_KEY) {
                Spacer(Modifier.height(if (display.isCompactChrome) 104.dp + navBarBottom else 72.dp))
            }
        }
    }
}
