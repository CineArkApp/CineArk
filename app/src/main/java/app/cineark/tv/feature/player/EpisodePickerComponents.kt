package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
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

/** 选集展示视图模式：剧照卡片 / 数字网格。 */
enum class EpisodeViewMode { CARDS, GRID }

/** 选集卡片行按 ↑ 时优先落焦的顶栏目标。 */
internal enum class EpisodeHeaderFocusTarget { BUCKET, SEASON, VIEW_MODE, MOVE_UP_OUT }

/** 纯函数：按分段胶囊 > 多季胶囊 > 视图切换按钮 > 向上跳出 的优先级决定选集顶栏落焦目标。 */
internal fun resolveEpisodeHeaderUpTarget(
    bucketCount: Int,
    seasonCount: Int,
    episodeCount: Int,
): EpisodeHeaderFocusTarget = when {
    bucketCount > 1 -> EpisodeHeaderFocusTarget.BUCKET
    seasonCount > 1 -> EpisodeHeaderFocusTarget.SEASON
    episodeCount > 12 -> EpisodeHeaderFocusTarget.VIEW_MODE
    else -> EpisodeHeaderFocusTarget.MOVE_UP_OUT
}

private val EpAccentGold = ArkAccentGold
private val EpCurrentBadgeBg = CineArkPrimary.copy(alpha = 0.90f)
private val EpGlassBg = CineArkGlassHighlight
private val EpGlassBorder = CineArkGlassBorder
private val EpPillShape = RoundedCornerShape(50)
private val EpBadgeShape = RoundedCornerShape(6.dp)
private val EpProgressShape = RoundedCornerShape(2.dp)
private val EpGridCellShape = RoundedCornerShape(10.dp)
private val EpPreviewShape = RoundedCornerShape(10.dp)
private val EpFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)
private val EpCaptionShiftSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 440f)

/**
 * 详情页与播放页抽屉共用的「多季 + 分段快翻区间 + 剧照/数字网格双视图」选集选择器。
 */
