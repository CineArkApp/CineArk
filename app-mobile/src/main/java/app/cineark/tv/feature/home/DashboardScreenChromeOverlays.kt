package app.cineark.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.theme.ArkPivotScrollAnimationSpec
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PERSONAL_FAVORITES_TYPE_ORDER
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalExpandedGridTarget
import app.cineark.tv.feature.state.PersonalFavoriteTypeRow
import app.cineark.tv.feature.state.PersonalFavoritesServerSection
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import app.cineark.tv.feature.state.PersonalHistoryShelf
import app.cineark.tv.feature.state.orderFavoriteDashboardTypes
import app.cineark.tv.feature.state.typeGroupLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

internal fun buildFallbackPersonalHistoryShelf(
    resumeItems: List<LibraryItem>,
    loading: Boolean,
): PersonalHistoryShelf {
    val unfinished = resumeItems.filter { item ->
        if (item.userDataPlayed) return@filter false
        val run = item.runTicks ?: 0L
        val pos = item.playbackPositionTicks ?: 0L
        run <= 0L || pos < run
    }
    val cards = unfinished.map { PersonalCard(FallbackSingleServer, it) }
    return PersonalHistoryShelf(
        servers = listOf(FallbackSingleServer),
        sections = if (cards.isEmpty()) emptyList() else listOf(PersonalHistoryServerSection(FallbackSingleServer, cards)),
        loading = loading,
        isMultiServer = false,
    )
}

internal fun buildFallbackPersonalFavoritesShelf(
    items: List<LibraryItem>,
    loading: Boolean,
): PersonalFavoritesShelf {
    val groups = groupFavoriteDashboardItems(items)
    val rows = orderFavoriteDashboardTypes(groups, PERSONAL_FAVORITES_TYPE_ORDER).mapNotNull { type ->
        val list = groups[type].orEmpty()
        if (list.isEmpty()) null else PersonalFavoriteTypeRow(
            type = type,
            title = typeGroupLabel(type),
            cards = list.map { PersonalCard(FallbackSingleServer, it) },
        )
    }
    return PersonalFavoritesShelf(
        servers = listOf(FallbackSingleServer),
        sections = if (rows.isEmpty()) emptyList() else listOf(PersonalFavoritesServerSection(FallbackSingleServer, rows)),
        loading = loading,
        isMultiServer = false,
    )
}

internal suspend fun retryTopBarReturnFocus(
    maxAttempts: Int = 16,
    delayMs: Long = 28L,
    onRequestFocus: () -> Unit,
    isTopBarFocused: () -> Boolean,
    onFocused: () -> Unit,
    onSetRequesting: (Boolean) -> Unit,
): Int {
    var attempts = 0
    onSetRequesting(true)
    try {
        for (attempt in 0 until maxAttempts) {
            attempts = attempt + 1
            awaitComposeFrameOrYield()
            runCatching { onRequestFocus() }
            awaitComposeFrameOrYield()
            if (isTopBarFocused()) {
                onFocused()
                break
            }
            delay(delayMs)
        }
    } finally {
        onSetRequesting(false)
    }
    return attempts
}

