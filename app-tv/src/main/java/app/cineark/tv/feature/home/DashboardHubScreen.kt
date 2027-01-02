package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.arkVerticalEdgeFade
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.ui.theme.CineArkSurface
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.OverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import app.cineark.tv.core.ui.theme.trackedFocusRequester
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFavoritesServerSection
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import app.cineark.tv.feature.state.PersonalHistoryShelf
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

internal const val HUB_HISTORY_SECTION_KEY = "hub_history"
internal const val HUB_LIBRARY_SECTION_KEY = "hub_library"
internal const val HUB_FAVORITES_SECTION_KEY = "hub_favorites"

/** TV 影库「媒体库」子栏的单服媒体库分组数据。 */
@Immutable
data class HubServerLibrariesSection(
    val server: MediaServer,
    val views: List<MediaLibraryView>,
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

internal fun resolveEffectiveHubServerFilter(
    selectedServerId: String?,
    servers: List<MediaServer>,
): String? {
    if (servers.size <= 1) return null
    val id = selectedServerId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return id.takeIf { candidate -> servers.any { it.id == candidate } }
}

internal fun formatHubServerFilterLabel(
    effectiveServerId: String?,
    servers: List<MediaServer>,
): String {
    if (effectiveServerId == null) return "全部"
    val srv = servers.firstOrNull { it.id == effectiveServerId } ?: return "全部"
    return personalServerDisplayName(srv)
}

internal const val TV_HUB_GRID_TOP_PIVOT_DP = 20f

internal data class HubVisibleGridSlot(
    val flatIndex: Int,
    val offsetX: Int,
    val offsetY: Int,
    val height: Int,
)

/**
 * 影库网格动态纵向枢轴（归一化 dp）：
 * - 当聚焦卡片位于多服务器分组标题正下方第一行时，预留分组标题 + 行距（约 80dp，随字体缩放微调），完整露出服务器标题；
 * - 同组内第 2、3… 行以及单服/已筛选模式对齐网格顶部 20dp，上方零残缺进度条且同屏完整展示两整行卡片。
 */
internal fun resolveHubGridPivotDp(
    belowSectionHeader: Boolean,
    fontScale: Float = 1f,
): Dp {
    if (!belowSectionHeader) return TV_HUB_GRID_TOP_PIVOT_DP.dp
    val clampedFont = fontScale.coerceIn(0.90f, 1.15f)
    return (56f + 24f * clampedFont).dp
}

/**
 * 从当前可见网格项中解析按 ↓ 进入网格时应落焦的「当前可见首卡」扁平索引：
 * - 跳过非可聚焦的分组标题项；
 * - 优先选择顶部完整位于视口内（`offsetY >= -16`）的最左上可聚焦项，避免误选顶部被裁切一半的残行；
 * - 若视口内暂无顶部未裁切项（如极矮窗口），回退至当前可见区域内首个可聚焦项；仍无则返回 null。
 */
internal fun resolveHubVisibleEntryFlatIndex(
    visibleSlots: List<HubVisibleGridSlot>,
    focusableFlatIndices: Set<Int>,
): Int? {
    if (visibleSlots.isEmpty() || focusableFlatIndices.isEmpty()) return null
    val focusableVisible = visibleSlots
        .filter { it.flatIndex in focusableFlatIndices }
        .sortedWith(compareBy<HubVisibleGridSlot> { it.offsetY }.thenBy { it.offsetX })
    if (focusableVisible.isEmpty()) return null
    return focusableVisible.firstOrNull { it.offsetY >= -16 }?.flatIndex
        ?: focusableVisible.firstOrNull { it.offsetY + it.height / 2 > 0 }?.flatIndex
        ?: focusableVisible.first().flatIndex
}

private fun LazyGridState.resolveVisibleEntryIndex(
    focusableFlatIndices: Set<Int>,
    fallbackIndex: Int,
): Int {
    val visibleSlots = layoutInfo.visibleItemsInfo.map { info ->
        HubVisibleGridSlot(
            flatIndex = info.index,
            offsetX = info.offset.x,
            offsetY = info.offset.y,
            height = info.size.height,
        )
    }
    return resolveHubVisibleEntryFlatIndex(visibleSlots, focusableFlatIndices) ?: fallbackIndex
}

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

private val TvHubSegContainerShape = RoundedCornerShape(percent = 50)
private val TvHubSegPillShape = RoundedCornerShape(percent = 50)
private val TvHubPopoverShape = RoundedCornerShape(18.dp)
private val TvHubPopoverRowShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun TvDashboardHubContent(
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
    contentFocusRequester: FocusRequester,
    historyGridState: LazyGridState = rememberLazyGridState(),
    libraryGridState: LazyGridState = rememberLazyGridState(),
    favoritesGridState: LazyGridState = rememberLazyGridState(),
    hasModal: Boolean = false,
    modalReturnGate: OverlayReturnFocusGate? = null,
    returnFocus: DashboardReturnFocus? = null,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    onPersonalClick: (PersonalCard) -> Unit,
    onPersonalMoreClick: (PersonalCard, PersonalFeed) -> Unit,
    onOpenServerLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onOpenLibraryLayout: ((String?) -> Unit)? = null,
    onRetryHistoryServer: (String) -> Unit,
    onRetryFavoritesServer: (String) -> Unit,
    onRetryLibraryServer: (String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onServerPopoverTopBarBlockedChanged: (Boolean) -> Unit = {},
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val marginH = dimens.pageMarginHorizontal
    val scope = rememberCoroutineScope()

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
    var showServerPopover by remember { mutableStateOf(false) }
    var manageLayoutWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    val segRequesters = remember { HUB_SUB_TABS.associate { (tab, _) -> tab to FocusRequester() } }
    val manageLayoutButtonFocus = rememberTrackedFocusRequester()
    val filterButtonFocus = rememberTrackedFocusRequester()
    val firstContentFocus = rememberTrackedFocusRequester()
    val firstContentRequester = firstContentFocus.requester
    val returnCardFocus = rememberTrackedFocusRequester()
    val popoverFirstRequester = remember { FocusRequester() }
    val manageLayoutButtonRequester = manageLayoutButtonFocus.requester
    val filterButtonRequester = filterButtonFocus.requester
    val returnCardFocusRequester = returnCardFocus.requester
    // 常驻影库子栏右侧：避免从「媒体库」经「收藏」向右寻焦时因 400ms 自动切栏导致按钮消失不可达
    val showManageLayoutButton = onOpenLibraryLayout != null

    val activeGridStateForSubTab = when (selectedSubTab) {
        DashboardTab.HISTORY -> historyGridState
        DashboardTab.LIBRARY -> libraryGridState
        else -> favoritesGridState
    }

    var focusedRowNeedsHeaderClearance by remember(selectedSubTab) { mutableStateOf(false) }

    val focusGridContentFromSubBar: () -> Boolean = {
        if (firstContentFocus.isAttached && runCatching { firstContentRequester.requestFocus() }.isSuccess) {
            true
        } else if (activeGridStateForSubTab.layoutInfo.totalItemsCount > 0) {
            scope.launch {
                if (activeGridStateForSubTab.layoutInfo.visibleItemsInfo.isEmpty()) {
                    activeGridStateForSubTab.scrollToItem(0)
                }
                withFrameNanos { }
                for (attempt in 0 until 6) {
                    if (firstContentFocus.isAttached && runCatching { firstContentRequester.requestFocus() }.isSuccess) break
                    if (attempt == 2) activeGridStateForSubTab.scrollToItem(0)
                    delay(16)
                }
            }
            true
        } else {
            false
        }
    }

    // 次级标签（观看记录 / 媒体库 / 收藏）仅在显式按确认键时切换，避免向右经过「收藏」去工具栏时误切页。

    var pendingModalReturnFocus by remember { mutableStateOf<DashboardReturnFocus?>(null) }
    var activeReturnFocus by remember { mutableStateOf<DashboardReturnFocus?>(returnFocus) }
    val nextReturnSeed = returnFocus ?: pendingModalReturnFocus
    if (nextReturnSeed != null && nextReturnSeed != activeReturnFocus) {
        activeReturnFocus = nextReturnSeed
    }

    val expectedSectionKey = when (selectedSubTab) {
        DashboardTab.HISTORY -> HUB_HISTORY_SECTION_KEY
        DashboardTab.LIBRARY -> HUB_LIBRARY_SECTION_KEY
        else -> HUB_FAVORITES_SECTION_KEY
    }
    val pendingReturnTarget = (returnFocus ?: pendingModalReturnFocus)?.takeIf { it.sectionKey == expectedSectionKey }
    val activeReturnForTab = activeReturnFocus?.takeIf { it.sectionKey == expectedSectionKey }
    val activeReturnKeyForTab = activeReturnForTab?.itemKey
    val activeReturnFallbackIdxForTab = activeReturnForTab?.fallbackIndex
    var wasModalForLayout by remember { mutableStateOf(false) }
    var hubGridFocused by remember { mutableStateOf(false) }
    val latestHubGridFocused by rememberUpdatedState(hubGridFocused)
    var lastFocusedHubCardKey by remember(selectedSubTab) { mutableStateOf<String?>(null) }

    modalReturnGate?.setReturnTargetProvider {
        when {
            pendingModalReturnFocus != null || pendingReturnTarget != null -> returnCardFocus
            wasModalForLayout -> manageLayoutButtonFocus
            else -> null
        }
    }

    // 异步移除卡片（「标为已看 / 整部剧标为已看」在菜单关闭后回包删除卡片）导致当前网格卡片卸载时自动补焦。
    val currentHubCardKeys = remember(selectedSubTab, historyShelf.sections, favoritesShelf.sections, effectiveFilterId) {
        when (selectedSubTab) {
            DashboardTab.HISTORY -> historyShelf.sections
                .filter { effectiveFilterId == null || it.server.id == effectiveFilterId }
                .flatMap { it.cards }.map { it.key }
            DashboardTab.FAVORITES -> favoritesShelf.sections
                .filter { effectiveFilterId == null || it.server.id == effectiveFilterId }
                .flatMap { sec -> sec.rows.flatMap { it.cards } }.map { it.key }
            else -> emptyList()
        }
    }
    LaunchedEffect(currentHubCardKeys, selectedSubTab, hasModal, showServerPopover) {
        if (hasModal || showServerPopover || pendingReturnTarget != null) return@LaunchedEffect
        val trackedKey = lastFocusedHubCardKey ?: return@LaunchedEffect
        if (selectedSubTab == DashboardTab.LIBRARY || trackedKey in currentHubCardKeys) return@LaunchedEffect
        lastFocusedHubCardKey = null
        withFrameNanos { }
        if (latestHubGridFocused) return@LaunchedEffect
        val activeGridState = if (selectedSubTab == DashboardTab.HISTORY) historyGridState else favoritesGridState
        if (currentHubCardKeys.isNotEmpty()) {
            if (returnCardFocus.isAttached && runCatching { returnCardFocusRequester.requestFocus() }.isSuccess) {
                withFrameNanos { }
                if (latestHubGridFocused) return@LaunchedEffect
            }
            activeGridState.scrollToItem(0)
            withFrameNanos { }
            if (runCatching { firstContentRequester.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        val targetSeg = segRequesters[selectedSubTab] ?: segRequesters.getValue(DashboardTab.HISTORY)
        runCatching { targetSeg.requestFocus() }
    }

    LaunchedEffect(
        pendingReturnTarget,
        hasModal,
        showServerPopover,
        selectedSubTab,
        historyShelf.loading,
        favoritesShelf.loading,
        historyShelf.sections.size,
        favoritesShelf.sections.size,
        librarySections.size,
    ) {
        val target = pendingReturnTarget ?: return@LaunchedEffect
        if (hasModal || showServerPopover) return@LaunchedEffect
        val activeGridState = when (selectedSubTab) {
            DashboardTab.HISTORY -> historyGridState
            DashboardTab.LIBRARY -> libraryGridState
            else -> favoritesGridState
        }
        val stillLoading = when (selectedSubTab) {
            DashboardTab.HISTORY -> historyShelf.loading && historyShelf.sections.isEmpty()
            DashboardTab.LIBRARY -> librarySections.isEmpty() || librarySections.all { it.loading && it.views.isEmpty() }
            else -> favoritesShelf.loading && favoritesShelf.sections.isEmpty()
        }
        if (stillLoading) return@LaunchedEffect

        val returnEpoch = modalReturnGate?.currentEpoch() ?: 0
        try {
            withFrameNanos { }
            val showSectionHeaders = showServerDropdown && effectiveFilterId == null
            val targetGridIdx = when (selectedSubTab) {
                DashboardTab.HISTORY -> resolveHubHistoryReturnFlatIndex(
                    sections = historyShelf.sections,
                    effectiveFilterId = effectiveFilterId,
                    showSectionHeaders = showSectionHeaders,
                    targetKey = target.itemKey,
                    fallbackIndex = target.fallbackIndex,
                )
                DashboardTab.LIBRARY -> resolveHubLibraryReturnFlatIndex(
                    sections = librarySections,
                    effectiveFilterId = effectiveFilterId,
                    showSectionHeaders = showSectionHeaders,
                    targetKey = target.itemKey,
                    fallbackIndex = target.fallbackIndex,
                )
                else -> resolveHubFavoritesReturnFlatIndex(
                    sections = favoritesShelf.sections,
                    effectiveFilterId = effectiveFilterId,
                    showSectionHeaders = showSectionHeaders,
                    targetKey = target.itemKey,
                    fallbackIndex = target.fallbackIndex,
                )
            }.coerceAtLeast(0)
            var landed = false
            for (attempt in 0 until 24) {
                val totalItems = activeGridState.layoutInfo.totalItemsCount
                if (totalItems > 0) {
                    val clampedIdx = targetGridIdx.coerceIn(0, totalItems - 1)
                    if (activeGridState.layoutInfo.visibleItemsInfo.none { it.index == clampedIdx }) {
                        activeGridState.scrollToItem(clampedIdx)
                        withFrameNanos { }
                    }
                }
                val ok = runCatching { returnCardFocusRequester.requestFocus() }.isSuccess
                withFrameNanos { }
                if (ok && latestHubGridFocused) {
                    landed = true
                    break
                }
                if (attempt >= 8) delay(16)
            }
            if (!landed) {
                modalReturnGate?.disarmReturn(returnEpoch)
                if (activeGridState.layoutInfo.totalItemsCount > 0) {
                    activeGridState.scrollToItem(0)
                    withFrameNanos { }
                }
                if (runCatching { firstContentRequester.requestFocus() }.isFailure) {
                    val targetSeg = segRequesters[selectedSubTab] ?: segRequesters.getValue(DashboardTab.HISTORY)
                    runCatching { targetSeg.requestFocus() }
                }
            }
            pendingModalReturnFocus = null
            if (returnFocus != null) onReturnFocusConsumed?.invoke()
        } finally {
            modalReturnGate?.disarmReturn(returnEpoch)
        }
    }

    // 正在关闭「栏目管理」弹窗时，将焦点稳妥恢复到「管理栏目」按钮
    LaunchedEffect(hasModal, showManageLayoutButton, pendingModalReturnFocus) {
        if (pendingModalReturnFocus != null) {
            wasModalForLayout = false
        } else if (hasModal && showManageLayoutButton) {
            wasModalForLayout = true
        } else if (!hasModal && wasModalForLayout) {
            val returnEpoch = modalReturnGate?.currentEpoch() ?: 0
            wasModalForLayout = false
            try {
                if (showManageLayoutButton) {
                    withFrameNanos { }
                    runCatching { manageLayoutButtonRequester.requestFocus() }
                }
            } finally {
                modalReturnGate?.disarmReturn(returnEpoch)
            }
        } else if (!hasModal && pendingReturnTarget == null && modalReturnGate?.isAwaitingReturn == true) {
            val returnEpoch = modalReturnGate.currentEpoch()
            withFrameNanos { }
            modalReturnGate.disarmReturn(returnEpoch)
        }
    }

    val focusActiveSegTab: () -> Unit = {
        val target = segRequesters[selectedSubTab] ?: segRequesters.getValue(DashboardTab.HISTORY)
        runCatching { target.requestFocus() }
    }

    val popoverReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = showServerPopover) {
        filterButtonFocus
    }
    var hadServerPopover by remember { mutableStateOf(false) }
    var filterButtonFocused by remember { mutableStateOf(false) }
    val latestFilterButtonFocused by rememberUpdatedState(filterButtonFocused)

    DisposableEffect(Unit) {
        onDispose { onServerPopoverTopBarBlockedChanged(false) }
    }

    // 影库二段式返回：焦点位于网格内容区时，第 1 次按返回先同步退焦至当前次级标签再回顶，避免卡片卸载丢焦；第 2 次再回首页。
    ArkBackHandler(enabled = !hasModal && !showServerPopover && hubGridFocused) {
        focusedRowNeedsHeaderClearance = false
        focusActiveSegTab()
        scope.launch {
            if (activeGridStateForSubTab.firstVisibleItemIndex > 0 ||
                activeGridStateForSubTab.firstVisibleItemScrollOffset > 0
            ) {
                activeGridStateForSubTab.scrollToItem(0)
            }
        }
    }

    ArkBackHandler(enabled = showServerPopover) {
        showServerPopover = false
    }

    LaunchedEffect(showServerPopover) {
        if (showServerPopover) {
            hadServerPopover = true
            onServerPopoverTopBarBlockedChanged(true)
            for (attempt in 0 until 6) {
                yield()
                if (runCatching { popoverFirstRequester.requestFocus() }.isSuccess) break
                delay(16)
            }
        } else if (hadServerPopover) {
            val returnEpoch = popoverReturnGate.currentEpoch()
            hadServerPopover = false
            try {
                withFrameNanos { }
                if (!latestFilterButtonFocused) {
                    for (attempt in 0 until 6) {
                        val ok = runCatching { filterButtonRequester.requestFocus() }.isSuccess
                        withFrameNanos { }
                        if (ok && latestFilterButtonFocused) break
                        delay(16)
                    }
                }
            } finally {
                popoverReturnGate.disarmReturn(returnEpoch)
                onServerPopoverTopBarBlockedChanged(false)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 86.dp)
                .focusProperties {
                    enter = { popoverReturnGate.resolveEnter(showServerPopover) }
                }
                .focusGroup(),
        ) {
            // 方案 A 单行控制条：左三段子栏（观看记录 · 媒体库 · 收藏） + 右极简服务器下拉
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = marginH),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .clip(TvHubSegContainerShape)
                        .background(CineArkSurface)
                        .border(0.8.dp, CineArkGlassBorder, TvHubSegContainerShape)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HUB_SUB_TABS.forEachIndexed { idx, (tab, label) ->
                        val selected = selectedSubTab == tab
                        val selfReq = segRequesters.getValue(tab)
                        val prevReq = HUB_SUB_TABS.getOrNull(idx - 1)?.first?.let { segRequesters[it] }
                        val rightControlReq = when {
                            showServerDropdown -> filterButtonRequester
                            showManageLayoutButton -> manageLayoutButtonRequester
                            else -> null
                        }
                        val nextReq = HUB_SUB_TABS.getOrNull(idx + 1)?.first?.let { segRequesters[it] }
                            ?: rightControlReq
                        TvHubSubTabPill(
                            label = label,
                            selected = selected,
                            onClick = { onSelectSubTab(tab) },
                            modifier = Modifier
                                .focusRequester(selfReq)
                                .then(if (selected) Modifier.focusRequester(contentFocusRequester) else Modifier)
                                .focusProperties {
                                    left = prevReq ?: FocusRequester.Cancel
                                    right = nextReq ?: FocusRequester.Cancel
                                }
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (ev.key) {
                                        Key.DirectionUp -> {
                                            onNavigateUpToTopBar()
                                            true
                                        }
                                        Key.DirectionDown -> focusGridContentFromSubBar()
                                        else -> false
                                    }
                                },
                        )
                    }
                }

                if (showServerDropdown || showManageLayoutButton) {
                    val lastSegReq = segRequesters.getValue(HUB_SUB_TABS.last().first)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showServerDropdown) {
                            TvHubServerFilterPill(
                                label = formatHubServerFilterLabel(effectiveFilterId, effectiveServers),
                                filtered = effectiveFilterId != null,
                                onClick = {
                                    onServerPopoverTopBarBlockedChanged(true)
                                    showServerPopover = true
                                },
                                modifier = Modifier
                                    .trackedFocusRequester(filterButtonFocus)
                                    .onFocusChanged { filterButtonFocused = it.isFocused || it.hasFocus }
                                    .focusProperties {
                                        left = lastSegReq
                                        right = if (showManageLayoutButton) manageLayoutButtonRequester else FocusRequester.Cancel
                                    }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.key) {
                                            Key.DirectionUp -> {
                                                onNavigateUpToTopBar()
                                                true
                                            }
                                            Key.DirectionDown -> focusGridContentFromSubBar()
                                            else -> false
                                        }
                                    },
                            )
                        }
                        if (showManageLayoutButton) {
                            TvHubManageLayoutPill(
                                onClick = {
                                    wasModalForLayout = true
                                    onOpenLibraryLayout?.invoke(effectiveFilterId ?: activeServerId)
                                },
                                modifier = Modifier
                                    .onSizeChanged { manageLayoutWidthPx = it.width }
                                    .trackedFocusRequester(manageLayoutButtonFocus)
                                    .focusProperties {
                                        left = if (showServerDropdown) filterButtonRequester else lastSegReq
                                        right = FocusRequester.Cancel
                                    }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.key) {
                                            Key.DirectionUp -> {
                                                onNavigateUpToTopBar()
                                                true
                                            }
                                            Key.DirectionDown -> focusGridContentFromSubBar()
                                            else -> false
                                        }
                                    },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            val hubGridPivotSpec = rememberArkPivotBringIntoViewSpec(
                pivotOffsetDp = TV_HUB_GRID_TOP_PIVOT_DP.dp,
                pivotOffsetDpProvider = {
                    resolveHubGridPivotDp(
                        belowSectionHeader = focusedRowNeedsHeaderClearance,
                        fontScale = density.fontScale,
                    )
                },
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onFocusChanged { hubGridFocused = it.hasFocus }
                    .arkVerticalEdgeFade(
                        topFadeHeight = 16.dp,
                        bottomFadeHeight = 28.dp,
                        showTopFade = activeGridStateForSubTab.canScrollBackward,
                        showBottomFade = activeGridStateForSubTab.canScrollForward,
                    ),
            ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides hubGridPivotSpec) {
            when (selectedSubTab) {
                DashboardTab.HISTORY -> TvHubHistoryGrid(
                    shelf = historyShelf,
                    effectiveFilterId = effectiveFilterId,
                    activeServerId = activeServerId,
                    showSectionHeaders = showServerDropdown && effectiveFilterId == null,
                    gridState = historyGridState,
                    marginH = marginH,
                    cardAppearance = cardAppearance,
                    firstCardRequester = firstContentRequester,
                    firstCardFocusAttachment = firstContentFocus.attachment,
                    returnFocusItemKey = activeReturnKeyForTab,
                    returnFallbackFlatIndex = activeReturnFallbackIdxForTab,
                    returnCardFocusRequester = returnCardFocusRequester,
                    returnCardFocusAttachment = returnCardFocus.attachment,
                    onMoveUpToSubBar = focusActiveSegTab,
                    onFocusedRowHeaderClearanceChanged = { focusedRowNeedsHeaderClearance = it },
                    onItemClick = { card, flatIdx ->
                        onSaveReturnFocus?.invoke(DashboardReturnFocus(HUB_HISTORY_SECTION_KEY, card.key, flatIdx))
                        onPersonalClick(card)
                    },
                    onItemMoreClick = { card, flatIdx ->
                        val rf = DashboardReturnFocus(HUB_HISTORY_SECTION_KEY, card.key, flatIdx)
                        pendingModalReturnFocus = rf
                        onSaveReturnFocus?.invoke(rf)
                        onPersonalMoreClick(card, PersonalFeed.RESUME)
                    },
                    onRetryServer = onRetryHistoryServer,
                    onBodyCardFocused = onBodyCardFocused,
                    onCardKeyFocused = { key -> lastFocusedHubCardKey = key },
                    modifier = Modifier.fillMaxSize(),
                )
                DashboardTab.LIBRARY -> TvHubLibrariesGrid(
                    sections = librarySections,
                    effectiveFilterId = effectiveFilterId,
                    activeServerId = activeServerId,
                    showSectionHeaders = showServerDropdown && effectiveFilterId == null,
                    gridState = libraryGridState,
                    marginH = marginH,
                    cardAppearance = cardAppearance,
                    firstCardRequester = firstContentRequester,
                    firstCardFocusAttachment = firstContentFocus.attachment,
                    returnFocusItemKey = activeReturnKeyForTab,
                    returnCardFocusRequester = returnCardFocusRequester,
                    returnCardFocusAttachment = returnCardFocus.attachment,
                    onMoveUpToSubBar = focusActiveSegTab,
                    onFocusedRowHeaderClearanceChanged = { focusedRowNeedsHeaderClearance = it },
                    onOpenLibraryView = { srv, view, flatIdx ->
                        onSaveReturnFocus?.invoke(
                            DashboardReturnFocus(HUB_LIBRARY_SECTION_KEY, "${srv.id}:${view.id}", flatIdx),
                        )
                        onOpenServerLibraryView(srv, view)
                    },
                    onRetryServer = onRetryLibraryServer,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> TvHubFavoritesGrid(
                    shelf = favoritesShelf,
                    effectiveFilterId = effectiveFilterId,
                    activeServerId = activeServerId,
                    showSectionHeaders = showServerDropdown && effectiveFilterId == null,
                    gridState = favoritesGridState,
                    marginH = marginH,
                    cardAppearance = cardAppearance,
                    firstCardRequester = firstContentRequester,
                    firstCardFocusAttachment = firstContentFocus.attachment,
                    returnFocusItemKey = activeReturnKeyForTab,
                    returnFallbackFlatIndex = activeReturnFallbackIdxForTab,
                    returnCardFocusRequester = returnCardFocusRequester,
                    returnCardFocusAttachment = returnCardFocus.attachment,
                    onMoveUpToSubBar = focusActiveSegTab,
                    onFocusedRowHeaderClearanceChanged = { focusedRowNeedsHeaderClearance = it },
                    onItemClick = { card, flatIdx ->
                        onSaveReturnFocus?.invoke(DashboardReturnFocus(HUB_FAVORITES_SECTION_KEY, card.key, flatIdx))
                        onPersonalClick(card)
                    },
                    onItemMoreClick = { card, flatIdx ->
                        val rf = DashboardReturnFocus(HUB_FAVORITES_SECTION_KEY, card.key, flatIdx)
                        pendingModalReturnFocus = rf
                        onSaveReturnFocus?.invoke(rf)
                        onPersonalMoreClick(card, PersonalFeed.FAVORITES)
                    },
                    onRetryServer = onRetryFavoritesServer,
                    onBodyCardFocused = onBodyCardFocused,
                    onCardKeyFocused = { key -> lastFocusedHubCardKey = key },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            }
            }
        }

        // TV 可聚焦服务器筛选浮层（锚定在筛选按钮正下方，不遮挡右侧「管理栏目」）
        if (showServerPopover && showServerDropdown) {
            val popoverEndPadding = marginH + if (showManageLayoutButton && manageLayoutWidthPx > 0) {
                with(density) { manageLayoutWidthPx.toDp() } + 8.dp
            } else {
                0.dp
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f)
                    .background(CineArkScrimMedium)
                    .pointerInput(Unit) {
                        detectTapGestures {
                            showServerPopover = false
                        }
                    },
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 136.dp, end = popoverEndPadding)
                        .widthIn(min = 176.dp, max = 280.dp)
                        .width(IntrinsicSize.Max)
                        .clip(TvHubPopoverShape)
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, CineArkGlassBorder, TvHubPopoverShape)
                        .padding(10.dp)
                        .focusProperties { exit = { FocusRequester.Cancel } }
                        .focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "筛选服务器",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 310.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TvHubPopoverOptionRow(
                            title = "全部",
                            subtitle = "共 ${effectiveServers.size} 个服务器",
                            selected = effectiveFilterId == null,
                            modifier = Modifier.focusRequester(popoverFirstRequester),
                            onClick = {
                                onSelectServerFilterId(null)
                                showServerPopover = false
                            },
                        )
                        effectiveServers.forEach { srv ->
                            val name = personalServerDisplayName(srv)
                            val isMain = srv.id == activeServerId
                            TvHubPopoverOptionRow(
                                title = name,
                                subtitle = if (isMain) "当前主服" else null,
                                selected = effectiveFilterId == srv.id,
                                onClick = {
                                    onSelectServerFilterId(srv.id)
                                    showServerPopover = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvHubSubTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onFocusedChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(TvHubSegPillShape)
            .then(
                when {
                    focused -> Modifier
                        .background(ArkFocusBg, TvHubSegPillShape)
                        .border(2.dp, CineArkGoldLight, TvHubSegPillShape)
                    selected -> Modifier
                        .background(CineArkGlassFillWarm, TvHubSegPillShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.52f), TvHubSegPillShape)
                    else -> Modifier
                },
            )
            .onFocusChanged {
                val now = it.isFocused || it.hasFocus
                if (focused != now) {
                    focused = now
                    onFocusedChanged(now)
                }
            }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun TvHubManageLayoutPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(TvHubSegPillShape)
            .then(
                if (focused) {
                    Modifier
                        .background(ArkFocusBg, TvHubSegPillShape)
                        .border(2.dp, CineArkGoldLight, TvHubSegPillShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, TvHubSegPillShape)
                        .border(0.8.dp, CineArkGlassBorder, TvHubSegPillShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "管理栏目",
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun TvHubServerFilterPill(
    label: String,
    filtered: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(TvHubSegPillShape)
            .then(
                when {
                    focused -> Modifier
                        .background(ArkFocusBg, TvHubSegPillShape)
                        .border(2.dp, CineArkGoldLight, TvHubSegPillShape)
                    filtered -> Modifier
                        .background(CineArkGlassFillWarm, TvHubSegPillShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.52f), TvHubSegPillShape)
                    else -> Modifier
                        .background(CineArkGlassHighlight, TvHubSegPillShape)
                        .border(0.8.dp, CineArkGlassBorder, TvHubSegPillShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (focused || filtered) CineArkPrimary else CineArkGoldLight),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (focused || filtered) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp),
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = "筛选服务器",
            tint = if (focused) CineArkGoldLight else ArkTextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun TvHubPopoverOptionRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(TvHubPopoverRowShape)
            .then(
                when {
                    focused -> Modifier
                        .background(ArkFocusBg, TvHubPopoverRowShape)
                        .border(2.dp, CineArkGoldLight, TvHubPopoverRowShape)
                    selected -> Modifier
                        .background(CineArkGlassFillWarm, TvHubPopoverRowShape)
                        .border(0.8.dp, CineArkPrimary.copy(alpha = 0.45f), TvHubPopoverRowShape)
                    else -> Modifier.background(CineArkSurfaceElevated.copy(alpha = 0.72f), TvHubPopoverRowShape)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) ArkFocusText.copy(alpha = 0.75f) else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = if (focused) ArkFocusText else CineArkGoldLight,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun TvHubSectionHeader(
    serverName: String,
    isMainServer: Boolean,
    countLabel: String?,
    errorMessage: String? = null,
    retrying: Boolean = false,
    retryFocusRequester: FocusRequester? = null,
    retryFocusAttachment: FocusAttachmentCounter? = null,
    onRetry: (() -> Unit)? = null,
    onMoveUpToSubBar: (() -> Unit)? = null,
    onRetryFocused: (() -> Unit)? = null,
    topSpace: androidx.compose.ui.unit.Dp = 6.dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topSpace, bottom = 4.dp),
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
                    .width(3.5.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .then(
                        if (isMainServer) Modifier.background(CineArkBeamBrush)
                        else Modifier.background(ArkTextSecondary.copy(alpha = 0.35f)),
                    ),
            )
            Text(
                text = serverName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isMainServer) {
                Text(
                    text = "· 主服",
                    style = MaterialTheme.typography.labelMedium,
                    color = CineArkGoldLight.copy(alpha = 0.85f),
                    maxLines = 1,
                )
            }
            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = personalSectionErrorText(errorMessage),
                    style = MaterialTheme.typography.labelMedium,
                    color = ArkTextSecondary.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
        }
        if (!errorMessage.isNullOrBlank() && onRetry != null) {
            PersonalFrostedRetryButton(
                retrying = retrying,
                focusRequester = retryFocusRequester,
                modifier = Modifier
                    .then(
                        if (retryFocusRequester != null && retryFocusAttachment != null) {
                            Modifier.trackFocusAttachment(retryFocusAttachment)
                        } else Modifier,
                    )
                    .then(
                        if (onRetryFocused != null) {
                            Modifier.onFocusChanged { if (it.isFocused || it.hasFocus) onRetryFocused() }
                        } else Modifier,
                    )
                    .then(
                        if (onMoveUpToSubBar != null) {
                            Modifier.onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                    onMoveUpToSubBar(); true
                                } else false
                            }
                        } else Modifier,
                    ),
                onClick = onRetry,
            )
        } else if (!countLabel.isNullOrBlank()) {
            Text(
                text = countLabel,
                style = MaterialTheme.typography.labelMedium,
                color = CineArkTextSubtle,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TvHubHistoryGrid(
    shelf: PersonalHistoryShelf,
    effectiveFilterId: String?,
    activeServerId: String?,
    showSectionHeaders: Boolean,
    gridState: LazyGridState,
    marginH: androidx.compose.ui.unit.Dp,
    cardAppearance: DashboardCardAppearance,
    firstCardRequester: FocusRequester,
    firstCardFocusAttachment: FocusAttachmentCounter? = null,
    returnFocusItemKey: String?,
    returnFallbackFlatIndex: Int? = null,
    returnCardFocusRequester: FocusRequester,
    returnCardFocusAttachment: FocusAttachmentCounter? = null,
    onMoveUpToSubBar: () -> Unit,
    onFocusedRowHeaderClearanceChanged: (Boolean) -> Unit = {},
    onItemClick: (PersonalCard, Int) -> Unit,
    onItemMoreClick: (PersonalCard, Int) -> Unit,
    onRetryServer: (String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onCardKeyFocused: (String) -> Unit = {},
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
        TvHubEmptyState(
            text = if (shelf.loading) "正在加载观看记录…" else "暂无观看记录",
            loading = shelf.loading,
            modifier = modifier,
        )
        return
    }
    val resolvedReturnCardKey = remember(visibleSections, showSectionHeaders, returnFocusItemKey, returnFallbackFlatIndex) {
        if (returnFocusItemKey == null) return@remember null
        val flatCards = mutableListOf<Pair<Int, String>>()
        var cursor = 0
        visibleSections.forEach { sec ->
            if (showSectionHeaders || sec.isError) cursor += 1
            sec.cards.forEach { c ->
                flatCards.add(cursor to c.key)
                cursor += 1
            }
        }
        if (flatCards.isEmpty()) return@remember null
        if (flatCards.any { it.second == returnFocusItemKey }) {
            returnFocusItemKey
        } else {
            val want = (returnFallbackFlatIndex ?: 0).coerceAtLeast(0)
            flatCards.minByOrNull { kotlin.math.abs(it.first - want) }?.second
        }
    }
    val focusableFlatIndices = remember(visibleSections, showSectionHeaders) {
        buildSet {
            var cursor = 0
            visibleSections.forEach { sec ->
                if (showSectionHeaders || sec.isError) {
                    if (sec.isError) add(cursor)
                    cursor += 1
                }
                repeat(sec.cards.size) {
                    add(cursor)
                    cursor += 1
                }
            }
        }
    }
    val firstFocusableFlatIdx = remember(focusableFlatIndices) { focusableFlatIndices.minOrNull() ?: 0 }
    val entryFlatIdxState = remember(gridState, focusableFlatIndices, firstFocusableFlatIdx) {
        derivedStateOf { gridState.resolveVisibleEntryIndex(focusableFlatIndices, firstFocusableFlatIdx) }
    }
    val cols = 4
    var firstBound = false
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(start = marginH, end = marginH, top = 20.dp, bottom = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier,
    ) {
        var flatCursor = 0
        visibleSections.forEachIndexed { secIdx, section ->
            val isFirstFocusableSection = secIdx == 0
            val sectionHasHeader = showSectionHeaders || section.isError
            if (sectionHasHeader) {
                val hdrFlatIdx = flatCursor
                val bindRetryAsFirst = section.isError && !firstBound
                if (bindRetryAsFirst) firstBound = true
                flatCursor += 1
                item(
                    key = "tv_hist_hdr_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    val isEntryTarget = section.isError && entryFlatIdxState.value == hdrFlatIdx
                    TvHubSectionHeader(
                        serverName = personalServerDisplayName(section.server, section.cards),
                        isMainServer = section.server.id == activeServerId,
                        countLabel = if (section.cards.isNotEmpty()) "${section.cards.size} 项" else null,
                        errorMessage = if (section.isError) section.errorMessage ?: "连接超时" else null,
                        retrying = section.retrying,
                        retryFocusRequester = if (isEntryTarget) firstCardRequester else null,
                        retryFocusAttachment = if (isEntryTarget) firstCardFocusAttachment else null,
                        onRetry = if (section.isError) ({ onRetryServer(section.server.id) }) else null,
                        onMoveUpToSubBar = if (bindRetryAsFirst) onMoveUpToSubBar else null,
                        onRetryFocused = { onFocusedRowHeaderClearanceChanged(false) },
                        topSpace = if (secIdx == 0) 2.dp else 14.dp,
                    )
                }
            }
            val sectionHasCards = section.cards.isNotEmpty()
            val bindCardsAsFirstRow = isFirstFocusableSection && sectionHasCards && !firstBound
            if (bindCardsAsFirstRow) firstBound = true
            val sectionStartFlatIdx = flatCursor
            flatCursor += section.cards.size
            itemsIndexed(
                items = section.cards,
                key = { _, card -> "tv_hub_hist_${section.server.id}_${card.key}" },
            ) { idx, card ->
                val flatIdx = sectionStartFlatIdx + idx
                val isFirstRowOfFirstSection = bindCardsAsFirstRow && idx < cols
                val isFirstRowUnderHeader = sectionHasHeader && idx < cols
                val isEntryTarget = entryFlatIdxState.value == flatIdx
                val isReturnBind = card.key == resolvedReturnCardKey
                PersonalResumeCard(
                    card = card,
                    cardWidth = null,
                    rowFocused = true,
                    cardAppearance = cardAppearance,
                    focusScale = 1.06f,
                    cardFocusRequester = if (isEntryTarget) firstCardRequester else null,
                    secondaryFocusRequester = if (isReturnBind) returnCardFocusRequester else null,
                    focusModifier = Modifier
                        .onFocusChanged {
                            if (it.isFocused || it.hasFocus) {
                                onFocusedRowHeaderClearanceChanged(isFirstRowUnderHeader)
                            }
                        }
                        .then(
                            if (isFirstRowOfFirstSection) {
                                Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                        onMoveUpToSubBar(); true
                                    } else false
                                }
                            } else Modifier,
                        ),
                    onClick = { onItemClick(card, flatIdx) },
                    onMoreClick = { onItemMoreClick(card, flatIdx) },
                    onCardFocused = { url ->
                        onCardKeyFocused(card.key)
                        onBodyCardFocused(url)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isEntryTarget && firstCardFocusAttachment != null) {
                                Modifier.trackFocusAttachment(firstCardFocusAttachment)
                            } else Modifier,
                        )
                        .then(
                            if (isReturnBind && returnCardFocusAttachment != null) {
                                Modifier.trackFocusAttachment(returnCardFocusAttachment)
                            } else Modifier,
                        ),
                )
            }
        }
    }
}

@Composable
private fun TvHubLibrariesGrid(
    sections: List<HubServerLibrariesSection>,
    effectiveFilterId: String?,
    activeServerId: String?,
    showSectionHeaders: Boolean,
    gridState: LazyGridState,
    marginH: androidx.compose.ui.unit.Dp,
    cardAppearance: DashboardCardAppearance,
    firstCardRequester: FocusRequester,
    firstCardFocusAttachment: FocusAttachmentCounter? = null,
    returnFocusItemKey: String?,
    returnCardFocusRequester: FocusRequester,
    returnCardFocusAttachment: FocusAttachmentCounter? = null,
    onMoveUpToSubBar: () -> Unit,
    onFocusedRowHeaderClearanceChanged: (Boolean) -> Unit = {},
    onOpenLibraryView: (MediaServer, MediaLibraryView, Int) -> Unit,
    onRetryServer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleSections = remember(sections, effectiveFilterId) {
        filterHubServerSections(
            sections = sections,
            effectiveServerId = effectiveFilterId,
            serverIdOf = { it.server.id },
            isEmptyNonError = { it.views.isEmpty() && it.error.isNullOrBlank() && !it.loading },
        )
    }
    val anyLoading = visibleSections.any { it.loading && it.views.isEmpty() }
    val allEmpty = visibleSections.all { it.views.isEmpty() && it.error.isNullOrBlank() }
    if (visibleSections.isEmpty() || allEmpty) {
        TvHubEmptyState(
            text = if (anyLoading || sections.isEmpty()) "正在加载媒体库…" else "暂无媒体库",
            loading = anyLoading || sections.isEmpty(),
            modifier = modifier,
        )
        return
    }
    val focusableFlatIndices = remember(visibleSections, showSectionHeaders) {
        buildSet {
            var cursor = 0
            visibleSections.forEach { sec ->
                val hasError = !sec.error.isNullOrBlank()
                if (showSectionHeaders || hasError) {
                    if (hasError) add(cursor)
                    cursor += 1
                }
                if (sec.loading && sec.views.isEmpty()) {
                    cursor += 1
                } else {
                    repeat(sec.views.size) {
                        add(cursor)
                        cursor += 1
                    }
                }
            }
        }
    }
    val firstFocusableFlatIdx = remember(focusableFlatIndices) { focusableFlatIndices.minOrNull() ?: 0 }
    val entryFlatIdxState = remember(gridState, focusableFlatIndices, firstFocusableFlatIdx) {
        derivedStateOf { gridState.resolveVisibleEntryIndex(focusableFlatIndices, firstFocusableFlatIdx) }
    }
    val cols = 4
    var gridFocused by remember { mutableStateOf(false) }
    var firstBound = false
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(start = marginH, end = marginH, top = 20.dp, bottom = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        modifier = modifier.onFocusChanged { gridFocused = it.hasFocus },
    ) {
        var flatCursor = 0
        visibleSections.forEachIndexed { secIdx, section ->
            val hasError = !section.error.isNullOrBlank()
            val sectionHasHeader = showSectionHeaders || hasError
            if (sectionHasHeader) {
                val hdrFlatIdx = flatCursor
                val bindRetryAsFirst = hasError && !firstBound
                if (bindRetryAsFirst) firstBound = true
                flatCursor += 1
                item(
                    key = "tv_lib_hdr_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    val isEntryTarget = hasError && entryFlatIdxState.value == hdrFlatIdx
                    TvHubSectionHeader(
                        serverName = personalServerDisplayName(section.server),
                        isMainServer = section.server.id == activeServerId,
                        countLabel = if (section.views.isNotEmpty()) "${section.views.size} 个库" else null,
                        errorMessage = section.error,
                        retrying = section.loading,
                        retryFocusRequester = if (isEntryTarget) firstCardRequester else null,
                        retryFocusAttachment = if (isEntryTarget) firstCardFocusAttachment else null,
                        onRetry = if (hasError) ({ onRetryServer(section.server.id) }) else null,
                        onMoveUpToSubBar = if (bindRetryAsFirst) onMoveUpToSubBar else null,
                        onRetryFocused = { onFocusedRowHeaderClearanceChanged(false) },
                        topSpace = if (secIdx == 0) 2.dp else 14.dp,
                    )
                }
            }
            if (section.loading && section.views.isEmpty()) {
                flatCursor += 1
                item(
                    key = "tv_lib_loading_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = CineArkPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "正在加载媒体库…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ArkTextSecondary,
                        )
                    }
                }
            } else {
                val bindViewsAsFirstRow = section.views.isNotEmpty() && !firstBound
                if (bindViewsAsFirstRow) firstBound = true
                val sectionStartFlatIdx = flatCursor
                flatCursor += section.views.size
                itemsIndexed(
                    items = section.views,
                    key = { _, view -> "tv_hub_lib_${section.server.id}_${view.id}" },
                ) { idx, view ->
                    val flatIdx = sectionStartFlatIdx + idx
                    val viewKey = "${section.server.id}:${view.id}"
                    val isEntryTarget = entryFlatIdxState.value == flatIdx
                    val isFirstRowUnderHeader = sectionHasHeader && idx < cols
                    val isReturnCard = viewKey == returnFocusItemKey
                    FullScreenLibraryCoverCard(
                        view = view,
                        gridFocused = gridFocused,
                        cardGlowEnabled = cardAppearance.cardGlowEnabled,
                        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                        focusScale = 1.04f,
                        focusRequester = when {
                            isReturnCard -> returnCardFocusRequester
                            isEntryTarget -> firstCardRequester
                            else -> null
                        },
                        onMoveUp = if (bindViewsAsFirstRow && idx < cols) onMoveUpToSubBar else null,
                        blockDown = false,
                        onClick = { onOpenLibraryView(section.server, view, flatIdx) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged {
                                if (it.isFocused || it.hasFocus) {
                                    onFocusedRowHeaderClearanceChanged(isFirstRowUnderHeader)
                                }
                            }
                            .then(
                                if (isEntryTarget && firstCardFocusAttachment != null) {
                                    Modifier.trackFocusAttachment(firstCardFocusAttachment)
                                } else Modifier,
                            )
                            .then(
                                if (isReturnCard && returnCardFocusAttachment != null) {
                                    Modifier.trackFocusAttachment(returnCardFocusAttachment)
                                } else Modifier,
                            )
                            .then(if (isEntryTarget && isReturnCard) Modifier.focusRequester(firstCardRequester) else Modifier),
                    )
                }
            }
        }
    }
}

@Composable
private fun TvHubFavoritesGrid(
    shelf: PersonalFavoritesShelf,
    effectiveFilterId: String?,
    activeServerId: String?,
    showSectionHeaders: Boolean,
    gridState: LazyGridState,
    marginH: androidx.compose.ui.unit.Dp,
    cardAppearance: DashboardCardAppearance,
    firstCardRequester: FocusRequester,
    firstCardFocusAttachment: FocusAttachmentCounter? = null,
    returnFocusItemKey: String?,
    returnFallbackFlatIndex: Int? = null,
    returnCardFocusRequester: FocusRequester,
    returnCardFocusAttachment: FocusAttachmentCounter? = null,
    onMoveUpToSubBar: () -> Unit,
    onFocusedRowHeaderClearanceChanged: (Boolean) -> Unit = {},
    onItemClick: (PersonalCard, Int) -> Unit,
    onItemMoreClick: (PersonalCard, Int) -> Unit,
    onRetryServer: (String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onCardKeyFocused: (String) -> Unit = {},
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
        TvHubEmptyState(
            text = if (shelf.loading) "正在加载收藏…" else "暂无收藏",
            loading = shelf.loading,
            modifier = modifier,
        )
        return
    }
    val resolvedReturnCardKey = remember(visibleSections, showSectionHeaders, returnFocusItemKey, returnFallbackFlatIndex) {
        if (returnFocusItemKey == null) return@remember null
        val flatCards = mutableListOf<Pair<Int, String>>()
        var cursor = 0
        visibleSections.forEach { sec ->
            val secCards = sec.rows
                .filterNot { it.type == app.cineark.tv.feature.server.ItemType.EPISODE }
                .flatMap { it.cards }
                .filterNot { it.item.type == app.cineark.tv.feature.server.ItemType.EPISODE }
            if (showSectionHeaders || sec.isError) cursor += 1
            secCards.forEach { c ->
                flatCards.add(cursor to c.key)
                cursor += 1
            }
        }
        if (flatCards.isEmpty()) return@remember null
        if (flatCards.any { it.second == returnFocusItemKey }) {
            returnFocusItemKey
        } else {
            val want = (returnFallbackFlatIndex ?: 0).coerceAtLeast(0)
            flatCards.minByOrNull { kotlin.math.abs(it.first - want) }?.second
        }
    }
    val focusableFlatIndices = remember(visibleSections, showSectionHeaders) {
        buildSet {
            var cursor = 0
            visibleSections.forEach { sec ->
                val secCards = sec.rows
                    .filterNot { it.type == app.cineark.tv.feature.server.ItemType.EPISODE }
                    .flatMap { it.cards }
                    .filterNot { it.item.type == app.cineark.tv.feature.server.ItemType.EPISODE }
                if (showSectionHeaders || sec.isError) {
                    if (sec.isError) add(cursor)
                    cursor += 1
                }
                repeat(secCards.size) {
                    add(cursor)
                    cursor += 1
                }
            }
        }
    }
    val firstFocusableFlatIdx = remember(focusableFlatIndices) { focusableFlatIndices.minOrNull() ?: 0 }
    val entryFlatIdxState = remember(gridState, focusableFlatIndices, firstFocusableFlatIdx) {
        derivedStateOf { gridState.resolveVisibleEntryIndex(focusableFlatIndices, firstFocusableFlatIdx) }
    }
    val cols = 6
    var firstBound = false
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(start = marginH, end = marginH, top = 20.dp, bottom = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        modifier = modifier,
    ) {
        var flatCursor = 0
        visibleSections.forEachIndexed { secIdx, section ->
            val cards = section.rows
                .filterNot { it.type == app.cineark.tv.feature.server.ItemType.EPISODE }
                .flatMap { it.cards }
                .filterNot { it.item.type == app.cineark.tv.feature.server.ItemType.EPISODE }
            val isFirstSection = secIdx == 0
            val sectionHasHeader = showSectionHeaders || section.isError
            if (sectionHasHeader) {
                val hdrFlatIdx = flatCursor
                val bindRetryAsFirst = section.isError && !firstBound
                if (bindRetryAsFirst) firstBound = true
                flatCursor += 1
                item(
                    key = "tv_fav_hdr_${section.server.id}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    val isEntryTarget = section.isError && entryFlatIdxState.value == hdrFlatIdx
                    TvHubSectionHeader(
                        serverName = personalServerDisplayName(section.server, cards),
                        isMainServer = section.server.id == activeServerId,
                        countLabel = if (cards.isNotEmpty()) "${cards.size} 项" else null,
                        errorMessage = if (section.isError) section.errorMessage ?: "连接超时" else null,
                        retrying = section.retrying,
                        retryFocusRequester = if (isEntryTarget) firstCardRequester else null,
                        retryFocusAttachment = if (isEntryTarget) firstCardFocusAttachment else null,
                        onRetry = if (section.isError) ({ onRetryServer(section.server.id) }) else null,
                        onMoveUpToSubBar = if (bindRetryAsFirst) onMoveUpToSubBar else null,
                        onRetryFocused = { onFocusedRowHeaderClearanceChanged(false) },
                        topSpace = if (secIdx == 0) 2.dp else 14.dp,
                    )
                }
            }
            val bindCardsAsFirstRow = isFirstSection && cards.isNotEmpty() && !firstBound
            if (bindCardsAsFirstRow) firstBound = true
            val sectionStartFlatIdx = flatCursor
            flatCursor += cards.size
            itemsIndexed(
                items = cards,
                key = { _, card -> "tv_hub_fav_${section.server.id}_${card.key}" },
            ) { idx, card ->
                val flatIdx = sectionStartFlatIdx + idx
                val isFirstRowOfFirstSection = bindCardsAsFirstRow && idx < cols
                val isFirstRowUnderHeader = sectionHasHeader && idx < cols
                val isEntryTarget = entryFlatIdxState.value == flatIdx
                val isReturnBind = card.key == resolvedReturnCardKey
                PersonalFavoritePosterCard(
                    card = card,
                    cardWidth = null,
                    rowFocused = true,
                    cardAppearance = cardAppearance,
                    isLandscape = false,
                    focusScale = 1.06f,
                    cardFocusRequester = if (isEntryTarget) firstCardRequester else null,
                    secondaryFocusRequester = if (isReturnBind) returnCardFocusRequester else null,
                    focusModifier = Modifier
                        .onFocusChanged {
                            if (it.isFocused || it.hasFocus) {
                                onFocusedRowHeaderClearanceChanged(isFirstRowUnderHeader)
                            }
                        }
                        .then(
                            if (isFirstRowOfFirstSection) {
                                Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                        onMoveUpToSubBar(); true
                                    } else false
                                }
                            } else Modifier,
                        ),
                    onClick = { onItemClick(card, flatIdx) },
                    onMoreClick = { onItemMoreClick(card, flatIdx) },
                    onCardFocused = { url ->
                        onCardKeyFocused(card.key)
                        onBodyCardFocused(url)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isEntryTarget && firstCardFocusAttachment != null) {
                                Modifier.trackFocusAttachment(firstCardFocusAttachment)
                            } else Modifier,
                        )
                        .then(
                            if (isReturnBind && returnCardFocusAttachment != null) {
                                Modifier.trackFocusAttachment(returnCardFocusAttachment)
                            } else Modifier,
                        ),
                )
            }
        }
    }
}

internal fun resolveHubHistoryReturnFlatIndex(
    sections: List<PersonalHistoryServerSection>,
    effectiveFilterId: String?,
    showSectionHeaders: Boolean,
    targetKey: String,
    fallbackIndex: Int,
): Int {
    val visibleSections = filterHubServerSections(
        sections = sections,
        effectiveServerId = effectiveFilterId,
        serverIdOf = { it.server.id },
        isEmptyNonError = { it.cards.isEmpty() && !it.isError },
    )
    var cursor = 0
    visibleSections.forEach { sec ->
        if (showSectionHeaders || sec.isError) cursor += 1
        sec.cards.forEach { card ->
            if (card.key == targetKey) return cursor
            cursor += 1
        }
    }
    return fallbackIndex.coerceAtLeast(0)
}

internal fun resolveHubLibraryReturnFlatIndex(
    sections: List<HubServerLibrariesSection>,
    effectiveFilterId: String?,
    showSectionHeaders: Boolean,
    targetKey: String,
    fallbackIndex: Int,
): Int {
    val visibleSections = filterHubServerSections(
        sections = sections,
        effectiveServerId = effectiveFilterId,
        serverIdOf = { it.server.id },
        isEmptyNonError = { it.views.isEmpty() && it.error.isNullOrBlank() && !it.loading },
    )
    var cursor = 0
    visibleSections.forEach { sec ->
        if (showSectionHeaders || !sec.error.isNullOrBlank()) cursor += 1
        if (sec.loading && sec.views.isEmpty()) {
            cursor += 1
        } else {
            sec.views.forEach { view ->
                if ("${sec.server.id}:${view.id}" == targetKey) return cursor
                cursor += 1
            }
        }
    }
    return fallbackIndex.coerceAtLeast(0)
}

internal fun resolveHubFavoritesReturnFlatIndex(
    sections: List<PersonalFavoritesServerSection>,
    effectiveFilterId: String?,
    showSectionHeaders: Boolean,
    targetKey: String,
    fallbackIndex: Int,
): Int {
    val visibleSections = filterHubServerSections(
        sections = sections,
        effectiveServerId = effectiveFilterId,
        serverIdOf = { it.server.id },
        isEmptyNonError = { section ->
            section.rows.none { r ->
                r.type != app.cineark.tv.feature.server.ItemType.EPISODE &&
                    r.cards.any { c -> c.item.type != app.cineark.tv.feature.server.ItemType.EPISODE }
            } && !section.isError
        },
    )
    var cursor = 0
    visibleSections.forEach { sec ->
        val cards = sec.rows
            .filterNot { it.type == app.cineark.tv.feature.server.ItemType.EPISODE }
            .flatMap { it.cards }
            .filterNot { it.item.type == app.cineark.tv.feature.server.ItemType.EPISODE }
        if (showSectionHeaders || sec.isError) cursor += 1
        cards.forEach { card ->
            if (card.key == targetKey) return cursor
            cursor += 1
        }
    }
    return fallbackIndex.coerceAtLeast(0)
}

@Composable
private fun TvHubEmptyState(
    text: String,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(bottom = 56.dp),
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
                style = MaterialTheme.typography.bodyLarge,
                color = CineArkTextDim.copy(alpha = 0.95f),
            )
        }
    }
}

private val HubLibraryTileBrush = Brush.linearGradient(
    colors = listOf(
        CineArkSurfaceElevated,
        CineArkSurface,
    ),
)

private val HubLibraryGridCardScrimBrush = Brush.verticalGradient(
    colors = listOf(
        Color.Transparent,
        Color(0x3307090E),
        Color(0xD607090E),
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
            .background(HubLibraryTileBrush, ArkCardShape)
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
                    .background(HubLibraryGridCardScrimBrush),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 14.dp)
                    .width(24.dp)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(CineArkBeamBrush),
            )
        }

        Text(
            text = view.name,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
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
