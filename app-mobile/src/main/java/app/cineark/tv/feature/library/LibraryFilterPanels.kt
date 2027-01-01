package app.cineark.tv.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CinemaCircleIconButton
import app.cineark.tv.core.ui.theme.CinemaGlassPanelBrush
import app.cineark.tv.core.ui.theme.CinemaGoldButtonBrush
import app.cineark.tv.core.ui.theme.CinemaStatusPill
import app.cineark.tv.feature.server.ItemType

private val LibTabTrackShape = RoundedCornerShape(12.dp)
private val LibTabItemShape = RoundedCornerShape(9.dp)
private val LibResetActionShape = RoundedCornerShape(9.dp)

/** 顶部行：大标题（媒体库名 + 条目数）+ 筛选/排序/调校选项按钮组。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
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
    showBackButton: Boolean = false,
    compact: Boolean = false,
    canFocus: Boolean = true,
    firstFocusRequester: FocusRequester? = null,
    onBack: () -> Unit = {},
    onFilterClick: () -> Unit,
    onSortClick: () -> Unit,
    onOptionsClick: () -> Unit,
) {
    if (compact) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showBackButton) {
                    ArkCompactBackButton(onClick = onBack)
                }
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = libraryName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = LibraryFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (itemCount > 0) {
                        CinemaStatusPill(
                            text = "$itemCount 项",
                            tint = ArkTextSecondary,
                            containerColor = Color.White.copy(alpha = 0.08f),
                            borderColor = CineArkGlassBorder,
                        )
                    }
                }
                LibraryIconButton(
                    highlighted = optionsHighlighted,
                    onClick = onOptionsClick,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryPillButton(
                    text = filterLabel,
                    active = filterActive,
                    compact = true,
                    leadingIcon = { tint ->
                        Icon(
                            imageVector = Icons.Filled.FilterList,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = onFilterClick,
                )
                LibraryPillButton(
                    text = sortLabel,
                    compact = true,
                    trailingIcon = { tint ->
                        Icon(
                            imageVector = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                            contentDescription = if (descending) "降序" else "升序",
                            tint = tint,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                    onClick = onSortClick,
                )
            }
        }
        return
    }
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
            if (showBackButton) {
                ArkCompactBackButton(onClick = onBack)
            }
            Text(
                text = libraryName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = LibraryFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (itemCount > 0) {
                CinemaStatusPill(
                    text = "$itemCount 项",
                    tint = ArkTextSecondary,
                    containerColor = Color.White.copy(alpha = 0.08f),
                    borderColor = CineArkGlassBorder,
                )
            }
        }
        Spacer(Modifier.size(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .focusProperties {
                    enter = { if (!canFocus) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            LibraryPillButton(
                text = filterLabel,
                active = filterActive,
                canFocus = canFocus,
                modifier = if (firstFocusRequester != null) Modifier.focusRequester(firstFocusRequester) else Modifier,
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
                canFocus = canFocus,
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
                highlighted = optionsHighlighted,
                canFocus = canFocus,
                onClick = onOptionsClick,
            )
        }
    }
}

/** 媒体库控制台主体：顶部分段切换（选项 / 筛选 / 排序）+ 图标化/Chip 化内容，告别纯字符符号。 */
@OptIn(ExperimentalLayoutApi::class)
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
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
    onClearFilters: () -> Unit = {},
) {
    val hasActiveFilter = statusFilter != LibraryStatusFilter.ALL || typeFilter != null

    // 顶部 3 段式玻璃导航条（选项 / 筛选 / 排序）
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(LibTabTrackShape)
            .background(CineArkBg.copy(alpha = 0.85f), LibTabTrackShape)
            .border(1.dp, CineArkGlassBorder, LibTabTrackShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val tabs = listOf(
            LibrarySidePanel.OPTIONS to "选项",
            LibrarySidePanel.FILTER to if (hasActiveFilter) "筛选 ·" else "筛选",
            LibrarySidePanel.SORT to "排序",
        )
        tabs.forEach { (tabPanel, tabLabel) ->
            val selected = panel == tabPanel
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(LibTabItemShape)
                    .then(
                        if (selected) Modifier.background(CinemaGoldButtonBrush, LibTabItemShape)
                        else Modifier.background(Color.Transparent, LibTabItemShape),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSwitchPanel(tabPanel) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tabLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) ArkFocusText else ArkTextSecondary,
                    maxLines = 1,
                )
            }
        }
    }

    Spacer(Modifier.height(4.dp))

    when (panel) {
        LibrarySidePanel.OPTIONS -> {
            LibraryPanelSectionLabel("当前视图策略")
            LibrarySummaryJumpCard(
                title = "排序方式",
                subtitle = "${sortBy.label} · ${if (descending) "降序" else "升序"}",
                icon = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                iconTint = CineArkGoldLight,
                accentColor = CineArkPrimary,
                warm = false,
                subtitleHighlighted = true,
                focusRequester = firstFocus,
                onClick = { onSwitchPanel(LibrarySidePanel.SORT) },
            )
            LibrarySummaryJumpCard(
                title = "筛选条件",
                subtitle = if (hasActiveFilter) filterSummaryText else "未筛选（显示全部内容）",
                icon = Icons.Filled.FilterList,
                iconTint = if (hasActiveFilter) CineArkGoldLight else CineArkInfoSoft,
                accentColor = if (hasActiveFilter) CineArkPrimary else CineArkInfo,
                warm = hasActiveFilter,
                subtitleHighlighted = hasActiveFilter,
                onClick = { onSwitchPanel(LibrarySidePanel.FILTER) },
            )
            Spacer(Modifier.height(4.dp))
            LibraryPanelSectionLabel("显示偏好")
            LibraryPanelToggleRow(
                label = "合并合集",
                subtitle = "将同合集影片合并显示",
                checked = collapseCollections,
                onToggle = onToggleCollapseCollections,
            )
        }

        LibrarySidePanel.SORT -> {
            LibraryPanelSectionLabel("排列方向")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryDirectionCard(
                    label = "降序排列",
                    icon = Icons.Filled.ArrowDownward,
                    selected = descending,
                    focusRequester = firstFocus,
                    onClick = { if (!descending) onToggleDirection() },
                    modifier = Modifier.weight(1f),
                )
                LibraryDirectionCard(
                    label = "升序排列",
                    icon = Icons.Filled.ArrowUpward,
                    selected = !descending,
                    onClick = { if (descending) onToggleDirection() },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(4.dp))
            LibraryPanelSectionLabel("排序依据")
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LibrarySortBy.availableOptions(isPlaylistContainer).forEach { option ->
                    LibrarySortOptionRow(
                        label = option.label,
                        selected = sortBy == option,
                        onClick = { onSelectSort(option) },
                    )
                }
            }
        }

        LibrarySidePanel.FILTER -> {
            LibraryPanelSectionLabel("观看状态")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LIBRARY_STATUS_FILTERS.chunked(2).forEachIndexed { rowIdx, rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEachIndexed { colIdx, st ->
                            LibraryStatusChipCard(
                                label = st.label,
                                selected = statusFilter == st,
                                focusRequester = if (rowIdx == 0 && colIdx == 0) firstFocus else null,
                                onClick = { onSelectStatus(st) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            LibraryPanelSectionLabel("内容类型")
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryTypeChip(
                    label = "全部类型",
                    selected = typeFilter == null,
                    onClick = { onSelectType(null) },
                )
                LIBRARY_TYPE_FILTERS.forEach { t ->
                    LibraryTypeChip(
                        label = itemTypeLabel(t),
                        selected = typeFilter == t,
                        onClick = { onSelectType(t) },
                    )
                }
            }
            if (hasActiveFilter) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(LibChipShape)
                        .background(CineArkGlassHighlight, LibChipShape)
                        .border(1.dp, CineArkGlassBorder, LibChipShape)
                        .arkInteractive(onClick = onClearFilters),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "清除全部筛选",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = CineArkGoldLight,
                    )
                }
            }
        }
    }
}