@Composable
internal fun DashboardTopBarReturnFocusEffect(
    returnFocus: DashboardReturnFocus?,
    selectedTab: DashboardTab,
    isCompactChrome: Boolean,
    hasModal: Boolean,
    effectiveListState: LazyListState,
    topBarRequesters: List<FocusRequester>,
    topBarFocused: Boolean,
    onSetRequestingTopBarFocus: (Boolean) -> Unit,
    onSetLastTopBarIndex: (Int) -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
) {
    val latestTopBarFocused by rememberUpdatedState(topBarFocused)
    val latestOnSetRequestingTopBarFocus by rememberUpdatedState(onSetRequestingTopBarFocus)
    val latestOnSetLastTopBarIndex by rememberUpdatedState(onSetLastTopBarIndex)
    val latestOnReturnFocusConsumed by rememberUpdatedState(onReturnFocusConsumed)
    LaunchedEffect(returnFocus, selectedTab, isCompactChrome, hasModal) {
        if (hasModal) return@LaunchedEffect
        if (returnFocus?.sectionKey != DASHBOARD_RETURN_TOPBAR_SECTION) return@LaunchedEffect
        if (isCompactChrome) {
            latestOnReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        val idx = returnFocus.itemKey.toIntOrNull()?.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
            ?: returnFocus.fallbackIndex.coerceIn(0, TOPBAR_ITEM_COUNT - 1)
        if (selectedTab == DashboardTab.HOME &&
            (effectiveListState.firstVisibleItemIndex > 0 || effectiveListState.firstVisibleItemScrollOffset > 0)
        ) {
            effectiveListState.scrollToItem(0, 0)
        }
        retryTopBarReturnFocus(
            onRequestFocus = { topBarRequesters[idx].requestFocus() },
            isTopBarFocused = { latestTopBarFocused },
            onFocused = { latestOnSetLastTopBarIndex(idx) },
            onSetRequesting = { latestOnSetRequestingTopBarFocus(it) },
        )
        latestOnReturnFocusConsumed?.invoke()
    }
}

internal suspend fun scrollAndFocusDashboardTopBar(
    selectedTab: DashboardTab,
    effectiveListState: LazyListState,
    targetRequester: FocusRequester,
    isTopBarFocused: () -> Boolean,
    onSetRequestingTopBarFocus: (Boolean) -> Unit,
) {
    onSetRequestingTopBarFocus(true)
    try {
        if (selectedTab == DashboardTab.HOME) {
            if (effectiveListState.firstVisibleItemIndex == 0 && effectiveListState.firstVisibleItemScrollOffset > 0) {
                effectiveListState.animateScrollBy(-effectiveListState.firstVisibleItemScrollOffset.toFloat(), ArkPivotScrollAnimationSpec)
            } else if (effectiveListState.firstVisibleItemIndex > 0) {
                effectiveListState.scrollToItem(0, 0)
            }
        }
        for (attempt in 0 until 8) {
            yield()
            runCatching { targetRequester.requestFocus() }
            yield()
            if (isTopBarFocused()) break
            delay(16)
        }
    } finally {
        onSetRequestingTopBarFocus(false)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun DashboardScreenOverlays(
    uiProfile: ArkUiProfile,
    personalExpandedGrid: PersonalExpandedGridTarget?,
    personalExpandedGridCards: List<PersonalCard>,
    effectiveExpandedGridState: LazyGridState,
    personalExpandedReturnCardKey: String?,
    hasExternalOverlay: Boolean,
    cardAppearance: DashboardCardAppearance,
    personalActionTarget: Pair<PersonalCard, PersonalFeed>?,
    homeResumeMenuTarget: LibraryItem?,
    onPersonalExpandedItemClick: ((PersonalCard) -> Unit)?,
    onPersonalClick: (PersonalCard) -> Unit,
    onPersonalPlay: (PersonalCard) -> Unit,
    onRemovePersonalResume: (PersonalCard) -> Unit,
    onRemovePersonalFavorite: (PersonalCard) -> Unit,
    onRemoveResume: (LibraryItem) -> Unit,
    onSetPersonalActionTarget: (Pair<PersonalCard, PersonalFeed>?) -> Unit,
    onSetHomeResumeMenuTarget: (LibraryItem?) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onClosePersonalExpandedGrid: () -> Unit,
    onPersonalExpandedReturnFocusConsumed: (() -> Unit)?,
) {
    // 行末「全部」全屏多列网格浮层（返回键关闭并回到原标签页）。
    var localExpandedReturnKey by remember(personalExpandedGrid) { mutableStateOf<String?>(null) }
    if (personalExpandedGrid != null) {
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
                target = personalExpandedGrid,
                cards = personalExpandedGridCards,
                cardAppearance = cardAppearance,
                onItemClick = { card -> (onPersonalExpandedItemClick ?: onPersonalClick).invoke(card) },
                onItemMoreClick = { card ->
                    localExpandedReturnKey = card.key
                    onSetPersonalActionTarget(card to personalExpandedGrid.feed)
                },
                onBodyCardFocused = onBodyCardFocused,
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
    if (personalActionTarget != null) {
        PersonalCardActionSheet(
            card = personalActionTarget.first,
            feed = personalActionTarget.second,
            onDismiss = { onSetPersonalActionTarget(null) },
            onPlay = onPersonalPlay,
            onOpenDetails = onPersonalClick,
            onRemove = { card ->
                if (personalActionTarget.second == PersonalFeed.RESUME) {
                    onRemovePersonalResume(card)
                } else {
                    onRemovePersonalFavorite(card)
                }
            },
        )
    }

    // 首页当前服「继续观看」长按右侧面板（手机竖屏切换为底部弹窗）。
    if (homeResumeMenuTarget != null) {
        val menuTitle = homeResumeMenuTarget.seriesName?.takeIf { it.isNotBlank() } ?: homeResumeMenuTarget.name
        if (uiProfile.useBottomSheetForPanels) {
            ArkAdaptiveSheet(
                visible = true,
                onDismiss = { onSetHomeResumeMenuTarget(null) },
                title = menuTitle,
            ) {
                ResumeDeleteActionRow(
                    autoFocus = false,
                    onRemove = {
                        onSetHomeResumeMenuTarget(null)
                        onRemoveResume(homeResumeMenuTarget)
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
                                onClick = { onSetHomeResumeMenuTarget(null) },
                            )
                        } else Modifier,
                    ),
            ) {
                ResumeActionSidePanel(
                    title = menuTitle,
                    onRemove = {
                        onSetHomeResumeMenuTarget(null)
                        onRemoveResume(homeResumeMenuTarget)
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}
