package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkWindowSize
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.OverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.arkVerticalEdgeFade
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalExpandedGridTarget

/**
 * 行末「全部」全屏多列网格（同时支持收藏 2:3 海报网格与历史 16:9 续播网格；返回键平滑退出）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonalExpandedGridOverlay(
    target: PersonalExpandedGridTarget,
    cards: List<PersonalCard>,
    cardAppearance: DashboardCardAppearance,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    focusBlocked: Boolean = false,
    returnCardFocus: TrackedFocusRequester = rememberTrackedFocusRequester(),
    overlayReturnGate: OverlayReturnFocusGate? = null,
    returnFocusCardKey: String? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
) {
    ArkBackHandler(enabled = true, onBack = onBack)
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = false
    val topSafe = 24.dp
    val isPortrait = target.feed == PersonalFeed.FAVORITES && target.itemType != ItemType.EPISODE
    val cols = if (isPortrait) 5 else 4
    val backFocus = remember { FocusRequester() }
    val firstCardFocus = remember { FocusRequester() }
    var gridFocused by remember { mutableStateOf(false) }
    var focusedCardKey by remember { mutableStateOf<String?>(null) }
    var lastFocusedCardIdx by remember(target) { androidx.compose.runtime.mutableIntStateOf(0) }
    val latestGridFocused by rememberUpdatedState(gridFocused)
    val latestFocusedCardKey by rememberUpdatedState(focusedCardKey)
    var gridFocusSettled by remember(target) { mutableStateOf(false) }
    var activeReturnKey by remember(target) { mutableStateOf(returnFocusCardKey) }
    var returnConsumedLocal by remember(target) { mutableStateOf(false) }
    LaunchedEffect(returnFocusCardKey) {
        if (returnFocusCardKey != null) {
            activeReturnKey = returnFocusCardKey
            returnConsumedLocal = false
            gridFocusSettled = false
        }
    }
    val effectiveActiveReturnKey = returnFocusCardKey ?: activeReturnKey
    val returnTargetIdx = remember(cards, effectiveActiveReturnKey, lastFocusedCardIdx) {
        if (effectiveActiveReturnKey.isNullOrBlank() || cards.isEmpty()) {
            -1
        } else {
            cards.indexOfFirst { it.key == effectiveActiveReturnKey }
                .takeIf { it >= 0 }
                ?: lastFocusedCardIdx.coerceIn(0, cards.lastIndex)
        }
    }
    val needsReturnFocus = !effectiveActiveReturnKey.isNullOrBlank() && !returnConsumedLocal
    val awaitingGridFocus = profile.isTv && !focusBlocked && cards.isNotEmpty() && (!gridFocusSettled || needsReturnFocus)
    var lastFocusedCardKeyStable by remember(target) { mutableStateOf<String?>(null) }
    LaunchedEffect(focusedCardKey) {
        if (focusedCardKey != null) lastFocusedCardKeyStable = focusedCardKey
    }
    // 异步操作（如「标为已看 / 取消收藏」晚于弹窗关闭才移除卡片）卸载获焦卡片时自动就近补焦，空列表回退返回键。
    val cardKeySnapshot = remember(cards) { cards.map { it.key } }
    LaunchedEffect(cardKeySnapshot, focusBlocked) {
        if (!profile.isTv || focusBlocked || !gridFocusSettled || needsReturnFocus) return@LaunchedEffect
        val prevKey = lastFocusedCardKeyStable ?: return@LaunchedEffect
        if (prevKey in cardKeySnapshot) return@LaunchedEffect
        lastFocusedCardKeyStable = null
        awaitComposeFrameOrYield()
        if (latestGridFocused) return@LaunchedEffect
        if (cards.isEmpty()) {
            runCatching { backFocus.requestFocus() }
        } else {
            val fallbackIdx = lastFocusedCardIdx.coerceIn(0, cards.lastIndex)
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == fallbackIdx }) {
                gridState.scrollToItem(fallbackIdx)
                awaitComposeFrameOrYield()
            }
            for (attempt in 0 until 8) {
                val ok = if (returnCardFocus.isAttached) {
                    runCatching { returnCardFocus.requester.requestFocus() }.isSuccess
                } else {
                    if (gridState.firstVisibleItemIndex > 0) {
                        gridState.scrollToItem(0)
                        awaitComposeFrameOrYield()
                    }
                    runCatching { firstCardFocus.requestFocus() }.isSuccess
                }
                awaitComposeFrameOrYield()
                if (ok && latestGridFocused) break
                if (attempt >= 3) delay(16)
            }
            if (!latestGridFocused) runCatching { backFocus.requestFocus() }
        }
    }

    LaunchedEffect(target, cards.size, profile.isTv, returnTargetIdx, needsReturnFocus, focusBlocked) {
        if (focusBlocked) return@LaunchedEffect
        val returnEpoch = overlayReturnGate?.currentEpoch() ?: 0
        try {
            if (!profile.isTv) {
                gridFocusSettled = true
                if (needsReturnFocus) {
                    returnConsumedLocal = true
                    onReturnFocusConsumed?.invoke()
                }
                return@LaunchedEffect
            }
            if (gridFocusSettled && !needsReturnFocus) return@LaunchedEffect
            val restoreIdx = if (needsReturnFocus && returnTargetIdx >= 0) returnTargetIdx else -1
            val desiredKey = if (restoreIdx >= 0) cards[restoreIdx].key else null
            if (desiredKey != null && latestGridFocused && latestFocusedCardKey == desiredKey) {
                gridFocusSettled = true
                returnConsumedLocal = true
                onReturnFocusConsumed?.invoke()
                return@LaunchedEffect
            }
            awaitComposeFrameOrYield()
            var landed = false
            for (attempt in 0 until 36) {
                if (restoreIdx >= 0) {
                    if (gridState.layoutInfo.visibleItemsInfo.none { it.index == restoreIdx }) {
                        gridState.scrollToItem(restoreIdx)
                        awaitComposeFrameOrYield()
                        continue
                    }
                    if (attempt == 3 || attempt == 10) {
                        gridState.scrollToItem(restoreIdx)
                        awaitComposeFrameOrYield()
                    }
                    val requested = runCatching { returnCardFocus.requester.requestFocus() }.isSuccess
                    awaitComposeFrameOrYield()
                    if (requested && latestGridFocused && latestFocusedCardKey == desiredKey) {
                        awaitComposeFrameOrYield()
                        if (latestGridFocused && latestFocusedCardKey == desiredKey) {
                            landed = true
                            break
                        }
                    }
                } else if (cards.isNotEmpty()) {
                    overlayReturnGate?.disarmReturn(returnEpoch)
                    val requested = runCatching { firstCardFocus.requestFocus() }.isSuccess
                    awaitComposeFrameOrYield()
                    if (requested && latestGridFocused) {
                        awaitComposeFrameOrYield()
                        if (latestGridFocused) {
                            landed = true
                            break
                        }
                    }
                } else {
                    gridFocusSettled = true
                    overlayReturnGate?.disarmReturn(returnEpoch)
                    awaitComposeFrameOrYield()
                    if (runCatching { backFocus.requestFocus() }.isSuccess) {
                        landed = true
                        break
                    }
                }
                if (attempt >= 12) delay(16)
            }
            gridFocusSettled = true
            if (needsReturnFocus) {
                returnConsumedLocal = true
                onReturnFocusConsumed?.invoke()
            }
            if (!landed && !latestGridFocused) {
                overlayReturnGate?.disarmReturn(returnEpoch)
                awaitComposeFrameOrYield()
                runCatching { backFocus.requestFocus() }
            }
        } finally {
            overlayReturnGate?.disarmReturn(returnEpoch)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DashboardBg)
            .pointerInput(Unit) { detectTapGestures { } }
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = topSafe,
                    bottom = if (isCompactMobile) 12.dp else 18.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PersonalGridBackButton(
                onClick = onBack,
                focusRequester = backFocus,
                canFocus = !awaitingGridFocus,
                onDown = if (cards.isNotEmpty()) {
                    { runCatching { firstCardFocus.requestFocus() } }
                } else null,
            )
            Text(
                text = target.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = if (isCompactMobile) 19.sp else 23.sp,
                ),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        if (cards.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (isPortrait) "暂无收藏" else "暂无观看历史",
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
            }
            return@Column
        }

        val gridTopPadding = if (isCompactMobile) 6.dp else 14.dp
        val gridPivotSpec = rememberArkPivotBringIntoViewSpec(gridTopPadding)
        val focusableIndices = remember(cards.size) { (0 until cards.size).toSet() }
        val visibleEntryIdxState = remember(gridState, focusableIndices) {
            derivedStateOf {
                val slots = gridState.layoutInfo.visibleItemsInfo.map { info ->
                    HubVisibleGridSlot(
                        flatIndex = info.index,
                        offsetX = info.offset.x,
                        offsetY = info.offset.y,
                        height = info.size.height,
                    )
                }
                resolveHubVisibleEntryFlatIndex(slots, focusableIndices) ?: 0
            }
        }
        val lastRowStart = remember(cards.size, cols) { ((cards.size - 1) / cols) * cols }
        val gridContent: @Composable () -> Unit = {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = gridTopPadding,
                    bottom = if (isCompactMobile) 32.dp else if (isPortrait) 44.dp else 36.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(
                    if (isPortrait) dimens.portraitSpacing else dimens.landscapeSpacing,
                ),
                verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 14.dp else 22.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .arkVerticalEdgeFade(
                        topFadeHeight = 16.dp,
                        bottomFadeHeight = 28.dp,
                        showTopFade = gridState.canScrollBackward,
                        showBottomFade = gridState.canScrollForward,
                    )
                    .onFocusChanged {
                        gridFocused = it.hasFocus
                        if (!it.hasFocus) focusedCardKey = null
                    },
            ) {
                gridItemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
                    val isFirstInRow = idx % cols == 0
                    val isLastInRow = idx % cols == cols - 1 || idx == cards.lastIndex
                    val isTopRow = idx < cols
                    val isBottomRow = idx >= lastRowStart
                    val isEntryTarget = visibleEntryIdxState.value == idx
                    val edgeNavMod = if (isTopRow || isBottomRow) {
                        Modifier.onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                isTopRow && ev.key == Key.DirectionUp -> {
                                    runCatching { backFocus.requestFocus() }
                                    true
                                }
                                isBottomRow && ev.key == Key.DirectionDown -> true
                                else -> false
                            }
                        }
                    } else Modifier
                    val cardModifier = Modifier
                        .fillMaxWidth()
                        .then(if (idx == returnTargetIdx) Modifier.trackFocusAttachment(returnCardFocus.attachment) else Modifier)
                        .onFocusChanged {
                            val nowFocused = it.isFocused || it.hasFocus
                            if (nowFocused) {
                                focusedCardKey = card.key
                                lastFocusedCardIdx = idx
                            } else if (focusedCardKey == card.key) {
                                focusedCardKey = null
                            }
                        }
                        .arkHorizontalRowBoundaryTrap(isFirst = isFirstInRow, isLast = isLastInRow)
                    if (isPortrait) {
                        PersonalFavoritePosterCard(
                            card = card,
                            cardWidth = null,
                            rowFocused = gridFocused,
                            cardAppearance = cardAppearance,
                            cardFocusRequester = if (isEntryTarget) firstCardFocus else null,
                            secondaryFocusRequester = if (idx == returnTargetIdx) returnCardFocus.requester else null,
                            focusModifier = edgeNavMod,
                            onClick = { onItemClick(card) },
                            onMoreClick = { onItemMoreClick(card) },
                            onCardFocused = onBodyCardFocused,
                            modifier = cardModifier,
                        )
                    } else {
                        PersonalResumeCard(
                            card = card,
                            cardWidth = null,
                            rowFocused = gridFocused,
                            cardAppearance = cardAppearance,
                            cardFocusRequester = if (isEntryTarget) firstCardFocus else null,
                            secondaryFocusRequester = if (idx == returnTargetIdx) returnCardFocus.requester else null,
                            focusModifier = edgeNavMod,
                            onClick = { onItemClick(card) },
                            onMoreClick = { onItemMoreClick(card) },
                            onCardFocused = onBodyCardFocused,
                            modifier = cardModifier,
                        )
                    }
                }
            }
        }
        if (profile.usePivotScroll) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) { gridContent() }
        } else {
            gridContent()
        }
    }
}

@Composable
internal fun PersonalGridBackButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    canFocus: Boolean = true,
    onDown: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(40.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties { this.canFocus = canFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight -> true
                    Key.DirectionDown -> {
                        onDown?.invoke()
                        true
                    }
                    else -> false
                }
            }
            .clip(CircleShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill, CircleShape)
            .border(if (focused) 2.dp else 1.dp, if (focused) CineArkGoldLight else CineArkGlassBorder, CircleShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            tint = if (focused) CineArkGoldLight else ArkTextPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}
