package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/**
 * Dashboard 首屏。
 *
 * 顶栏导航结构（CineArk 三翼布局）：
 *   左翼：CineArk 品牌徽标 + 琥珀细线 + 服务器身份卡（含在线微点）
 *   中翼：悬浮磨砂 Ark Dock（「推荐」「媒体库」「收藏」）
 *   右翼：搜索胶囊 + 设置方圆钮 + 实时等宽 TV 时钟
 * 内容区：全宽 Hero 焦点轮播 + 继续观看 / 媒体库 / 分类海报行；
 * 卡片聚焦使用琥珀金外框 + 缩放 + 主色环境光晕。
 */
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
    accountLabel: String? = null,
    accountAvatarUrl: String? = null,
    loading: Boolean = false,
    error: String? = null,
    resumeItems: List<LibraryItem> = emptyList(),
    listState: androidx.compose.foundation.lazy.LazyListState? = null,
    favoritesListState: androidx.compose.foundation.lazy.LazyListState? = null,
    rowListStates: MutableMap<String, androidx.compose.foundation.lazy.LazyListState>? = null,
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // 全屏 Hero + 滚动栏目；悬浮顶栏覆盖在 Hero 之上，下滚后自动淡出，聚焦/回到顶部即恢复。
    val contentFocusRequester = remember { FocusRequester() }
    val topBarRequesters = remember { List(TOPBAR_ITEM_COUNT) { FocusRequester() } }
    var lastTopBarIndex by remember {
        mutableIntStateOf(
            when (selectedTab) {
                DashboardTab.LIBRARY -> TOPBAR_IDX_LIBRARY
                DashboardTab.FAVORITES -> TOPBAR_IDX_FAVORITES
                DashboardTab.HOME -> TOPBAR_IDX_HOME
            },
        )
    }
    val uiProfile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val navChrome = resolveDashboardNavChrome(uiProfile)
    val isCompactChrome = navChrome == ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
    val scope = rememberCoroutineScope()
    val contentItems = remember(selectedTab, items, librarySections) {
        dashboardItems(selectedTab, items, librarySections)
    }
    val hasFocusableContent = when (selectedTab) {
        DashboardTab.LIBRARY -> libraryViews.isNotEmpty()
        DashboardTab.FAVORITES -> contentItems.isNotEmpty()
        DashboardTab.HOME -> contentItems.isNotEmpty() || homeCharts.isNotEmpty() || libraryViews.isNotEmpty() || resumeItems.isNotEmpty()
    }
    var topBarFocused by remember { mutableStateOf(false) }
    var requestingTopBarFocus by remember { mutableStateOf(false) }
    var heroFocused by remember { mutableStateOf(false) }
    var returnToHeroSignal by remember { mutableIntStateOf(0) }
    val focusedBodyImageUrlFlow = remember { MutableStateFlow<String?>(null) }
    var resumeMenuTarget by remember { mutableStateOf<LibraryItem?>(null) }
    ArkBackHandler(enabled = resumeMenuTarget != null) { resumeMenuTarget = null }
    val internalListState = rememberLazyListState()
    val effectiveListState = listState ?: internalListState
    val internalFavListState = rememberLazyListState()
    val effectiveFavListState = favoritesListState ?: internalFavListState
    val internalRowListStates = remember { mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>() }
    val effectiveRowListStates = rowListStates ?: internalRowListStates
    val effectiveHeroItems = if (selectedTab == DashboardTab.HOME && heroItems.isNotEmpty()) heroItems else contentItems
    val showHero = selectedTab == DashboardTab.HOME && !hideHomeRecommendations && effectiveHeroItems.isNotEmpty()
    LaunchedEffect(returnFocus, selectedTab) {
        if (returnFocus?.sectionKey != DASHBOARD_RETURN_TOPBAR_SECTION) return@LaunchedEffect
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
                val ok = runCatching { topBarRequesters[idx].requestFocus() }.isSuccess
                if (ok) {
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
    ArkBackHandler(enabled = resumeMenuTarget == null && shouldBackToHero) {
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
    val topBarCanFocus by remember(selectedTab, effectiveListState) {
        derivedStateOf {
            canDashboardTopBarAcceptFocus(
                selectedTab = selectedTab,
                firstVisibleItemIndex = effectiveListState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = effectiveListState.firstVisibleItemScrollOffset,
                topBarFocused = topBarFocused,
                requestingTopBarFocus = requestingTopBarFocus,
            )
        }
    }
    val topBarAlphaState = animateFloatAsState(
        targetValue = if (showTopBar) 1f else 0f,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "dashboardTopBarAlpha",
    )
    val topBarTranslationYState = animateFloatAsState(
        targetValue = if (showTopBar) 0f else -110f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "dashboardTopBarTranslateY",
    )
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
                    if (runCatching { topBarRequesters[targetIdx].requestFocus() }.isSuccess) break
                    delay(16)
                }
            } finally {
                requestingTopBarFocus = false
            }
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(DashboardBg)
            .arkVerticalKeyThrottle(repeatIntervalMs = 225L, enabled = { resumeMenuTarget == null })
            // TV 遥控器 DOWN：从顶栏任意按钮强制下移到内容区（多帧重试，确保离开顶栏不失焦）。
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown &&
                    topBarFocused && resumeMenuTarget == null && hasFocusableContent
                ) {
                    scope.launch {
                        if (showHero && selectedTab == DashboardTab.HOME) {
                            val stripState = effectiveRowListStates.getOrPut(DASHBOARD_RETURN_HERO_SECTION) {
                                androidx.compose.foundation.lazy.LazyListState()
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
        // 第二屏及以下动态流体环境光晕背景（独立组件，零重组影响内容区）。
        DashboardAmbientBackdrop(
            focusedImageUrlFlow = focusedBodyImageUrlFlow,
            visible = showAmbientBackdrop,
            modifier = Modifier.fillMaxSize(),
        )
        // 顶层滚动容器：LazyColumn 按需渲染媒体库/公共榜单/分类横栏，Hero 从 y=0 全屏铺底（或按设置隐藏）。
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
            showCardWatchIndicators = showCardWatchIndicators,
            showCardRatings = showCardRatings,
            ratingSources = ratingSources,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            unpinLeftFocus = unpinLeftFocus,
            onLibraryViewClick = onLibraryViewClick,
            onResumeLongPress = { resumeMenuTarget = it },
            onNavigateUpToTopBar = returnToTopBar,
            loading = loading,
            error = error,
            resumeItems = resumeItems,
            contentFocusRequester = contentFocusRequester,
            listState = effectiveListState,
            favoritesListState = effectiveFavListState,
            rowListStates = effectiveRowListStates,
            externalHeroIndex = externalHeroIndex,
            onHeroIndexChange = onHeroIndexChange,
            initialHeroLandedExternal = initialHeroLandedExternal,
            onInitialHeroLanded = onInitialHeroLanded,
            returnFocus = returnFocus?.takeUnless { it.sectionKey == DASHBOARD_RETURN_TOPBAR_SECTION },
            onSaveReturnFocus = onSaveReturnFocus,
            onReturnFocusConsumed = onReturnFocusConsumed,
            modifier = Modifier.fillMaxSize(),
        )
        // 顶部柔和暗角渐隐遮罩：保证亮色雪山等剧照上的无框文字、底条与实时时钟清晰锐利。
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .height(if (isCompactChrome) 88.dp else 96.dp)
                .graphicsLayer {
                    alpha = topBarAlphaState.value
                    translationY = topBarTranslationYState.value
                }
                .background(if (isCompactChrome) MobileTopBarScrimBrush else TopBarScrimBrush),
        )
        val saveTopBarFocus: (Int) -> Unit = { idx ->
            onSaveReturnFocus?.invoke(
                DashboardReturnFocus(DASHBOARD_RETURN_TOPBAR_SECTION, idx.toString(), idx),
            )
        }
        if (isCompactChrome) {
            val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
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
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .horizontalDisplayCutoutPadding()
                    .padding(
                        start = dimens.pageMarginHorizontal,
                        end = dimens.pageMarginHorizontal,
                        top = compactTopSafe,
                        bottom = 8.dp,
                    ),
            )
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
        } else {
            // 悬浮顶栏始终挂载在树内（仅通过透明度/位移平滑收起），确保从 Hero 按上键可随时回到原按钮。
            DashboardTopBar(
                selectedTab = selectedTab,
                librarySelected = selectedTab == DashboardTab.LIBRARY,
                onTabSelected = { tab ->
                    onReturnFocusConsumed?.invoke()
                    onTabSelected(tab)
                },
                onLibraryClick = {
                    onReturnFocusConsumed?.invoke()
                    onTabSelected(DashboardTab.LIBRARY)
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
        // 「继续观看」卡片长按右侧面板（手机竖屏切换为底部弹窗，删除该继续播放条目）。
        val target = resumeMenuTarget
        if (target != null) {
            if (uiProfile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(
                    visible = true,
                    onDismiss = { resumeMenuTarget = null },
                    title = target.seriesName?.takeIf { it.isNotBlank() } ?: target.name,
                ) {
                    ResumeDeleteActionRow(
                        autoFocus = false,
                        onRemove = {
                            resumeMenuTarget = null
                            onRemoveResume(target)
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
                                    onClick = { resumeMenuTarget = null },
                                )
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    ResumeActionSidePanel(
                        item = target,
                        onRemove = {
                            resumeMenuTarget = null
                            onRemoveResume(target)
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

/** 内容区：hero 大图 + 按 ItemType 分组的横版海报行 + 底部紫药丸；空列表显示占位。 */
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
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onLibraryViewClick: (MediaLibraryView) -> Unit = {},
    onResumeLongPress: (LibraryItem) -> Unit = {},
    onNavigateUpToTopBar: () -> Unit = {},
    loading: Boolean = false,
    error: String? = null,
    resumeItems: List<LibraryItem> = emptyList(),
    contentFocusRequester: FocusRequester,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    favoritesListState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    rowListStates: MutableMap<String, androidx.compose.foundation.lazy.LazyListState> = remember { mutableMapOf() },
    externalHeroIndex: Int? = null,
    onHeroIndexChange: ((Int) -> Unit)? = null,
    initialHeroLandedExternal: Boolean? = null,
    onInitialHeroLanded: (() -> Unit)? = null,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    fun rowListState(key: String): androidx.compose.foundation.lazy.LazyListState =
        rowListStates.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }
    val returnCardFocusRequester = remember { FocusRequester() }
    var activeReturnFocus by remember(tab) { mutableStateOf(returnFocus) }
    if (returnFocus != null && returnFocus != activeReturnFocus) {
        activeReturnFocus = returnFocus
    }
    // Hero 精选选择（左右切换焦点立即更新 Backdrop/元信息，并防抖自动播发宣传片）。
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
    // 冷启动首次拿到每日推荐 Hero 时强制锚定 (0, 0) 并聚焦当前激活缩略图。
    // 从详情页返回时若已着陆过（initialHeroLandedExternal == true），跳过回顶以保留原浏览位置！
    var localInitialHeroLanded by remember(tab, hideHomeRecommendations) { mutableStateOf(false) }
    val initialHeroLanded = initialHeroLandedExternal ?: localInitialHeroLanded
    LaunchedEffect(tab, showHero, hideHomeRecommendations) {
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
    // 返回键二段式回顶：从第二屏 / 收藏 / 顶栏按第 1 次返回平滑回到第一屏每日推荐并聚焦当前激活卡。
    val heroReturnProfile = LocalArkUiProfile.current
    LaunchedEffect(returnToHeroSignal) {
        if (returnToHeroSignal > 0 && tab == DashboardTab.HOME) {
            listState.animateScrollToItem(0, 0)
            if (!heroReturnProfile.isTv) return@LaunchedEffect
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
    val uiProfile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactChrome = resolveDashboardNavChrome(uiProfile) == ArkDashboardNavChrome.COMPACT_TOP_AND_BOTTOM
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
    val cardAppearance = DashboardCardAppearance(
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
    )
    // 媒体库标签：直连 Emby/Jellyfin 服务器返回的全部媒体库目录（/Users/{uid}/Views）。
    if (tab == DashboardTab.LIBRARY) {
        DashboardLibraryDirectoriesGrid(
            views = libraryViews,
            loading = loading,
            error = error,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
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
    // 收藏标签：无 Hero、无筛选胶囊，直接按类型分 2:3 竖版海报书架。
    if (tab == DashboardTab.FAVORITES) {
        DashboardFavoritesList(
            items = items,
            loading = loading,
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
            onItemClick = onItemClick,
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
        onResumeLongPress = onResumeLongPress,
        onBodyCardFocused = onBodyCardFocused,
        onNavigateUpToTopBar = onNavigateUpToTopBar,
        modifier = modifier,
    )
}
