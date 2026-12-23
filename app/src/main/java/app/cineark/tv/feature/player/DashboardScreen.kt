package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartLayoutPolicy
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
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
    onHeroFocusChanged: (LibraryItem) -> Unit = {},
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
        for (attempt in 0 until 12) {
            yield()
            val ok = runCatching { topBarRequesters[idx].requestFocus() }.isSuccess
            if (ok) {
                lastTopBarIndex = idx
                break
            }
            delay(35)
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
            selectedTab != DashboardTab.HOME ||
                (effectiveListState.firstVisibleItemIndex == 0 && effectiveListState.firstVisibleItemScrollOffset < 120) ||
                topBarFocused
        }
    }
    val topBarCanFocus by remember(selectedTab, effectiveListState) {
        derivedStateOf {
            selectedTab != DashboardTab.HOME || effectiveListState.firstVisibleItemIndex == 0 || topBarFocused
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
            if (selectedTab == DashboardTab.HOME) {
                if (effectiveListState.firstVisibleItemIndex == 0 && effectiveListState.firstVisibleItemScrollOffset > 0) {
                    effectiveListState.animateScrollBy(-effectiveListState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
                } else if (effectiveListState.firstVisibleItemIndex > 0) {
                    effectiveListState.scrollToItem(0, 0)
                }
            }
            runCatching { topBarRequesters[lastTopBarIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)].requestFocus() }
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
            onHeroFocusChanged = onHeroFocusChanged,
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
                    }
                    .focusProperties { canFocus = topBarCanFocus },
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
    onHeroFocusChanged: (LibraryItem) -> Unit,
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
        val favScope = rememberCoroutineScope()
        var favNavJob by remember { mutableStateOf<Job?>(null) }
        var pendingFavSectionIdx by remember { mutableStateOf<Int?>(null) }
        if (items.isEmpty()) {
            LaunchedEffect(returnFocus, loading) {
                if (!loading && returnFocus != null) {
                    onNavigateUpToTopBar()
                    onReturnFocusConsumed?.invoke()
                }
            }
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "暂无收藏",
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
            }
            return
        }
        val favGroups = remember(items) { items.groupBy { it.type } }
        val favTypes = remember(favGroups) {
            FAVORITES_TYPE_ORDER.filter { favGroups.containsKey(it) } +
                favGroups.keys.filterNot { it in FAVORITES_TYPE_ORDER }
        }
        val favSectionEntries = remember(favTypes, favGroups) {
            favTypes.mapIndexed { colIdx, type ->
                DashboardSectionEntry(
                    sectionKey = "fav_${type.name}",
                    columnIndex = colIdx,
                    itemKeys = (favGroups[type] ?: emptyList()).map { it.id },
                )
            }
        }
        val navigateToFavSection: (Int) -> Unit = { targetIdx ->
            favSectionEntries.getOrNull(targetIdx)?.let { target ->
                favNavJob?.cancel()
                val hState = rowListState(target.sectionKey)
                val req = if (targetIdx == 0) contentFocusRequester else sectionEntryRequester(target.sectionKey)
                val rowVisNow = favoritesListState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
                if (rowVisNow && hState.layoutInfo.visibleItemsInfo.isNotEmpty() && runCatching { req.requestFocus() }.isSuccess) {
                    pendingFavSectionIdx = null
                    return@let
                }
                pendingFavSectionIdx = targetIdx
                val job = favScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        focusDashboardLazySection(
                            verticalListState = favoritesListState,
                            horizontalListState = hState,
                            targetColumnIndex = target.columnIndex,
                            targetRequester = req,
                        )
                    } finally {
                        if (favNavJob === coroutineContext[Job]) pendingFavSectionIdx = null
                    }
                }
                favNavJob = job
                job.start()
            }
        }
        val resolvedFavReturn = remember(activeReturnFocus, favSectionEntries) {
            activeReturnFocus?.let { resolveDashboardReturnTarget(it, favSectionEntries) }
        }
        LaunchedEffect(returnFocus, tab, loading, favSectionEntries.size) {
            val pending = returnFocus ?: return@LaunchedEffect
            if (tab != DashboardTab.FAVORITES) return@LaunchedEffect
            val target = resolveDashboardReturnTarget(pending, favSectionEntries)
            if (target == null) {
                if (!loading) {
                    activeReturnFocus = null
                    onReturnFocusConsumed?.invoke()
                }
                return@LaunchedEffect
            }
            val focusedOk = restoreDashboardSectionReturnFocus(
                verticalListState = favoritesListState,
                horizontalListState = rowListState(target.sectionKey),
                target = target,
                returnCardFocusRequester = returnCardFocusRequester,
            )
            if (!focusedOk) {
                runCatching { contentFocusRequester.requestFocus() }
            }
            activeReturnFocus = null
            onReturnFocusConsumed?.invoke()
        }
        val favPivotSpec = rememberArkPivotBringIntoViewSpec(110.dp)
        val favCompactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
        val favNavBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalBringIntoViewSpec provides favPivotSpec) {
            LazyColumn(
                state = favoritesListState,
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = if (isCompactChrome) favCompactTopSafe + 56.dp else 104.dp,
                    bottom = if (isCompactChrome) 104.dp + favNavBarBottom else 56.dp,
                ),
            ) {
                itemsIndexed(favTypes, key = { _, it -> it.name }) { entryPos, type ->
                    val isFirst = entryPos == 0
                    val sectionKey = "fav_${type.name}"
                    val favRowMod = Modifier.dashboardSectionVerticalNav(
                        entryPos = entryPos,
                        totalCount = favSectionEntries.size,
                        effectivePosition = {
                            if (favNavJob?.isActive == true) pendingFavSectionIdx ?: entryPos else entryPos
                        },
                        onNavigateToSection = navigateToFavSection,
                        onNavigateUpToTopBar = onNavigateUpToTopBar,
                    )
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        FavoritesPosterRow(
                            modifier = favRowMod,
                            listState = rowListState(sectionKey),
                            firstCardFocusRequester = if (isFirst) contentFocusRequester else sectionEntryRequester(sectionKey),
                            returnFocusTargetIndex = resolvedFavReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            title = if (type == ItemType.EPISODE) "收藏的剧" else typeGroupLabel(type),
                            items = favGroups[type] ?: emptyList(),
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onItemClick = { idx, item ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, item.id, idx))
                                onItemClick(item)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
        }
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
    // 首页第一屏全屏仅展示每日推荐 Hero；向下按方向键再平滑切入第二屏首行内容。
    val groups = remember(items, librarySections.isEmpty()) {
        if (librarySections.isEmpty()) items.groupBy { it.type } else emptyMap()
    }
    val orderedTypes = remember(groups) {
        DASHBOARD_TYPE_ORDER.filter { groups.containsKey(it) } +
            groups.keys.filterNot { it in DASHBOARD_TYPE_ORDER }
    }
    val firstSectionKey = when {
        resumeItems.isNotEmpty() -> "resume"
        libraryViews.isNotEmpty() -> "views"
        homeCharts.isNotEmpty() -> "chart_${homeCharts.first().key}"
        librarySections.isNotEmpty() -> "sec_${librarySections.first().view.id}"
        orderedTypes.isNotEmpty() -> "type_${orderedTypes.first().name}"
        else -> null
    }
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
                val targetIdx = heroIndex.coerceIn(0, (heroItems.size - 1).coerceAtLeast(0))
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
        showHero, heroItems, resumeItems, libraryViews, homeCharts, librarySections, orderedTypes, groups,
    ) {
        buildList {
            var colIdx = 0
            if (showHero) {
                add(DashboardSectionEntry(DASHBOARD_RETURN_HERO_SECTION, colIdx++, heroItems.map { it.id }))
            }
            if (resumeItems.isNotEmpty()) {
                add(DashboardSectionEntry("resume", colIdx++, resumeItems.map { it.id }))
            }
            if (libraryViews.isNotEmpty()) {
                add(DashboardSectionEntry("views", colIdx++, libraryViews.map { it.id }))
            }
            homeCharts.forEach { chart ->
                add(DashboardSectionEntry("chart_${chart.key}", colIdx++, chart.works.map { it.id }))
            }
            if (librarySections.isNotEmpty()) {
                librarySections.forEach { sec ->
                    add(
                        DashboardSectionEntry(
                            sectionKey = "sec_${sec.view.id}",
                            columnIndex = colIdx++,
                            itemKeys = sec.items.map { it.id },
                            hasViewAllTail = true,
                        ),
                    )
                }
            } else if (orderedTypes.isNotEmpty()) {
                orderedTypes.forEach { type ->
                    add(
                        DashboardSectionEntry(
                            sectionKey = "type_${type.name}",
                            columnIndex = colIdx++,
                            itemKeys = (groups[type] ?: emptyList()).map { it.id },
                            hasViewAllTail = true,
                        ),
                    )
                }
            }
        }
    }
    val homeSectionIndexMap = remember(homeSectionEntries) {
        buildMap(homeSectionEntries.size) {
            homeSectionEntries.forEachIndexed { idx, entry -> put(entry.sectionKey, idx) }
        }
    }
    val navigateToHomeSection: (Int) -> Unit = { targetIdx ->
        val target = homeSectionEntries.getOrNull(targetIdx)
        if (target != null) {
            if (target.sectionKey == DASHBOARD_RETURN_HERO_SECTION) {
                navigateUpToHero()
            } else {
                verticalNavJob?.cancel()
                heroFocusedSync.value = false
                heroFocused = false
                val hState = rowListState(target.sectionKey)
                val req = if (!showHero && targetIdx == 0) {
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
        return if (!showHero && entryPos == 0) {
            sectionEntryRequesters[sectionKey] = contentFocusRequester
            contentFocusRequester
        } else {
            sectionEntryRequester(sectionKey)
        }
    }
    fun bodyRowNavModifier(sectionKey: String, topPadding: Boolean = false): Modifier {
        val entryPos = homeSectionIndexMap[sectionKey] ?: -1
        val base = if (topPadding && showHero && sectionKey == firstSectionKey) {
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
    LaunchedEffect(returnFocus, tab, loading, homeSectionEntries.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (tab != DashboardTab.HOME) return@LaunchedEffect
        if (homeSectionEntries.isEmpty()) {
            if (!loading) {
                activeReturnFocus = null
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val target = resolveDashboardReturnTarget(pending, homeSectionEntries)
        if (target == null) {
            activeReturnFocus = null
            onReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        if (target.isHero) {
            if (heroIndex != target.itemIndex) {
                setHeroIndex(target.itemIndex)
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
            localInitialHeroLanded = true
            onInitialHeroLanded?.invoke()
        } else if (!focusedOk) {
            val fallbackReq = if (!target.isHero && hasBodyRows) firstRowRequester else contentFocusRequester
            runCatching { fallbackReq.requestFocus() }
        }
        activeReturnFocus = null
        onReturnFocusConsumed?.invoke()
    }
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalPivotSpec) {
        LazyColumn(
            state = listState,
            modifier = modifier,
            // 底部留白改为末尾 Spacer 项，避免 contentPadding(bottom) 缩小 fillParentMaxHeight 导致第一屏露底。
            contentPadding = PaddingValues(
                top = if (showHero) 0.dp else if (isCompactChrome) compactTopSafe + 56.dp else 92.dp,
                bottom = 0.dp,
            ),
        ) {
            if (showHero) {
                item(key = "hero") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (isCompactChrome && !uiProfile.isLandscape) Modifier.height(448.dp) else Modifier.fillParentMaxHeight(),
                            )
                            .onFocusChanged {
                                val has = it.hasFocus
                                heroFocusedSync.value = has
                                heroFocused = has
                            },
                    ) {
                        DashboardHero(
                            items = heroItems,
                            heroMetadata = heroMetadata,
                            heroTrailerUrl = heroTrailerUrl,
                            heroMetadataFlow = heroMetadataFlow,
                            heroTrailerUrlFlow = heroTrailerUrlFlow,
                            heroVisible = heroVisible,
                            modifier = Modifier.fillMaxSize(),
                            heroIndex = heroIndex,
                            stripListState = heroStripListState,
                            onHeroSelected = { idx ->
                                if (heroIndex != idx) {
                                    setHeroIndex(idx)
                                    heroItems.getOrNull(idx)?.let(onHeroFocusChanged)
                                }
                            },
                            onHeroItemClick = { idx, item ->
                                setHeroIndex(idx)
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(DASHBOARD_RETURN_HERO_SECTION, item.id, idx))
                                onItemClick(item)
                            },
                            firstCardFocusRequester = contentFocusRequester,
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.isHero }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            onNavigateUpToTopBar = onNavigateUpToTopBar,
                            hasBodyRows = hasBodyRows,
                            onNavigateDownFromHero = navigateDownFromHero,
                            showCardRatings = showCardRatings,
                            ratingSources = ratingSources,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            unpinLeftFocus = unpinLeftFocus,
                        )
                    }
                }
            }
            // 第 1 栏目「继续观看」：16:9 卡 + 底缘进度条（由 /Items/Resume 拉取，有续播才显示）。
            if (resumeItems.isNotEmpty()) {
                item(key = "resume") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardResumeRow(
                            modifier = bodyRowNavModifier("resume", topPadding = true),
                            listState = rowListState("resume"),
                            firstCardFocusRequester = bodyRowFocusRequester("resume"),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == "resume" }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            items = resumeItems,
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onItemClick = { idx, item ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus("resume", item.id, idx))
                                onItemClick(item)
                            },
                            onItemLongPress = onResumeLongPress,
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            // 第 2 栏目「媒体库」：2:1 宽卡 392×196px（由 /Users/{uid}/Views 拉取，聚焦行展开库名）。
            if (libraryViews.isNotEmpty()) {
                item(key = "views") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                        DashboardLibrariesRow(
                            modifier = bodyRowNavModifier("views", topPadding = true),
                            listState = rowListState("views"),
                            firstCardFocusRequester = bodyRowFocusRequester("views"),
                            returnFocusTargetIndex = resolvedHomeReturn?.takeIf { it.sectionKey == "views" }?.itemIndex,
                            returnCardFocusRequester = returnCardFocusRequester,
                            views = libraryViews,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onViewClick = { idx, view ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus("views", view.id, idx))
                                onLibraryViewClick(view)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            // 公共外部榜单聚合行（TMDB / 豆瓣热门与高分榜单）。
            if (homeCharts.isNotEmpty()) {
                items(homeCharts, key = { "chart_${it.key}" }) { chart ->
                    val sectionKey = "chart_${chart.key}"
                    val effectiveIsLandscape = HomeChartLayoutPolicy.resolveIsLandscape(
                        chartKey = chart.key,
                        sourceIsLandscape = chart.isLandscape,
                        raw = homeChartLayouts,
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
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onWorkClick = { idx, work ->
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, work.id, idx))
                                onChartWorkClick(work)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            }
            if (librarySections.isNotEmpty()) {
                itemsIndexed(librarySections, key = { _, sec -> "sec_${sec.view.id}" }) { _, sec ->
                    val sectionKey = "sec_${sec.view.id}"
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
                            isPortrait = !landscapePoster,
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                            onItemClick = onSecItemClick,
                            onViewAll = onSecViewAll,
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
            } else if (orderedTypes.isNotEmpty()) {
                items(orderedTypes, key = { "type_${it.name}" }) { type ->
                    val label = typeGroupLabel(type)
                    val sectionKey = "type_${type.name}"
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
                            showCardWatchIndicators = showCardWatchIndicators,
                            showCardRatings = showCardRatings,
                            cardGlowEnabled = cardGlowEnabled,
                            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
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
            item(key = "bottom_spacer") {
                Spacer(Modifier.height(if (isCompactChrome) 104.dp + navBarBottom else 72.dp))
            }
        }
    }
}
