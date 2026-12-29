package app.cineark.tv.feature.library

import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkControlHover
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem

/** 顶部行：大标题（媒体库名）+ 筛选/排序/选项按钮组（手机竖屏自动切换双行紧凑头）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryHeaderRow(
    libraryName: String,
    filterLabel: String,
    sortLabel: String,
    descending: Boolean,
    modifier: Modifier = Modifier,
    showBackButton: Boolean = false,
    compact: Boolean = false,
    canFocus: Boolean = true,
    firstFocusRequester: FocusRequester? = null,
    sortFocusRequester: FocusRequester? = null,
    optionsFocusRequester: FocusRequester? = null,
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
                Text(
                    text = libraryName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = LibraryFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                LibraryIconButton(onClick = onOptionsClick)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryPillButton(
                    text = filterLabel,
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
                    trailingIcon = { tint ->
                        Icon(
                            imageVector = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                            contentDescription = if (descending) "降序" else "升序",
                            tint = tint,
                            modifier = Modifier.size(16.dp),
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
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (showBackButton) {
                ArkCompactBackButton(onClick = onBack)
            }
            Text(
                text = libraryName,
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp),
                fontWeight = FontWeight.Bold,
                color = LibraryFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.size(24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .focusProperties {
                    enter = { if (!canFocus) FocusRequester.Cancel else FocusRequester.Default }
                }
                .focusGroup(),
        ) {
            LibraryPillButton(
                text = filterLabel,
                canFocus = canFocus,
                modifier = if (firstFocusRequester != null) Modifier.focusRequester(firstFocusRequester) else Modifier,
                leadingIcon = { tint ->
                    Icon(
                        imageVector = Icons.Filled.FilterList,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = onFilterClick,
            )
            LibraryPillButton(
                text = sortLabel,
                canFocus = canFocus,
                modifier = if (sortFocusRequester != null) Modifier.focusRequester(sortFocusRequester) else Modifier,
                trailingIcon = { tint ->
                    Icon(
                        imageVector = if (descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                        contentDescription = if (descending) "降序" else "升序",
                        tint = tint,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = onSortClick,
            )
            LibraryIconButton(
                canFocus = canFocus,
                modifier = if (optionsFocusRequester != null) Modifier.focusRequester(optionsFocusRequester) else Modifier,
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
    firstFocus: FocusRequester?,
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
) {
    when (panel) {
        LibrarySidePanel.SORT -> {
            LibraryPanelRow(
                label = "排序方向",
                subtitle = if (descending) "降序" else "升序",
                focusRequester = firstFocus,
                onClick = onToggleDirection,
            )
            LibrarySortBy.entries.forEach { option ->
                LibraryPanelRow(
                    label = option.label,
                    selected = sortBy == option,
                    onClick = { onSelectSort(option) },
                )
            }
        }
        LibrarySidePanel.FILTER -> {
            Text("状态", style = MaterialTheme.typography.labelLarge, color = LibrarySubFg)
            LIBRARY_STATUS_FILTERS.forEachIndexed { idx, st ->
                LibraryPanelRow(
                    label = st.label,
                    checkedBox = statusFilter == st,
                    focusRequester = if (idx == 0) firstFocus else null,
                    onClick = { onSelectStatus(st) },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("类型", style = MaterialTheme.typography.labelLarge, color = LibrarySubFg)
            LibraryPanelRow(
                label = "全部类型",
                selected = typeFilter == null,
                onClick = { onSelectType(null) },
            )
            LIBRARY_TYPE_FILTERS.forEach { t ->
                LibraryPanelRow(
                    label = itemTypeLabel(t),
                    selected = typeFilter == t,
                    onClick = { onSelectType(t) },
                )
            }
        }
        LibrarySidePanel.OPTIONS -> {
            LibraryPanelRow(
                label = "排序",
                subtitle = "${sortBy.label} · ${if (descending) "降序" else "升序"}",
                trailing = ">",
                focusRequester = firstFocus,
                onClick = { onSwitchPanel(LibrarySidePanel.SORT) },
            )
            LibraryPanelRow(
                label = "筛选",
                subtitle = filterSummaryText,
                trailing = ">",
                onClick = { onSwitchPanel(LibrarySidePanel.FILTER) },
            )
            LibraryPanelToggleRow(
                label = "合并合集",
                subtitle = "将同合集影片合并显示",
                checked = collapseCollections,
                onToggle = onToggleCollapseCollections,
            )
        }
    }
}

/** 右侧悬空面板（宽 280dp）。 */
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
    onSelectSort: (LibrarySortBy) -> Unit,
    onToggleDirection: () -> Unit,
    onSelectStatus: (LibraryStatusFilter) -> Unit,
    onSelectType: (ItemType?) -> Unit,
    onToggleCollapseCollections: (Boolean) -> Unit,
    onSwitchPanel: (LibrarySidePanel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(panel) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { firstFocus.requestFocus() }.isSuccess) break
        }
    }
    val title = when (panel) {
        LibrarySidePanel.FILTER -> "筛选"
        LibrarySidePanel.SORT -> "排序"
        LibrarySidePanel.OPTIONS -> "媒体库选项"
    }
    Column(
        modifier
            .width(304.dp)
            .fillMaxHeight()
            .padding(24.dp)
            .clip(LibraryPanelShape)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, LibraryPanelShape)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .clickable(enabled = false) {}
            .padding(horizontal = 20.dp, vertical = 22.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = LibraryFg)
        Spacer(Modifier.height(4.dp))
        LibraryPanelContent(
            panel = panel,
            sortBy = sortBy,
            descending = descending,
            statusFilter = statusFilter,
            typeFilter = typeFilter,
            collapseCollections = collapseCollections,
            filterSummaryText = filterSummaryText,
            firstFocus = firstFocus,
            onSelectSort = onSelectSort,
            onToggleDirection = onToggleDirection,
            onSelectStatus = onSelectStatus,
            onSelectType = onSelectType,
            onToggleCollapseCollections = onToggleCollapseCollections,
            onSwitchPanel = onSwitchPanel,
        )
    }
}

