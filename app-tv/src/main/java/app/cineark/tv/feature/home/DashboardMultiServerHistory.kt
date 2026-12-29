package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MultiServerHistoryContent(
    sections: List<PersonalHistoryServerSection>,
    loading: Boolean,
    isCompactChrome: Boolean,
    topPadding: Dp,
    bottomPadding: Dp,
    horizontalPivotSpec: BringIntoViewSpec,
    historyListState: LazyListState,
    rowListState: (String) -> LazyListState,
    contentFocusRequester: FocusRequester,
    sectionEntryRequester: (String) -> FocusRequester,
    returnCardFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    activeReturnFocus: DashboardReturnFocus?,
    cardAppearance: DashboardCardAppearance,
    onClearActiveReturnFocus: () -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onRetryServer: (String) -> Unit,
    onOpenExpandedGrid: (server: MediaServer, feed: PersonalFeed, itemType: ItemType?, title: String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val dimens = LocalArkDimens.current
    val rowLimit = if (isCompactChrome) PERSONAL_HISTORY_MOBILE_ROW_LIMIT else PERSONAL_HISTORY_TV_ROW_LIMIT
    var navJob by remember { mutableStateOf<Job?>(null) }
    var pendingIdx by remember { mutableStateOf<Int?>(null) }

    val sectionEntries = remember(sections, rowLimit) {
        sections.mapIndexed { index, sec ->
            val key = "history_srv_${sec.server.id}"
            val visibleCards = if (sec.isError) emptyList() else sec.cards.take(rowLimit)
            DashboardSectionEntry(
                sectionKey = key,
                columnIndex = index,
                itemKeys = visibleCards.map { it.key },
                hasViewAllTail = !sec.isError && sec.cards.size > rowLimit,
            )
        }
    }

    val navigateToSection: (Int) -> Unit = navigate@{ targetIdx ->
        val target = sectionEntries.getOrNull(targetIdx) ?: return@navigate
        val sec = sections.getOrNull(targetIdx) ?: return@navigate
        navJob?.cancel()
        val hState = if (sec.isError) null else rowListState(target.sectionKey)
        val req = if (targetIdx == 0) contentFocusRequester else sectionEntryRequester(target.sectionKey)
        val rowVisNow = historyListState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
        val hReady = hState == null || hState.layoutInfo.visibleItemsInfo.isNotEmpty()
        if (rowVisNow && hReady && runCatching { req.requestFocus() }.isSuccess) {
            pendingIdx = null
            return@navigate
        }
        pendingIdx = targetIdx
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                focusPersonalVerticalSection(historyListState, hState, target.columnIndex, req)
            } finally {
                if (navJob === coroutineContext[Job]) pendingIdx = null
            }
        }
        navJob = job
        job.start()
    }

    var listFocused by remember { mutableStateOf(false) }
    var focusedCardTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val latestListFocused by rememberUpdatedState(listFocused)
    val latestFocusedCardTarget by rememberUpdatedState(focusedCardTarget)
    val resolvedReturn = remember(activeReturnFocus, sectionEntries) {
        activeReturnFocus?.let { resolveDashboardReturnTarget(it, sectionEntries) }
    }
    LaunchedEffect(returnFocus, loading, sectionEntries) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (loading && sectionEntries.none { pending.itemKey in it.itemKeys || it.sectionKey == pending.sectionKey }) {
            return@LaunchedEffect
        }
        val target = resolveDashboardReturnTarget(pending, sectionEntries)
        if (target == null) {
            if (!loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val desiredItemKey = resolveDashboardReturnItemKey(target, sectionEntries)
        val focusedOk = restoreDashboardSectionReturnFocus(
            verticalListState = historyListState,
            horizontalListState = rowListState(target.sectionKey),
            target = target,
            returnCardFocusRequester = returnCardFocusRequester,
            isTargetFocused = {
                latestListFocused &&
                    (desiredItemKey == null || latestFocusedCardTarget == (target.sectionKey to desiredItemKey))
            },
        )
        if (!focusedOk) {
            onClearActiveReturnFocus()
            runCatching { contentFocusRequester.requestFocus() }
        }
        onReturnFocusConsumed?.invoke()
    }

    // 卡片上方有分割线(16.8dp) + 服务器标题(30dp) + 行顶留白(24dp) ≈ 70.8dp，枢轴需高于该值以防切行时标题被顶部裁切。
    val pivotSpec = rememberArkPivotBringIntoViewSpec(80.dp)
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
        LazyColumn(
            state = historyListState,
            modifier = modifier.fillMaxSize().padding(top = topPadding).onFocusChanged {
                listFocused = it.hasFocus
                if (!it.hasFocus) focusedCardTarget = null
            },
            contentPadding = PaddingValues(bottom = bottomPadding),
        ) {
            itemsIndexed(sections, key = { _, sec -> "history_srv_${sec.server.id}" }) { idx, sec ->
                val sectionKey = "history_srv_${sec.server.id}"
                val serverName = personalServerDisplayName(sec.server, sec.cards)
                val entryReq = if (idx == 0) contentFocusRequester else sectionEntryRequester(sectionKey)
                val rowNavMod = Modifier.dashboardSectionVerticalNav(
                    entryPos = idx,
                    totalCount = sectionEntries.size,
                    effectivePosition = {
                        if (navJob?.isActive == true) pendingIdx ?: idx else idx
                    },
                    onNavigateToSection = navigateToSection,
                    onNavigateUpToTopBar = onNavigateUpToTopBar,
                )
                val hasOverflow = !sec.isError && sec.cards.size > rowLimit
                val visibleCards = remember(sec.cards, rowLimit) { sec.cards.take(rowLimit) }
                Column(modifier = rowNavMod.fillMaxWidth()) {
                    PersonalServerHeaderRow(
                        serverName = serverName,
                        showDivider = idx > 0,
                        isCompactChrome = isCompactChrome,
                        isError = sec.isError,
                        errorMessage = sec.errorMessage,
                        retrying = sec.retrying,
                        retryFocusRequester = if (sec.isError) entryReq else null,
                        onRetry = { onRetryServer(sec.server.id) },
                        showMobileViewAll = isCompactChrome && hasOverflow,
                        onViewAll = {
                            onSaveReturnFocus?.invoke(
                                DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, visibleCards.size),
                            )
                            onOpenExpandedGrid(sec.server, PersonalFeed.RESUME, null, "$serverName · 继续观看")
                        },
                    )
                    if (!sec.isError) {
                        val hState = rowListState(sectionKey)
                        val returnTargetIdx = resolvedReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex
                        val entryFocusIdxState = remember(hState, visibleCards.size) {
                            derivedStateOf {
                                hState.firstVisibleItemIndex.coerceIn(0, (visibleCards.size - 1).coerceAtLeast(0))
                            }
                        }
                        var rowFocused by remember { mutableStateOf(false) }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                            LazyRow(
                                state = hState,
                                horizontalArrangement = Arrangement.spacedBy(dimens.landscapeSpacing),
                                contentPadding = PaddingValues(
                                    start = dimens.pageMarginHorizontal,
                                    end = dimens.pageMarginHorizontal,
                                    top = if (isCompactChrome) 6.dp else dimens.rowTopPadding,
                                    bottom = if (isCompactChrome) 8.dp else dimens.rowBottomPadding,
                                ),
                                modifier = Modifier
                                    .arkHorizontalKeyThrottle()
                                    .onFocusChanged { rowFocused = it.hasFocus },
                            ) {
                                itemsIndexed(visibleCards, key = { _, card -> card.key }) { cardIdx, card ->
                                    val cardEntryReq = if (cardIdx == entryFocusIdxState.value) entryReq else null
                                    val cardReturnReq = if (cardIdx == returnTargetIdx) returnCardFocusRequester else null
                                    val isFirst = cardIdx == 0
                                    val isLast = !hasOverflow && cardIdx == visibleCards.lastIndex
                                    var itemFocused by remember { mutableStateOf(false) }
                                    Box(
                                        modifier = Modifier
                                            .zIndex(if (itemFocused) 1f else 0f)
                                            .onFocusChanged {
                                                val nowFocused = it.hasFocus
                                                itemFocused = nowFocused
                                                val pair = sectionKey to card.key
                                                if (nowFocused) focusedCardTarget = pair
                                                else if (focusedCardTarget == pair) focusedCardTarget = null
                                            }
                                            .arkHorizontalRowBoundaryTrap(isFirst = isFirst, isLast = isLast),
                                    ) {
                                        PersonalResumeCard(
                                            card = card,
                                            cardWidth = dimens.landscapeCardWidth,
                                            rowFocused = rowFocused,
                                            cardAppearance = cardAppearance,
                                            cardFocusRequester = cardEntryReq,
                                            secondaryFocusRequester = cardReturnReq,
                                            onClick = {
                                                onSaveReturnFocus?.invoke(
                                                    DashboardReturnFocus(sectionKey, card.key, cardIdx),
                                                )
                                                onItemClick(card)
                                            },
                                            onMoreClick = {
                                                onSaveReturnFocus?.invoke(
                                                    DashboardReturnFocus(sectionKey, card.key, cardIdx),
                                                )
                                                onItemMoreClick(card)
                                            },
                                            onCardFocused = onBodyCardFocused,
                                        )
                                    }
                                }
                                if (hasOverflow) {
                                    item(key = "history_all_${sec.server.id}") {
                                        val tailReturnReq = if (returnTargetIdx == visibleCards.size) {
                                            returnCardFocusRequester
                                        } else null
                                        var tailFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .zIndex(if (tailFocused) 1f else 0f)
                                                .onFocusChanged {
                                                    val nowFocused = it.hasFocus
                                                    tailFocused = nowFocused
                                                    val pair = sectionKey to DASHBOARD_RETURN_VIEW_ALL_KEY
                                                    if (nowFocused) focusedCardTarget = pair
                                                    else if (focusedCardTarget == pair) focusedCardTarget = null
                                                }
                                                .arkHorizontalRowBoundaryTrap(isFirst = visibleCards.isEmpty(), isLast = true),
                                        ) {
                                            PersonalViewAllCard(
                                                label = "查看全部 ›",
                                                countLabel = "共 ${sec.cards.size} 项",
                                                isPortrait = false,
                                                rowFocused = rowFocused,
                                                cardGlowEnabled = cardAppearance.cardGlowEnabled,
                                                cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                                                cardFocusRequester = tailReturnReq,
                                                onClick = {
                                                    onSaveReturnFocus?.invoke(
                                                        DashboardReturnFocus(
                                                            sectionKey,
                                                            DASHBOARD_RETURN_VIEW_ALL_KEY,
                                                            visibleCards.size,
                                                        ),
                                                    )
                                                    onOpenExpandedGrid(
                                                        sec.server,
                                                        PersonalFeed.RESUME,
                                                        null,
                                                        "$serverName · 继续观看",
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
