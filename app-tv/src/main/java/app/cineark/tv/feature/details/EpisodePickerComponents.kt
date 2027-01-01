package app.cineark.tv.feature.details

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackedFocusRequester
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
/** 选集展示视图模式：剧照卡片 / 数字网格。 */
enum class EpisodeViewMode { CARDS, GRID }

/** 选集卡片行按 ↑ 时优先落焦的顶栏目标（右侧排序与剧照/网格不参与垂直默认主通道）。 */
internal enum class EpisodeHeaderFocusTarget { BUCKET, SEASON, MOVE_UP_OUT }

/** 纯函数：按分段胶囊 > 多季胶囊 > 向上跳出的优先级决定选集顶栏按 ↑ 的落焦目标。 */
internal fun resolveEpisodeHeaderUpTarget(
    bucketCount: Int,
    seasonCount: Int,
    @Suppress("UNUSED_PARAMETER") episodeCount: Int = 0,
    @Suppress("UNUSED_PARAMETER") hasSortToggle: Boolean = false,
): EpisodeHeaderFocusTarget = when {
    bucketCount > 1 -> EpisodeHeaderFocusTarget.BUCKET
    seasonCount > 1 -> EpisodeHeaderFocusTarget.SEASON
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
    onOpenSeasonPanel: (() -> Unit)? = null,
    seasonTriggerFocus: TrackedFocusRequester? = null,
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
    externalEntryFocusAttachment: FocusAttachmentCounter? = null,
    returnFocusItemId: String? = null,
    returnFocusRequester: FocusRequester? = null,
    returnFocusAttachment: FocusAttachmentCounter? = null,
    passThroughUp: Boolean = false,
    onUserInteractInEpisodes: () -> Unit = {},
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
    val episodeListScopeKey = remember(episodes) {
        Triple(
            episodes.firstOrNull()?.seriesId ?: episodes.firstOrNull()?.id,
            episodes.firstOrNull()?.seasonId,
            episodes.size,
        )
    }
    var selectedBucketIdx by remember(episodeListScopeKey) { mutableIntStateOf(initialBucketIdx) }
    var lastObservedDescending by remember(episodes.firstOrNull()?.id) { mutableStateOf(descending) }
    LaunchedEffect(descending) {
        if (descending != lastObservedDescending) {
            lastObservedDescending = descending
            selectedBucketIdx = 0
        }
    }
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

    val activeBucket = buckets.getOrNull(selectedBucketIdx)
    if (activeBucket == null && seasons.isEmpty()) return
    val slice = remember(orderedEpisodes, activeBucket) {
        if (activeBucket != null) {
            orderedEpisodes.subList(activeBucket.startIndex, activeBucket.endIndexExclusive)
        } else {
            emptyList()
        }
    }

    val scope = rememberCoroutineScope()
    val seasonsListState = rememberLazyListState()
    val bucketsListState = rememberLazyListState()
    val selectedSeasonIdx = remember(seasons, selectedSeasonId) {
        seasons.indexOfFirst { it.id == selectedSeasonId }.coerceAtLeast(0)
    }
    val seasonPanelOpener = if (seasons.size > 1) onOpenSeasonPanel else null
    val useSeasonDropdown = seasonPanelOpener != null
    val activeBucketFocus = remember { FocusRequester() }
    val activeSeasonFocus = remember { FocusRequester() }
    val modeToggleFocus = remember { FocusRequester() }
    val sortToggleFocus = remember { FocusRequester() }
    val currentEpFocus = remember { FocusRequester() }
    val focusTargetForContent = externalEntryFocusRequester ?: currentEpFocus
    var pickerHasFocus by remember { mutableStateOf(false) }
    val latestPickerHasFocus by rememberUpdatedState(pickerHasFocus)
    var headerRowFocused by remember { mutableStateOf(false) }
    var utilityToolsFocused by remember { mutableStateOf(false) }
    var bucketStripFocused by remember { mutableStateOf(false) }
    var pendingBucketRefocus by remember { mutableStateOf(false) }
    var pendingContentRefocus by remember { mutableStateOf(false) }

    LaunchedEffect(selectedSeasonIdx, seasons.size, useSeasonDropdown) {
        if (!useSeasonDropdown && seasons.isNotEmpty() && selectedSeasonIdx in seasons.indices) {
            if (seasonsListState.layoutInfo.visibleItemsInfo.none { it.index == selectedSeasonIdx }) {
                runCatching { seasonsListState.scrollToItem(selectedSeasonIdx) }
            }
        }
    }
    LaunchedEffect(selectedBucketIdx, buckets.size) {
        if (buckets.size > 1 && selectedBucketIdx in buckets.indices) {
            if (bucketsListState.layoutInfo.visibleItemsInfo.none { it.index == selectedBucketIdx }) {
                runCatching { bucketsListState.scrollToItem(selectedBucketIdx) }
            }
        }
    }

    val focusSeasonHeader: () -> Unit = {
        if (useSeasonDropdown && seasonTriggerFocus != null) {
            runCatching { seasonTriggerFocus.requester.requestFocus() }
        } else if (seasons.size > 1) {
            scope.launch {
                if (selectedSeasonIdx in seasons.indices &&
                    seasonsListState.layoutInfo.visibleItemsInfo.none { it.index == selectedSeasonIdx }
                ) {
                    seasonsListState.scrollToItem(selectedSeasonIdx)
                    withFrameNanos { }
                }
                for (attempt in 0 until 6) {
                    if (runCatching { activeSeasonFocus.requestFocus() }.isSuccess) break
                    withFrameNanos { }
                }
            }
        }
    }
    val focusBucketHeader: () -> Unit = {
        if (buckets.size > 1) {
            scope.launch {
                val targetIdx = selectedBucketIdx.coerceIn(0, buckets.lastIndex)
                if (bucketsListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                    bucketsListState.scrollToItem(targetIdx)
                    withFrameNanos { }
                }
                for (attempt in 0 until 6) {
                    if (runCatching { activeBucketFocus.requestFocus() }.isSuccess) break
                    withFrameNanos { }
                }
            }
        }
    }
    val focusRightUtilityTool: () -> Boolean = {
        when {
            episodes.size > 1 -> runCatching { sortToggleFocus.requestFocus() }.isSuccess
            episodes.size > 12 -> runCatching { modeToggleFocus.requestFocus() }.isSuccess
            else -> false
        }
    }

    val shiftBucket: (Int) -> Unit = { delta ->
        if (buckets.size > 1) {
            val next = (selectedBucketIdx + delta).coerceIn(0, buckets.lastIndex)
            if (next != selectedBucketIdx) {
                selectedBucketIdx = next
                if (bucketStripFocused) {
                    pendingBucketRefocus = true
                } else if (latestPickerHasFocus) {
                    pendingContentRefocus = true
                }
            }
        }
    }
    LaunchedEffect(selectedBucketIdx, pendingBucketRefocus) {
        if (pendingBucketRefocus) {
            pendingBucketRefocus = false
            val targetIdx = selectedBucketIdx.coerceIn(0, (buckets.size - 1).coerceAtLeast(0))
            if (bucketsListState.layoutInfo.visibleItemsInfo.none { it.index == targetIdx }) {
                runCatching { bucketsListState.scrollToItem(targetIdx) }
            }
            for (attempt in 0 until 6) {
                withFrameNanos { }
                if (runCatching { activeBucketFocus.requestFocus() }.isSuccess) break
            }
        }
    }
    LaunchedEffect(selectedBucketIdx, pendingContentRefocus, slice.firstOrNull()?.id) {
        if (pendingContentRefocus) {
            pendingContentRefocus = false
            for (attempt in 0 until 10) {
                withFrameNanos { }
                val ok = runCatching { focusTargetForContent.requestFocus() }.isSuccess
                withFrameNanos { }
                if (ok && latestPickerHasFocus) break
                if (attempt >= 4) delay(16)
            }
        }
    }

    val profile = LocalArkUiProfile.current
    val isCompactMobile = false
    LaunchedEffect(initialFocusOnCurrent, initialFocusTrigger, episodes.size, seasons.size, profile.isTv) {
        if (profile.isTv && initialFocusOnCurrent && (episodes.isNotEmpty() || seasons.isNotEmpty())) {
            val targetReq = if (episodes.isNotEmpty()) focusTargetForContent else activeSeasonFocus
            for (attempt in 0 until 12) {
                withFrameNanos { }
                val ok = runCatching { targetReq.requestFocus() }.isSuccess
                withFrameNanos { }
                if (ok && latestPickerHasFocus) break
                if (attempt >= 4) delay(16)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                pickerHasFocus = it.hasFocus
                onUserFocusChanged?.invoke(it.hasFocus)
            }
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
            val splitBucketsToSecondRow = !compactDrawerStyle && buckets.size > 1 && (seasons.size > 1 || buckets.size > 2)
            val isBucketsLeading = !splitBucketsToSecondRow && seasons.size <= 1 && compactDrawerStyle && buckets.size > 1
            val headerStartPadding = if (isBucketsLeading) {
                (horizontalPadding - 6.dp).coerceAtLeast(0.dp)
            } else {
                horizontalPadding
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                                    onUserInteractInEpisodes()
                                    if (splitBucketsToSecondRow && !utilityToolsFocused) {
                                        focusBucketHeader()
                                        true
                                    } else {
                                        runCatching { focusTargetForContent.requestFocus() }.isSuccess
                                    }
                                }
                                else -> false
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 左侧内容统一放入单一 weight(1f) 容器，杜绝多季+单分段时双 weight 50/50 平分导致排序按钮悬空偏左。
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { if (it.hasFocus) utilityToolsFocused = false },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (seasonPanelOpener != null) {
                            val activeSeason = seasons.getOrNull(selectedSeasonIdx) ?: seasons.first()
                            val activeLabel = activeSeason.parentIndexNumber?.let { "第 $it 季" } ?: activeSeason.name
                            SeasonDropdownPill(
                                text = "$activeLabel · 共 ${seasons.size} 季",
                                trackedRequester = seasonTriggerFocus,
                                fallbackRequester = activeSeasonFocus,
                                onMoveLeft = { true },
                                onMoveRight = {
                                    if (!splitBucketsToSecondRow && buckets.size > 1) {
                                        focusBucketHeader()
                                        true
                                    } else {
                                        focusRightUtilityTool() || true
                                    }
                                },
                                onClick = seasonPanelOpener,
                            )
                        } else if (seasons.size > 1) {
                            LazyRow(
                                state = seasonsListState,
                                modifier = Modifier
                                    .then(
                                        if (!splitBucketsToSecondRow && buckets.size > 1) {
                                            Modifier.weight(1f, fill = false)
                                        } else {
                                            Modifier.fillMaxWidth()
                                        },
                                    )
                                    .arkHorizontalKeyThrottle(),
                                contentPadding = PaddingValues(vertical = 4.dp),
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
                                        modifier = Modifier.onPreviewKeyEvent { ev ->
                                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                            val isFreshPress = ev.nativeKeyEvent.repeatCount == 0
                                            when (ev.key) {
                                                Key.DirectionLeft -> if (sIdx == 0) {
                                                    if (isFreshPress) focusRightUtilityTool()
                                                    true
                                                } else false
                                                Key.DirectionRight -> when {
                                                    sIdx < seasons.lastIndex -> {
                                                        val nextIdx = sIdx + 1
                                                        if (seasonsListState.layoutInfo.visibleItemsInfo.none { it.index == nextIdx }) {
                                                            scope.launch { seasonsListState.scrollToItem(nextIdx) }
                                                        }
                                                        false
                                                    }
                                                    !splitBucketsToSecondRow && buckets.size > 1 -> {
                                                        focusBucketHeader()
                                                        true
                                                    }
                                                    else -> {
                                                        if (isFreshPress) focusRightUtilityTool()
                                                        true
                                                    }
                                                }
                                                else -> false
                                            }
                                        },
                                        onClick = { onSelectSeason(season.id) },
                                    )
                                }
                            }
                            if (!splitBucketsToSecondRow && buckets.size > 1) {
                                Box(
                                    Modifier
                                        .width(1.dp)
                                        .height(18.dp)
                                        .background(CineArkGlassBorderStrong),
                                )
                            }
                        } else if (!compactDrawerStyle) {
                            val seasonLabel = seasons.firstOrNull()?.let { s ->
                                s.parentIndexNumber?.let { "第 $it 季" } ?: s.name
                            } ?: "选集"
                            Text(
                                text = "$seasonLabel · 共 ${episodes.size} 集",
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                            )
                        }

                        if (!splitBucketsToSecondRow && buckets.size > 1) {
                            LazyRow(
                                state = bucketsListState,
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
                                        modifier = Modifier.onPreviewKeyEvent { ev ->
                                            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                            val isFreshPress = ev.nativeKeyEvent.repeatCount == 0
                                            when (ev.key) {
                                                Key.DirectionLeft -> if (idx == 0) {
                                                    if (seasons.size > 1) {
                                                        focusSeasonHeader()
                                                    } else if (isFreshPress) {
                                                        focusRightUtilityTool()
                                                    }
                                                    true
                                                } else false
                                                Key.DirectionRight -> if (idx < buckets.lastIndex) {
                                                    val nextIdx = idx + 1
                                                    if (bucketsListState.layoutInfo.visibleItemsInfo.none { it.index == nextIdx }) {
                                                        scope.launch { bucketsListState.scrollToItem(nextIdx) }
                                                    }
                                                    false
                                                } else {
                                                    if (isFreshPress) focusRightUtilityTool()
                                                    true
                                                }
                                                else -> false
                                            }
                                        },
                                        onFocused = {
                                            if (selectedBucketIdx != idx) selectedBucketIdx = idx
                                        },
                                        onClick = {
                                            selectedBucketIdx = idx
                                            onUserInteractInEpisodes()
                                            if (profile.isTv) runCatching { focusTargetForContent.requestFocus() }
                                        },
                                    )
                                }
                            }
                        }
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
                            modifier = Modifier
                                .onFocusChanged { if (it.hasFocus) utilityToolsFocused = true else if (!headerRowFocused) utilityToolsFocused = false }
                                .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (ev.key) {
                                    Key.DirectionLeft -> {
                                        when {
                                            !splitBucketsToSecondRow && buckets.size > 1 -> focusBucketHeader()
                                            seasons.size > 1 -> focusSeasonHeader()
                                            buckets.size > 1 -> focusBucketHeader()
                                        }
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        if (episodes.size > 12) runCatching { modeToggleFocus.requestFocus() }
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        onUserInteractInEpisodes()
                                        runCatching { focusTargetForContent.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            },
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
                            modifier = Modifier
                                .onFocusChanged { if (it.hasFocus) utilityToolsFocused = true else if (!headerRowFocused) utilityToolsFocused = false }
                                .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (ev.key) {
                                    Key.DirectionLeft -> {
                                        when {
                                            episodes.size > 1 -> runCatching { sortToggleFocus.requestFocus() }
                                            !splitBucketsToSecondRow && buckets.size > 1 -> focusBucketHeader()
                                            seasons.size > 1 -> focusSeasonHeader()
                                            buckets.size > 1 -> focusBucketHeader()
                                        }
                                        true
                                    }
                                    Key.DirectionRight -> true
                                    Key.DirectionDown -> {
                                        onUserInteractInEpisodes()
                                        runCatching { focusTargetForContent.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            },
                            onModeChange = onViewModeChange,
                        )
                    }
                }

                if (splitBucketsToSecondRow) {
                    LazyRow(
                        state = bucketsListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = (horizontalPadding - 6.dp).coerceAtLeast(0.dp))
                            .onFocusChanged { bucketStripFocused = it.hasFocus }
                            .arkHorizontalKeyThrottle()
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionUp -> {
                                        if (seasons.size > 1) {
                                            focusSeasonHeader()
                                        } else {
                                            onMoveUpOut?.invoke()
                                        }
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        onUserInteractInEpisodes()
                                        runCatching { focusTargetForContent.requestFocus() }.isSuccess
                                    }
                                    else -> false
                                }
                            },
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
                                modifier = Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    val isFreshPress = ev.nativeKeyEvent.repeatCount == 0
                                    when (ev.key) {
                                        Key.DirectionLeft -> if (idx == 0) {
                                            if (isFreshPress) focusRightUtilityTool()
                                            true
                                        } else false
                                        Key.DirectionRight -> if (idx < buckets.lastIndex) {
                                            val nextIdx = idx + 1
                                            if (bucketsListState.layoutInfo.visibleItemsInfo.none { it.index == nextIdx }) {
                                                scope.launch { bucketsListState.scrollToItem(nextIdx) }
                                            }
                                            false
                                        } else {
                                            if (isFreshPress) focusRightUtilityTool()
                                            true
                                        }
                                        else -> false
                                    }
                                },
                                onFocused = {
                                    if (selectedBucketIdx != idx) selectedBucketIdx = idx
                                },
                                onClick = {
                                    selectedBucketIdx = idx
                                    onUserInteractInEpisodes()
                                    if (profile.isTv) runCatching { focusTargetForContent.requestFocus() }
                                },
                            )
                        }
                    }
                }
            }
        }

        // 内容区：默认分段剧照模式 / 单击切换 10 列数字网格模式（空季时保留顶栏与可聚焦空态避免丢焦）
        val headerTarget = resolveEpisodeHeaderUpTarget(
            bucketCount = buckets.size,
            seasonCount = seasons.size,
        )
        val hasFocusableHeader = headerTarget != EpisodeHeaderFocusTarget.MOVE_UP_OUT
        val moveUpToHeader: () -> Unit = {
            when (headerTarget) {
                EpisodeHeaderFocusTarget.BUCKET -> focusBucketHeader()
                EpisodeHeaderFocusTarget.SEASON -> focusSeasonHeader()
                EpisodeHeaderFocusTarget.MOVE_UP_OUT -> onMoveUpOut?.invoke()
            }
        }

        if (slice.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 12.dp)
                    .focusRequester(focusTargetForContent)
                    .focusable()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                            moveUpToHeader()
                            true
                        } else false
                    },
            ) {
                Text(
                    text = "本季暂无分集",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CineArkTextBody,
                )
            }
        } else if (viewMode == EpisodeViewMode.GRID) {
            EpisodeNumberGrid(
                slice = slice,
                currentItemId = currentItemId,
                horizontalPadding = horizontalPadding,
                badgeTextForCurrent = badgeTextForCurrent,
                compactDrawerStyle = compactDrawerStyle,
                currentEpFocus = focusTargetForContent,
                currentEpFocusAttachment = externalEntryFocusAttachment,
                returnFocusItemId = returnFocusItemId,
                returnFocusRequester = returnFocusRequester,
                returnFocusAttachment = returnFocusAttachment,
                passThroughUp = passThroughUp,
                onUserInteractInEpisodes = onUserInteractInEpisodes,
                onMoveUpOut = onMoveUpOut,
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
                currentEpFocusAttachment = externalEntryFocusAttachment,
                returnFocusItemId = returnFocusItemId,
                returnFocusRequester = returnFocusRequester,
                returnFocusAttachment = returnFocusAttachment,
                passThroughUp = passThroughUp,
                onUserInteractInEpisodes = onUserInteractInEpisodes,
                onMoveUpOut = onMoveUpOut,
                onSelect = onSelectEpisode,
                onLongClick = onLongClickEpisode,
                onEpisodeFocusChanged = onEpisodeFocusChanged,
                onMoveUpToHeader = if (hasFocusableHeader || onMoveUpOut != null) moveUpToHeader else null,
            )
        }
    }
}

