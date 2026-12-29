package app.cineark.tv.feature.details

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.feature.server.LibraryItem
/** 选集展示视图模式：剧照卡片 / 数字网格。 */
enum class EpisodeViewMode { CARDS, GRID }

/** 选集卡片行按 ↑ 时优先落焦的顶栏目标。 */
internal enum class EpisodeHeaderFocusTarget { BUCKET, SEASON, VIEW_MODE, SORT_ORDER, MOVE_UP_OUT }

/** 纯函数：按分段胶囊 > 多季胶囊 > 视图切换按钮 > 正倒序按钮 > 向上跳出 的优先级决定选集顶栏落焦目标。 */
internal fun resolveEpisodeHeaderUpTarget(
    bucketCount: Int,
    seasonCount: Int,
    episodeCount: Int,
    hasSortToggle: Boolean = false,
): EpisodeHeaderFocusTarget = when {
    bucketCount > 1 -> EpisodeHeaderFocusTarget.BUCKET
    seasonCount > 1 -> EpisodeHeaderFocusTarget.SEASON
    episodeCount > 12 -> EpisodeHeaderFocusTarget.VIEW_MODE
    hasSortToggle && episodeCount > 1 -> EpisodeHeaderFocusTarget.SORT_ORDER
    else -> EpisodeHeaderFocusTarget.MOVE_UP_OUT
}

