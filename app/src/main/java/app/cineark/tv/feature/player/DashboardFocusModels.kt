package app.cineark.tv.feature.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Dashboard 主导航标签（顶栏/底栏呈现：首页 / 历史 / 收藏）。
 * 保留 [LIBRARY] 兼容旧单测与历史路由入口，不再作为顶栏/底栏标签展示。
 */
enum class DashboardTab { HOME, HISTORY, FAVORITES, LIBRARY }

/** 首页返回焦点目标（精确记录来源分区与条目键，避免跨栏同 ID 串位）。 */
data class DashboardReturnFocus(
    val sectionKey: String,
    val itemKey: String,
    val fallbackIndex: Int = 0,
)

internal const val DASHBOARD_RETURN_TOPBAR_SECTION = "topbar"
internal const val DASHBOARD_RETURN_HERO_SECTION = "hero"
internal const val DASHBOARD_RETURN_VIEW_ALL_KEY = "__view_all__"

internal const val TOPBAR_IDX_ACCOUNT = 0
internal const val TOPBAR_IDX_HOME = 1
internal const val TOPBAR_IDX_HISTORY = 2
internal const val TOPBAR_IDX_FAVORITES = 3
internal const val TOPBAR_IDX_SEARCH = 4
internal const val TOPBAR_IDX_SETTINGS = 5
internal const val TOPBAR_SLOT_COUNT = 6
internal const val TOPBAR_ITEM_COUNT = TOPBAR_SLOT_COUNT
/** 兼容旧路由单测别名；主导航第 2 槽位现为「历史」[TOPBAR_IDX_HISTORY]。 */
internal const val TOPBAR_IDX_LIBRARY = TOPBAR_IDX_HISTORY
internal const val DASHBOARD_TOPBAR_SCROLL_OFFSET_LIMIT_PX = 120

/** 判断悬浮顶栏是否处于可见状态（非首页始终显示；首页仅在首项顶部阈内或顶栏已聚焦时显示）。 */
internal fun shouldShowDashboardTopBar(
    selectedTab: DashboardTab,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    topBarFocused: Boolean,
): Boolean = selectedTab != DashboardTab.HOME ||
    (firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset < DASHBOARD_TOPBAR_SCROLL_OFFSET_LIMIT_PX) ||
    topBarFocused

/**
 * 判断悬浮顶栏是否允许接收焦点。
 * 必须与 [shouldShowDashboardTopBar] 同步校验 [firstVisibleItemScrollOffset]，
 * 防止首页滚离 Hero 后顶栏已隐藏却仍被 D-Pad 2D 焦点搜索从正文短行右侧跳入搜索/设置。
 */
internal fun canDashboardTopBarAcceptFocus(
    selectedTab: DashboardTab,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    topBarFocused: Boolean,
    requestingTopBarFocus: Boolean = false,
): Boolean = requestingTopBarFocus || shouldShowDashboardTopBar(
    selectedTab = selectedTab,
    firstVisibleItemIndex = firstVisibleItemIndex,
    firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
    topBarFocused = topBarFocused,
)

internal val DASHBOARD_TYPE_ORDER = listOf(
    ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE,
    ItemType.SEASON, ItemType.MUSIC, ItemType.OTHER,
)
internal val FAVORITES_TYPE_ORDER = listOf(
    ItemType.MOVIE, ItemType.EPISODE, ItemType.SERIES,
    ItemType.SEASON, ItemType.MUSIC, ItemType.OTHER,
)

internal fun typeGroupLabel(t: ItemType) = when (t) {
    ItemType.MOVIE -> "电影"
    ItemType.EPISODE -> "分集"
    ItemType.SEASON -> "季"
    ItemType.SERIES -> "剧集"
    ItemType.MUSIC -> "音乐"
    ItemType.OTHER -> "其他"
}

internal fun formatTopBarClock(
    epochMillis: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.US)
    sdf.timeZone = timeZone
    return sdf.format(Date(epochMillis))
}

internal data class DashboardSectionEntry(
    val sectionKey: String,
    val columnIndex: Int,
    val itemKeys: List<String>,
    val hasViewAllTail: Boolean = false,
)

internal data class ResolvedDashboardReturnTarget(
    val sectionKey: String,
    val columnIndex: Int,
    val itemIndex: Int,
    val isHero: Boolean = false,
)