@Composable
internal fun SeasonDropdownPill(
    text: String,
    trackedRequester: TrackedFocusRequester? = null,
    fallbackRequester: FocusRequester? = null,
    onMoveLeft: () -> Boolean = { true },
    onMoveRight: () -> Boolean = { false },
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && LocalArkUiProfile.current.useFocusZoom) 1.05f else 1f,
        animationSpec = EpFocusScaleSpec,
        label = "epSeasonDropdownScale",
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
            .background(if (focused) ArkFocusBg else CineArkGlassHighlightStrong)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) CineArkGoldLight else CineArkGoldLight.copy(alpha = 0.55f),
                shape = EpPillShape,
            )
            .then(
                when {
                    trackedRequester != null -> Modifier.trackedFocusRequester(trackedRequester)
                    fallbackRequester != null -> Modifier.focusRequester(fallbackRequester)
                    else -> Modifier
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionLeft -> onMoveLeft()
                    Key.DirectionRight -> onMoveRight()
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "切换分季",
            tint = if (focused) CineArkGoldLight else CineArkGoldLight.copy(alpha = 0.85f),
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun PickerMiniPill(
    text: String,
    selected: Boolean,
    showDot: Boolean = false,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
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
        modifier = modifier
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
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> CineArkGoldLight
                    selected -> CineArkGoldLight.copy(alpha = 0.55f)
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
                    .background(EpAccentGold),
            )
        }
    }
}

@Composable
internal fun EpisodeSortOrderToggle(
    descending: Boolean,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    Row(
        modifier = modifier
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

/** 剧照 / 数字网格单击直切胶囊（与正倒序胶囊统一单步按 OK 即切，免去二次右移）。 */
@Composable
internal fun EpisodeViewModeToggle(
    mode: EpisodeViewMode,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onModeChange: (EpisodeViewMode) -> Unit,
) {
    val isGrid = mode == EpisodeViewMode.GRID
    Row(
        modifier = modifier
            .clip(EpPillShape)
            .background(CineArkGlassHighlight)
            .border(1.dp, EpGlassBorder, EpPillShape)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeSegmentButton(
            label = if (isGrid) "网格" else "剧照",
            icon = if (isGrid) Icons.Rounded.GridView else Icons.Rounded.ViewCarousel,
            selected = isGrid,
            focusRequester = focusRequester,
            onClick = {
                onModeChange(if (isGrid) EpisodeViewMode.CARDS else EpisodeViewMode.GRID)
            },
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
            .then(
                if (focused) Modifier.border(2.dp, CineArkGoldLight, EpPillShape)
                else Modifier,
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
            tint = if (focused) CineArkGoldLight else ArkTextPrimary,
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

