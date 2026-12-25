package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkDashboardNavChrome
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveDashboardNavChrome
import app.cineark.tv.core.ui.theme.ArkPivotScrollAnimationSpec
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.arkVerticalKeyThrottle
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private val FallbackSingleServer = MediaServer(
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
    onSearchClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onAccountClick: () -> Unit = {},
    onOpenLibrary: (ItemType?, String?) -> Unit = { _, _ -> },
    heroItems: List<LibraryItem> = emptyList(),
    heroMetadata: AggregatedMetadata? = null,
    heroTrailerUrl: String? = null,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroTrailerAuthHost: String? = null,
    heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    onHeroFocusChanged: (LibraryItem) -> Unit = {},
    onHeroTrailerError: (String) -> Unit = {},
    hideHomeRecommendations: Boolean = false,
    homeCharts: List<HomeChartRow> = emptyList(),
    onChartWorkClick: (ChartWork) -> Unit = {},
    libraryViews: List<MediaLibraryView> = emptyList(),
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
    personalHistoryShelf: PersonalHistoryShelf? = null,
    personalFavoritesShelf: PersonalFavoritesShelf? = null,
    onPersonalClick: (PersonalCard) -> Unit = { onItemClick(it.item) },
    onPersonalPlay: (PersonalCard) -> Unit = { onPersonalClick(it) },
    onRemovePersonalResume: (PersonalCard) -> Unit = { onRemoveResume(it.item) },
    onRemovePersonalFavorite: (PersonalCard) -> Unit = {},
    onRetryHistoryServer: (String) -> Unit = {},
    onRetryFavoritesServer: (String) -> Unit = {},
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
    listState: LazyListState? = null,
    historyListState: LazyListState? = null,
    historyGridState: LazyGridState? = null,
    favoritesListState: LazyListState? = null,
    rowListStates: MutableMap<String, LazyListState>? = null,
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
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
    val dimens = LocalArkDimens.current
    val navChrome = resolveDashboardNavChrome(uiProfile)
    val isCompactChrome = navChrome == ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
    val scope = rememberCoroutineScope()
    val contentItems = remember(selectedTab, items, librarySections) {
        dashboardItems(selectedTab, items, librarySections)
    }

    val effectiveHistoryShelf = personalHistoryShelf ?: remember(resumeItems, loading) {
        val unfinished = resumeItems.filter { item ->
            if (item.userDataPlayed) return@filter false
            val run = item.runTicks ?: 0L
            val pos = item.playbackPositionTicks ?: 0L
            run <= 0L || pos < run
        }
        val cards = unfinished.map { PersonalCard(FallbackSingleServer, it) }
        PersonalHistoryShelf(
            servers = listOf(FallbackSingleServer),
            sections = if (cards.isEmpty()) emptyList() else listOf(PersonalHistoryServerSection(FallbackSingleServer, cards)),
            loading = loading,
            isMultiServer = false,
        )
    }
    val effectiveFavoritesShelf = personalFavoritesShelf ?: remember(items, loading) {
        val groups = groupFavoriteDashboardItems(items)
        val rows = orderFavoriteDashboardTypes(groups, PERSONAL_FAVORITES_TYPE_ORDER).mapNotNull { type ->
            val list = groups[type].orEmpty()
            if (list.isEmpty()) null else PersonalFavoriteTypeRow(
                type = type,
                title = typeGroupLabel(type),
                cards = list.map { PersonalCard(FallbackSingleServer, it) },
            )
        }
        PersonalFavoritesShelf(
            servers = listOf(FallbackSingleServer),
            sections = if (rows.isEmpty()) emptyList() else listOf(PersonalFavoritesServerSection(FallbackSingleServer, rows)),
            loading = loading,
            isMultiServer = false,
        )
    }

    val hasFocusableContent = when (selectedTab) {
        DashboardTab.LIBRARY -> libraryViews.isNotEmpty()
        DashboardTab.HISTORY -> effectiveHistoryShelf.sections.isNotEmpty()
        DashboardTab.FAVORITES -> effectiveFavoritesShelf.sections.isNotEmpty()
        DashboardTab.HOME -> contentItems.isNotEmpty() || homeCharts.isNotEmpty() || libraryViews.isNotEmpty() || resumeItems.isNotEmpty()
    }

    var requestingTopBarFocus by remember { mutableStateOf(false) }
    var heroFocused by remember { mutableStateOf(false) }
    var returnToHeroSignal by remember { mutableIntStateOf(0) }
    val focusedBodyImageUrlFlow = remember { MutableStateFlow<String?>(null) }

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
    val internalExpandedGridState = rememberLazyGridState()
    val effectiveExpandedGridState = personalExpandedGridState ?: internalExpandedGridState
    val internalFavListState = rememberLazyListState()
    val effectiveFavListState = favoritesListState ?: internalFavListState
    val internalRowListStates = remember { mutableMapOf<String, LazyListState>() }
    val effectiveRowListStates = rowListStates ?: internalRowListStates
    val effectiveHeroItems = if (selectedTab == DashboardTab.HOME && heroItems.isNotEmpty()) heroItems else contentItems
    val showHero = selectedTab == DashboardTab.HOME && !hideHomeRecommendations && effectiveHeroItems.isNotEmpty()

    LaunchedEffect(returnFocus, selectedTab, isCompactChrome, hasModal) {
        if (hasModal) return@LaunchedEffect
        if (returnFocus?.sectionKey != DASHBOARD_RETURN_TOPBAR_SECTION) return@LaunchedEffect
        if (isCompactChrome) {
            onReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        val idx = returnFocus.itemKey.toIntOrNull()?.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
            ?: returnFocus.fallbackIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
        if (selectedTab == DashboardTab.HOME &&
            (effectiveListState.firstVisibleItemIndex > 0 || effectiveListState.firstVisibleItemScrollOffset > 0)
        ) {
            effectiveListState.scrollToItem(0, 0)
        }
        requestingTopBarFocus = true
        try {
            for (attempt in 0 until 12) {
                yield()
                runCatching { topBarRequesters[idx].requestFocus() }
                yield()
                if (topBarFocused) {
                    lastTopBarIndex = idx
                    break
                }
                delay(35)
            }
        } finally {
            requestingTopBarFocus = false
        }
        onReturnFocusConsumed?.invoke()
    }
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
        if (selectedTab != DashboardTab.HOME) {
            onTabSelected(DashboardTab.HOME)
        }
        returnToHeroSignal++
    }
    val showAmbientBackdrop by remember(selectedTab, showHero, effectiveListState) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME ||
                !showHero ||
                effectiveListState.firstVisibleItemIndex > 0 ||
                effectiveListState.firstVisibleItemScrollOffset > 140
        }
    }
    val returnToTopBar: () -> Unit = {
        scope.launch {
            requestingTopBarFocus = true
            try {
                if (selectedTab == DashboardTab.HOME) {
                    if (effectiveListState.firstVisibleItemIndex == 0 && effectiveListState.firstVisibleItemScrollOffset > 0) {
                        effectiveListState.animateScrollBy(-effectiveListState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
                    } else if (effectiveListState.firstVisibleItemIndex > 0) {
                        effectiveListState.scrollToItem(0, 0)
                    }
                }
                val targetIdx = lastTopBarIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
                for (attempt in 0 until 8) {
                    yield()
                    runCatching { topBarRequesters[targetIdx].requestFocus() }
                    yield()
                    if (topBarFocused) break
                    delay(16)
                }
            } finally {
                requestingTopBarFocus = false
            }
        }
    }
    val cardAppearance = DashboardCardAppearance(
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
    )

    Box(
        modifier
            .fillMaxSize()
            .background(DashboardBg)
            .arkVerticalKeyThrottle(repeatIntervalMs = 225L, enabled = { !hasModal })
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
                heroTrailerAuthHost = heroTrailerAuthHost,
                heroTrailerAuthHeaders = heroTrailerAuthHeaders,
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
                librarySections = librarySections,
                landscapePoster = landscapePoster,
                homeChartLayouts = homeChartLayouts,
                cardAppearance = cardAppearance,
                ratingSources = ratingSources,
                unpinLeftFocus = unpinLeftFocus,
                onLibraryViewClick = onLibraryViewClick,
                onHomeResumeLongPress = { homeResumeMenuTarget = it },
                historyShelf = effectiveHistoryShelf,
                favoritesShelf = effectiveFavoritesShelf,
                onPersonalClick = onPersonalClick,
                onPersonalMoreClick = { card, feed -> personalActionTarget = card to feed },
                onRetryHistoryServer = onRetryHistoryServer,
                onRetryFavoritesServer = onRetryFavoritesServer,
                onOpenPersonalExpandedGrid = onOpenPersonalExpandedGrid,
                onNavigateUpToTopBar = returnToTopBar,
                loading = loading,
                error = error,
                resumeItems = resumeItems,
                contentFocusRequester = contentFocusRequester,
                listState = effectiveListState,
                historyListState = effectiveHistoryListState,
                historyGridState = effectiveHistoryGridState,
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
            if (isCompactChrome) {
                val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
                val collapseAfter = with(LocalDensity.current) { 24.dp.roundToPx() }
                val showCompactBar by remember(selectedTab, effectiveListState, collapseAfter) {
                    derivedStateOf {
                        selectedTab != DashboardTab.HOME ||
                            effectiveListState.lastScrolledBackward ||
                            (effectiveListState.firstVisibleItemIndex == 0 &&
                                effectiveListState.firstVisibleItemScrollOffset < collapseAfter)
                    }
                }
                AnimatedVisibility(
                    visible = showCompactBar && personalExpandedGrid == null,
                    modifier = Modifier.align(Alignment.TopStart),
                    enter = slideInVertically(tween(200)) { -it } + fadeIn(tween(160)),
                    exit = slideOutVertically(tween(160)) { -it } + fadeOut(tween(140)),
                ) {
                    DashboardCompactTopBar(
                        accountLabel = accountLabel,
                        accountAvatarUrl = accountAvatarUrl,
                        onAccountClick = {
                            saveTopBarFocus(TOPBAR_IDX_ACCOUNT)
                            onAccountClick()
                        },
                        onSettingsClick = {
                            saveTopBarFocus(TOPBAR_IDX_SETTINGS)
                            onSettingsClick()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MobileTopBarScrimBrush)
                            .horizontalDisplayCutoutPadding()
                            .padding(
                                start = dimens.pageMarginHorizontal,
                                end = dimens.pageMarginHorizontal,
                                top = compactTopSafe,
                                bottom = 16.dp,
                            ),
                    )
                }
                if (personalExpandedGrid == null) {
                    DashboardMobileBottomBar(
                        selectedTab = selectedTab,
                        onTabSelected = { tab ->
                            onReturnFocusConsumed?.invoke()
                            onTabSelected(tab)
                        },
                        onSearchClick = {
                            saveTopBarFocus(TOPBAR_IDX_SEARCH)
                            onSearchClick()
                        },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            } else {
                val showTopBar by remember(selectedTab, effectiveListState) {
                    derivedStateOf {
                        shouldShowDashboardTopBar(
                            selectedTab = selectedTab,
                            firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                            firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                            topBarFocused = topBarFocused,
                        )
                    }
                }
                val topBarCanFocus by remember(selectedTab, effectiveListState, hasModal) {
                    derivedStateOf {
                        !hasModal && canDashboardTopBarAcceptFocus(
                            selectedTab = selectedTab,
                            firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                            firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                            topBarFocused = topBarFocused,
                            requestingTopBarFocus = requestingTopBarFocus,
                        )
                    }
                }
                val topBarAlphaState = animateFloatAsState(
                    targetValue = if (showTopBar && personalExpandedGrid == null) 1f else 0f,
                    animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
                    label = "dashboardTopBarAlpha",
                )
                val topBarTranslationYState = animateFloatAsState(
                    targetValue = if (showTopBar && personalExpandedGrid == null) 0f else -110f,
                    animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                    label = "dashboardTopBarTranslateY",
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .height(96.dp)
                        .graphicsLayer {
                            alpha = topBarAlphaState.value
                            translationY = topBarTranslationYState.value
                        }
                        .background(TopBarScrimBrush),
                )
                DashboardTopBar(
                    selectedTab = selectedTab,
                    onTabSelected = { tab ->
                        onReturnFocusConsumed?.invoke()
                        onTabSelected(tab)
                    },
                    onSearchClick = {
                        saveTopBarFocus(TOPBAR_IDX_SEARCH)
                        onSearchClick()
                    },
                    onSettingsClick = {
                        saveTopBarFocus(TOPBAR_IDX_SETTINGS)
                        onSettingsClick()
                    },
                    onAccountClick = {
                        saveTopBarFocus(TOPBAR_IDX_ACCOUNT)
                        onAccountClick()
                    },
                    accountLabel = accountLabel,
                    accountAvatarUrl = accountAvatarUrl,
                    canFocus = topBarCanFocus,
                    itemFocusRequesters = topBarRequesters,
                    onItemFocused = { lastTopBarIndex = it },
                    onFocusChanged = { topBarFocused = it },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(horizontal = dimens.pageMarginHorizontal, vertical = 18.dp)
                        .graphicsLayer {
                            alpha = topBarAlphaState.value
                            translationY = topBarTranslationYState.value
                        },
                )
            }
        }

        // 行末「全部」全屏多列网格浮层（返回键关闭并回到原标签页）。
        val expanded = personalExpandedGrid
        var localExpandedReturnKey by remember(expanded) { mutableStateOf<String?>(null) }
        if (expanded != null) {
            val gridBlocked = personalActionTarget != null || hasExternalOverlay
            val effectiveExpandedReturnKey = personalExpandedReturnCardKey ?: localExpandedReturnKey
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties {
                        enter = { if (gridBlocked) FocusRequester.Cancel else FocusRequester.Default }
                    }
                    .focusGroup(),
            ) {
                PersonalExpandedGridOverlay(
                    target = expanded,
                    cards = personalExpandedGridCards,
                    cardAppearance = cardAppearance,
                    onItemClick = { card -> (onPersonalExpandedItemClick ?: onPersonalClick).invoke(card) },
                    onItemMoreClick = { card ->
                        localExpandedReturnKey = card.key
                        personalActionTarget = card to expanded.feed
                    },
                    onBodyCardFocused = { url -> if (!url.isNullOrBlank()) focusedBodyImageUrlFlow.value = url },
                    onBack = onClosePersonalExpandedGrid,
                    gridState = effectiveExpandedGridState,
                    focusBlocked = gridBlocked,
                    returnFocusCardKey = if (gridBlocked) null else effectiveExpandedReturnKey,
                    onReturnFocusConsumed = {
                        localExpandedReturnKey = null
                        onPersonalExpandedReturnFocusConsumed?.invoke()
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // 历史/收藏卡片长按（TV）或 ⋮（手机）操作面板（覆盖于主列表或全屏网格之上）。
        val actionPair = personalActionTarget
        if (actionPair != null) {
            PersonalCardActionSheet(
                card = actionPair.first,
                feed = actionPair.second,
                onDismiss = { personalActionTarget = null },
                onPlay = onPersonalPlay,
                onOpenDetails = onPersonalClick,
                onRemove = { card ->
                    if (actionPair.second == PersonalFeed.RESUME) {
                        onRemovePersonalResume(card)
                    } else {
                        onRemovePersonalFavorite(card)
                    }
                },
            )
        }

        // 首页当前服「继续观看」长按右侧面板（手机竖屏切换为底部弹窗）。
        val homeResumeTarget = homeResumeMenuTarget
        if (homeResumeTarget != null) {
            val menuTitle = homeResumeTarget.seriesName?.takeIf { it.isNotBlank() } ?: homeResumeTarget.name
            if (uiProfile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(
                    visible = true,
                    onDismiss = { homeResumeMenuTarget = null },
                    title = menuTitle,
                ) {
                    ResumeDeleteActionRow(
                        autoFocus = false,
                        onRemove = {
                            homeResumeMenuTarget = null
                            onRemoveResume(homeResumeTarget)
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(
                            if (!uiProfile.isTv) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { homeResumeMenuTarget = null },
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    ResumeActionSidePanel(
                        title = menuTitle,
                        onRemove = {
                            homeResumeMenuTarget = null
                            onRemoveResume(homeResumeTarget)
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }
    }
}

@Immutable
internal data class DashboardCardAppearance(
    val showWatchIndicators: Boolean,
    val showRatings: Boolean,
    val cardGlowEnabled: Boolean,
    val cardBorderBreathingEnabled: Boolean,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardContent(
    items: List<LibraryItem>,
    heroItems: List<LibraryItem>,
    heroMetadata: AggregatedMetadata?,
    heroTrailerUrl: String?,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroTrailerAuthHost: String? = null,
    heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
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
    onHomeResumeLongPress: (LibraryItem) -> Unit = {},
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
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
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
    LaunchedEffect(heroFocused) {
        onHeroFocusStateChanged(heroFocused)
        if (heroFocused) {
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
    val isCompactChrome = resolveDashboardNavChrome(uiProfile) == ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
    var localInitialHeroLanded by remember(tab, hideHomeRecommendations) { mutableStateOf(false) }
    val initialHeroLanded = initialHeroLandedExternal ?: localInitialHeroLanded
    LaunchedEffect(tab, showHero, hideHomeRecommendations, isCompactChrome, hasModal) {
        if (isCompactChrome || hasModal) return@LaunchedEffect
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
    if (waitingForHero || (items.isEmpty() && homeCharts.isEmpty() && libraryViews.isEmpty() && resumeItems.isEmpty())) {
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
            heroTrailerAuthHost = heroTrailerAuthHost,
            heroTrailerAuthHeaders = heroTrailerAuthHeaders,
            showHero = showHero,
            heroIndex = heroIndex,
            heroVisible = heroVisible,
            resumeItems = resumeItems,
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
