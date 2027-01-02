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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.ui.adaptive.ArkDashboardNavChrome
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveDashboardNavChrome
import app.cineark.tv.core.ui.theme.ArkPivotScrollAnimationSpec
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.OverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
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
    heroMetadataItemIdFlow: StateFlow<String?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroTrailerUrlsFlow: StateFlow<List<String>>? = null,
    heroTrailerAuthUrl: String? = null,
    heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    autoPlayHeroTrailer: Boolean = true,
    trailerAudioEnabled: Boolean = false,
    trailerImmersiveAllowed: Boolean = true,
    trailerUserActivityTickFlow: StateFlow<Long>? = null,
    onHeroFocusChanged: (LibraryItem) -> Unit,
    onHeroTrailerError: (String) -> Unit = {},
    onHeroTrailerImmersiveChanged: (Boolean) -> Unit = {},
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
    mediaPrefetch: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onLibraryViewClick: (MediaLibraryView) -> Unit = {},
    onHomeResumeLongPress: (String, Int, LibraryItem) -> Unit = { _, _, _ -> },
    historyShelf: PersonalHistoryShelf,
    favoritesShelf: PersonalFavoritesShelf,
    onPersonalClick: (PersonalCard) -> Unit,
    onPersonalMoreClick: (PersonalCard, PersonalFeed) -> Unit,
    onRetryHistoryServer: (String) -> Unit,
    onRetryFavoritesServer: (String) -> Unit,
    hubServers: List<MediaServer> = emptyList(),
    activeServerId: String? = null,
    hubServerFilterId: String? = null,
    onSelectHubServerFilterId: (String?) -> Unit = {},
    hubServerLibraries: List<HubServerLibrariesSection> = emptyList(),
    onSelectHubSubTab: (DashboardTab) -> Unit = {},
    onOpenServerLibraryView: (MediaServer, MediaLibraryView) -> Unit = { _, view -> onLibraryViewClick(view) },
    onRetryLibraryServer: (String) -> Unit = {},
    onOpenLibraryLayout: ((String?) -> Unit)? = null,
    onOpenPersonalExpandedGrid: (server: MediaServer, feed: PersonalFeed, itemType: ItemType?, title: String) -> Unit,
    onServerPopoverTopBarBlockedChanged: (Boolean) -> Unit = {},
    onNavigateUpToTopBar: () -> Unit = {},
    loading: Boolean = false,
    error: String? = null,
    resumeItems: List<LibraryItem> = emptyList(),
    nextUpItems: List<LibraryItem> = emptyList(),
    contentFocusRequester: FocusRequester,
    listState: LazyListState = rememberLazyListState(),
    historyListState: LazyListState = rememberLazyListState(),
    historyGridState: LazyGridState = rememberLazyGridState(),
    hubLibraryGridState: LazyGridState = rememberLazyGridState(),
    hubFavoritesGridState: LazyGridState = rememberLazyGridState(),
    favoritesListState: LazyListState = rememberLazyListState(),
    rowListStates: MutableMap<String, LazyListState> = remember { mutableMapOf() },
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    hasModal: Boolean = false,
    modalReturnGate: OverlayReturnFocusGate? = null,
    suppressInitialHeroFocus: Boolean = false,
    returnFocus: DashboardReturnFocus? = null,
    pendingReturnFocusHint: DashboardReturnFocus? = returnFocus,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    fun rowListState(key: String): LazyListState =
        rowListStates.getOrPut(key) { LazyListState() }
    val returnCardFocus = rememberTrackedFocusRequester()
    val effectiveReturnSeed = returnFocus ?: pendingReturnFocusHint
    var activeReturnFocus by remember(tab) { mutableStateOf(effectiveReturnSeed) }
    if (effectiveReturnSeed != null && effectiveReturnSeed != activeReturnFocus) {
        activeReturnFocus = effectiveReturnSeed
    }
    if (!isDashboardHubTab(tab)) {
        modalReturnGate?.setReturnTargetProvider {
            if (activeReturnFocus != null) returnCardFocus else null
        }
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
    val heroThresholdPx = with(LocalDensity.current) { 130.dp.roundToPx() }
    val heroVisible by remember(showHero, hasModal, listState, heroThresholdPx) {
        derivedStateOf {
            showHero && !hasModal && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < heroThresholdPx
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
    val hasAnyHomeBody = resumeItems.isNotEmpty() || nextUpItems.isNotEmpty() ||
        libraryViews.isNotEmpty() || homeCharts.isNotEmpty() ||
        librarySections.isNotEmpty() || items.isNotEmpty()
    LaunchedEffect(tab, showHero, hideHomeRecommendations, hasAnyHomeBody, isCompactChrome, hasModal, suppressInitialHeroFocus) {
        if (suppressInitialHeroFocus && tab == DashboardTab.HOME && !initialHeroLanded) {
            localInitialHeroLanded = true
            onInitialHeroLanded?.invoke()
            return@LaunchedEffect
        }
        if (isCompactChrome || hasModal || suppressInitialHeroFocus) return@LaunchedEffect
        if (tab == DashboardTab.HOME && !initialHeroLanded && returnFocus == null) {
            if (showHero) {
                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                    localInitialHeroLanded = true
                    onInitialHeroLanded?.invoke()
                    return@LaunchedEffect
                }
                listState.scrollToItem(0, 0)
                val targetIdx = heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
                if (heroStripListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                    heroStripListState.scrollToItem(targetIdx)
                }
                for (attempt in 0 until 12) {
                    withFrameNanos { }
                    if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                        localInitialHeroLanded = true
                        onInitialHeroLanded?.invoke()
                        break
                    }
                    if (heroFocusedSync.value) {
                        localInitialHeroLanded = true
                        onInitialHeroLanded?.invoke()
                        break
                    }
                    val ok = runCatching { contentFocusRequester.requestFocus() }.isSuccess
                    withFrameNanos { }
                    if (ok && heroFocusedSync.value) {
                        localInitialHeroLanded = true
                        onInitialHeroLanded?.invoke()
                        break
                    }
                    if (attempt >= 4) delay(40)
                }
            } else if (hasAnyHomeBody) {
                // 隐藏首页推荐或无 Hero 项时，自动将初始焦点落到首个可见正文行首卡。
                for (attempt in 0 until 12) {
                    withFrameNanos { }
                    if (runCatching { contentFocusRequester.requestFocus() }.isSuccess) {
                        localInitialHeroLanded = true
                        onInitialHeroLanded?.invoke()
                        break
                    }
                    if (attempt >= 4) delay(30)
                }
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

    if (isDashboardHubTab(tab)) {
        TvDashboardHubContent(
            selectedSubTab = tab,
            onSelectSubTab = onSelectHubSubTab,
            servers = hubServers,
            activeServerId = activeServerId,
            selectedServerFilterId = hubServerFilterId,
            onSelectServerFilterId = onSelectHubServerFilterId,
            historyShelf = historyShelf,
            favoritesShelf = favoritesShelf,
            librarySections = hubServerLibraries,
            cardAppearance = cardAppearance,
            contentFocusRequester = contentFocusRequester,
            historyGridState = historyGridState,
            libraryGridState = hubLibraryGridState,
            favoritesGridState = hubFavoritesGridState,
            hasModal = hasModal,
            modalReturnGate = modalReturnGate,
            returnFocus = returnFocus,
            onSaveReturnFocus = onSaveReturnFocus,
            onReturnFocusConsumed = onReturnFocusConsumed,
            onPersonalClick = onPersonalClick,
            onPersonalMoreClick = onPersonalMoreClick,
            onOpenServerLibraryView = onOpenServerLibraryView,
            onOpenLibraryLayout = onOpenLibraryLayout,
            onRetryHistoryServer = onRetryHistoryServer,
            onRetryFavoritesServer = onRetryFavoritesServer,
            onRetryLibraryServer = onRetryLibraryServer,
            onBodyCardFocused = onBodyCardFocused,
            onServerPopoverTopBarBlockedChanged = onServerPopoverTopBarBlockedChanged,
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
            heroMetadataItemIdFlow = heroMetadataItemIdFlow,
            heroTrailerUrlFlow = heroTrailerUrlFlow,
            heroTrailerUrlsFlow = heroTrailerUrlsFlow,
            heroTrailerAuthUrl = heroTrailerAuthUrl,
            heroTrailerAuthHeaders = heroTrailerAuthHeaders,
            autoPlayHeroTrailer = autoPlayHeroTrailer,
            trailerAudioEnabled = trailerAudioEnabled,
            trailerImmersiveAllowed = trailerImmersiveAllowed,
            trailerUserActivityTickFlow = trailerUserActivityTickFlow,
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
            mediaPrefetch = mediaPrefetch,
        ),
        verticalPivotSpec = verticalPivotSpec,
        horizontalPivotSpec = horizontalPivotSpec,
        listState = listState,
        heroStripListState = heroStripListState,
        rowListState = ::rowListState,
        contentFocusRequester = contentFocusRequester,
        sectionEntryRequester = ::sectionEntryRequester,
        bindSectionEntryRequester = { key, req -> sectionEntryRequesters[key] = req },
        returnCardFocusRequester = returnCardFocus.requester,
        returnCardFocusAttachment = returnCardFocus.attachment,
        modalReturnGate = modalReturnGate,
        returnFocus = returnFocus,
        activeReturnFocus = activeReturnFocus,
        onHeroIndexChange = setHeroIndex,
        onHeroFocusChanged = onHeroFocusChanged,
        onHeroTrailerError = onHeroTrailerError,
        onHeroTrailerImmersiveChanged = onHeroTrailerImmersiveChanged,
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
