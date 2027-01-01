package app.cineark.tv.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkHintGrey
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassDivider
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CinemaAccentPurple
import app.cineark.tv.core.ui.theme.CinemaGlassPanelBrush
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBorder
import app.cineark.tv.core.ui.theme.CinemaGlassWarmBrush
import app.cineark.tv.core.ui.theme.CinemaIconBadge
import app.cineark.tv.core.ui.theme.CinemaWarmText
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackedFocusRequester
import app.cineark.tv.core.ui.theme.CinemaPanelBottomFadeBrush
import app.cineark.tv.core.ui.theme.CinemaPanelTopFadeBrush
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.feature.server.ItemType
import kotlinx.coroutines.launch

private val LibTabTrackShape = RoundedCornerShape(13.dp)
private val LibTabItemShape = RoundedCornerShape(10.dp)

/** TV 端媒体库顶栏：大标题 + 数量徽章 + 筛选/排序/调校选项毛玻璃按钮组（无返回箭头）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryHeaderRow(
    libraryName: String,
    filterLabel: String,
    sortLabel: String,
    descending: Boolean,
    modifier: Modifier = Modifier,
    itemCount: Int = 0,
    filterActive: Boolean = false,
    optionsHighlighted: Boolean = false,
    hintText: String? = null,
    @Suppress("UNUSED_PARAMETER") showBackButton: Boolean = false,
    @Suppress("UNUSED_PARAMETER") compact: Boolean = false,
    canFocus: Boolean = true,
    firstFocusRequester: TrackedFocusRequester? = null,
    sortFocusRequester: TrackedFocusRequester? = null,
    optionsFocusRequester: TrackedFocusRequester? = null,
    @Suppress("UNUSED_PARAMETER") onBack: () -> Unit = {},
    onFilterClick: () -> Unit,
    onSortClick: () -> Unit,
    onOptionsClick: () -> Unit,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Text(
                text = libraryName,
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp),
                fontWeight = FontWeight.Bold,
                color = LibraryFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (itemCount > 0 || filterActive) {
                CinemaStatusPill(
                    text = "$itemCount 项",
                    tint = ArkTextSecondary,
                )
            }
        }
        Spacer(Modifier.size(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .focusProperties {
                    enter = { if (!canFocus) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            if (!hintText.isNullOrBlank()) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = ArkHintGrey,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            LibraryPillButton(
                text = filterLabel,
                active = filterActive,
                canFocus = canFocus,
                modifier = Modifier.trackedFocusRequester(firstFocusRequester),
                leadingIcon = { tint ->
                    Icon(
                        imageVector = Icons.Filled.FilterList,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(17.dp),
                    )
                },
                onClick = onFilterClick,
            )
            LibraryPillButton(
                text = sortLabel,
                active = false,
                canFocus = canFocus,
                modifier = Modifier.trackedFocusRequester(sortFocusRequester),
                trailingIcon = { tint ->
                    Icon(
                        imageVector = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                        contentDescription = if (descending) "降序" else "升序",
                        tint = tint,
                        modifier = Modifier.size(17.dp),
                    )
                },
                onClick = onSortClick,
            )
            LibraryIconButton(
                active = optionsHighlighted,
                canFocus = canFocus,
                modifier = Modifier.trackedFocusRequester(optionsFocusRequester),
                onClick = onOptionsClick,
            )
        }
    }
}

@Composable
internal fun LibraryPanelContent(
    panel: LibrarySidePanel,
    sortBy: LibrarySortBy,
    descending: Boolean,
    statusFilter: LibraryStatusFilter,
    typeFilter: ItemType?,
    collapseCollections: Boolean,
    filterSummaryText: String,
    isPlaylistContainer: Boolean = false,
    firstFocus: FocusRequester?,
    onFirstControlFocused: (() -> Unit)? = null,
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
    @Suppress("UNUSED_PARAMETER") onClearFilters: () -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (panel) {
            LibrarySidePanel.OPTIONS -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LibraryOptionsNavRow(
                        icon = Icons.Rounded.SwapVert,
                        iconTint = CineArkGoldLight,
                        title = "排序",
                        subtitle = "${sortBy.label} · ${if (descending) "降序" else "升序"}",
                        focusRequester = firstFocus,
                        onFocused = onFirstControlFocused,
                        onClick = { onSwitchPanel(LibrarySidePanel.SORT) },
                    )
                    LibraryOptionsNavRow(
                        icon = Icons.Rounded.FilterList,
                        iconTint = CineArkInfo,
                        title = "筛选",
                        subtitle = filterSummaryText,
                        onClick = { onSwitchPanel(LibrarySidePanel.FILTER) },
                    )
                    LibraryPanelToggleRow(
                        icon = Icons.Rounded.Layers,
                        iconTint = CinemaAccentPurple,
                        label = "合并合集",
                        subtitle = "将同合集影片合并显示",
                        checked = collapseCollections,
                        onToggle = onToggleCollapseCollections,
                    )
                }
            }

            LibrarySidePanel.FILTER -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "观看状态",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = LibrarySubFg,
                    )
                    LIBRARY_STATUS_FILTERS.chunked(2).forEachIndexed { rowIdx, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEachIndexed { colIdx, st ->
                                LibraryFilterChip(
                                    label = st.label,
                                    selected = statusFilter == st,
                                    focusRequester = if (rowIdx == 0 && colIdx == 0) firstFocus else null,
                                    onFocused = if (rowIdx == 0) onFirstControlFocused else null,
                                    onClick = { onSelectStatus(st) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "内容类型",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = LibrarySubFg,
                    )
                    val typeOptions: List<Pair<String, ItemType?>> =
                        listOf("全部类型" to null) + LIBRARY_TYPE_FILTERS.map { itemTypeLabel(it) to it }
                    typeOptions.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEach { (label, t) ->
                                LibraryFilterChip(
                                    label = label,
                                    selected = typeFilter == t,
                                    onClick = { onSelectType(t) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            LibrarySidePanel.SORT -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "排序方向",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = LibrarySubFg,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LibraryDirectionCard(
                            label = "降序",
                            icon = Icons.Filled.ArrowDownward,
                            selected = descending,
                            focusRequester = firstFocus,
                            onFocused = onFirstControlFocused,
                            onClick = { if (!descending) onToggleDirection() },
                            modifier = Modifier.weight(1f),
                        )
                        LibraryDirectionCard(
                            label = "升序",
                            icon = Icons.Filled.ArrowUpward,
                            selected = !descending,
                            onFocused = onFirstControlFocused,
                            onClick = { if (descending) onToggleDirection() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "排序依据",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = LibrarySubFg,
                    )
                    LibrarySortBy.availableOptions(isPlaylistContainer).forEach { option ->
                        LibrarySortOptionRow(
                            label = option.label,
                            selected = sortBy == option,
                            onClick = { onSelectSort(option) },
                        )
                    }
                }
            }
        }
    }
}

/** TV 端右侧影院毛玻璃调校控制台（宽 344dp，无关闭 X 按钮，由遥控器返回键关闭）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryRightPanel(
    panel: LibrarySidePanel,
    sortBy: LibrarySortBy,
    descending: Boolean,
    statusFilter: LibraryStatusFilter,
    typeFilter: ItemType?,
    collapseCollections: Boolean,
    filterSummaryText: String,
    itemCount: Int = 0,
    canReset: Boolean = false,
    isPlaylistContainer: Boolean = false,
    playlistLocalSortTruncated: Boolean = false,
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
    onClearFilters: () -> Unit = {},
    onResetAll: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    var panelHasFocus by remember { mutableStateOf(false) }
    val latestPanelHasFocus by rememberUpdatedState(panelHasFocus)
    var everHadFocus by remember(panel) { mutableStateOf(false) }
    LaunchedEffect(panel) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { firstFocus.requestFocus() }.isSuccess) {
                withFrameNanos { }
                if (latestPanelHasFocus) break
            }
        }
    }
    LaunchedEffect(panelHasFocus, canReset) {
        if (panelHasFocus) {
            everHadFocus = true
        } else if (everHadFocus) {
            // 若面板内当前聚焦控件动态卸载（如「重置」或「清空筛选」），自动将焦点救回首项，防止遥控器失灵。
            for (attempt in 0 until 8) {
                withFrameNanos { }
                if (latestPanelHasFocus) break
                if (runCatching { firstFocus.requestFocus() }.isSuccess) {
                    withFrameNanos { }
                    if (latestPanelHasFocus) break
                }
            }
        }
    }
    val panelScope = rememberCoroutineScope()
    Column(
        modifier
            .padding(top = 28.dp, bottom = 28.dp, end = 32.dp, start = 20.dp)
            .width(336.dp)
            .fillMaxHeight()
            .clip(LibraryPanelShape)
            .background(CinemaGlassPanelBrush, LibraryPanelShape)
            .border(1.dp, CineArkGlassBorder, LibraryPanelShape)
            .onFocusChanged { panelHasFocus = it.hasFocus }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CinemaIconBadge(
                icon = Icons.Rounded.Tune,
                tint = CineArkGoldLight,
                size = 34.dp,
                iconSize = 18.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "媒体库选项",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    fontWeight = FontWeight.Bold,
                    color = LibraryFg,
                )
                Text(
                    text = "共 $itemCount 项",
                    style = MaterialTheme.typography.labelSmall,
                    color = LibrarySubFg,
                )
            }
            if (canReset) {
                LibraryMiniActionChip(
                    text = "重置",
                    onClick = {
                        // 「重置」点击后 canReset 变为 false 导致自身卸载，先回落焦点到当前页签首项。
                        runCatching { firstFocus.requestFocus() }
                        onResetAll()
                    },
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(CineArkGlassDivider),
        )
        LibraryPanelTabBar(
            activePanel = panel,
            filterActive = statusFilter != LibraryStatusFilter.ALL || typeFilter != null,
            onSelect = onSwitchPanel,
        )
        if (playlistLocalSortTruncated) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CineArkGlassHighlight, LibTabItemShape)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "片单超过 1,000 项，本地排序与筛选仅作用于前 1,000 项",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = CineArkGoldLight,
                    maxLines = 2,
                )
            }
        }
        val contentScrollState = rememberScrollState()
        LaunchedEffect(panel) {
            contentScrollState.scrollTo(0)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(contentScrollState)
                    .padding(top = 4.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LibraryPanelContent(
                    panel = panel,
                    sortBy = sortBy,
                    descending = descending,
                    statusFilter = statusFilter,
                    typeFilter = typeFilter,
                    collapseCollections = collapseCollections,
                    filterSummaryText = filterSummaryText,
                    isPlaylistContainer = isPlaylistContainer,
                    firstFocus = firstFocus,
                    onFirstControlFocused = {
                        if (contentScrollState.value > 0) {
                            panelScope.launch { contentScrollState.animateScrollTo(0) }
                        }
                    },
                    onSelectSort = onSelectSort,
                    onToggleDirection = onToggleDirection,
                    onSelectStatus = onSelectStatus,
                    onSelectType = onSelectType,
                    onToggleCollapseCollections = onToggleCollapseCollections,
                    onSwitchPanel = onSwitchPanel,
                    onClearFilters = onClearFilters,
                )
            }
            if (contentScrollState.canScrollBackward) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(26.dp)
                        .background(CinemaPanelTopFadeBrush),
                )
            }
            if (contentScrollState.canScrollForward) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(CinemaPanelBottomFadeBrush),
                )
            }
        }
    }
}

@Composable
private fun LibraryPanelTabBar(
    activePanel: LibrarySidePanel,
    filterActive: Boolean = false,
    onSelect: (LibrarySidePanel) -> Unit,
) {
    val tabs = remember(filterActive) {
        listOf(
            LibrarySidePanel.OPTIONS to "选项",
            LibrarySidePanel.FILTER to if (filterActive) "筛选 ·" else "筛选",
            LibrarySidePanel.SORT to "排序",
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.05f), LibTabTrackShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { (tab, label) ->
            val selected = activePanel == tab
            var focused by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .then(
                        when {
                            focused -> Modifier
                                .background(ArkFocusBg, LibTabItemShape)
                                .border(2.dp, CineArkGoldLight, LibTabItemShape)
                            selected -> Modifier
                                .background(CinemaGlassWarmBrush, LibTabItemShape)
                                .border(1.dp, CinemaGlassWarmBorder, LibTabItemShape)
                            else -> Modifier.background(Color.Transparent, LibTabItemShape)
                        },
                    )
                    .onFocusChanged { focused = it.isFocused || it.hasFocus }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelect(tab) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        focused -> ArkFocusText
                        selected -> CinemaWarmText
                        else -> ArkTextSecondary
                    },
                    maxLines = 1,
                )
            }
        }
    }
}