internal fun resolveDashboardRowItemIndex(
    itemKeys: List<String>,
    targetKey: String,
    fallbackIndex: Int,
    hasViewAllTail: Boolean = false,
): Int {
    if (targetKey == DASHBOARD_RETURN_VIEW_ALL_KEY && hasViewAllTail) {
        return itemKeys.size
    }
    val exact = itemKeys.indexOf(targetKey)
    if (exact >= 0) return exact
    if (itemKeys.isNotEmpty()) return fallbackIndex.coerceIn(0, itemKeys.lastIndex)
    return if (hasViewAllTail) 0 else -1
}

internal fun resolveDashboardReturnTarget(
    target: DashboardReturnFocus,
    entries: List<DashboardSectionEntry>,
): ResolvedDashboardReturnTarget? {
    if (entries.isEmpty()) return null
    val exactEntry = entries.firstOrNull { it.sectionKey == target.sectionKey }
    if (exactEntry != null) {
        val idx = resolveDashboardRowItemIndex(
            itemKeys = exactEntry.itemKeys,
            targetKey = target.itemKey,
            fallbackIndex = target.fallbackIndex,
            hasViewAllTail = exactEntry.hasViewAllTail,
        )
        if (idx >= 0) {
            return ResolvedDashboardReturnTarget(
                sectionKey = exactEntry.sectionKey,
                columnIndex = exactEntry.columnIndex,
                itemIndex = idx,
                isHero = exactEntry.sectionKey == DASHBOARD_RETURN_HERO_SECTION,
            )
        }
    }
    val fallbackEntry = if (target.sectionKey != DASHBOARD_RETURN_HERO_SECTION) {
        entries.firstOrNull {
            it.sectionKey != DASHBOARD_RETURN_HERO_SECTION && (it.itemKeys.isNotEmpty() || it.hasViewAllTail)
        } ?: entries.firstOrNull { it.itemKeys.isNotEmpty() || it.hasViewAllTail }
    } else {
        entries.firstOrNull { it.itemKeys.isNotEmpty() || it.hasViewAllTail }
    } ?: return null
    return ResolvedDashboardReturnTarget(
        sectionKey = fallbackEntry.sectionKey,
        columnIndex = fallbackEntry.columnIndex,
        itemIndex = 0,
        isHero = fallbackEntry.sectionKey == DASHBOARD_RETURN_HERO_SECTION,
    )
}

/** 首页二段式返回键判断：不在第一屏每日推荐（或未聚焦 Hero）时第 1 次返回先回 Hero，第 2 次才退桌面。 */
internal fun shouldDashboardBackReturnToHero(
    selectedTab: DashboardTab,
    showHero: Boolean,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    heroFocused: Boolean,
    requireHeroFocus: Boolean = true,
): Boolean {
    if (selectedTab != DashboardTab.HOME) return true
    val scrolledDown = firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0
    if (showHero && requireHeroFocus) {
        return scrolledDown || !heroFocused
    }
    return scrolledDown
}

/** 首页总列表为空时，从分库依次取前 12 条，避免为精选区展开全部媒体库。 */
internal fun dashboardItems(
    tab: DashboardTab,
    items: List<LibraryItem>,
    sections: List<HomeLibrarySection>,
): List<LibraryItem> {
    if (tab != DashboardTab.HOME || items.isNotEmpty() || sections.isEmpty()) return items
    return sections.asSequence().flatMap { it.items.asSequence() }.take(12).toList()
}

internal fun Modifier.dashboardSectionVerticalNav(
    entryPos: Int,
    totalCount: Int,
    effectivePosition: () -> Int = { entryPos },
    onNavigateToSection: (Int) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
): Modifier = onPreviewKeyEvent { ev ->
    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val curPos = effectivePosition()
    when (ev.key) {
        Key.DirectionDown -> {
            if (curPos + 1 < totalCount) {
                onNavigateToSection(curPos + 1)
            }
            true
        }
        Key.DirectionUp -> {
            if (curPos > 0) {
                onNavigateToSection(curPos - 1)
            } else {
                onNavigateUpToTopBar()
            }
            true
        }
        else -> false
    }
}

/**
 * 计算相邻离屏行进入 LazyColumn 组合树所需的最小滚动像素。
 * 避免仅轻推 4px 无法越过当前边缘行底部/顶部溢出量导致目标行始终未进入组合树、方向键卡死。
 */
