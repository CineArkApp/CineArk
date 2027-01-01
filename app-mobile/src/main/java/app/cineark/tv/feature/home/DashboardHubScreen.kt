package app.cineark.tv.feature.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveLibraryDirectoryColumns
import app.cineark.tv.core.ui.adaptive.resolveLibraryGridColumns
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkSurface
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.DashboardLibraryTileBrush
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.ResumePillShape
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalHistoryShelf
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

/** 影库「媒体库」子栏中的单服媒体库分组数据。 */
@Immutable
data class HubServerLibrariesSection(
    val server: MediaServer,
    val views: List<MediaLibraryView>,
    val rawViewsCount: Int = views.size,
    val loading: Boolean = false,
    val error: String? = null,
)

/** 影库二级子栏（严格按使用频率排序：观看记录 · 媒体库 · 收藏）。 */
internal val HUB_SUB_TABS: List<Pair<DashboardTab, String>> = listOf(
    DashboardTab.HISTORY to "观看记录",
    DashboardTab.LIBRARY to "媒体库",
    DashboardTab.FAVORITES to "收藏",
)

internal fun isDashboardHubTab(tab: DashboardTab): Boolean = tab != DashboardTab.HOME

/** 规范化记忆的服务器筛选 ID：若原服务器已移除或进入单服隔离态，自动回落为 null（全部服务器）。 */
internal fun resolveEffectiveHubServerFilter(
    selectedServerId: String?,
    servers: List<MediaServer>,
): String? {
    if (servers.size <= 1) return null
    val id = selectedServerId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return id.takeIf { candidate -> servers.any { it.id == candidate } }
}

/** 构造影库筛选下拉的文案（`全部` 或当前筛选服务器名）。 */
internal fun formatHubServerFilterLabel(
    effectiveServerId: String?,
    servers: List<MediaServer>,
): String {
    if (effectiveServerId == null) return "全部"
    val srv = servers.firstOrNull { it.id == effectiveServerId } ?: return "全部"
    return personalServerDisplayName(srv)
}

/**
 * 影库全服列表过滤（核心规则）：
 * - 指定单服时仅保留该服；
 * - 选中「全部服务器」时，自动隐藏 0 条且无错误/未加载中的空服务器区块，避免页面出现空标题。
 */
internal fun <T> filterHubServerSections(
    sections: List<T>,
    effectiveServerId: String?,
    serverIdOf: (T) -> String,
    isEmptyNonError: (T) -> Boolean,
): List<T> {
    if (effectiveServerId != null) {
        return sections.filter { serverIdOf(it) == effectiveServerId }
    }
    return sections.filterNot(isEmptyNonError)
}

private val HubSegContainerShape = RoundedCornerShape(16.dp)
private val HubSegPillShape = RoundedCornerShape(12.dp)
private val HubFilterChipShape = RoundedCornerShape(percent = 50)
private val HubDropdownRowShape = RoundedCornerShape(11.dp)
private val HubDropdownTagShape = RoundedCornerShape(6.dp)