/** 平板/横屏右侧悬空毛玻璃控制台（宽 344dp）。 */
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
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
    onClearFilters: () -> Unit = {},
    onResetAll: () -> Unit = {},
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(panel) { runCatching { firstFocus.requestFocus() } }
    Column(
        modifier
            .displayCutoutPadding()
            .navigationBarsPadding()
            .width(344.dp)
            .fillMaxHeight()
            .padding(20.dp)
            .clip(LibraryPanelShape)
            .background(CinemaGlassPanelBrush, LibraryPanelShape)
            .border(1.dp, CineArkGlassBorder, LibraryPanelShape)
            .pointerInput(Unit) { detectTapGestures {} }
            .padding(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "媒体库选项",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = LibraryFg,
                )
                if (itemCount > 0) {
                    Text(
                        text = "当前命中 $itemCount 部影视条目",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArkTextSecondary,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canReset) {
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(LibResetActionShape)
                            .background(CineArkGlassHighlight, LibResetActionShape)
                            .border(1.dp, CineArkGlassBorder, LibResetActionShape)
                            .arkInteractive(onClick = onResetAll)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "重置",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = CineArkGoldLight,
                        )
                    }
                }
                CinemaCircleIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "关闭",
                    onClick = onDismiss,
                    size = 32.dp,
                    iconSize = 17.dp,
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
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
                onSelectSort = onSelectSort,
                onToggleDirection = onToggleDirection,
                onSelectStatus = onSelectStatus,
                onSelectType = onSelectType,
                onToggleCollapseCollections = onToggleCollapseCollections,
                onSwitchPanel = onSwitchPanel,
                onClearFilters = onClearFilters,
            )
        }
    }
}