internal fun computeAdjacentSectionRevealScrollPx(
    goingDown: Boolean,
    edgeItemOffset: Int,
    edgeItemSize: Int,
    viewportStartOffset: Int,
    viewportEndOffset: Int,
    mainAxisItemSpacing: Int,
    extraPx: Int = 8,
): Float = if (goingDown) {
    val bottomOverhang = (edgeItemOffset + edgeItemSize + mainAxisItemSpacing - viewportEndOffset)
        .coerceAtLeast(0)
    (bottomOverhang + extraPx).toFloat()
} else {
    val topOverhang = (viewportStartOffset - edgeItemOffset + mainAxisItemSpacing)
        .coerceAtLeast(0)
    -(topOverhang + extraPx).toFloat()
}

internal suspend fun focusDashboardLazySection(
    verticalListState: LazyListState,
    horizontalListState: LazyListState,
    targetColumnIndex: Int,
    targetRequester: FocusRequester,
) {
    val layoutInfo = verticalListState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    val alreadyVisible = visibleItems.any { it.index == targetColumnIndex }
    if (!alreadyVisible) {
        val lastItem = visibleItems.lastOrNull()
        val firstItem = visibleItems.firstOrNull()
        when {
            lastItem != null && targetColumnIndex == lastItem.index + 1 -> {
                val delta = computeAdjacentSectionRevealScrollPx(
                    goingDown = true,
                    edgeItemOffset = lastItem.offset,
                    edgeItemSize = lastItem.size,
                    viewportStartOffset = layoutInfo.viewportStartOffset,
                    viewportEndOffset = layoutInfo.viewportEndOffset,
                    mainAxisItemSpacing = layoutInfo.mainAxisItemSpacing,
                )
                verticalListState.scroll { scrollBy(delta) }
            }
            firstItem != null && targetColumnIndex == firstItem.index - 1 -> {
                val delta = computeAdjacentSectionRevealScrollPx(
                    goingDown = false,
                    edgeItemOffset = firstItem.offset,
                    edgeItemSize = firstItem.size,
                    viewportStartOffset = layoutInfo.viewportStartOffset,
                    viewportEndOffset = layoutInfo.viewportEndOffset,
                    mainAxisItemSpacing = layoutInfo.mainAxisItemSpacing,
                )
                verticalListState.scroll { scrollBy(delta) }
            }
            else -> {
                verticalListState.scrollToItem(index = targetColumnIndex, scrollOffset = 0)
            }
        }
    }
    yield()
    for (attempt in 0 until 12) {
        val rowVis = verticalListState.layoutInfo.visibleItemsInfo.any { it.index == targetColumnIndex }
        if (!rowVis && attempt >= 1) {
            verticalListState.scrollToItem(index = targetColumnIndex, scrollOffset = 0)
            delay(16)
            continue
        }
        if (rowVis && horizontalListState.layoutInfo.visibleItemsInfo.isNotEmpty() &&
            runCatching { targetRequester.requestFocus() }.isSuccess
        ) {
            break
        }
        delay(16)
    }
}

internal suspend fun restoreDashboardSectionReturnFocus(
    verticalListState: LazyListState,
    horizontalListState: LazyListState,
    target: ResolvedDashboardReturnTarget,
    returnCardFocusRequester: FocusRequester,
): Boolean {
    for (attempt in 0 until 18) {
        yield()
        if (verticalListState.layoutInfo.visibleItemsInfo.isEmpty()) {
            delay(16)
            continue
        }
        val visibleRow = verticalListState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target.columnIndex }
        val viewportEnd = verticalListState.layoutInfo.viewportEndOffset
        val needsVerticalAlign = visibleRow == null ||
            visibleRow.offset < 0 ||
            (viewportEnd > 0 && visibleRow.offset + visibleRow.size > viewportEnd)
        if (needsVerticalAlign) {
            verticalListState.scrollToItem(target.columnIndex, 0)
            delay(16)
            continue
        }
        if (horizontalListState.layoutInfo.visibleItemsInfo.isEmpty()) {
            delay(16)
            continue
        }
        if (horizontalListState.layoutInfo.visibleItemsInfo.none { it.index == target.itemIndex }) {
            horizontalListState.scrollToItem(target.itemIndex)
            delay(16)
            continue
        }
        if (runCatching { returnCardFocusRequester.requestFocus() }.isSuccess) {
            return true
        }
        delay(35)
    }
    return false
}
