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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkDashboardNavChrome
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveDashboardNavChrome
import app.cineark.tv.core.ui.theme.OverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.arkVerticalKeyThrottle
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
    heroMetadataItemIdFlow: StateFlow<String?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroTrailerUrlsFlow: StateFlow<List<String>>? = null,
    heroTrailerAuthUrl: String? = null,
    heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    autoPlayHeroTrailer: Boolean = true,
    trailerAudioEnabled: Boolean = false,
    onHeroFocusChanged: (LibraryItem) -> Unit = {},
    onHeroTrailerError: (String) -> Unit = {},
    hideHomeRecommendations: Boolean = false,
    homeCharts: List<HomeChartRow> = emptyList(),
    onChartWorkClick: (ChartWork) -> Unit = {},
    libraryViews: List<MediaLibraryView> = emptyList(),
    librarySections: List<HomeLibrarySection> = emptyList(),
    settingsStore: AppSettingsStore? = null,
    layoutServerOptions: List<TvLibraryLayoutServerOption> = emptyList(),
    landscapePoster: Boolean = false,
    homeChartLayouts: String = "",
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    mediaPrefetch: Boolean = true,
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
    onRetryLibraryServer: (String) -> Unit = {},
    personalExpandedGrid: PersonalExpandedGridTarget? = null,
    personalExpandedGridCards: List<PersonalCard> = emptyList(),
    personalExpandedGridState: LazyGridState? = null,
    personalExpandedReturnCardKey: String? = null,
    onPersonalExpandedItemClick: ((PersonalCard) -> Unit)? = null,
    onSavePersonalExpandedReturnCardKey: ((String) -> Unit)? = null,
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
    var focusedTopBarIndex by remember { mutableStateOf<Int?>(null) }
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
    val isCompactChrome = false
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
        DashboardTab.LIBRARY, DashboardTab.HISTORY, DashboardTab.FAVORITES -> true
        DashboardTab.HOME -> contentItems.isNotEmpty() || homeCharts.isNotEmpty() || libraryViews.isNotEmpty() || resumeItems.isNotEmpty() || nextUpItems.isNotEmpty()
    }

    var requestingTopBarFocus by remember { mutableStateOf(false) }
    var heroFocused by remember { mutableStateOf(false) }
    var returnToHeroSignal by remember { mutableIntStateOf(0) }
    val focusedBodyImageUrlFlow = remember { MutableStateFlow<String?>(null) }

    val anchorRegistry = remember { CardMenuAnchorRegistry() }
    var actionAnchorRect by remember { mutableStateOf<Rect?>(null) }
    var homeResumeMenuTarget by remember { mutableStateOf<LibraryItem?>(null) }
    var personalActionTarget by remember { mutableStateOf<Pair<PersonalCard, PersonalFeed>?>(null) }
    var showLibraryLayoutOverlay by remember { mutableStateOf(false) }
    var hubServerPopoverTopBarBlocked by remember { mutableStateOf(false) }
    var libraryLayoutInitialServerId by remember { mutableStateOf<String?>(null) }
    var localHomeResumeReturnFocus by remember { mutableStateOf<DashboardReturnFocus?>(null) }
    LaunchedEffect(selectedTab) {
        if (!isDashboardHubTab(selectedTab)) hubServerPopoverTopBarBlocked = false
    }
    val hasAnySheet = homeResumeMenuTarget != null || personalActionTarget != null || showLibraryLayoutOverlay
    val hasModal = hasAnySheet || personalExpandedGrid != null || hasExternalOverlay
    val modalReturnGate = remember { OverlayReturnFocusGate() }
    SideEffect { modalReturnGate.onCommittedOverlayState(hasModal) }
    val rawBodyReturnFocus = (returnFocus ?: localHomeResumeReturnFocus)
        ?.takeUnless { it.sectionKey == DASHBOARD_RETURN_TOPBAR_SECTION }
    LaunchedEffect(hasModal, rawBodyReturnFocus, selectedTab) {
        if (!hasModal && modalReturnGate.isAwaitingReturn && !isDashboardHubTab(selectedTab) && rawBodyReturnFocus == null) {
            val epoch = modalReturnGate.currentEpoch()
            withFrameNanos { }
            modalReturnGate.disarmReturn(epoch)
        }
    }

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
    var heroTrailerImmersive by remember { mutableStateOf(false) }
    var swallowNextImmersiveKeyUp by remember { mutableStateOf<Key?>(null) }
    val heroTrailerUserActivityTickFlow = remember { MutableStateFlow(0L) }

    DashboardTopBarReturnFocusEffect(
        returnFocus = returnFocus,
        selectedTab = selectedTab,
        isCompactChrome = isCompactChrome,
        hasModal = hasModal,
        effectiveListState = effectiveListState,
        topBarRequesters = topBarRequesters,
        topBarFocused = topBarFocused,
        focusedTopBarIndex = focusedTopBarIndex,
        onSetRequestingTopBarFocus = { requestingTopBarFocus = it },
        onSetLastTopBarIndex = { lastTopBarIndex = it },
        onReturnFocusConsumed = onReturnFocusConsumed,
    )
    val shouldBackToHero by remember(selectedTab, showHero, effectiveListState, uiProfile.isTv) {
        derivedStateOf {
            shouldDashboardBackReturnToHero(
                selectedTab = selectedTab,
                showHero = showHero,
                firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                heroFocused = heroFocused,
                requireHeroFocus = uiProfile.isTv,
            )
        }
    }
    ArkBackHandler(enabled = !hasModal && shouldBackToHero) {
        if (selectedTab != DashboardTab.HOME) onTabSelected(DashboardTab.HOME)
        returnToHeroSignal++
    }
    ArkBackHandler(enabled = !hasModal && heroTrailerImmersive) {
        heroTrailerUserActivityTickFlow.value += 1L
        heroTrailerImmersive = false
    }
    val backdropThresholdPx = with(LocalDensity.current) { 70.dp.roundToPx() }
    val showAmbientBackdrop by remember(selectedTab, showHero, effectiveListState, backdropThresholdPx) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME || !showHero ||
                effectiveListState.firstVisibleItemIndex > 0 || effectiveListState.firstVisibleItemScrollOffset > backdropThresholdPx
        }
    }
    val returnToTopBar: () -> Unit = {
        scope.launch {
            val safeIdx = if (lastTopBarIndex == TOPBAR_IDX_SEARCH) {
                if (isDashboardHubTab(selectedTab)) TOPBAR_IDX_HUB else TOPBAR_IDX_HOME
            } else {
                lastTopBarIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
            }
            scrollAndFocusDashboardTopBar(
                selectedTab = selectedTab,
                effectiveListState = effectiveListState,
                targetRequester = topBarRequesters[safeIdx],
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
            .onGloballyPositioned { coords ->
                if (coords.isAttached) anchorRegistry.rootOriginInWindow = coords.positionInWindow()
            }
            .arkVerticalKeyThrottle(repeatIntervalMs = 225L, enabled = { !hasModal })
            .onPreviewKeyEvent { event ->
                if (heroTrailerImmersive && event.key != Key.Back && event.key != Key.Escape) {
                    val isDirectional = event.key == Key.DirectionUp ||
                        event.key == Key.DirectionDown ||
                        event.key == Key.DirectionLeft ||
                        event.key == Key.DirectionRight
                    if (event.type == KeyEventType.KeyDown) {
                        heroTrailerUserActivityTickFlow.value += 1L
                        heroTrailerImmersive = false
                        if (!isDirectional) swallowNextImmersiveKeyUp = event.key
                    }
                    if (!isDirectional) return@onPreviewKeyEvent true
                }
                if (event.type == KeyEventType.KeyUp && swallowNextImmersiveKeyUp == event.key) {
                    swallowNextImmersiveKeyUp = null
                    return@onPreviewKeyEvent true
                }
                if (event.type == KeyEventType.KeyDown && event.key != Key.Back && event.key != Key.Escape) {
                    heroTrailerUserActivityTickFlow.value += 1L
                }
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                    topBarFocused && !hasModal && hasFocusableContent
                ) {
                    scope.launch {
                        if (selectedTab == DashboardTab.HOME) {
                            if (showHero) {
                                val stripState = effectiveRowListStates.getOrPut(DASHBOARD_RETURN_HERO_SECTION) {
                                    LazyListState()
                                }
                                val targetIdx = (externalHeroIndex ?: 0).coerceIn(0, (effectiveHeroItems.size - 1).coerceAtLeast(0))
                                if (stripState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                                    stripState.scrollToItem(targetIdx)
                                }
                            } else if (effectiveListState.firstVisibleItemIndex > 0 || effectiveListState.firstVisibleItemScrollOffset > 0) {
                                effectiveListState.scrollToItem(0, 0)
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
                    enter = { modalReturnGate.resolveEnter(hasModal) }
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
                heroMetadataItemIdFlow = heroMetadataItemIdFlow,
                heroTrailerUrlFlow = heroTrailerUrlFlow,
                heroTrailerUrlsFlow = heroTrailerUrlsFlow,
                heroTrailerAuthUrl = heroTrailerAuthUrl,
                heroTrailerAuthHeaders = heroTrailerAuthHeaders,
                autoPlayHeroTrailer = autoPlayHeroTrailer,
                trailerAudioEnabled = trailerAudioEnabled,
                trailerImmersiveAllowed = autoPlayHeroTrailer && !topBarFocused && !hasModal && selectedTab == DashboardTab.HOME,
                trailerUserActivityTickFlow = heroTrailerUserActivityTickFlow,
                onHeroFocusChanged = onHeroFocusChanged,
                onHeroTrailerError = onHeroTrailerError,
                onHeroTrailerImmersiveChanged = { heroTrailerImmersive = it },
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
                librarySections = librarySections,
                landscapePoster = landscapePoster,
                homeChartLayouts = homeChartLayouts,
                cardAppearance = cardAppearance,
                ratingSources = ratingSources,
                mediaPrefetch = mediaPrefetch,
                unpinLeftFocus = unpinLeftFocus,
                onLibraryViewClick = onLibraryViewClick,
                onHomeResumeLongPress = { sectionKey, idx, item ->
                    actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
                    val rf = DashboardReturnFocus(sectionKey, item.id, idx)
                    localHomeResumeReturnFocus = rf
                    onSaveReturnFocus?.invoke(rf)
                    homeResumeMenuTarget = item
                },
                historyShelf = effectiveHistoryShelf,
                favoritesShelf = effectiveFavoritesShelf,
                onPersonalClick = onPersonalClick,
                onPersonalMoreClick = { card, feed ->
                    actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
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
                onRetryLibraryServer = onRetryLibraryServer,
                onOpenLibraryLayout = if (settingsStore != null && layoutServerOptions.isNotEmpty()) {
                    { targetServerId ->
                        libraryLayoutInitialServerId = targetServerId ?: activeServerId
                        showLibraryLayoutOverlay = true
                    }
                } else null,
                onOpenPersonalExpandedGrid = onOpenPersonalExpandedGrid,
                onServerPopoverTopBarBlockedChanged = { hubServerPopoverTopBarBlocked = it },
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
                modalReturnGate = modalReturnGate,
                suppressInitialHeroFocus = returnFocus?.sectionKey == DASHBOARD_RETURN_TOPBAR_SECTION || requestingTopBarFocus || topBarFocused,
                returnFocus = if (hasModal) null else rawBodyReturnFocus,
                pendingReturnFocusHint = rawBodyReturnFocus,
                onSaveReturnFocus = onSaveReturnFocus,
                onReturnFocusConsumed = {
                    localHomeResumeReturnFocus = null
                    onReturnFocusConsumed?.invoke()
                },
                modifier = Modifier.fillMaxSize(),
            )
            val saveTopBarFocus: (Int) -> Unit = { idx ->
                onSaveReturnFocus?.invoke(
                    DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, idx.toString(), idx),
                )
            }
            val blockTopBarForBodyReturn = (rawBodyReturnFocus != null && !topBarFocused) ||
                (isDashboardHubTab(selectedTab) && hubServerPopoverTopBarBlocked)
            DashboardTopAndBottomChrome(
                selectedTab = selectedTab,
                effectiveListState = effectiveListState,
                personalExpandedGrid = personalExpandedGrid,
                hasModal = hasModal,
                trailerImmersive = heroTrailerImmersive && selectedTab == DashboardTab.HOME && showHero && !topBarFocused && !hasModal,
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
                onTopBarItemFocused = {
                    if (it != TOPBAR_IDX_SEARCH) lastTopBarIndex = it
                    focusedTopBarIndex = it
                },
                onTopBarFocusChanged = {
                    topBarFocused = it
                    if (!it) focusedTopBarIndex = null
                },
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
                if (target != null) actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
                personalActionTarget = target
            },
            onSetHomeResumeMenuTarget = { target ->
                if (target != null) actionAnchorRect = anchorRegistry.snapshotLocalAnchor()
                homeResumeMenuTarget = target
            },
            onBodyCardFocused = { url -> if (!url.isNullOrBlank()) focusedBodyImageUrlFlow.value = url },
            onClosePersonalExpandedGrid = onClosePersonalExpandedGrid,
            onSavePersonalExpandedReturnCardKey = onSavePersonalExpandedReturnCardKey,
            onPersonalExpandedReturnFocusConsumed = onPersonalExpandedReturnFocusConsumed,
        )
        TvServerLibraryLayoutOverlay(
            visible = showLibraryLayoutOverlay,
            initialServerId = libraryLayoutInitialServerId ?: hubServerFilterId ?: activeServerId,
            serverOptions = layoutServerOptions,
            settingsStore = settingsStore,
            onDismiss = { showLibraryLayoutOverlay = false },
        )
    }
    }
}
