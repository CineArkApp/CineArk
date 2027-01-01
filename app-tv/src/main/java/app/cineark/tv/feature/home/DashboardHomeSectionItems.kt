package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.state.typeGroupLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

@OptIn(ExperimentalFoundationApi::class)
internal fun LazyListScope.dashboardHomeBodyItems(
    data: DashboardHomeData,
    display: DashboardHomeDisplayConfig,
    cardAppearance: DashboardCardAppearance,
    distinctLibrarySections: List<HomeLibrarySection>,
    orderedTypes: List<ItemType>,
    groups: Map<ItemType, List<LibraryItem>>,
    hasBodyRows: Boolean,
    horizontalPivotSpec: BringIntoViewSpec,
    heroStripListState: LazyListState,
    rowListState: (String) -> LazyListState,
    contentFocusRequester: FocusRequester,
    bodyRowFocusRequester: (String) -> FocusRequester,
    bodyRowNavModifier: (String, Boolean) -> Modifier,
    returnCardFocusRequester: FocusRequester,
    returnCardFocusAttachment: FocusAttachmentCounter? = null,
    resolvedHomeReturn: ResolvedDashboardReturnTarget?,
    navBarBottom: Dp,
    onHeroIndexChange: (Int) -> Unit,
    onHeroFocusChanged: (LibraryItem) -> Unit,
    onHeroTrailerError: (String) -> Unit,
    onHeroTrailerImmersiveChanged: (Boolean) -> Unit = {},
    onHeroFocusStateUpdate: (Boolean) -> Unit,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (LibraryItem) -> Unit,
    onChartWorkClick: (ChartWork) -> Unit,
    onOpenLibrary: (ItemType?, String?) -> Unit,
    onLibraryViewClick: (MediaLibraryView) -> Unit,
    onResumeLongPress: (String, Int, LibraryItem) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onCardTargetFocusChanged: (String, String, Boolean) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    navigateDownFromHero: () -> Unit,
) {
    if (data.showHero) {
        item(key = DASHBOARD_RETURN_HERO_SECTION) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (display.isCompactChrome && !display.isLandscape) Modifier.height(448.dp) else Modifier.fillParentMaxHeight(),
                    )
                    .onFocusChanged { onHeroFocusStateUpdate(it.hasFocus) },
            ) {
                DashboardHero(
                    items = data.heroItems,
                    heroMetadata = data.heroMetadata,
                    heroTrailerUrl = data.heroTrailerUrl,
                    heroMetadataFlow = data.heroMetadataFlow,
                    heroMetadataItemIdFlow = data.heroMetadataItemIdFlow,
                    heroTrailerUrlFlow = data.heroTrailerUrlFlow,
                    heroTrailerUrlsFlow = data.heroTrailerUrlsFlow,
                    heroTrailerAuthUrl = data.heroTrailerAuthUrl,
                    heroTrailerAuthHeaders = data.heroTrailerAuthHeaders,
                    autoPlayHeroTrailer = data.autoPlayHeroTrailer,
                    trailerAudioEnabled = data.trailerAudioEnabled,
                    trailerImmersiveAllowed = data.trailerImmersiveAllowed,
                    trailerUserActivityTickFlow = data.trailerUserActivityTickFlow,
                    onTrailerImmersiveChanged = onHeroTrailerImmersiveChanged,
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
                    onHeroCardFocusChanged = { id, focused ->
                        onCardTargetFocusChanged(DASHBOARD_RETURN_HERO_SECTION, id, focused)
                    },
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
    if (data.resumeItems.isNotEmpty()) {
        item(key = DASHBOARD_RESUME_SECTION_KEY) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                DashboardResumeRow(
                    modifier = bodyRowNavModifier(DASHBOARD_RESUME_SECTION_KEY, true),
                    listState = rowListState(DASHBOARD_RESUME_SECTION_KEY),
                    firstCardFocusRequester = bodyRowFocusRequester(DASHBOARD_RESUME_SECTION_KEY),
                    returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == DASHBOARD_RESUME_SECTION_KEY }?.itemIndex,
                    returnCardFocusRequester = returnCardFocusRequester,
                    returnCardFocusAttachment = returnCardFocusAttachment,
                    items = data.resumeItems,
                    showCardWatchIndicators = cardAppearance.showWatchIndicators,
                    showCardRatings = cardAppearance.showRatings,
                    cardGlowEnabled = cardAppearance.cardGlowEnabled,
                    cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                    onItemClick = { idx, item ->
                        onSaveReturnFocus?.invoke(DashboardReturnFocus(DASHBOARD_RESUME_SECTION_KEY, item.id, idx))
                        onItemClick(item)
                    },
                    onItemLongPress = { idx, item -> onResumeLongPress(DASHBOARD_RESUME_SECTION_KEY, idx, item) },
                    onCardFocused = onBodyCardFocused,
                    onItemFocusChanged = { id, focused ->
                        onCardTargetFocusChanged(DASHBOARD_RESUME_SECTION_KEY, id, focused)
                    },
                )
            }
        }
    }
    if (data.nextUpItems.isNotEmpty()) {
        item(key = DASHBOARD_NEXT_UP_SECTION_KEY) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                DashboardNextUpRow(
                    modifier = bodyRowNavModifier(DASHBOARD_NEXT_UP_SECTION_KEY, true),
                    listState = rowListState(DASHBOARD_NEXT_UP_SECTION_KEY),
                    firstCardFocusRequester = bodyRowFocusRequester(DASHBOARD_NEXT_UP_SECTION_KEY),
                    returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == DASHBOARD_NEXT_UP_SECTION_KEY }?.itemIndex,
                    returnCardFocusRequester = returnCardFocusRequester,
                    returnCardFocusAttachment = returnCardFocusAttachment,
                    items = data.nextUpItems,
                    showCardWatchIndicators = cardAppearance.showWatchIndicators,
                    showCardRatings = cardAppearance.showRatings,
                    cardGlowEnabled = cardAppearance.cardGlowEnabled,
                    cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                    onItemClick = { idx, item ->
                        onSaveReturnFocus?.invoke(DashboardReturnFocus(DASHBOARD_NEXT_UP_SECTION_KEY, item.id, idx))
                        onItemClick(item)
                    },
                    onItemLongPress = { idx, item -> onResumeLongPress(DASHBOARD_NEXT_UP_SECTION_KEY, idx, item) },
                    onCardFocused = onBodyCardFocused,
                    onItemFocusChanged = { id, focused ->
                        onCardTargetFocusChanged(DASHBOARD_NEXT_UP_SECTION_KEY, id, focused)
                    },
                )
            }
        }
    }
    if (data.libraryViews.isNotEmpty()) {
        item(key = DASHBOARD_VIEWS_SECTION_KEY) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                DashboardLibrariesRow(
                    modifier = bodyRowNavModifier(DASHBOARD_VIEWS_SECTION_KEY, true),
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
                    onItemFocusChanged = { id, focused ->
                        onCardTargetFocusChanged(DASHBOARD_VIEWS_SECTION_KEY, id, focused)
                    },
                )
            }
        }
    }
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
                    modifier = bodyRowNavModifier(sectionKey, true),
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
                    onItemFocusChanged = { id, focused ->
                        onCardTargetFocusChanged(sectionKey, id, focused)
                    },
                )
            }
        }
    }
    if (distinctLibrarySections.isNotEmpty()) {
        itemsIndexed(distinctLibrarySections, key = { _, sec -> dashboardLibrarySectionKey(sec.view.id) }) { _, sec ->
            val sectionKey = dashboardLibrarySectionKey(sec.view.id)
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                DashboardLibraryBookshelfRow(
                    modifier = bodyRowNavModifier(sectionKey, true),
                    listState = rowListState(sectionKey),
                    firstCardFocusRequester = bodyRowFocusRequester(sectionKey),
                    returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                    returnCardFocusRequester = returnCardFocusRequester,
                    title = sec.view.name,
                    items = sec.items,
                    isPortrait = !display.landscapePoster,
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
                            DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, sec.items.size),
                        )
                        onLibraryViewClick(sec.view)
                    },
                    onCardFocused = onBodyCardFocused,
                    onItemFocusChanged = { id, focused ->
                        onCardTargetFocusChanged(sectionKey, id, focused)
                    },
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
                    modifier = bodyRowNavModifier(sectionKey, true),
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
                    onItemFocusChanged = { id, focused ->
                        onCardTargetFocusChanged(sectionKey, id, focused)
                    },
                )
            }
        }
    }
    item(key = DASHBOARD_BOTTOM_SPACER_KEY) {
        Spacer(Modifier.height(if (display.isCompactChrome) 104.dp + navBarBottom else 72.dp))
    }
}

