package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.data.home.formatChartSourceLabel
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.TvCinemaFocusGlassBrush
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.DashboardLibraryTileBrush
import app.cineark.tv.core.ui.theme.ResumePillShape

/**
 * 首页 TMDB / 豆瓣公共影视榜单横栏（今日热门电影 / 热门国产剧 / 高分电影等）：
 * - 横版行（TMDB）：16:9 196×110dp
 * - 竖版行（豆瓣 / 海报兜底）：2:3 124×186dp
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardChartRow(
    chart: HomeChartRow,
    onWorkClick: (Int, ChartWork) -> Unit,
    modifier: Modifier = Modifier,
    onCardFocused: (String?) -> Unit = {},
    effectiveIsLandscape: Boolean = chart.isLandscape,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    onItemFocusChanged: ((String, Boolean) -> Unit)? = null,
) {
    val dimens = LocalArkDimens.current
    val cardWidth = if (effectiveIsLandscape) dimens.landscapeCardWidth else dimens.portraitCardWidth
    val cardSpacing = if (effectiveIsLandscape) dimens.landscapeSpacing else dimens.portraitSpacing
    val aspectRatio = if (effectiveIsLandscape) 16f / 9f else 2f / 3f
    ArkMediaBookshelfRow(
        title = chart.title,
        items = chart.works,
        itemKey = { it.id },
        modifier = modifier,
        sourceLabel = formatChartSourceLabel(chart),
        spacing = cardSpacing,
        rowTopPadding = if (effectiveIsLandscape) dimens.rowTopPadding else dimens.portraitRowTopPadding,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, work, rowFocused, entryReq, returnReq ->
        val imgUrl = if (effectiveIsLandscape) {
            work.backdropUrl ?: work.posterUrl
        } else {
            work.posterUrl ?: work.backdropUrl
        }
        ArkMediaCard(
            title = work.title,
            subtitle = work.year?.toString(),
            imageUrl = imgUrl,
            aspectRatio = aspectRatio,
            cardWidth = cardWidth,
            optimizeMaxWidth = if (effectiveIsLandscape) {
                ArkCardMetrics.LandscapeImageMaxWidth
            } else {
                ArkCardMetrics.PortraitImageMaxWidth
            },
            enablePortraitInLandscapeFallback = effectiveIsLandscape,
            initialPortraitInLandscape = effectiveIsLandscape && work.backdropUrl.isNullOrBlank(),
            rating = work.rating,
            showWatchIndicators = false,
            showRatings = showCardRatings,
            showBottomVignette = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onWorkClick(idx, work) },
            modifier = if (onItemFocusChanged != null) {
                Modifier.onFocusChanged { onItemFocusChanged(work.id, it.isFocused || it.hasFocus) }
            } else Modifier,
        )
    }
}

/**
 * 统一首页媒体库分类横栏（同时支持 16:9 横版与 2:3 竖版，并附带尾部「查看全部」卡）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardLibraryBookshelfRow(
    title: String,
    items: List<LibraryItem>,
    isPortrait: Boolean,
    onItemClick: (Int, LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
    onViewAll: () -> Unit = {},
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    onItemFocusChanged: ((String, Boolean) -> Unit)? = null,
) {
    val dimens = LocalArkDimens.current
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val cardSpacing = if (isPortrait) dimens.portraitSpacing else dimens.landscapeSpacing
    val aspectRatio = if (isPortrait) 2f / 3f else 16f / 9f
    val maxWidth = if (isPortrait) {
        ArkCardMetrics.PortraitImageMaxWidth
    } else {
        ArkCardMetrics.LandscapeImageMaxWidth
    }
    ArkMediaBookshelfRow(
        title = title,
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = cardSpacing,
        rowTopPadding = if (isPortrait) dimens.portraitRowTopPadding else dimens.rowTopPadding,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
        trailingItemKey = if (isPortrait) "view_all_portrait_$title" else "view_all_$title",
        trailingItem = { rowFocused, returnReq ->
            DashboardViewAllCard(
                categoryName = title,
                isPortrait = isPortrait,
                rowFocused = rowFocused,
                cardGlowEnabled = cardGlowEnabled,
                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                cardFocusRequester = returnReq,
                onFocusStateChanged = onItemFocusChanged?.let { cb ->
                    { focused -> cb(DASHBOARD_RETURN_VIEW_ALL_KEY, focused) }
                },
                onClick = onViewAll,
            )
        },
    ) { idx, item, rowFocused, entryReq, returnReq ->
        ArkMediaCard(
            title = item.cardTitleText(),
            subtitle = item.cardSubtitleText(),
            imageUrl = if (isPortrait) (item.imageTag ?: item.backdropUrl) else (item.backdropUrl ?: item.imageTag),
            aspectRatio = aspectRatio,
            cardWidth = cardWidth,
            placeholderText = item.name.take(1),
            optimizeMaxWidth = maxWidth,
            played = item.userDataPlayed,
            unplayedCount = item.unplayedItemCount,
            rating = item.communityRating,
            showWatchIndicators = showCardWatchIndicators,
            showRatings = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onItemClick(idx, item) },
            modifier = if (onItemFocusChanged != null) {
                Modifier.onFocusChanged { onItemFocusChanged(item.id, it.isFocused || it.hasFocus) }
            } else Modifier,
        )
    }
}

/** 分类横栏末尾「查看全部」跳转卡（圆形暗底箭头 + 加粗「查看全部」+ 灰字分类名，底部保留等高占位）。 */
@Composable
internal fun DashboardViewAllCard(
    categoryName: String,
    isPortrait: Boolean,
    modifier: Modifier = Modifier,
    rowFocused: Boolean = false,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    cardFocusRequester: FocusRequester? = null,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val dimens = LocalArkDimens.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val ratio = if (isPortrait) 2f / 3f else 16f / 9f
    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .then(if (cardFocusRequester != null) Modifier.focusRequester(cardFocusRequester) else Modifier)
                .onFocusChanged {
                    val nowFocused = it.isFocused || it.hasFocus
                    focused = nowFocused
                    onFocusStateChanged?.invoke(nowFocused)
                }
                .arkInteractive(
                    onClick = onClick,
                    interactionSource = interactionSource,
                )
                .arkCardHighlight(
                    focused = focused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = dimens.defaultCardScale,
                    shape = ArkCardShape,
                    glowColor = CineArkPrimary,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(
                    if (focused) TvCinemaFocusGlassBrush else ViewAllIdleBrush,
                    ArkCardShape,
                )
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
            ) {
                Box(
                    Modifier
                        .size(if (isPortrait) 44.dp else 38.dp)
                        .clip(CircleShape)
                        .then(
                            if (focused) {
                                Modifier.background(CineArkGoldBrush, CircleShape)
                            } else {
                                Modifier
                                    .background(CineArkPrimary.copy(alpha = 0.16f), CircleShape)
                                    .border(1.dp, CineArkPrimary.copy(alpha = 0.45f), CircleShape)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "查看全部",
                        tint = if (focused) ArkTextOnGold else CineArkGoldLight,
                        modifier = Modifier.size(if (isPortrait) 22.dp else 20.dp),
                    )
                }
                Spacer(Modifier.height(if (isPortrait) 12.dp else 8.dp))
                Text(
                    text = "查看全部",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = categoryName,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkGoldLight else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(56.dp))
    }
}

/**
 * 「继续观看」栏目（严格当前服务器）：16:9 卡 392×220px + 底缘 3.5dp 进度条 + 居中剧名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardResumeRow(
    items: List<LibraryItem>,
    onItemClick: (Int, LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
    onItemLongPress: (Int, LibraryItem) -> Unit = { _, _ -> },
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    returnCardFocusAttachment: FocusAttachmentCounter? = null,
    onItemFocusChanged: ((String, Boolean) -> Unit)? = null,
) {
    val anchorRegistry = LocalCardMenuAnchorRegistry.current
    ArkMediaBookshelfRow(
        title = "继续观看",
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = LocalArkDimens.current.landscapeSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
        highlightedItemKey = anchorRegistry?.activeMenuKey,
    ) { idx, item, rowFocused, entryReq, returnReq ->
        DashboardResumeCard(
            item = item,
            rowFocused = rowFocused,
            showCardWatchIndicators = showCardWatchIndicators,
            showCardRatings = showCardRatings,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            onClick = { onItemClick(idx, item) },
            onLongClick = { onItemLongPress(idx, item) },
            onCardFocused = onCardFocused,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            modifier = Modifier
                .then(
                    if (returnReq != null && returnCardFocusAttachment != null) {
                        Modifier.trackFocusAttachment(returnCardFocusAttachment)
                    } else Modifier,
                )
                .then(
                    if (onItemFocusChanged != null) {
                        Modifier.onFocusChanged { onItemFocusChanged(item.id, it.isFocused || it.hasFocus) }
                    } else Modifier,
                ),
        )
    }
}

/**
 * 「接下来观看 (Next Up)」追番横栏（严格当前服务器）：16:9 剧集卡 + 底缘进度条 + 居中剧名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardNextUpRow(
    items: List<LibraryItem>,
    onItemClick: (Int, LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
    onItemLongPress: ((Int, LibraryItem) -> Unit)? = null,
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    returnCardFocusAttachment: FocusAttachmentCounter? = null,
    onItemFocusChanged: ((String, Boolean) -> Unit)? = null,
) {
    val anchorRegistry = LocalCardMenuAnchorRegistry.current
    ArkMediaBookshelfRow(
        title = "接下来观看",
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = LocalArkDimens.current.landscapeSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
        highlightedItemKey = anchorRegistry?.activeMenuKey,
    ) { idx, item, rowFocused, entryReq, returnReq ->
        DashboardResumeCard(
            item = item,
            rowFocused = rowFocused,
            showCardWatchIndicators = showCardWatchIndicators,
            showCardRatings = showCardRatings,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            onClick = { onItemClick(idx, item) },
            onLongClick = onItemLongPress?.let { cb -> { cb(idx, item) } },
            onCardFocused = onCardFocused,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            modifier = Modifier
                .then(
                    if (returnReq != null && returnCardFocusAttachment != null) {
                        Modifier.trackFocusAttachment(returnCardFocusAttachment)
                    } else Modifier,
                )
                .then(
                    if (onItemFocusChanged != null) {
                        Modifier.onFocusChanged { onItemFocusChanged(item.id, it.isFocused || it.hasFocus) }
                    } else Modifier,
                ),
        )
    }
}

/**
 * 「继续观看」卡片（16:9 392×220px，底缘 3.5dp 进度条，聚焦平滑放大+外描边+光晕）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardResumeCard(
    item: LibraryItem,
    modifier: Modifier = Modifier,
    rowFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = {},
    onCardFocused: (String?) -> Unit = {},
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
) {
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val mainTitle = item.cardTitleText()
    val episodeSub = item.cardSubtitleText()
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val anchorRegistry = LocalCardMenuAnchorRegistry.current
    var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val effectiveFocusScale = if (profile.useFocusZoom) dimens.defaultCardScale else 1f
    val keepHighlighted = onLongClick != null && anchorRegistry?.activeMenuKey == item.id
    ArkMediaCard(
        title = mainTitle,
        subtitle = episodeSub,
        imageUrl = item.backdropUrl ?: item.imageTag,
        aspectRatio = 16f / 9f,
        cardWidth = dimens.landscapeCardWidth,
        placeholderText = mainTitle.take(1),
        optimizeMaxWidth = ArkCardMetrics.LandscapeImageMaxWidth,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        showBottomVignette = true,
        strongVignette = true,
        ratingBottomPadding = if (progress > 0f) 10.dp else 0.dp,
        rowFocused = rowFocused,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        keepHighlighted = keepHighlighted,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        onClick = onClick,
        onLongClick = if (onLongClick != null) {
            {
                anchorRegistry?.captureAnchor(
                    coords = cardCoords,
                    scale = effectiveFocusScale,
                    menuKey = item.id,
                )
                onLongClick()
            }
        } else null,
        onLongClickLabel = if (onLongClick != null) "继续观看选项" else null,
        onFocused = onCardFocused,
        onImageCoordinates = { coords -> cardCoords = coords },
        modifier = modifier,
    ) { _ ->
        if (progress > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(3.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
    }
}