@Composable
fun SegmentedEpisodePicker(
    episodes: List<LibraryItem>,
    currentItemId: String?,
    seasons: List<LibraryItem> = emptyList(),
    selectedSeasonId: String? = null,
    onSelectSeason: (String) -> Unit = {},
    viewMode: EpisodeViewMode,
    onViewModeChange: (EpisodeViewMode) -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onLongClickEpisode: ((LibraryItem) -> Unit)? = null,
    horizontalPadding: Dp = 56.dp,
    badgeTextForCurrent: String = "当前播放",
    hintText: String? = null,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    compactDrawerStyle: Boolean = false,
    initialFocusOnCurrent: Boolean = false,
    initialFocusTrigger: Any? = Unit,
    externalEntryFocusRequester: FocusRequester? = null,
    returnFocusItemId: String? = null,
    returnFocusRequester: FocusRequester? = null,
    onMoveUpOut: (() -> Unit)? = null,
    onUserFocusChanged: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val buckets = remember(episodes) { buildEpisodeRangeBuckets(episodes) }
    val currentBucketIdx = remember(buckets, episodes, currentItemId) {
        findEpisodeBucketIndex(buckets, episodes, currentItemId)
    }
    var selectedBucketIdx by remember(episodes) { mutableIntStateOf(currentBucketIdx) }
    LaunchedEffect(currentBucketIdx, episodes.size) {
        if (selectedBucketIdx !in buckets.indices) {
            selectedBucketIdx = currentBucketIdx.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
        }
    }
    // 切换季/剧集或首次打开抽屉时自动对齐到当前播放集所在分段。
    LaunchedEffect(currentItemId, episodes.firstOrNull()?.id) {
        selectedBucketIdx = currentBucketIdx
    }

    val activeBucket = buckets.getOrNull(selectedBucketIdx) ?: return
    val slice = remember(episodes, activeBucket) {
        episodes.subList(activeBucket.startIndex, activeBucket.endIndexExclusive)
    }

    val activeBucketFocus = remember { FocusRequester() }
    val activeSeasonFocus = remember { FocusRequester() }
    val modeToggleFocus = remember { FocusRequester() }
    val currentEpFocus = remember { FocusRequester() }
    val focusTargetForContent = externalEntryFocusRequester ?: currentEpFocus
    var headerRowFocused by remember { mutableStateOf(false) }

    val shiftBucket: (Int) -> Unit = { delta ->
        if (buckets.size > 1) {
            val next = (selectedBucketIdx + delta).coerceIn(0, buckets.lastIndex)
            if (next != selectedBucketIdx) selectedBucketIdx = next
        }
    }

    val profile = LocalArkUiProfile.current
    val isCompactMobile = profile.isMobileLayout
    LaunchedEffect(initialFocusOnCurrent, initialFocusTrigger, episodes.size, profile.isTv) {
        if (profile.isTv && initialFocusOnCurrent && episodes.isNotEmpty()) {
            kotlinx.coroutines.delay(56)
            runCatching { focusTargetForContent.requestFocus() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { onUserFocusChanged?.invoke(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.ChannelUp, Key.PageDown, Key.MediaFastForward -> {
                        if (buckets.size > 1) {
                            shiftBucket(1)
                            true
                        } else false
                    }
                    Key.ChannelDown, Key.PageUp, Key.MediaRewind -> {
                        if (buckets.size > 1) {
                            shiftBucket(-1)
                            true
                        } else false
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(if (compactDrawerStyle) 12.dp else 14.dp),
    ) {
        // 顶部控制栏：播放页单季抽屉去掉多余「选集（60）」标题，直接从分段胶囊起头；短剧无分季/分段/切换时整栏隐藏。
        val showHeaderRow = !compactDrawerStyle || seasons.size > 1 || buckets.size > 1 || episodes.size > 12
        if (showHeaderRow && isCompactMobile) Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (seasons.size > 1) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        itemsIndexed(seasons, key = { _, s -> s.id }) { sIdx, season ->
                            val label = season.parentIndexNumber?.let { "第 $it 季" } ?: season.name
                            val isSeasonSelected = season.id == selectedSeasonId
                            val isSeasonAnchor = isSeasonSelected || (selectedSeasonId == null && sIdx == 0)
                            PickerMiniPill(
                                text = label,
                                selected = isSeasonSelected,
                                focusRequester = if (isSeasonAnchor) activeSeasonFocus else null,
                                onClick = { onSelectSeason(season.id) },
                            )
                        }
                    }
                } else if (!compactDrawerStyle) {
                    val seasonLabel = seasons.firstOrNull()?.let { s ->
                        s.parentIndexNumber?.let { "第 $it 季" } ?: s.name
                    } ?: "选集"
                    Text(
                        text = "$seasonLabel · 共 ${episodes.size} 集",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (episodes.size > 12) {
                    EpisodeViewModeToggle(
                        mode = viewMode,
                        focusRequester = modeToggleFocus,
                        onModeChange = onViewModeChange,
                    )
                }
            }
            if (buckets.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(buckets, key = { idx, b -> "${b.label}_$idx" }) { idx, bucket ->
                        val isSelected = idx == selectedBucketIdx
                        val hasCurrent = idx == currentBucketIdx && currentItemId != null
                        PickerMiniPill(
                            text = bucket.label,
                            selected = isSelected,
                            showDot = hasCurrent,
                            focusRequester = if (isSelected) activeBucketFocus else null,
                            onClick = { selectedBucketIdx = idx },
                        )
                    }
                }
            }
        } else if (showHeaderRow) {
            val isBucketsLeading = seasons.size <= 1 && compactDrawerStyle && buckets.size > 1
            val headerStartPadding = if (isBucketsLeading) {
                (horizontalPadding - 6.dp).coerceAtLeast(0.dp)
            } else {
                horizontalPadding
            }
            Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = headerStartPadding, end = horizontalPadding)
                .onFocusChanged { headerRowFocused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> if (onMoveUpOut != null) {
                            onMoveUpOut()
                            true
                        } else false
                        Key.DirectionDown -> {
                            runCatching { focusTargetForContent.requestFocus() }
                            true
                        }
                        else -> false
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (seasons.size > 1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    seasons.forEachIndexed { sIdx, season ->
                        val label = season.parentIndexNumber?.let { "第 $it 季" } ?: season.name
                        val isSeasonSelected = season.id == selectedSeasonId
                        val isSeasonAnchor = isSeasonSelected || (selectedSeasonId == null && sIdx == 0)
                        PickerMiniPill(
                            text = label,
                            selected = isSeasonSelected,
                            focusRequester = if (isSeasonAnchor) activeSeasonFocus else null,
                            onClick = { onSelectSeason(season.id) },
                        )
                    }
                }
                Box(
                    Modifier
                        .width(1.dp)
                        .height(18.dp)
                        .background(CineArkGlassBorderStrong),
                )
            } else if (!compactDrawerStyle) {
                val seasonLabel = seasons.firstOrNull()?.let { s ->
                    s.parentIndexNumber?.let { "第 $it 季" } ?: s.name
                } ?: "选集"
                Text(
                    text = "$seasonLabel · 共 ${episodes.size} 集",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                )
            }

            if (buckets.size > 1) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .arkHorizontalKeyThrottle(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    itemsIndexed(buckets, key = { idx, b -> "${b.label}_$idx" }) { idx, bucket ->
                        val isSelected = idx == selectedBucketIdx
                        val hasCurrent = idx == currentBucketIdx && currentItemId != null
                        PickerMiniPill(
                            text = bucket.label,
                            selected = isSelected,
                            showDot = hasCurrent,
                            focusRequester = if (isSelected) activeBucketFocus else null,
                            onFocused = {
                                if (selectedBucketIdx != idx) selectedBucketIdx = idx
                            },
                            onClick = {
                                selectedBucketIdx = idx
                                if (profile.isTv) runCatching { focusTargetForContent.requestFocus() }
                            },
                        )
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (profile.isTv && !hintText.isNullOrBlank()) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.bodySmall,
                    color = CineArkTextBody,
                    maxLines = 1,
                )
            }

            if (episodes.size > 12) {
                EpisodeViewModeToggle(
                    mode = viewMode,
                    focusRequester = modeToggleFocus,
                    onModeChange = onViewModeChange,
                )
            }
            }
        }

        // 内容区：默认分段剧照模式 / 一键切换 10 列数字网格模式
        val headerTarget = resolveEpisodeHeaderUpTarget(buckets.size, seasons.size, episodes.size)
        val hasFocusableHeader = headerTarget != EpisodeHeaderFocusTarget.MOVE_UP_OUT
        val moveUpToHeader: () -> Unit = {
            val focusedHeader = when (headerTarget) {
                EpisodeHeaderFocusTarget.BUCKET -> runCatching { activeBucketFocus.requestFocus() }.isSuccess
                EpisodeHeaderFocusTarget.SEASON -> runCatching { activeSeasonFocus.requestFocus() }.isSuccess
                EpisodeHeaderFocusTarget.VIEW_MODE -> runCatching { modeToggleFocus.requestFocus() }.isSuccess
                EpisodeHeaderFocusTarget.MOVE_UP_OUT -> false
            }
            if (!focusedHeader) {
                onMoveUpOut?.invoke()
            }
        }

        if (viewMode == EpisodeViewMode.GRID) {
            EpisodeNumberGrid(
                slice = slice,
                currentItemId = currentItemId,
                horizontalPadding = horizontalPadding,
                compactDrawerStyle = compactDrawerStyle,
                currentEpFocus = focusTargetForContent,
                returnFocusItemId = returnFocusItemId,
                returnFocusRequester = returnFocusRequester,
                onSelect = onSelectEpisode,
                onLongClick = onLongClickEpisode,
                onMoveUpFromFirstRow = moveUpToHeader,
            )
        } else {
            EpisodeCardsStrip(
                slice = slice,
                currentItemId = currentItemId,
                horizontalPadding = horizontalPadding,
                badgeTextForCurrent = badgeTextForCurrent,
                compactDrawerStyle = compactDrawerStyle,
                cardGlowEnabled = cardGlowEnabled,
                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                unpinLeftFocus = unpinLeftFocus,
                currentEpFocus = focusTargetForContent,
                returnFocusItemId = returnFocusItemId,
                returnFocusRequester = returnFocusRequester,
                onSelect = onSelectEpisode,
                onLongClick = onLongClickEpisode,
                onMoveUpToHeader = if (hasFocusableHeader || onMoveUpOut != null) moveUpToHeader else null,
            )
        }
    }
}

