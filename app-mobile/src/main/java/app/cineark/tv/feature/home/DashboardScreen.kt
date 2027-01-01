package app.cineark.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkDashboardNavChrome
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveDashboardNavChrome
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalExpandedGridTarget
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalHistoryShelf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

internal val FallbackSingleServer = MediaServer(
    id = "__local__",
    name = "",
    baseUrl = "",
    type = ServerType.JELLYFIN,
)

/**
 * Dashboard 首屏。
 *
 * 顶栏导航结构（CineArk 三翼布局）：
 *   左翼：服务器身份卡（点击展开左侧服务器与媒体库抽屉）
 *   中翼：悬浮磨砂 Ark Dock（「首页」「历史」「收藏」）
 *   右翼：搜索胶囊 + 设置方圆钮 + 实时等宽 TV 时钟
 * 手机端：精简顶栏（服务器身份卡 + 设置）+ 底部四键悬浮胶囊（「首页」「历史」「收藏」「搜索」）。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DashboardScreen(
    items: List<LibraryItem>,
    selectedTab: DashboardTab,
    onTabSelected: (DashboardTab) -> Unit,
    onItemClick: (LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
    onSearchClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onOpenLibrary: (ItemType?, String?) -> Unit = { _, _ -> },
    heroItems: List<LibraryItem> = emptyList(),
    heroMetadata: AggregatedMetadata? = null,
    heroTrailerUrl: String? = null,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroTrailerAuthUrl: String? = null,
    heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    trailerAudioEnabled: Boolean = false,
    onHeroFocusChanged: (LibraryItem) -> Unit = {},
    onHeroTrailerError: (String) -> Unit = {},
    hideHomeRecommendations: Boolean = false,
    homeCharts: List<HomeChartRow> = emptyList(),
    onChartWorkClick: (ChartWork) -> Unit = {},
    libraryViews: List<MediaLibraryView> = emptyList(),
    totalLibraryViewsCount: Int = 0,
    onManageLibrariesClick: (() -> Unit)? = null,
    librarySections: List<HomeLibrarySection> = emptyList(),
    landscapePoster: Boolean = false,
    homeChartLayouts: String = "",
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onLibraryViewClick: (MediaLibraryView) -> Unit = {},
    onRemoveResume: (LibraryItem) -> Unit = {},
    isResumeItemFavorite: (LibraryItem) -> Boolean = { false },
    onToggleResumeFavorite: (LibraryItem) -> Unit = {},
    onToggleResumePlayed: (LibraryItem) -> Unit = {},
    personalHistoryShelf: PersonalHistoryShelf? = null,
    personalFavoritesShelf: PersonalFavoritesShelf? = null,
    onPersonalClick: (PersonalCard) -> Unit = { onItemClick(it.item) },
    onPersonalPlay: (PersonalCard) -> Unit = { onPersonalClick(it) },
    isCardFavorite: (PersonalCard) -> Boolean = { false },
    onTogglePersonalFavorite: (PersonalCard) -> Unit = {},
    onTogglePersonalPlayed: (PersonalCard) -> Unit = {},
    onRemovePersonalResume: (PersonalCard) -> Unit = { onRemoveResume(it.item) },
    onRemovePersonalFavorite: (PersonalCard) -> Unit = {},
    onRetryHistoryServer: (String) -> Unit = {},
    onRetryFavoritesServer: (String) -> Unit = {},
    hubServers: List<MediaServer> = emptyList(),
    activeServerId: String? = null,
    hubServerFilterId: String? = null,
    onSelectHubServerFilterId: (String?) -> Unit = {},
    hubServerLibraries: List<HubServerLibrariesSection> = emptyList(),
    hubTargetTab: DashboardTab = DashboardTab.HISTORY,
    onOpenServerLibraryView: (MediaServer, MediaLibraryView) -> Unit = { _, view -> onLibraryViewClick(view) },
    onManageServerLibraries: ((MediaServer) -> Unit)? = null,
    onRetryLibraryServer: (String) -> Unit = {},
    personalExpandedGrid: PersonalExpandedGridTarget? = null,
    personalExpandedGridCards: List<PersonalCard> = emptyList(),
    personalExpandedGridState: LazyGridState? = null,
    personalExpandedReturnCardKey: String? = null,
    onPersonalExpandedItemClick: ((PersonalCard) -> Unit)? = null,
    onPersonalExpandedReturnFocusConsumed: (() -> Unit)? = null,
    onOpenPersonalExpandedGrid: (server: MediaServer, feed: PersonalFeed, itemType: ItemType?, title: String) -> Unit = { _, _, _, _ -> },
    onClosePersonalExpandedGrid: () -> Unit = {},
    hasExternalOverlay: Boolean = false,
    accountLabel: String? = null,
    accountAvatarUrl: String? = null,
    loading: Boolean = false,
    error: String? = null,
    resumeItems: List<LibraryItem> = emptyList(),
    nextUpItems: List<LibraryItem> = emptyList(),
    listState: LazyListState? = null,
    historyListState: LazyListState? = null,
    historyGridState: LazyGridState? = null,
    hubLibraryGridState: LazyGridState? = null,
    hubFavoritesGridState: LazyGridState? = null,
    favoritesListState: LazyListState? = null,
    rowListStates: MutableMap<String, LazyListState>? = null,
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    val contentFocusRequester = remember { FocusRequester() }
    val topBarRequesters = remember { List(TOPBAR_ITEM_COUNT) { FocusRequester() } }
    var lastTopBarIndex by remember {
        mutableIntStateOf(
            when (selectedTab) {
                DashboardTab.HISTORY -> TOPBAR_IDX_HISTORY
                DashboardTab.FAVORITES -> TOPBAR_IDX_FAVORITES
                DashboardTab.LIBRARY -> TOPBAR_IDX_LIBRARY
                DashboardTab.HOME -> TOPBAR_IDX_HOME
            },
        )
    }
    var topBarFocused by remember { mutableStateOf(false) }
    LaunchedEffect(selectedTab) {
        if (!topBarFocused) {
            lastTopBarIndex = when (selectedTab) {
                DashboardTab.HISTORY -> TOPBAR_IDX_HISTORY
                DashboardTab.FAVORITES -> TOPBAR_IDX_FAVORITES
                DashboardTab.LIBRARY -> TOPBAR_IDX_LIBRARY
                DashboardTab.HOME -> TOPBAR_IDX_HOME
            }
        }
    }

    val uiProfile = LocalArkUiProfile.current
    val isCompactChrome = resolveDashboardNavChrome(uiProfile) == ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
    val scope = rememberCoroutineScope()
    val contentItems = remember(selectedTab, items, librarySections) {
        dashboardItems(selectedTab, items, librarySections)
    }

    val effectiveHistoryShelf = personalHistoryShelf ?: remember(resumeItems, nextUpItems, loading) {
        buildFallbackPersonalHistoryShelf(resumeItems, loading, nextUpItems)
    }
    val effectiveFavoritesShelf = personalFavoritesShelf ?: remember(items, loading) {
        buildFallbackPersonalFavoritesShelf(items, loading)
    }

    val hasFocusableContent = when (selectedTab) {
        DashboardTab.LIBRARY -> libraryViews.isNotEmpty()
        DashboardTab.HISTORY -> effectiveHistoryShelf.sections.isNotEmpty()
        DashboardTab.FAVORITES -> effectiveFavoritesShelf.sections.isNotEmpty()
        DashboardTab.HOME -> contentItems.isNotEmpty() || homeCharts.isNotEmpty() || libraryViews.isNotEmpty() || resumeItems.isNotEmpty() || nextUpItems.isNotEmpty()
    }

    var requestingTopBarFocus by remember { mutableStateOf(false) }
    var heroFocused by remember { mutableStateOf(false) }
    var returnToHeroSignal by remember { mutableIntStateOf(0) }
    val focusedBodyImageUrlFlow = remember { MutableStateFlow<String?>(null) }

    val anchorRegistry = remember { CardMenuAnchorRegistry() }
    var actionAnchorRect by remember { mutableStateOf<Rect?>(null) }
    var actionTouchPoint by remember { mutableStateOf<Offset?>(null) }
    var homeResumeMenuTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var personalActionTarget by remember { mutableStateOf<Pair<PersonalCard, PersonalFeed>?>(null) }
    val hasAnySheet = homeResumeMenuTarget != null || personalActionTarget != null
    val hasModal = hasAnySheet || personalExpandedGrid != null || hasExternalOverlay

    ArkBackHandler(enabled = homeResumeMenuTarget != null) { homeResumeMenuTarget = null }
    ArkBackHandler(enabled = personalActionTarget != null) { personalActionTarget = null }

    val internalListState = rememberLazyListState()
    val effectiveListState = listState ?: internalListState
    val internalHistoryListState = rememberLazyListState()
    val effectiveHistoryListState = historyListState ?: internalHistoryListState
    val internalHistoryGridState = rememberLazyGridState()
    val effectiveHistoryGridState = historyGridState ?: internalHistoryGridState
    val internalHubLibraryGridState = rememberLazyGridState()
    val effectiveHubLibraryGridState = hubLibraryGridState ?: internalHubLibraryGridState
    val internalHubFavoritesGridState = rememberLazyGridState()
    val effectiveHubFavoritesGridState = hubFavoritesGridState ?: internalHubFavoritesGridState
    val internalExpandedGridState = rememberLazyGridState()
    val effectiveExpandedGridState = personalExpandedGridState ?: internalExpandedGridState
    val internalFavListState = rememberLazyListState()
    val effectiveFavListState = favoritesListState ?: internalFavListState
    val internalRowListStates = remember { mutableMapOf<String, LazyListState>() }
    val effectiveRowListStates = rowListStates ?: internalRowListStates
    val effectiveHeroItems = if (selectedTab == DashboardTab.HOME && heroItems.isNotEmpty()) heroItems else contentItems
    val showHero = selectedTab == DashboardTab.HOME && !hideHomeRecommendations && effectiveHeroItems.isNotEmpty()

    DashboardTopBarReturnFocusEffect(
        returnFocus = returnFocus,
        selectedTab = selectedTab,
        isCompactChrome = isCompactChrome,
        hasModal = hasModal,
        effectiveListState = effectiveListState,
        topBarRequesters = topBarRequesters,
        topBarFocused = topBarFocused,
        onSetRequestingTopBarFocus = { requestingTopBarFocus = it },
        onSetLastTopBarIndex = { lastTopBarIndex = it },
        onReturnFocusConsumed = onReturnFocusConsumed,
    )
    val shouldBackToHero by remember(selectedTab, showHero, effectiveListState) {
        derivedStateOf {
            shouldDashboardBackReturnToHero(
                selectedTab = selectedTab,
                showHero = showHero,
                firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                heroFocused = heroFocused,
                requireHeroFocus = false,
            )
        }
    }
    ArkBackHandler(enabled = !hasModal && shouldBackToHero) {
        if (selectedTab != DashboardTab.HOME) onTabSelected(DashboardTab.HOME)
        returnToHeroSignal++
    }
    val showAmbientBackdrop by remember(selectedTab, showHero, effectiveListState) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME || !showHero ||
                effectiveListState.firstVisibleItemIndex > 0 || effectiveListState.firstVisibleItemScrollOffset > 140
        }
    }
    val returnToTopBar: () -> Unit = {
        scope.launch {
            scrollAndFocusDashboardTopBar(
                selectedTab = selectedTab,
                effectiveListState = effectiveListState,
                targetRequester = topBarRequesters[lastTopBarIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)],
                isTopBarFocused = { topBarFocused },
                onSetRequestingTopBarFocus = { requestingTopBarFocus = it },
            )
        }
    }
    val cardAppearance = DashboardCardAppearance(
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
    )

    CompositionLocalProvider(LocalCardMenuAnchorRegistry provides anchorRegistry) {
    Box(
        modifier
            .fillMaxSize()
            .background(DashboardBg)
            .trackCardMenuTouchOrigin(anchorRegistry)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) anchorRegistry.rootOriginInWindow = coords.positionInWindow()
            }

            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                    topBarFocused && !hasModal && hasFocusableContent
                ) {
                    scope.launch {
                        if (showHero && selectedTab == DashboardTab.HOME) {
                            val stripState = effectiveRowListStates.getOrPut(DASHBOARD_RETURN_HERO_SECTION) {
                                LazyListState()
                            }
                            val targetIdx = (externalHeroIndex ?: 0).coerceIn(0, (effectiveHeroItems.size - 1).coerceAtLeast(0))
                            if (stripState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                                stripState.scrollToItem(targetIdx)
                            }
                        }
                        for (attempt in 0 until 6) {
                            yield()
                            if (runCatching { contentFocusRequester.requestFocus() }.isSuccess) break
                            delay(24)
                        }
                    }
                    true
                } else false
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusProperties {
                    enter = { if (hasModal) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            DashboardAmbientBackdrop(
                focusedImageUrlFlow = focusedBodyImageUrlFlow,
                visible = showAmbientBackdrop,
                modifier = Modifier.fillMaxSize(),
            )
            DashboardContent(
                items = contentItems,
                heroItems = effectiveHeroItems,
                heroMetadata = heroMetadata,
                heroTrailerUrl = heroTrailerUrl,
                heroMetadataFlow = heroMetadataFlow,
                heroTrailerUrlFlow = heroTrailerUrlFlow,
                heroTrailerAuthUrl = heroTrailerAuthUrl,
                heroTrailerAuthHeaders = heroTrailerAuthHeaders,
                trailerAudioEnabled = trailerAudioEnabled,
                onHeroFocusChanged = onHeroFocusChanged,
                onHeroTrailerError = onHeroTrailerError,
                onHeroFocusStateChanged = { heroFocused = it },
                returnToHeroSignal = returnToHeroSignal,
                onBodyCardFocused = { url -> if (!url.isNullOrBlank()) focusedBodyImageUrlFlow.value = url },
                hideHomeRecommendations = hideHomeRecommendations,
                homeCharts = if (selectedTab == DashboardTab.HOME) homeCharts else emptyList(),
                onChartWorkClick = onChartWorkClick,
                tab = selectedTab,
                onItemClick = onItemClick,
                onOpenLibrary = onOpenLibrary,
                libraryViews = libraryViews,
                totalLibraryViewsCount = totalLibraryViewsCount,
                onManageLibrariesClick = onManageLibrariesClick,
                librarySections = librarySections,
                landscapePoster = landscapePoster,
                homeChartLayouts = homeChartLayouts,
                cardAppearance = cardAppearance,
                ratingSources = ratingSources,
                unpinLeftFocus = unpinLeftFocus,
                onLibraryViewClick = onLibraryViewClick,
                onHomeResumeLongPress = { item ->
                    actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
                    actionTouchPoint = anchorRegistry.snapshotTouchPoint()
                    homeResumeMenuTarget = item
                },
                historyShelf = effectiveHistoryShelf,
                favoritesShelf = effectiveFavoritesShelf,
                onPersonalClick = onPersonalClick,
                onPersonalMoreClick = { card, feed ->
                    actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
                    actionTouchPoint = anchorRegistry.snapshotTouchPoint()
                    personalActionTarget = card to feed
                },
                onRetryHistoryServer = onRetryHistoryServer,
                onRetryFavoritesServer = onRetryFavoritesServer,
                hubServers = hubServers,
                activeServerId = activeServerId,
                hubServerFilterId = hubServerFilterId,
                onSelectHubServerFilterId = onSelectHubServerFilterId,
                hubServerLibraries = hubServerLibraries,
                onSelectHubSubTab = onTabSelected,
                onOpenServerLibraryView = onOpenServerLibraryView,
                onManageServerLibraries = onManageServerLibraries,
                onRetryLibraryServer = onRetryLibraryServer,
                onOpenPersonalExpandedGrid = onOpenPersonalExpandedGrid,
                onNavigateUpToTopBar = returnToTopBar,
                loading = loading,
                error = error,
                resumeItems = resumeItems,
                nextUpItems = nextUpItems,
                contentFocusRequester = contentFocusRequester,
                listState = effectiveListState,
                historyListState = effectiveHistoryListState,
                historyGridState = effectiveHistoryGridState,
                hubLibraryGridState = effectiveHubLibraryGridState,
                hubFavoritesGridState = effectiveHubFavoritesGridState,
                favoritesListState = effectiveFavListState,
                rowListStates = effectiveRowListStates,
                externalHeroIndex = externalHeroIndex,
                onHeroIndexChange = onHeroIndexChange,
                initialHeroLandedExternal = initialHeroLandedExternal,
                onInitialHeroLanded = onInitialHeroLanded,
                hasModal = hasModal,
                returnFocus = if (hasModal) null else returnFocus?.takeUnless { it.sectionKey == DASHBOARD_RETURN_TOPBAR_SECTION },
                onSaveReturnFocus = onSaveReturnFocus,
                onReturnFocusConsumed = onReturnFocusConsumed,
                modifier = Modifier.fillMaxSize(),
            )
            val saveTopBarFocus: (Int) -> Unit = { idx ->
                onSaveReturnFocus?.invoke(
                    DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, idx.toString(), idx),
                )
            }
            val blockTopBarForBodyReturn = returnFocus != null &&
                returnFocus.sectionKey != DASHBOARD_RETURN_TOPBAR_SECTION &&
                !topBarFocused
            DashboardTopAndBottomChrome(
                selectedTab = selectedTab,
                effectiveListState = effectiveListState,
                personalExpandedGrid = personalExpandedGrid,
                hasModal = hasModal,
                showCompactBar = false,
                hubTargetTab = hubTargetTab,
                blockTopBarForBodyReturn = blockTopBarForBodyReturn,
                topBarFocused = topBarFocused,
                requestingTopBarFocus = requestingTopBarFocus,
                topBarRequesters = topBarRequesters,
                accountLabel = accountLabel,
                accountAvatarUrl = accountAvatarUrl,
                onTabSelected = onTabSelected,
                onSearchClick = onSearchClick,
                onSettingsClick = onSettingsClick,
                onAccountClick = onAccountClick,
                onSaveTopBarFocus = saveTopBarFocus,
                onReturnFocusConsumed = onReturnFocusConsumed,
                onTopBarItemFocused = { lastTopBarIndex = it },
                onTopBarFocusChanged = { topBarFocused = it },
            )
        }

        DashboardScreenOverlays(
            uiProfile = uiProfile,
            personalExpandedGrid = personalExpandedGrid,
            personalExpandedGridCards = personalExpandedGridCards,
            effectiveExpandedGridState = effectiveExpandedGridState,
            personalExpandedReturnCardKey = personalExpandedReturnCardKey,
            hasExternalOverlay = hasExternalOverlay,
            cardAppearance = cardAppearance,
            personalActionTarget = personalActionTarget,
            homeResumeMenuTarget = homeResumeMenuTarget,
            actionAnchorRect = actionAnchorRect,
            actionTouchPoint = actionTouchPoint,
            onPersonalExpandedItemClick = onPersonalExpandedItemClick,
            onPersonalClick = onPersonalClick,
            onPersonalPlay = onPersonalPlay,
            isCardFavorite = isCardFavorite,
            onTogglePersonalFavorite = onTogglePersonalFavorite,
            onTogglePersonalPlayed = onTogglePersonalPlayed,
            onRemovePersonalResume = onRemovePersonalResume,
            onRemovePersonalFavorite = onRemovePersonalFavorite,
            isResumeItemFavorite = isResumeItemFavorite,
            onToggleResumeFavorite = onToggleResumeFavorite,
            onToggleResumePlayed = onToggleResumePlayed,
            onRemoveResume = onRemoveResume,
            onSetPersonalActionTarget = { target ->
                if (target != null) {
                    actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
                    actionTouchPoint = anchorRegistry.snapshotTouchPoint()
                }
                personalActionTarget = target
            },
            onSetHomeResumeMenuTarget = { target ->
                if (target != null) {
                    actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
                    actionTouchPoint = anchorRegistry.snapshotTouchPoint()
                }
                homeResumeMenuTarget = target
            },
            onBodyCardFocused = { url -> if (!url.isNullOrBlank()) focusedBodyImageUrlFlow.value = url },
            onClosePersonalExpandedGrid = onClosePersonalExpandedGrid,
            onPersonalExpandedReturnFocusConsumed = onPersonalExpandedReturnFocusConsumed,
        )
    }
    }
}
