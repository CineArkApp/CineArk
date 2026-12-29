package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.ui.adaptive.ArkDashboardNavChrome
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveDashboardNavChrome
import app.cineark.tv.core.ui.theme.ArkPivotScrollAnimationSpec
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.yield
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalHistoryShelf
import app.cineark.tv.feature.state.PersonalFavoritesShelf

@Immutable
internal data class DashboardCardAppearance(
    val showWatchIndicators: Boolean,
    val showRatings: Boolean,
    val cardGlowEnabled: Boolean,
    val cardBorderBreathingEnabled: Boolean,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardContent(
    items: List<LibraryItem>,
    heroItems: List<LibraryItem>,
    heroMetadata: AggregatedMetadata?,
    heroTrailerUrl: String?,
    modifier: Modifier = Modifier,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroTrailerAuthUrl: String? = null,
    heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    trailerAudioEnabled: Boolean = false,
    onHeroFocusChanged: (LibraryItem) -> Unit,
    onHeroTrailerError: (String) -> Unit = {},
    onHeroFocusStateChanged: (Boolean) -> Unit = {},
    returnToHeroSignal: Int = 0,
    onBodyCardFocused: (String?) -> Unit = {},
    hideHomeRecommendations: Boolean,
    homeCharts: List<HomeChartRow>,
    onChartWorkClick: (ChartWork) -> Unit,
    tab: DashboardTab,
    onItemClick: (LibraryItem) -> Unit,
    onOpenLibrary: (ItemType?, String?) -> Unit = { _, _ -> },
    libraryViews: List<MediaLibraryView> = emptyList(),
    librarySections: List<HomeLibrarySection> = emptyList(),
    landscapePoster: Boolean = false,
    homeChartLayouts: String = "",
    cardAppearance: DashboardCardAppearance,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
    unpinLeftFocus: Boolean = false,
    onLibraryViewClick: (MediaLibraryView) -> Unit = {},
    onHomeResumeLongPress: (Int, LibraryItem) -> Unit = { _, _ -> },
    historyShelf: PersonalHistoryShelf,
    favoritesShelf: PersonalFavoritesShelf,
    onPersonalClick: (PersonalCard) -> Unit,
    onPersonalMoreClick: (PersonalCard, PersonalFeed) -> Unit,
    onRetryHistoryServer: (String) -> Unit,
    onRetryFavoritesServer: (String) -> Unit,
    onOpenPersonalExpandedGrid: (server: MediaServer, feed: PersonalFeed, itemType: ItemType?, title: String) -> Unit,
    onNavigateUpToTopBar: () -> Unit = {},
    loading: Boolean = false,
    error: String? = null,
    resumeItems: List<LibraryItem> = emptyList(),
    nextUpItems: List<LibraryItem> = emptyList(),
    contentFocusRequester: FocusRequester,
    listState: LazyListState = rememberLazyListState(),
    historyListState: LazyListState = rememberLazyListState(),
    historyGridState: LazyGridState = rememberLazyGridState(),
    favoritesListState: LazyListState = rememberLazyListState(),
    rowListStates: MutableMap<String, LazyListState> = remember { mutableMapOf() },
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    hasModal: Boolean = false,
    suppressInitialHeroFocus: Boolean = false,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    fun rowListState(key: String): LazyListState =
        rowListStates.getOrPut(key) { LazyListState() }
    val returnCardFocusRequester = remember { FocusRequester() }
    var activeReturnFocus by remember(tab) { mutableStateOf(returnFocus) }
    if (returnFocus != null && returnFocus != activeReturnFocus) {
        activeReturnFocus = returnFocus
    }
    var localHeroIndex by remember(heroItems) { mutableIntStateOf(0) }
    val heroIndex = (externalHeroIndex ?: localHeroIndex).coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
    val setHeroIndex: (Int) -> Unit = { idx ->
        localHeroIndex = idx
        onHeroIndexChange?.invoke(idx)
    }
    var heroFocused by remember { mutableStateOf(false) }
    val heroStripListState = rowListState(DASHBOARD_RETURN_HERO_SECTION)
    val heroFocusedSync = remember { object { var value = false } }
    val showHero = !hideHomeRecommendations && heroItems.isNotEmpty()
    val heroVisible by remember(showHero) {
        derivedStateOf {
            showHero && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 260
        }
    }
    val restoringNonHeroReturn = returnFocus != null && returnFocus.sectionKey != DASHBOARD_RETURN_HERO_SECTION
    LaunchedEffect(heroFocused, restoringNonHeroReturn) {
        onHeroFocusStateChanged(heroFocused)
        if (heroFocused && !restoringNonHeroReturn) {
            if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 0) {
                listState.animateScrollBy(-listState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
            } else if (listState.firstVisibleItemIndex > 0) {
                listState.scrollToItem(0, 0)
            }
        }
    }
    LaunchedEffect(hideHomeRecommendations) {
        if (hideHomeRecommendations) {
            heroFocusedSync.value = false
            heroFocused = false
            onHeroFocusStateChanged(false)
        }
    }
    val uiProfile = LocalArkUiProfile.current
    val isCompactChrome = false
    var localInitialHeroLanded by remember(tab, hideHomeRecommendations) { mutableStateOf(false) }
    val initialHeroLanded = initialHeroLandedExternal ?: localInitialHeroLanded
    LaunchedEffect(tab, showHero, hideHomeRecommendations, isCompactChrome, hasModal, suppressInitialHeroFocus) {
        if (isCompactChrome || hasModal || suppressInitialHeroFocus) return@LaunchedEffect
        if (tab == DashboardTab.HOME && showHero && !initialHeroLanded && returnFocus == null) {
            listState.scrollToItem(0, 0)
            val targetIdx = heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
            if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                heroStripListState.scrollToItem(targetIdx)
            }
            for (attempt in 0 until 8) {
                yield()
                if (heroFocusedSync.value) {
                    localInitialHeroLanded = true
                    onInitialHeroLanded?.invoke()
                    break
                }
                val ok = runCatching { contentFocusRequester.requestFocus() }.isSuccess
                if (ok) {
                    localInitialHeroLanded = true
                    onInitialHeroLanded?.invoke()
                    break
                }
                delay(80)
            }
        }
    }
    LaunchedEffect(returnToHeroSignal) {
        if (returnToHeroSignal > 0 && tab == DashboardTab.HOME) {
            listState.animateScrollToItem(0, 0)
            if (!uiProfile.isTv) return@LaunchedEffect
            val targetIdx = heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
            if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                heroStripListState.scrollToItem(targetIdx)
            }
            for (attempt in 0 until 5) {
                yield()
                val ok = runCatching { contentFocusRequester.requestFocus() }.isSuccess
                if (ok) break
                delay(50)
            }
        }
    }
    val dimens = LocalArkDimens.current
    val sectionEntryRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun sectionEntryRequester(key: String): FocusRequester =
        sectionEntryRequesters.getOrPut(key) { FocusRequester() }
    val horizontalPivotSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = dimens.pageMarginHorizontal,
        keepWithinBounds = unpinLeftFocus,
        boundsPaddingDp = dimens.pageMarginHorizontal,
    )
    val verticalPivotSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = if (showHero) 86.dp else 140.dp,
        enabled = { !heroFocusedSync.value },
    )

    if (tab == DashboardTab.LIBRARY) {
        DashboardLibraryDirectoriesGrid(
            views = libraryViews,
            loading = loading,
            error = error,
            cardGlowEnabled = cardAppearance.cardGlowEnabled,
            cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
            entryFocusRequester = contentFocusRequester,
            returnFocus = returnFocus?.takeIf { it.sectionKey == "library_views" },
            onViewClick = { idx, view ->
                onSaveReturnFocus?.invoke(DashboardReturnFocus("library_views", view.id, idx))
                onLibraryViewClick(view)
            },
            onNavigateUpToTopBar = onNavigateUpToTopBar,
            onCardFocused = onBodyCardFocused,
            onReturnFocusConsumed = onReturnFocusConsumed,
            modifier = modifier,
        )
        return
    }

    if (tab == DashboardTab.HISTORY) {
        DashboardHistoryList(
            shelf = historyShelf,
            isCompactChrome = isCompactChrome,
            horizontalPivotSpec = horizontalPivotSpec,
            historyListState = historyListState,
            historyGridState = historyGridState,
            rowListState = ::rowListState,
            contentFocusRequester = contentFocusRequester,
            sectionEntryRequester = ::sectionEntryRequester,
            returnCardFocusRequester = returnCardFocusRequester,
            returnFocus = returnFocus,
            activeReturnFocus = activeReturnFocus,
            cardAppearance = cardAppearance,
            onClearActiveReturnFocus = { activeReturnFocus = null },
            onReturnFocusConsumed = onReturnFocusConsumed,
            onSaveReturnFocus = onSaveReturnFocus,
            onItemClick = onPersonalClick,
            onItemMoreClick = { card -> onPersonalMoreClick(card, PersonalFeed.RESUME) },
            onRetryServer = onRetryHistoryServer,
            onOpenExpandedGrid = onOpenPersonalExpandedGrid,
            onBodyCardFocused = onBodyCardFocused,
            onNavigateUpToTopBar = onNavigateUpToTopBar,
            modifier = modifier,
        )
        return
    }

    if (tab == DashboardTab.FAVORITES) {
        DashboardFavoritesList(
            shelf = favoritesShelf,
            isCompactChrome = isCompactChrome,
            horizontalPivotSpec = horizontalPivotSpec,
            favoritesListState = favoritesListState,
            rowListState = ::rowListState,
            contentFocusRequester = contentFocusRequester,
            sectionEntryRequester = ::sectionEntryRequester,
            returnCardFocusRequester = returnCardFocusRequester,
            returnFocus = returnFocus,
            activeReturnFocus = activeReturnFocus,
            cardAppearance = cardAppearance,
            onClearActiveReturnFocus = { activeReturnFocus = null },
            onReturnFocusConsumed = onReturnFocusConsumed,
            onSaveReturnFocus = onSaveReturnFocus,
            onItemClick = onPersonalClick,
            onItemMoreClick = { card -> onPersonalMoreClick(card, PersonalFeed.FAVORITES) },
            onRetryServer = onRetryFavoritesServer,
            onOpenExpandedGrid = onOpenPersonalExpandedGrid,
            onBodyCardFocused = onBodyCardFocused,
            onNavigateUpToTopBar = onNavigateUpToTopBar,
            modifier = modifier,
        )
        return
    }

    val waitingForHero = tab == DashboardTab.HOME && !hideHomeRecommendations && heroItems.isEmpty() && loading
    if (waitingForHero || (items.isEmpty() && homeCharts.isEmpty() && libraryViews.isEmpty() && resumeItems.isNotEmpty().not() && nextUpItems.isEmpty())) {
        LaunchedEffect(returnFocus, loading, waitingForHero) {
            if (!loading && !waitingForHero && returnFocus != null) {
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(modifier.fillMaxSize()) {
            if (!hideHomeRecommendations) {
                DashboardHero(items, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = when {
                        loading -> "加载媒体库…"
                        error != null -> "加载失败：$error"
                        else -> "暂无内容"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
            }
        }
        return
    }
    DashboardHomeList(
        data = DashboardHomeData(
            items = items,
            heroItems = heroItems,
            heroMetadata = heroMetadata,
            heroTrailerUrl = heroTrailerUrl,
            heroMetadataFlow = heroMetadataFlow,
            heroTrailerUrlFlow = heroTrailerUrlFlow,
            heroTrailerAuthUrl = heroTrailerAuthUrl,
            heroTrailerAuthHeaders = heroTrailerAuthHeaders,
            trailerAudioEnabled = trailerAudioEnabled,
            showHero = showHero,
            heroIndex = heroIndex,
            heroVisible = heroVisible,
            resumeItems = resumeItems,
            nextUpItems = nextUpItems,
            libraryViews = libraryViews,
            homeCharts = homeCharts,
            librarySections = librarySections,
            loading = loading,
        ),
        display = DashboardHomeDisplayConfig(
            cardAppearance = cardAppearance,
            landscapePoster = landscapePoster,
            homeChartLayouts = homeChartLayouts,
            ratingSources = ratingSources,
            unpinLeftFocus = unpinLeftFocus,
            isCompactChrome = isCompactChrome,
            isLandscape = uiProfile.isLandscape,
        ),
        verticalPivotSpec = verticalPivotSpec,
        horizontalPivotSpec = horizontalPivotSpec,
        listState = listState,
        heroStripListState = heroStripListState,
        rowListState = ::rowListState,
        contentFocusRequester = contentFocusRequester,
        sectionEntryRequester = ::sectionEntryRequester,
        bindSectionEntryRequester = { key, req -> sectionEntryRequesters[key] = req },
        returnCardFocusRequester = returnCardFocusRequester,
        returnFocus = returnFocus,
        activeReturnFocus = activeReturnFocus,
        onHeroIndexChange = setHeroIndex,
        onHeroFocusChanged = onHeroFocusChanged,
        onHeroTrailerError = onHeroTrailerError,
        onHeroFocusStateUpdate = { focused ->
            heroFocusedSync.value = focused
            heroFocused = focused
        },
        onMarkInitialHeroLanded = {
            localInitialHeroLanded = true
            onInitialHeroLanded?.invoke()
        },
        onClearActiveReturnFocus = { activeReturnFocus = null },
        onReturnFocusConsumed = onReturnFocusConsumed,
        onSaveReturnFocus = onSaveReturnFocus,
        onItemClick = onItemClick,
        onChartWorkClick = onChartWorkClick,
        onOpenLibrary = onOpenLibrary,
        onLibraryViewClick = onLibraryViewClick,
        onResumeLongPress = onHomeResumeLongPress,
        onBodyCardFocused = onBodyCardFocused,
        onNavigateUpToTopBar = onNavigateUpToTopBar,
        modifier = modifier,
    )
}