@Composable
private fun PickerMiniPill(
    text: String,
    selected: Boolean,
    showDot: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && LocalArkUiProfile.current.useFocusZoom) 1.06f else 1f,
        animationSpec = EpFocusScaleSpec,
        label = "epMiniPillScale",
    )
    Row(
        modifier = Modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(EpPillShape)
            .background(
                when {
                    focused -> ArkFocusBg
                    selected -> CineArkGlassHighlightStrong
                    else -> EpGlassBg
                },
            )
            .border(
                width = 1.dp,
                color = when {
                    focused -> Color.White
                    selected -> CineArkGoldLight.copy(alpha = 0.65f)
                    else -> EpGlassBorder
                },
                shape = EpPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                val f = it.isFocused || it.hasFocus
                focused = f
                if (f) onFocused?.invoke()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
        )
        if (showDot) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (focused) ArkFocusText else EpAccentGold),
            )
        }
    }
}

@Composable
private fun EpisodeViewModeToggle(
    mode: EpisodeViewMode,
    focusRequester: FocusRequester? = null,
    onModeChange: (EpisodeViewMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(EpPillShape)
            .background(CineArkGlassHighlight)
            .border(1.dp, EpGlassBorder, EpPillShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeSegmentButton(
            label = "剧照",
            icon = Icons.Rounded.ViewCarousel,
            selected = mode == EpisodeViewMode.CARDS,
            focusRequester = if (mode == EpisodeViewMode.CARDS) focusRequester else null,
            onClick = { onModeChange(EpisodeViewMode.CARDS) },
        )
        ModeSegmentButton(
            label = "网格",
            icon = Icons.Rounded.GridView,
            selected = mode == EpisodeViewMode.GRID,
            focusRequester = if (mode == EpisodeViewMode.GRID) focusRequester else null,
            onClick = { onModeChange(EpisodeViewMode.GRID) },
        )
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .clip(EpPillShape)
            .background(
                when {
                    focused -> ArkFocusBg
                    selected -> CineArkGlassHighlightStrong
                    else -> Color.Transparent
                },
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeCardsStrip(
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
    LaunchedEffect(slice.firstOrNull()?.id, currentItemId, unpinLeftFocus) {
        val target = if (unpinLeftFocus) (activeRelIdx - 1).coerceAtLeast(0) else activeRelIdx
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
    val isCompactMobile = profile.isMobileLayout
    val cardWidth = when {
        compactDrawerStyle -> if (isCompactMobile && !profile.isLandscape) 176.dp else 208.dp
        profile.isTv -> 276.dp
        isCompactMobile -> 184.dp
        else -> dimens.landscapeCardWidth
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
                            .then(if (idx == activeRelIdx) Modifier.focusRequester(currentEpFocus) else Modifier)
                            .then(if (returnFocusRequester != null && ep.id == returnFocusItemId) Modifier.focusRequester(returnFocusRequester) else Modifier)
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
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
private fun EpisodeNumberGrid(
    slice: List<LibraryItem>,
    currentItemId: String?,
    horizontalPadding: Dp,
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
                    text = "$epPrefix · ${ep.name}$durMin$curMark",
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