internal val EpAccentGold = ArkAccentGold
internal val EpCurrentBadgeBg = CineArkPrimary.copy(alpha = 0.90f)
internal val EpGlassBg = CineArkGlassHighlight
internal val EpGlassBorder = CineArkGlassBorder
internal val EpPillShape = RoundedCornerShape(50)
internal val EpBadgeShape = RoundedCornerShape(6.dp)
internal val EpProgressShape = RoundedCornerShape(2.dp)
internal val EpGridCellShape = RoundedCornerShape(10.dp)
internal val EpPreviewShape = RoundedCornerShape(10.dp)
internal val EpFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)
internal val EpCaptionShiftSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 440f)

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
    onEpisodeFocusChanged: ((String, Boolean) -> Unit)? = null,
    descendingOverride: Boolean? = null,
    onDescendingChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var internalDescending by remember(selectedSeasonId) { mutableStateOf(false) }
    val descending = descendingOverride ?: internalDescending
    val setDescending: (Boolean) -> Unit = { next ->
        internalDescending = next
        onDescendingChange?.invoke(next)
    }
    val orderedEpisodes = remember(episodes, descending) { orderEpisodesForDisplay(episodes, descending) }
    val buckets = remember(orderedEpisodes) { buildEpisodeRangeBuckets(orderedEpisodes) }
    val currentBucketIdx = remember(buckets, orderedEpisodes, currentItemId) {
        findEpisodeBucketIndex(buckets, orderedEpisodes, currentItemId)
    }
    val initialBucketIdx = remember(buckets, orderedEpisodes, currentItemId, returnFocusItemId) {
        if (!returnFocusItemId.isNullOrBlank()) {
            findEpisodeBucketIndex(buckets, orderedEpisodes, returnFocusItemId)
        } else {
            currentBucketIdx
        }
    }
    var selectedBucketIdx by remember(episodes) { mutableIntStateOf(initialBucketIdx) }
    LaunchedEffect(currentBucketIdx, orderedEpisodes.size) {
        if (selectedBucketIdx !in buckets.indices) {
            selectedBucketIdx = currentBucketIdx.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
        }
    }
    // 切换季/剧集或首次打开抽屉时自动对齐到当前播放集所在分段（若正恢复指定返焦集则不抢覆盖）。
    LaunchedEffect(currentItemId, episodes.firstOrNull()?.id) {
        if (returnFocusItemId.isNullOrBlank()) {
            selectedBucketIdx = currentBucketIdx
        }
    }
    LaunchedEffect(returnFocusItemId, orderedEpisodes.size) {
        if (!returnFocusItemId.isNullOrBlank()) {
            val returnBucketIdx = findEpisodeBucketIndex(buckets, orderedEpisodes, returnFocusItemId)
            if (returnBucketIdx in buckets.indices) selectedBucketIdx = returnBucketIdx
        }
    }

    val activeBucket = buckets.getOrNull(selectedBucketIdx) ?: return
    val slice = remember(orderedEpisodes, activeBucket) {
        orderedEpisodes.subList(activeBucket.startIndex, activeBucket.endIndexExclusive)
    }

    val activeBucketFocus = remember { FocusRequester() }
    val activeSeasonFocus = remember { FocusRequester() }
    val modeToggleFocus = remember { FocusRequester() }
    val sortToggleFocus = remember { FocusRequester() }
    val currentEpFocus = remember { FocusRequester() }
    val focusTargetForContent = externalEntryFocusRequester ?: currentEpFocus
    var headerRowFocused by remember { mutableStateOf(false) }
    var bucketStripFocused by remember { mutableStateOf(false) }
    var pendingBucketRefocus by remember { mutableStateOf(false) }

    val shiftBucket: (Int) -> Unit = { delta ->
        if (buckets.size > 1) {
            val next = (selectedBucketIdx + delta).coerceIn(0, buckets.lastIndex)
            if (next != selectedBucketIdx) {
                selectedBucketIdx = next
                if (bucketStripFocused) pendingBucketRefocus = true
            }
        }
    }
    LaunchedEffect(selectedBucketIdx, pendingBucketRefocus) {
        if (pendingBucketRefocus) {
            pendingBucketRefocus = false
            kotlinx.coroutines.yield()
            runCatching { activeBucketFocus.requestFocus() }
        }
    }

    val profile = LocalArkUiProfile.current
    val isCompactMobile = false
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
        val showHeaderRow = !compactDrawerStyle || seasons.size > 1 || buckets.size > 1 || episodes.size > 1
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
                if (episodes.size > 1) {
                    EpisodeSortOrderToggle(
                        descending = descending,
                        focusRequester = sortToggleFocus,
                        onToggle = {
                            setDescending(!descending)
                            selectedBucketIdx = 0
                        },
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
                            runCatching { focusTargetForContent.requestFocus() }.isSuccess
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
                        .onFocusChanged { bucketStripFocused = it.hasFocus }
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

            if (episodes.size > 1) {
                EpisodeSortOrderToggle(
                    descending = descending,
                    focusRequester = sortToggleFocus,
                    onToggle = {
                        setDescending(!descending)
                        selectedBucketIdx = 0
                    },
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
        val headerTarget = resolveEpisodeHeaderUpTarget(
            bucketCount = buckets.size,
            seasonCount = seasons.size,
            episodeCount = episodes.size,
            hasSortToggle = episodes.size > 1,
        )
        val hasFocusableHeader = headerTarget != EpisodeHeaderFocusTarget.MOVE_UP_OUT
        val moveUpToHeader: () -> Unit = {
            val focusedHeader = when (headerTarget) {
                EpisodeHeaderFocusTarget.BUCKET -> runCatching { activeBucketFocus.requestFocus() }.isSuccess
                EpisodeHeaderFocusTarget.SEASON -> runCatching { activeSeasonFocus.requestFocus() }.isSuccess
                EpisodeHeaderFocusTarget.VIEW_MODE -> runCatching { modeToggleFocus.requestFocus() }.isSuccess
                EpisodeHeaderFocusTarget.SORT_ORDER -> runCatching { sortToggleFocus.requestFocus() }.isSuccess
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
                onEpisodeFocusChanged = onEpisodeFocusChanged,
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
                onEpisodeFocusChanged = onEpisodeFocusChanged,
                onMoveUpToHeader = if (hasFocusableHeader || onMoveUpOut != null) moveUpToHeader else null,
            )
        }
    }
}

@Composable
internal fun PickerMiniPill(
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
internal fun EpisodeSortOrderToggle(
    descending: Boolean,
    focusRequester: FocusRequester? = null,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(EpPillShape)
            .background(CineArkGlassHighlight)
            .border(1.dp, EpGlassBorder, EpPillShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeSegmentButton(
            label = if (descending) "倒序" else "正序",
            icon = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
            selected = descending,
            focusRequester = focusRequester,
            onClick = onToggle,
        )
    }
}

@Composable
internal fun EpisodeViewModeToggle(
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
internal fun ModeSegmentButton(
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