@Composable
internal fun MobileDashboardHubContent(
    selectedSubTab: DashboardTab,
    onSelectSubTab: (DashboardTab) -> Unit,
    servers: List<MediaServer>,
    activeServerId: String?,
    selectedServerFilterId: String?,
    onSelectServerFilterId: (String?) -> Unit,
    historyShelf: PersonalHistoryShelf,
    favoritesShelf: PersonalFavoritesShelf,
    librarySections: List<HubServerLibrariesSection>,
    cardAppearance: DashboardCardAppearance,
    historyGridState: LazyGridState = rememberLazyGridState(),
    libraryGridState: LazyGridState = rememberLazyGridState(),
    favoritesGridState: LazyGridState = rememberLazyGridState(),
    onPersonalClick: (PersonalCard) -> Unit,
    onPersonalMoreClick: (PersonalCard, app.cineark.tv.feature.state.PersonalFeed) -> Unit,
    onOpenServerLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onManageServerLibraries: ((MediaServer) -> Unit)? = null,
    onRetryHistoryServer: (String) -> Unit,
    onRetryFavoritesServer: (String) -> Unit,
    onRetryLibraryServer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val directoryColumns = resolveLibraryDirectoryColumns(profile)
    val favoriteGridCells = resolveLibraryGridColumns(profile)?.let(GridCells::Fixed)
        ?: GridCells.Adaptive(dimens.libraryMinCellWidth)
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPad = 104.dp + navBarBottom
    val marginH = dimens.pageMarginHorizontal

    val effectiveServers = remember(servers, historyShelf.servers, favoritesShelf.servers, librarySections) {
        when {
            servers.isNotEmpty() -> servers
            librarySections.isNotEmpty() -> librarySections.map { it.server }
            historyShelf.servers.isNotEmpty() -> historyShelf.servers
            else -> favoritesShelf.servers
        }
    }
    val effectiveFilterId = remember(selectedServerFilterId, effectiveServers) {
        resolveEffectiveHubServerFilter(selectedServerFilterId, effectiveServers)
    }
    val showServerDropdown = effectiveServers.size > 1
    var showServerMenu by remember { mutableStateOf(false) }
    var hubRootOriginInWindow by remember { mutableStateOf(Offset.Zero) }
    var filterChipBoundsInWindow by remember { mutableStateOf<Rect?>(null) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (showServerMenu) 180f else 0f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "hubServerChevron",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) hubRootOriginInWindow = coords.positionInWindow()
            },
    ) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .horizontalDisplayCutoutPadding()
            .padding(top = compactTopSafe),
    ) {
        // 方案 A：顶部标题行（左「影库」，右极简服务器下拉）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = marginH),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "影库",
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp),
                fontWeight = FontWeight.Bold,
                color = ArkTextPrimary,
                maxLines = 1,
            )
            if (showServerDropdown) {
                Row(
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            if (coords.isAttached) filterChipBoundsInWindow = coords.boundsInWindow()
                        }
                        .clip(HubFilterChipShape)
                        .background(if (showServerMenu) CineArkGlassFillWarm else CineArkGlassHighlight)
                        .border(
                            width = 0.8.dp,
                            color = if (showServerMenu) CineArkPrimary.copy(alpha = 0.52f) else CineArkGlassBorder,
                            shape = HubFilterChipShape,
                        )
                        .arkInteractive(onClick = { showServerMenu = !showServerMenu })
                        .padding(start = 11.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (effectiveFilterId == null) CineArkGoldLight else CineArkPrimary),
                    )
                    Text(
                        text = formatHubServerFilterLabel(effectiveFilterId, effectiveServers),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (showServerMenu) CineArkGoldLight else ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 132.dp),
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "筛选服务器",
                        tint = if (showServerMenu) CineArkGoldLight else ArkTextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 三段式子栏：观看记录 · 媒体库 · 收藏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = marginH)
                .clip(HubSegContainerShape)
                .background(CineArkSurface)
                .border(0.8.dp, Color.White.copy(alpha = 0.10f), HubSegContainerShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HUB_SUB_TABS.forEach { (tab, label) ->
                val selected = selectedSubTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(HubSegPillShape)
                        .then(
                            if (selected) {
                                Modifier
                                    .background(CineArkGlassFillWarm, HubSegPillShape)
                                    .border(0.8.dp, CineArkPrimary.copy(alpha = 0.45f), HubSegPillShape)
                            } else {
                                Modifier
                            },
                        )
                        .arkInteractive(onClick = { onSelectSubTab(tab) })
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) CineArkGoldLight else ArkTextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 主体纯纵向滚动网格（零嵌套横滑）
        when (selectedSubTab) {
            DashboardTab.HISTORY -> MobileHubHistoryGrid(
                shelf = historyShelf,
                effectiveFilterId = effectiveFilterId,
                activeServerId = activeServerId,
                showSectionHeaders = showServerDropdown && effectiveFilterId == null,
                columns = GridCells.Fixed(directoryColumns),
                gridState = historyGridState,
                marginH = marginH,
                bottomPad = bottomPad,
                cardAppearance = cardAppearance,
                onItemClick = onPersonalClick,
                onItemMoreClick = { card -> onPersonalMoreClick(card, app.cineark.tv.feature.state.PersonalFeed.RESUME) },
                onRetryServer = onRetryHistoryServer,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            DashboardTab.LIBRARY -> MobileHubLibrariesGrid(
                sections = librarySections,
                effectiveFilterId = effectiveFilterId,
                activeServerId = activeServerId,
                showSectionHeaders = showServerDropdown && effectiveFilterId == null,
                columns = GridCells.Fixed(directoryColumns),
                gridState = libraryGridState,
                marginH = marginH,
                bottomPad = bottomPad,
                cardAppearance = cardAppearance,
                onOpenLibraryView = onOpenServerLibraryView,
                onManageServerLibraries = onManageServerLibraries,
                onRetryServer = onRetryLibraryServer,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> MobileHubFavoritesGrid(
                shelf = favoritesShelf,
                effectiveFilterId = effectiveFilterId,
                activeServerId = activeServerId,
                showSectionHeaders = showServerDropdown && effectiveFilterId == null,
                columns = favoriteGridCells,
                gridState = favoritesGridState,
                marginH = marginH,
                bottomPad = bottomPad,
                cardAppearance = cardAppearance,
                onItemClick = onPersonalClick,
                onItemMoreClick = { card -> onPersonalMoreClick(card, app.cineark.tv.feature.state.PersonalFeed.FAVORITES) },
                onRetryServer = onRetryFavoritesServer,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    if (showServerMenu && showServerDropdown) {
        val localChipRect = filterChipBoundsInWindow?.let { r ->
            Rect(
                left = r.left - hubRootOriginInWindow.x,
                top = r.top - hubRootOriginInWindow.y,
                right = r.right - hubRootOriginInWindow.x,
                bottom = r.bottom - hubRootOriginInWindow.y,
            )
        }
        MobileHubServerDropdownOverlay(
            anchorRect = localChipRect,
            servers = effectiveServers,
            activeServerId = activeServerId,
            effectiveFilterId = effectiveFilterId,
            onSelectServerFilterId = { id ->
                onSelectServerFilterId(id)
                showServerMenu = false
            },
            onDismiss = { showServerMenu = false },
        )
    }
    }
}

@Composable
private fun MobileHubServerDropdownOverlay(
    anchorRect: Rect?,
    servers: List<MediaServer>,
    activeServerId: String?,
    effectiveFilterId: String?,
    onSelectServerFilterId: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    ArkBackHandler(enabled = true, onBack = { latestOnDismiss() })
    val density = LocalDensity.current
    val gapPx = with(density) { 8.dp.roundToPx() }
    val marginHPx = with(density) { 14.dp.roundToPx() }
    val bottomSafePx = with(density) {
        (WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp).roundToPx()
    }

    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val animProgress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "hubServerDropdownEnter",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(55f),
    ) {
        // 轻压暗背板并拦截穿透滑动，点击任意空白即收起
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = animProgress }
                .background(CineArkScrimSolid.copy(alpha = 0.28f))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val up = waitForUpOrCancellation()
                        if (up != null) {
                            up.consume()
                            latestOnDismiss()
                        }
                    }
                },
        )

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                Box(
                    propagateMinConstraints = true,
                    modifier = Modifier
                        .widthIn(min = 128.dp, max = 232.dp)
                        .graphicsLayer {
                            alpha = animProgress
                            val s = 0.92f + 0.08f * animProgress
                            scaleX = s
                            scaleY = s
                            transformOrigin = TransformOrigin(0.92f, 0f)
                        }
                        .shadow(
                            elevation = 22.dp,
                            shape = CineArkFloatingCardShape,
                            ambientColor = Color.Black.copy(alpha = 0.72f),
                            spotColor = Color.Black.copy(alpha = 0.82f),
                        )
                        .clip(CineArkFloatingCardShape)
                        .background(CineArkFloatingCardBgBrush, CineArkFloatingCardShape)
                        .background(CineArkFloatingCardTopGlowBrush, CineArkFloatingCardShape)
                        .border(0.9.dp, CineArkFloatingCardBorderBrush, CineArkFloatingCardShape)
                        .pointerInput(Unit) { detectTapGestures {} },
                ) {
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        MobileHubServerDropdownRow(
                            title = "全部",
                            badge = "${servers.size}",
                            selected = effectiveFilterId == null,
                            accentDot = CineArkGoldLight,
                            onClick = { onSelectServerFilterId(null) },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                                .height(0.6.dp)
                                .background(CineArkFloatingCardDividerColor),
                        )
                        servers.forEach { srv ->
                            val name = personalServerDisplayName(srv)
                            val isMain = srv.id == activeServerId
                            MobileHubServerDropdownRow(
                                title = name,
                                badge = if (isMain) "主服" else null,
                                selected = effectiveFilterId == srv.id,
                                accentDot = if (isMain) CineArkPrimary else CineArkTextSubtle,
                                onClick = { onSelectServerFilterId(srv.id) },
                            )
                        }
                    }
                }
            },
        ) { measurables, layoutConstraints ->
            val placeable = measurables.first().measure(
                layoutConstraints.copy(minWidth = 0, minHeight = 0),
            )
            val maxX = (layoutConstraints.maxWidth - placeable.width - marginHPx).coerceAtLeast(marginHPx)
            val x = if (anchorRect != null && anchorRect.width > 0f) {
                (anchorRect.right.roundToInt() - placeable.width).coerceIn(marginHPx, maxX)
            } else {
                maxX
            }
            val maxY = (layoutConstraints.maxHeight - placeable.height - bottomSafePx).coerceAtLeast(marginHPx)
            val y = if (anchorRect != null && anchorRect.height > 0f) {
                (anchorRect.bottom.roundToInt() + gapPx).coerceIn(marginHPx, maxY)
            } else {
                marginHPx
            }
            layout(layoutConstraints.maxWidth, layoutConstraints.maxHeight) {
                placeable.placeRelative(x, y)
            }
        }
    }
}