@Composable
internal fun LibraryPanelRow(
    label: String,
    subtitle: String? = null,
    selected: Boolean = false,
    checkedBox: Boolean? = null,
    trailing: String? = null,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val focusBrush = remember {
        Brush.linearGradient(
            colors = listOf(
                app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.GradientStart,
                app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.GradientEnd,
            ),
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(LibraryRowShape)
            .then(
                if (focused) Modifier.background(focusBrush, LibraryRowShape)
                else Modifier.background(Color.Transparent, LibraryRowShape),
            )
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) CineArkGoldLight.copy(alpha = 0.90f) else Color.Transparent,
                shape = LibraryRowShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (focused) Color.White else LibraryFg,
                maxLines = 1,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.SubtitleText else LibrarySubFg,
                    maxLines = 1,
                )
            }
        }
        val rightMark = when {
            checkedBox == true -> "☑"
            checkedBox == false -> "□"
            selected -> "✓"
            trailing != null -> trailing
            else -> ""
        }
        if (rightMark.isNotEmpty()) {
            Text(
                rightMark,
                style = MaterialTheme.typography.bodyLarge,
                color = if (focused || selected || checkedBox == true) CineArkGoldLight else LibraryFg,
            )
        }
    }
}

@Composable
internal fun LibraryPanelToggleRow(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val focusBrush = remember {
        Brush.linearGradient(
            colors = listOf(
                app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.GradientStart,
                app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.GradientEnd,
            ),
        )
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(LibraryRowShape)
            .then(
                if (focused) Modifier.background(focusBrush, LibraryRowShape)
                else Modifier.background(Color.Transparent, LibraryRowShape),
            )
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) CineArkGoldLight.copy(alpha = 0.90f) else Color.Transparent,
                shape = LibraryRowShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onToggle(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (focused) Color.White else LibraryFg,
                maxLines = 1,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.SubtitleText else LibrarySubFg,
                    maxLines = 1,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ArkFocusText,
                checkedTrackColor = ArkAccentGold,
                uncheckedThumbColor = ArkTextSecondary,
                uncheckedTrackColor = CineArkControlHover,
            ),
        )
    }
}

/** 药丸按钮（高 48dp，全圆角）：聚焦高对比反白。 */
@Composable
internal fun LibraryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
    leadingIcon: (@Composable (Color) -> Unit)? = null,
    trailingIcon: (@Composable (Color) -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val contentColor = if (focused) LibraryFocusFg else LibraryFg
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(LibraryPillShape)
            .background(if (focused) LibraryFocusBg else LibraryPillBg)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties { this.canFocus = canFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leadingIcon?.invoke(contentColor)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
        )
        trailingIcon?.invoke(if (focused) LibraryFocusFg else LibrarySubFg)
    }
}

/** 圆形图标按钮（库选项，48×48dp）：聚焦高对比反白。 */
@Composable
internal fun LibraryIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    canFocus: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(LibraryPillShape)
            .background(if (focused) LibraryFocusBg else LibraryPillBg)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusProperties { this.canFocus = canFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = "媒体库选项",
            tint = if (focused) LibraryFocusFg else LibraryFg,
            modifier = Modifier.size(26.dp),
        )
    }
}

/** 海报卡（2:3 比例，5 列）：Coil 海报加载 + 角标/评分 + 聚光灯聚焦描边缩放；下方居中片名 + 年份。 */
@Composable
internal fun LibraryPosterCard(
    item: LibraryItem,
    modifier: Modifier = Modifier,
    gridFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    ArkMediaCard(
        title = item.cardTitleText(),
        subtitle = item.cardSubtitleText(),
        imageUrl = item.imageTag,
        aspectRatio = 2f / 3f,
        cardWidth = null,
        placeholderBrush = LIBRARY_PLACEHOLDER_BRUSHES.getValue(item.type),
        optimizeMaxWidth = 400,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        rowFocused = gridFocused,
        alwaysShowCaption = true,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "媒体库选项",
        modifier = modifier,
    )
}

