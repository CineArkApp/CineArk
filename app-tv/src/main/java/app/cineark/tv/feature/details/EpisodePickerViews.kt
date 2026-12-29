package app.cineark.tv.feature.details

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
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
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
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
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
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
    onEpisodeFocusChanged: ((String, Boolean) -> Unit)? = null,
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
    LaunchedEffect(slice.firstOrNull()?.id, currentItemId, returnFocusItemId, unpinLeftFocus) {
        val rIdx = if (!returnFocusItemId.isNullOrBlank()) slice.indexOfFirst { it.id == returnFocusItemId } else -1
        val target = if (rIdx >= 0) rIdx else if (unpinLeftFocus) (activeRelIdx - 1).coerceAtLeast(0) else activeRelIdx
        listState.scrollToItem(target)
    }
    var rowFocused by remember { mutableStateOf(false) }
    val pivotSpec = rememberArkPivotBringIntoViewSpec(
        horizontalPadding,
        keepWithinBounds = unpinLeftFocus,
        boundsPaddingDp = horizontalPadding,
    )
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val cardWidth = if (compactDrawerStyle) 208.dp else 276.dp
    val hasAnyOverview = remember(slice) { slice.any { !it.overview.isNullOrBlank() } }
    val stripContent: @Composable () -> Unit = {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = if (compactDrawerStyle) 10.dp else 14.dp,
                bottom = if (compactDrawerStyle) 8.dp else 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(
                if (compactDrawerStyle) 16.dp else dimens.episodeSpacing,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .arkHorizontalKeyThrottle()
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

                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .zIndex(if (focused) 1f else 0f)
                        .arkHorizontalRowBoundaryTrap(isFirst = idx == 0, isLast = idx == slice.lastIndex),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .then(if (idx == effectiveFocusIdx) Modifier.focusRequester(currentEpFocus) else Modifier)
                            .then(if (returnFocusRequester != null && ep.id == returnFocusItemId) Modifier.focusRequester(returnFocusRequester) else Modifier)
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                focused = nowFocused
                                if (nowFocused) lastFocusedRelIdx = idx
                                onEpisodeFocusChanged?.invoke(ep.id, nowFocused)
                            }
                            .arkInteractive(
                                onClick = { onSelect(ep) },
                                onLongClick = onLongClick?.let { cb -> { cb(ep) } },
                                onLongClickLabel = "更多剧集选项",
                                interactionSource = cardInteraction,
                            )
                            .arkCardHighlight(
                                focused = focused,
                                hovered = hovered,
                                pressed = pressed,
                                scale = if (compactDrawerStyle) (if (profile.useFocusZoom) 1.05f else 1f) else dimens.wideCardScale,
                                shape = ArkCardShape,
                                imageUrl = thumbUrl,
                                enableGlow = cardGlowEnabled,
                                enableBreathing = cardBorderBreathingEnabled,
                                dimmed = rowFocused && !focused && !compactDrawerStyle,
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
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkFocusText,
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
                        Text(
                            text = "$epPrefix$durMin",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isCurrent) EpAccentGold else ArkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = ep.name,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (focused) Color.White else ArkTextPrimary.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!compactDrawerStyle && hasAnyOverview) {
                            val epOverview = ep.overview?.trim().orEmpty()
                            Text(
                                text = epOverview.ifBlank { "暂无分集简介" },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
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
                                    .heightIn(min = 32.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    if (profile.usePivotScroll) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
            stripContent()
        }
    } else {
        stripContent()
    }
}

/** 10 列紧凑数字网格模式（百集长剧最多 6~7 下直达任意一集）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeNumberGrid(
    slice: List<LibraryItem>,
    currentItemId: String?,
    horizontalPadding: Dp,
    compactDrawerStyle: Boolean,
    currentEpFocus: FocusRequester,
    returnFocusItemId: String? = null,
    returnFocusRequester: FocusRequester? = null,
    onSelect: (LibraryItem) -> Unit,
    onLongClick: ((LibraryItem) -> Unit)?,
    onEpisodeFocusChanged: ((String, Boolean) -> Unit)? = null,
    onMoveUpFromFirstRow: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val cols = resolveEpisodeGridColumns(profile)
    val rows = remember(slice, cols) { slice.chunked(cols) }
    val activeRelIdx = remember(slice, currentItemId) {
        slice.indexOfFirst { it.id == currentItemId }.coerceAtLeast(0)
    }
    var focusedEp by remember(slice) { mutableStateOf(slice.getOrNull(activeRelIdx)) }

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
                        val cellScaleState = animateFloatAsState(
                            targetValue = if (focused && profile.useFocusZoom) 1.06f else 1f,
                            animationSpec = EpFocusScaleSpec,
                            label = "epGridCellScale",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .zIndex(if (focused) 1f else 0f)
                                .graphicsLayer {
                                    val s = cellScaleState.value
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(EpGridCellShape)
                                .background(
                                    when {
                                        focused -> ArkFocusBg
                                        isCurrent -> CineArkPrimary.copy(alpha = 0.22f)
                                        isPlayed -> CineArkGlassHighlight
                                        else -> EpGlassBg
                                    },
                                )
                                .border(
                                    width = if (focused) 2.dp else 1.dp,
                                    color = when {
                                        focused -> Color.White
                                        isCurrent -> EpAccentGold
                                        else -> CineArkGlassHighlight
                                    },
                                    shape = EpGridCellShape,
                                )
                                .then(if (absRelIdx == activeRelIdx) Modifier.focusRequester(currentEpFocus) else Modifier)
                                .then(if (returnFocusRequester != null && ep.id == returnFocusItemId) Modifier.focusRequester(returnFocusRequester) else Modifier)
                                .onFocusChanged {
                                    val f = it.isFocused || it.hasFocus
                                    focused = f
                                    if (f) focusedEp = ep
                                    onEpisodeFocusChanged?.invoke(ep.id, f)
                                }
                                .onPreviewKeyEvent { event ->
                                    if (rowIdx == 0 && event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                        onMoveUpFromFirstRow()
                                        true
                                    } else false
                                }
                                .arkInteractive(
                                    onClick = { onSelect(ep) },
                                    onLongClick = onLongClick?.let { cb -> { cb(ep) } },
                                    onLongClickLabel = "更多剧集选项",
                                ),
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
            val curMark = if (ep.id == currentItemId) " · 当前播放" else if (ep.userDataPlayed) " · 已看" else ""
            val epOverview = ep.overview?.trim().orEmpty()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(EpPreviewShape)
                    .background(CineArkGlassHighlight)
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
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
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