@Composable
private fun MobileHubServerDropdownRow(
    title: String,
    badge: String?,
    selected: Boolean,
    accentDot: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(HubDropdownRowShape)
            .then(
                if (selected) {
                    Modifier
                        .background(CineArkGlassFillWarm, HubDropdownRowShape)
                        .border(0.7.dp, CineArkPrimary.copy(alpha = 0.42f), HubDropdownRowShape)
                } else {
                    Modifier
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (selected) CineArkGoldLight else accentDot.copy(alpha = 0.72f)),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) CineArkGoldLight else CineArkOnDark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .clip(HubDropdownTagShape)
                    .background(
                        if (selected) CineArkPrimary.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 13.sp),
                    fontWeight = FontWeight.Medium,
                    color = if (selected) CineArkGoldLight else ArkTextSecondary,
                    maxLines = 1,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = CineArkGoldLight,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** 极简克制的服务器分组眉标（无 Emoji、无粗重底框）。 */
@Composable
private fun HubServerSectionHeader(
    serverName: String,
    isMainServer: Boolean,
    countLabel: String?,
    errorMessage: String? = null,
    retrying: Boolean = false,
    onRetry: (() -> Unit)? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    topSpace: androidx.compose.ui.unit.Dp = 6.dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topSpace, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .then(
                        if (isMainServer) Modifier.background(CineArkBeamBrush)
                        else Modifier.background(ArkTextSecondary.copy(alpha = 0.35f)),
                    ),
            )
            Text(
                text = serverName,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isMainServer) {
                Text(
                    text = "· 主服",
                    style = MaterialTheme.typography.labelSmall,
                    color = CineArkGoldLight.copy(alpha = 0.82f),
                    maxLines = 1,
                )
            }
            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = personalSectionErrorText(errorMessage),
                    style = MaterialTheme.typography.labelSmall,
                    color = ArkTextSecondary.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
        if (!errorMessage.isNullOrBlank() && onRetry != null) {
            PersonalFrostedRetryButton(retrying = retrying, onClick = onRetry)
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!countLabel.isNullOrBlank()) {
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = CineArkTextSubtle,
                        maxLines = 1,
                    )
                }
                if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                    Box(
                        modifier = Modifier
                            .clip(HubFilterChipShape)
                            .background(CineArkGlassHighlight, HubFilterChipShape)
                            .border(0.8.dp, CineArkGlassBorder, HubFilterChipShape)
                            .arkInteractive(onClick = onActionClick)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = CineArkGoldLight,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileHubHistoryGrid(
    shelf: PersonalHistoryShelf,
    effectiveFilterId: String?,
    activeServerId: String?,
    showSectionHeaders: Boolean,
    columns: GridCells,
    gridState: LazyGridState,
    marginH: androidx.compose.ui.unit.Dp,
    bottomPad: androidx.compose.ui.unit.Dp,
    cardAppearance: DashboardCardAppearance,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onRetryServer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleSections = remember(shelf.sections, effectiveFilterId) {
        filterHubServerSections(
            sections = shelf.sections,
            effectiveServerId = effectiveFilterId,
            serverIdOf = { it.server.id },
            isEmptyNonError = { it.cards.isEmpty() && !it.isError },
        )
    }
    if (visibleSections.isEmpty() || visibleSections.all { it.cards.isEmpty() && !it.isError }) {
        HubEmptyState(
            text = if (shelf.loading) "正在加载观看记录…" else "暂无观看记录",
            loading = shelf.loading,
            bottomPad = bottomPad,
            modifier = modifier,
        )
        return
    }
    LazyVerticalGrid(
        state = gridState,
        columns = columns,
        contentPadding = PaddingValues(start = marginH, end = marginH, top = 4.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier,
    ) {
        visibleSections.forEachIndexed { secIdx, section ->
            if (showSectionHeaders || section.isError) {
                item(
                    key = "hist_hdr_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    HubServerSectionHeader(
                        serverName = personalServerDisplayName(section.server, section.cards),
                        isMainServer = section.server.id == activeServerId,
                        countLabel = if (section.cards.isNotEmpty()) "${section.cards.size} 项" else null,
                        errorMessage = if (section.isError) section.errorMessage ?: "连接超时" else null,
                        retrying = section.retrying,
                        onRetry = if (section.isError) ({ onRetryServer(section.server.id) }) else null,
                        topSpace = if (secIdx == 0) 2.dp else 10.dp,
                    )
                }
            }
            itemsIndexed(
                items = section.cards,
                key = { _, card -> "hub_hist_${section.server.id}_${card.key}" },
            ) { _, card ->
                PersonalResumeCard(
                    card = card,
                    cardWidth = null,
                    rowFocused = false,
                    cardAppearance = cardAppearance,
                    onClick = { onItemClick(card) },
                    onMoreClick = { onItemMoreClick(card) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun MobileHubLibrariesGrid(
    sections: List<HubServerLibrariesSection>,
    effectiveFilterId: String?,
    activeServerId: String?,
    showSectionHeaders: Boolean,
    columns: GridCells,
    gridState: LazyGridState,
    marginH: androidx.compose.ui.unit.Dp,
    bottomPad: androidx.compose.ui.unit.Dp,
    cardAppearance: DashboardCardAppearance,
    onOpenLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onManageServerLibraries: ((MediaServer) -> Unit)? = null,
    onRetryServer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleSections = remember(sections, effectiveFilterId) {
        filterHubServerSections(
            sections = sections,
            effectiveServerId = effectiveFilterId,
            serverIdOf = { it.server.id },
            isEmptyNonError = { it.views.isEmpty() && it.rawViewsCount == 0 && it.error.isNullOrBlank() && !it.loading },
        )
    }
    val anyLoading = visibleSections.any { it.loading && it.views.isEmpty() }
    val allEmpty = visibleSections.all { it.views.isEmpty() && it.rawViewsCount == 0 && it.error.isNullOrBlank() }
    if (visibleSections.isEmpty() || allEmpty) {
        HubEmptyState(
            text = if (anyLoading || sections.isEmpty()) "正在加载媒体库…" else "暂无媒体库",
            loading = anyLoading || sections.isEmpty(),
            bottomPad = bottomPad,
            modifier = modifier,
        )
        return
    }
    LazyVerticalGrid(
        state = gridState,
        columns = columns,
        contentPadding = PaddingValues(start = marginH, end = marginH, top = 4.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier,
    ) {
        visibleSections.forEachIndexed { secIdx, section ->
            val canManage = onManageServerLibraries != null && section.rawViewsCount > 0 && section.error.isNullOrBlank()
            if (showSectionHeaders || !section.error.isNullOrBlank() || canManage) {
                item(
                    key = "lib_hdr_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    HubServerSectionHeader(
                        serverName = personalServerDisplayName(section.server),
                        isMainServer = section.server.id == activeServerId,
                        countLabel = when {
                            section.views.isNotEmpty() -> "${section.views.size} 个库"
                            section.rawViewsCount > 0 -> "已全部隐藏"
                            else -> null
                        },
                        errorMessage = section.error,
                        retrying = section.loading,
                        onRetry = if (!section.error.isNullOrBlank()) ({ onRetryServer(section.server.id) }) else null,
                        actionLabel = if (canManage) "管理" else null,
                        onActionClick = if (canManage) ({ onManageServerLibraries?.invoke(section.server) }) else null,
                        topSpace = if (secIdx == 0) 2.dp else 10.dp,
                    )
                }
            }
            if (section.loading && section.views.isEmpty()) {
                item(
                    key = "lib_loading_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            color = CineArkPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "正在加载媒体库…",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary,
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = section.views,
                    key = { _, view -> "hub_lib_${section.server.id}_${view.id}" },
                ) { _, view ->
                    FullScreenLibraryCoverCard(
                        view = view,
                        gridFocused = false,
                        cardGlowEnabled = cardAppearance.cardGlowEnabled,
                        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                        focusScale = 1.03f,
                        focusRequester = null,
                        onMoveUp = null,
                        blockDown = false,
                        onClick = { onOpenLibraryView(section.server, view) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileHubFavoritesGrid(
    shelf: PersonalFavoritesShelf,
    effectiveFilterId: String?,
    activeServerId: String?,
    showSectionHeaders: Boolean,
    columns: GridCells,
    gridState: LazyGridState,
    marginH: androidx.compose.ui.unit.Dp,
    bottomPad: androidx.compose.ui.unit.Dp,
    cardAppearance: DashboardCardAppearance,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onRetryServer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleSections = remember(shelf.sections, effectiveFilterId) {
        filterHubServerSections(
            sections = shelf.sections,
            effectiveServerId = effectiveFilterId,
            serverIdOf = { it.server.id },
            isEmptyNonError = { section ->
                section.rows.none { r ->
                    r.type != app.cineark.tv.feature.server.ItemType.EPISODE &&
                        r.cards.any { c -> c.item.type != app.cineark.tv.feature.server.ItemType.EPISODE }
                } && !section.isError
            },
        )
    }
    if (visibleSections.isEmpty() || visibleSections.all { section ->
            section.rows.none { r ->
                r.type != app.cineark.tv.feature.server.ItemType.EPISODE &&
                    r.cards.any { c -> c.item.type != app.cineark.tv.feature.server.ItemType.EPISODE }
            } && !section.isError
        }
    ) {
        HubEmptyState(
            text = if (shelf.loading) "正在加载收藏…" else "暂无收藏",
            loading = shelf.loading,
            bottomPad = bottomPad,
            modifier = modifier,
        )
        return
    }
    LazyVerticalGrid(
        state = gridState,
        columns = columns,
        contentPadding = PaddingValues(start = marginH, end = marginH, top = 4.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier,
    ) {
        visibleSections.forEachIndexed { secIdx, section ->
            val cards = section.rows
                .filterNot { it.type == app.cineark.tv.feature.server.ItemType.EPISODE }
                .flatMap { it.cards }
                .filterNot { it.item.type == app.cineark.tv.feature.server.ItemType.EPISODE }
            if (showSectionHeaders || section.isError) {
                item(
                    key = "fav_hdr_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    HubServerSectionHeader(
                        serverName = personalServerDisplayName(section.server, cards),
                        isMainServer = section.server.id == activeServerId,
                        countLabel = if (cards.isNotEmpty()) "${cards.size} 项" else null,
                        errorMessage = if (section.isError) section.errorMessage ?: "连接超时" else null,
                        retrying = section.retrying,
                        onRetry = if (section.isError) ({ onRetryServer(section.server.id) }) else null,
                        topSpace = if (secIdx == 0) 2.dp else 10.dp,
                    )
                }
            }
            itemsIndexed(
                items = cards,
                key = { _, card -> "hub_fav_${section.server.id}_${card.key}" },
            ) { _, card ->
                PersonalFavoritePosterCard(
                    card = card,
                    cardWidth = null,
                    rowFocused = false,
                    cardAppearance = cardAppearance,
                    isLandscape = false,
                    onClick = { onItemClick(card) },
                    onMoreClick = { onItemMoreClick(card) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun HubEmptyState(
    text: String,
    loading: Boolean,
    bottomPad: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(bottom = bottomPad),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(
                    color = CineArkPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = CineArkTextDim.copy(alpha = 0.95f),
            )
        }
    }
}

private val LibraryGridCardScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.38f to CineArkBg.copy(alpha = 0.30f),
        1.0f to CineArkBg.copy(alpha = 0.92f),
    ),
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FullScreenLibraryCoverCard(
    view: MediaLibraryView,
    gridFocused: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    focusScale: Float,
    focusRequester: FocusRequester?,
    onMoveUp: (() -> Unit)?,
    blockDown: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val optimizedUrl = remember(view.imageUrl) {
        optimizeCardImageUrl(view.imageUrl, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    var loadFailed by remember(optimizedUrl) { mutableStateOf(false) }
    val highlighted = focused || (profile.useHoverEffects && hovered)

    Box(
        modifier = modifier
            .zIndex(if (highlighted) 1f else 0f)
            .aspectRatio(2f / 1f)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (blockDown) down = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .then(
                if (onMoveUp != null) {
                    Modifier.onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                            onMoveUp()
                            true
                        } else {
                            false
                        }
                    }
                } else {
                    Modifier
                },
            )
            .arkInteractive(
                onClick = onClick,
                interactionSource = interactionSource,
            )
            .arkCardHighlight(
                focused = focused,
                hovered = hovered,
                pressed = pressed,
                scale = focusScale,
                shape = ArkCardShape,
                imageUrl = optimizedUrl,
                enableGlow = cardGlowEnabled,
                enableBreathing = cardBorderBreathingEnabled,
                dimmed = gridFocused && !focused,
            )
            .background(DashboardLibraryTileBrush, ArkCardShape)
            .clip(ArkCardShape),
    ) {
        if (!optimizedUrl.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = optimizedUrl,
                contentDescription = view.name,
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    ImagePaletteExtractor.cacheFromCoilImageAsync(optimizedUrl, success.result.image)
                },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LibraryGridCardScrimBrush),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 14.dp)
                    .width(24.dp)
                    .height(2.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkBeamBrush),
            )
        }

        Text(
            text = view.name,
            style = if (profile.isMobileLayout) {
                MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp)
            } else {
                MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp)
            },
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) CineArkGoldLight else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
        )

        if (highlighted) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(CineArkPrimary.copy(alpha = 0.85f)),
            )
        }
    }
}