/**
 * 将离屏目标首页分区滚入可见区并完成落焦：
 * - 对相邻离屏行按真实视口超出像素一次推入；
 * - 若因异步测量或动态高度仍未入屏，重试阶段直接 `scrollToItem` 保底对齐，确保可一路走到底部最后一个媒体库。
 */
internal suspend fun focusHomeLazySection(
    verticalListState: LazyListState,
    horizontalListState: LazyListState,
    targetColumnIndex: Int,
    targetRequester: FocusRequester,
) {
    val layoutInfo = verticalListState.layoutInfo
    val visible = layoutInfo.visibleItemsInfo
    if (visible.none { it.index == targetColumnIndex }) {
        val firstItem = visible.firstOrNull()
        val lastItem = visible.lastOrNull()
        val adjacentDelta = if (firstItem != null && lastItem != null) {
            computeRevealAdjacentSectionScrollPx(
                targetColumnIndex = targetColumnIndex,
                firstVisibleIndex = firstItem.index,
                firstVisibleOffset = firstItem.offset,
                lastVisibleIndex = lastItem.index,
                lastVisibleEndOffset = lastItem.offset + lastItem.size,
                viewportStartOffset = layoutInfo.viewportStartOffset,
                viewportEndOffset = layoutInfo.viewportEndOffset,
                mainAxisItemSpacing = layoutInfo.mainAxisItemSpacing,
            )
        } else null
        if (adjacentDelta != null) {
            verticalListState.scroll { scrollBy(adjacentDelta) }
        } else {
            verticalListState.scrollToItem(index = targetColumnIndex, scrollOffset = 0)
        }
    }
    yield()
    for (attempt in 0 until 16) {
        val rowVis = verticalListState.layoutInfo.visibleItemsInfo.any { it.index == targetColumnIndex }
        if (!rowVis) {
            if (attempt >= 1) verticalListState.scrollToItem(index = targetColumnIndex, scrollOffset = 0)
            delay(16)
            continue
        }
        if (horizontalListState.layoutInfo.visibleItemsInfo.isNotEmpty() &&
            runCatching { targetRequester.requestFocus() }.isSuccess
        ) {
            break
        }
        if (attempt == 2 && horizontalListState.firstVisibleItemIndex > 0) {
            horizontalListState.scrollToItem(0)
        }
        delay(16)
    }
}
