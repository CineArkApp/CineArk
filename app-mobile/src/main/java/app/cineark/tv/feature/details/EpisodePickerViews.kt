package app.cineark.tv.feature.details

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import app.cineark.tv.feature.home.LocalCardMenuAnchorRegistry
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextOnGold
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.resolveEpisodeGridColumns
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.feature.server.LibraryItem

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeCardsStrip(
    slice: List<LibraryItem>,
    currentItemId: String?,
    horizontalPadding: Dp,
    badgeTextForCurrent: String,
    compactDrawerStyle: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    unpinLeftFocus: Boolean = false,
    currentEpFocus: FocusRequester,
    returnFocusItemId: String? = null,
    returnFocusRequester: FocusRequester? = null,
    onSelect: (LibraryItem) -> Unit,
    onLongClick: ((LibraryItem) -> Unit)?,
    onMoveUpToHeader: (() -> Unit)?,
) {
    val activeRelIdx = remember(slice, currentItemId) {
        slice.indexOfFirst { it.id == currentItemId }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState()
    var lastFocusedRelIdx by remember(slice.firstOrNull()?.id) { androidx.compose.runtime.mutableIntStateOf(-1) }
    val effectiveFocusIdx by remember(listState, activeRelIdx, returnFocusItemId, slice) {
        androidx.compose.runtime.derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }
            when {
                visible.isEmpty() -> activeRelIdx
                lastFocusedRelIdx in visible -> lastFocusedRelIdx
                !returnFocusItemId.isNullOrBlank() -> {
                    val rIdx = slice.indexOfFirst { it.id == returnFocusItemId }
                    if (rIdx in visible) rIdx else visible.first()
                }
                activeRelIdx in visible -> activeRelIdx
                else -> visible.first()
            }
        }
    }
    var rowFocused by remember { mutableStateOf(false) }
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val cardWidth = if (compactDrawerStyle && (!isCompactMobile || profile.isLandscape)) {
        208.dp
    } else {
        dimens.landscapeCardWidth
    }
    val stripDensity = LocalDensity.current
    val cardWidthPx = with(stripDensity) { cardWidth.roundToPx() }
    LaunchedEffect(slice.firstOrNull()?.id, currentItemId) {
        val target = activeRelIdx
        if (slice.isEmpty()) return@LaunchedEffect
        var layoutInfo = listState.layoutInfo
        if (layoutInfo.viewportEndOffset <= layoutInfo.viewportStartOffset) {
            withFrameNanos { }
            layoutInfo = listState.layoutInfo
        }
        val usableWidth = (
            layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset -
                layoutInfo.beforeContentPadding - layoutInfo.afterContentPadding
            ).coerceAtLeast(1)
        val visibleInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
        if (visibleInfo != null) {
            val itemCenter = visibleInfo.offset + visibleInfo.size / 2
            val viewportCenter = usableWidth / 2
            val delta = (itemCenter - viewportCenter).toFloat()
            if (kotlin.math.abs(delta) > 2f) {
                listState.animateScrollBy(
                    value = delta,
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                )
            }
        } else {
            val halfSlack = if (target == 0) 0 else ((usableWidth - cardWidthPx) / 2).coerceAtLeast(0)
            listState.scrollToItem(target, scrollOffset = -halfSlack)
        }
    }
    LaunchedEffect(returnFocusItemId, slice.firstOrNull()?.id) {
        if (!returnFocusItemId.isNullOrBlank()) {
            val rIdx = slice.indexOfFirst { it.id == returnFocusItemId }
            // 仅当目标集不在当前视口内时才滚动定位，避免长按已在屏幕内的分集卡时把横滑列表强制拉到最左端导致锚点浮窗错位漂移。
            if (rIdx >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == rIdx }) {
                listState.scrollToItem(rIdx)
            }
        }
    }
    val hasAnyOverview = remember(slice) { slice.any { !it.overview.isNullOrBlank() } }
    val stripContent: @Composable () -> Unit = {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = if (compactDrawerStyle) 10.dp else 14.dp,
                bottom = if (compactDrawerStyle) 8.dp else if (isCompactMobile) 12.dp else 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(
                if (compactDrawerStyle) (if (isCompactMobile) 12.dp else 16.dp) else dimens.episodeSpacing,
            ),
            modifier = Modifier
                .fillMaxWidth()

                .onFocusChanged { rowFocused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp && onMoveUpToHeader != null) {
                        onMoveUpToHeader()
                        true
                    } else false
                },
        ) {
            itemsIndexed(slice, key = { _, ep -> ep.id }) { idx, ep ->
                val isCurrent = ep.id == currentItemId
                val cardInteraction = remember { MutableInteractionSource() }
                val hovered by cardInteraction.collectIsHoveredAsState()
                val pressed by cardInteraction.collectIsPressedAsState()
                var focused by remember { mutableStateOf(false) }
                val density = LocalDensity.current
                val captionShiftPxState = animateFloatAsState(
                    targetValue = if (focused && !compactDrawerStyle) with(density) { 6.dp.toPx() } else 0f,
                    animationSpec = EpCaptionShiftSpring,
                    label = "pickerEpShift",
                )
                val thumbUrl = remember(ep.imageTag) { optimizeCardImageUrl(ep.imageTag, 640) }
                val run = ep.runTicks ?: 0L
                val pos = ep.playbackPositionTicks ?: 0L
                val progress = if (!ep.userDataPlayed && run > 0L && pos > 0L) {
                    (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f)
                } else 0f
                val anchorRegistry = LocalCardMenuAnchorRegistry.current
                var cardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .zIndex(if (focused) 1f else 0f),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .onGloballyPositioned { coords ->
                                cardCoords = coords
                            }
                            .then(if (idx == effectiveFocusIdx) Modifier.focusRequester(currentEpFocus) else Modifier)
                            .then(if (returnFocusRequester != null && ep.id == returnFocusItemId) Modifier.focusRequester(returnFocusRequester) else Modifier)
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                focused = nowFocused
                                if (nowFocused) lastFocusedRelIdx = idx
                            }
                            .arkInteractive(
                                onClick = { onSelect(ep) },
                                onLongClick = onLongClick?.let { cb ->
                                    {
                                        anchorRegistry?.lastAnchorCoordinates = cardCoords
                                        anchorRegistry?.lastAnchorBoundsInWindow =
                                            cardCoords?.takeIf { it.isAttached }?.boundsInWindow()
                                        cb(ep)
                                    }
                                },
                                onLongClickLabel = "更多剧集选项",
                                interactionSource = cardInteraction,
                            )
                            .arkCardHighlight(
                                focused = focused,
                                hovered = hovered,
                                pressed = pressed,
                                scale = if (compactDrawerStyle) 1f else dimens.wideCardScale,
                                shape = ArkCardShape,
                                imageUrl = thumbUrl,
                                enableGlow = cardGlowEnabled,
                                enableBreathing = cardBorderBreathingEnabled,
                                dimmed = rowFocused && !focused && !compactDrawerStyle,
                            )
                            .then(
                                if (isCurrent && !focused) {
                                    Modifier.border(1.5.dp, CineArkPrimary.copy(alpha = 0.85f), ArkCardShape)
                                } else Modifier,
                            )
                            .background(CardIdleBg, ArkCardShape)
                            .clip(ArkCardShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!thumbUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = thumbUrl,
                                contentDescription = ep.name,
                                contentScale = ContentScale.Crop,
                                alignment = BiasAlignment(0f, -0.55f),
                                onSuccess = { success ->
                                    ImagePaletteExtractor.cacheFromCoilImageAsync(thumbUrl, success.result.image)
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = ep.indexNumber?.let { "E$it" } ?: ep.name.take(1),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = CineArkTextDim,
                            )
                        }
                        if (isCurrent) {
                            Box(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(EpBadgeShape)
                                    .background(EpCurrentBadgeBg)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    badgeTextForCurrent,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ArkTextOnGold,
                                )
                            }
                        } else if (ep.userDataPlayed) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .clip(EpBadgeShape)
                                    .background(CineArkGlassFillStrong)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "已看",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CineArkTextBody,
                                )
                            }
                        }
                        if (progress > 0f) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 7.dp)
                                    .height(3.dp)
                                    .clip(EpProgressShape)
                                    .background(CineArkOnDark.copy(alpha = 0.32f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(progress)
                                        .fillMaxHeight()
                                        .background(ArkAccentGold),
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { translationY = captionShiftPxState.value }
                            .padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val epPrefix = ep.indexNumber?.let { "第 $it 集" } ?: "第 ${idx + 1} 集"
                        val durMin = ep.runTicks?.let { it / 600_000_000L }?.takeIf { it > 0 }?.let { " · ${it}m" }.orEmpty()
                        val distinctTitle = ep.distinctEpisodeTitle()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "$epPrefix$durMin",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isCurrent) EpAccentGold else ArkTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (!distinctTitle.isNullOrBlank()) {
                            Text(
                                text = distinctTitle,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (focused) Color.White else ArkTextPrimary.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!compactDrawerStyle && hasAnyOverview) {
                            val epOverview = ep.overview?.trim().orEmpty()
                            Text(
                                text = epOverview.ifBlank { "暂无分集简介" },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                ),
                                color = when {
                                    epOverview.isBlank() -> CineArkTextDim
                                    focused -> CineArkTextBody
                                    else -> ArkTextSecondary
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 3.dp)
                                    .heightIn(min = 34.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    stripContent()
}

/** 10 列紧凑数字网格模式（百集长剧最多 6~7 下直达任意一集）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeNumberGrid(
    slice: List<LibraryItem>,
    currentItemId: String?,
    horizontalPadding: Dp,
    badgeTextForCurrent: String = "当前在看",
    compactDrawerStyle: Boolean,
    currentEpFocus: FocusRequester,
    returnFocusItemId: String? = null,
    returnFocusRequester: FocusRequester? = null,
    onSelect: (LibraryItem) -> Unit,
    onLongClick: ((LibraryItem) -> Unit)?,
    onMoveUpFromFirstRow: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val cols = resolveEpisodeGridColumns(profile)
    val rows = remember(slice, cols) { slice.chunked(cols) }
    val activeRelIdx = remember(slice, currentItemId) {
        slice.indexOfFirst { it.id == currentItemId }.coerceAtLeast(0)
    }
    var focusedEp by remember(slice) { mutableStateOf(slice.getOrNull(activeRelIdx)) }
    LaunchedEffect(slice, currentItemId) {
        slice.firstOrNull { it.id == currentItemId }?.let { focusedEp = it }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEachIndexed { rowIdx, rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (colIdx in 0 until cols) {
                    val ep = rowItems.getOrNull(colIdx)
                    if (ep == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val absRelIdx = rowIdx * cols + colIdx
                        val isCurrent = ep.id == currentItemId
                        val isPlayed = ep.userDataPlayed
                        var focused by remember { mutableStateOf(false) }
                        val numText = ep.indexNumber?.toString() ?: (absRelIdx + 1).toString()
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (profile.isCompact) 40.dp else 42.dp)
                                .zIndex(if (focused) 1f else 0f)
                                .clip(EpGridCellShape)
                                .background(
                                    when {
                                        focused -> ArkFocusBg
                                        isCurrent -> CineArkPalette.EpisodePicker.GridCellCurrentBg
                                        isPlayed -> CineArkPalette.EpisodePicker.GridCellPlayedBg
                                        else -> CineArkPalette.EpisodePicker.GridCellIdleBg
                                    },
                                )
                                .border(
                                    width = if (focused) 2.dp else 1.dp,
                                    color = when {
                                        focused -> Color.White
                                        isCurrent -> EpAccentGold
                                        else -> Color.White.copy(alpha = 0.14f)
                                    },
                                    shape = EpGridCellShape,
                                )
                                .then(if (absRelIdx == activeRelIdx) Modifier.focusRequester(currentEpFocus) else Modifier)
                                .then(if (returnFocusRequester != null && ep.id == returnFocusItemId) Modifier.focusRequester(returnFocusRequester) else Modifier)
                                .onFocusChanged {
                                    val f = it.isFocused || it.hasFocus
                                    focused = f
                                    if (f) focusedEp = ep
                                }
                                .onPreviewKeyEvent { event ->
                                    if (rowIdx == 0 && event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                        onMoveUpFromFirstRow()
                                        true
                                    } else false
                                }
                                .let { base ->
                                    val anchorRegistry = LocalCardMenuAnchorRegistry.current
                                    var cellCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                                    base
                                        .onGloballyPositioned { coords ->
                                            cellCoords = coords
                                        }
                                        .arkInteractive(
                                            onClick = { onSelect(ep) },
                                            onLongClick = onLongClick?.let { cb ->
                                                {
                                                    anchorRegistry?.lastAnchorCoordinates = cellCoords
                                                    anchorRegistry?.lastAnchorBoundsInWindow =
                                                        cellCoords?.takeIf { it.isAttached }?.boundsInWindow()
                                                    cb(ep)
                                                }
                                            },
                                            onLongClickLabel = "更多剧集选项",
                                        )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = numText,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (focused || isCurrent) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 14.sp,
                                color = when {
                                    focused -> ArkFocusText
                                    isCurrent -> Color.White
                                    isPlayed -> ArkTextSecondary
                                    else -> ArkTextPrimary
                                },
                            )
                            if (isCurrent) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(if (focused) ArkFocusText else EpAccentGold),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 底部聚焦预览条（实时展示当前选中集标题、时长与详情页分集简介）
        focusedEp?.let { ep ->
            val epPrefix = ep.indexNumber?.let { "第 $it 集" } ?: "当前集"
            val epDistinctTitle = ep.distinctEpisodeTitle()?.let { " · $it" }.orEmpty()
            val durMin = ep.runTicks?.let { it / 600_000_000L }?.takeIf { it > 0 }?.let { " · ${it} 分钟" }.orEmpty()
            val curMark = if (ep.id == currentItemId) " · $badgeTextForCurrent" else if (ep.userDataPlayed) " · 已看" else ""
            val epOverview = ep.overview?.trim().orEmpty()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(EpPreviewShape)
                    .background(CineArkPalette.EpisodePicker.GridCellIdleBg)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), EpPreviewShape)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "$epPrefix$epDistinctTitle$durMin$curMark",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!compactDrawerStyle && epOverview.isNotBlank()) {
                    Text(
                        text = epOverview,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        ),
                        color = ArkTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
