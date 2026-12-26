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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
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
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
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
    gridState: LazyGridState = rememberLazyGridState(),
    focusBlocked: Boolean = false,
    returnFocusCardKey: String? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    ArkBackHandler(enabled = true, onBack = onBack)
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val topSafe = if (isCompactMobile) rememberCompactTopSafePadding(extra = 10.dp) else 24.dp
    val isPortrait = target.feed == PersonalFeed.FAVORITES
    val cols = if (isPortrait) {
        when {
            profile.isTv -> 5
            profile.isCompact -> 3
            profile.windowSize == ArkWindowSize.MEDIUM -> 4
            else -> 6
        }
    } else {
        when {
            profile.isTv -> 4
            profile.isCompact -> 2
            profile.windowSize == ArkWindowSize.MEDIUM -> 3
            else -> 4
        }
    }
    val backFocus = remember { FocusRequester() }
    val firstCardFocus = remember { FocusRequester() }
    val returnCardFocus = remember { FocusRequester() }
    var gridFocused by remember { mutableStateOf(false) }
    val returnTargetIdx = remember(cards, returnFocusCardKey) {
        if (returnFocusCardKey.isNullOrBlank()) -1 else cards.indexOfFirst { it.key == returnFocusCardKey }
    }

    LaunchedEffect(target, cards.isEmpty(), profile.isTv, returnFocusCardKey, focusBlocked) {
        if (focusBlocked) return@LaunchedEffect
        if (!profile.isTv) {
            if (returnFocusCardKey != null) onReturnFocusConsumed?.invoke()
            return@LaunchedEffect
        }
        val restoreIdx = if (returnTargetIdx >= 0) returnTargetIdx else -1
        for (attempt in 0 until 10) {
            yield()
            if (restoreIdx >= 0) {
                if (gridState.layoutInfo.visibleItemsInfo.none { it.index == restoreIdx }) {
                    gridState.scrollToItem(restoreIdx)
                    delay(16)
                    continue
                }
                if (runCatching { returnCardFocus.requestFocus() }.isSuccess) break
            } else {
                val req = if (cards.isNotEmpty()) firstCardFocus else backFocus
                if (runCatching { req.requestFocus() }.isSuccess) break
            }
            delay(24)
        }
        if (returnFocusCardKey != null) onReturnFocusConsumed?.invoke()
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

        val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
        val lastRowStart = remember(cards.size, cols) { ((cards.size - 1) / cols) * cols }
        val gridContent: @Composable () -> Unit = {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(
                    start = dimens.pageMarginHorizontal,
                    end = dimens.pageMarginHorizontal,
                    top = if (isCompactMobile) 6.dp else 14.dp,
                    bottom = if (isCompactMobile) 32.dp else 56.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(
                    if (isPortrait) dimens.portraitSpacing else dimens.landscapeSpacing,
                ),
                verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 14.dp else 22.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { gridFocused = it.hasFocus },
            ) {
                gridItemsIndexed(cards, key = { _, card -> card.key }) { idx, card ->
                    val isFirstInRow = idx % cols == 0
                    val isLastInRow = idx % cols == cols - 1 || idx == cards.lastIndex
                    val isTopRow = idx < cols
                    val isBottomRow = idx >= lastRowStart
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
                        .arkHorizontalRowBoundaryTrap(isFirst = isFirstInRow, isLast = isLastInRow)
                    if (isPortrait) {
                        PersonalFavoritePosterCard(
                            card = card,
                            cardWidth = null,
                            rowFocused = gridFocused,
                            cardAppearance = cardAppearance,
                            cardFocusRequester = if (idx == 0) firstCardFocus else null,
                            secondaryFocusRequester = if (idx == returnTargetIdx) returnCardFocus else null,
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
                            cardFocusRequester = if (idx == 0) firstCardFocus else null,
                            secondaryFocusRequester = if (idx == returnTargetIdx) returnCardFocus else null,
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
    onDown: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(40.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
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
            .border(1.dp, if (focused) CineArkGoldLight else CineArkGlassBorder, CircleShape)
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}
