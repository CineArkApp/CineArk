package app.cineark.tv.feature.home

import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView

const val DASHBOARD_RESUME_SECTION_KEY = "resume"
const val DASHBOARD_NEXT_UP_SECTION_KEY = "next_up"
const val DASHBOARD_VIEWS_SECTION_KEY = "views"
const val DASHBOARD_BOTTOM_SPACER_KEY = "bottom_spacer"

fun dashboardFavoriteLayoutKey(type: ItemType): String = type.name

fun dashboardFavoriteSectionKey(type: ItemType): String = "fav_${type.name}"

fun dashboardChartSectionKey(chartKey: String): String = "chart_$chartKey"

fun dashboardLibrarySectionKey(viewId: String): String = "sec_$viewId"

fun dashboardTypeSectionKey(type: ItemType): String = "type_${type.name}"

fun groupFavoriteDashboardItems(
    items: List<LibraryItem>,
): Map<ItemType, List<LibraryItem>> = items.groupBy { it.type }


internal fun buildFavoriteDashboardSectionEntries(
    favTypes: List<ItemType>,
    favGroups: Map<ItemType, List<LibraryItem>>,
): List<DashboardSectionEntry> =
    favTypes.mapIndexed { colIdx, type ->
        DashboardSectionEntry(
            sectionKey = dashboardFavoriteSectionKey(type),
            columnIndex = colIdx,
            itemKeys = (favGroups[type] ?: emptyList()).map { it.id },
        )
    }

fun groupHomeDashboardItems(
    items: List<LibraryItem>,
    useTypeGroups: Boolean,
): Map<ItemType, List<LibraryItem>> =
    if (useTypeGroups) items.groupBy { it.type } else emptyMap()

fun orderHomeDashboardTypes(
    groups: Map<ItemType, List<LibraryItem>>,
    typeOrder: List<ItemType> = DASHBOARD_TYPE_ORDER,
): List<ItemType> =
    typeOrder.filter { groups.containsKey(it) } +
        groups.keys.filterNot { it in typeOrder }

fun resolveFirstHomeBodySectionKey(
    resumeItems: List<LibraryItem>,
    libraryViews: List<MediaLibraryView>,
    homeCharts: List<HomeChartRow>,
    librarySections: List<HomeLibrarySection>,
    orderedTypes: List<ItemType>,
    nextUpItems: List<LibraryItem> = emptyList(),
): String? = when {
    resumeItems.isNotEmpty() -> DASHBOARD_RESUME_SECTION_KEY
    nextUpItems.isNotEmpty() -> DASHBOARD_NEXT_UP_SECTION_KEY
    libraryViews.isNotEmpty() -> DASHBOARD_VIEWS_SECTION_KEY
    homeCharts.isNotEmpty() -> dashboardChartSectionKey(homeCharts.first().key)
    librarySections.isNotEmpty() -> dashboardLibrarySectionKey(librarySections.first().view.id)
    orderedTypes.isNotEmpty() -> dashboardTypeSectionKey(orderedTypes.first())
    else -> null
}

fun buildHomeDashboardSectionEntries(
    showHero: Boolean,
    heroItems: List<LibraryItem>,
    resumeItems: List<LibraryItem>,
    libraryViews: List<MediaLibraryView>,
    homeCharts: List<HomeChartRow>,
    librarySections: List<HomeLibrarySection>,
    orderedTypes: List<ItemType>,
    groups: Map<ItemType, List<LibraryItem>>,
    nextUpItems: List<LibraryItem> = emptyList(),
): List<DashboardSectionEntry> = buildList {
    var colIdx = 0
    if (showHero) {
        add(DashboardSectionEntry(DASHBOARD_RETURN_HERO_SECTION, colIdx++, heroItems.map { it.id }))
    }
    if (resumeItems.isNotEmpty()) {
        add(DashboardSectionEntry(DASHBOARD_RESUME_SECTION_KEY, colIdx++, resumeItems.map { it.id }))
    }
    if (nextUpItems.isNotEmpty()) {
        add(DashboardSectionEntry(DASHBOARD_NEXT_UP_SECTION_KEY, colIdx++, nextUpItems.map { it.id }))
    }
    if (libraryViews.isNotEmpty()) {
        add(DashboardSectionEntry(DASHBOARD_VIEWS_SECTION_KEY, colIdx++, libraryViews.map { it.id }))
    }
    homeCharts.forEach { chart ->
        add(DashboardSectionEntry(dashboardChartSectionKey(chart.key), colIdx++, chart.works.map { it.id }))
    }
    if (librarySections.isNotEmpty()) {
        librarySections.forEach { sec ->
            add(
                DashboardSectionEntry(
                    sectionKey = dashboardLibrarySectionKey(sec.view.id),
                    columnIndex = colIdx++,
                    itemKeys = sec.items.map { it.id },
                    hasViewAllTail = true,
                ),
            )
        }
    } else if (orderedTypes.isNotEmpty()) {
        orderedTypes.forEach { type ->
            add(
                DashboardSectionEntry(
                    sectionKey = dashboardTypeSectionKey(type),
                    columnIndex = colIdx++,
                    itemKeys = (groups[type] ?: emptyList()).map { it.id },
                    hasViewAllTail = true,
                ),
            )
        }
    }
}

fun indexDashboardSections(
    entries: List<DashboardSectionEntry>,
): Map<String, Int> = buildMap(entries.size) {
    entries.forEachIndexed { idx, entry -> put(entry.sectionKey, idx) }
}

/** 按服务端原始媒体库顺序汇总全部非空分库横栏，按 view.id 去重，不做数量截断。 */
internal fun mergeHomeLibrarySections(
    views: List<MediaLibraryView>,
    sectionsByViewId: Map<String, HomeLibrarySection>,
): List<HomeLibrarySection> = views
    .distinctBy { it.id }
    .mapNotNull { view -> sectionsByViewId[view.id]?.takeIf { it.items.isNotEmpty() } }

/** 计算纵向切换相邻分区的目标索引；越界时返回 null。 */
fun resolveVerticalSectionStep(
    currentPosition: Int,
    totalCount: Int,
    directionDown: Boolean,
): Int? = when {
    totalCount <= 0 -> null
    directionDown -> (currentPosition + 1).takeIf { it in 0 until totalCount }
    else -> (currentPosition - 1).takeIf { it in 0 until totalCount }
}

/**
 * 计算将紧邻视口外的上一行或下一行推入可见区所需的精确滚动像素：
 * - 当 `lastVisible` 底部超出视口超过 4px（如 349dp 竖版库行尚在弹簧途中或 4K 高密度画布），
 *   旧版固定 `scrollBy(±4f)` 会打断弹簧且不足以让目标行进入 `visibleItemsInfo`，导致按 ↓ 卡死走不到末库。
 * - 按实际超出量 + `revealMarginPx` 一次滚动到位，确保目标行立即进入组合树并获焦。
 */
fun computeRevealAdjacentSectionScrollPx(
    targetColumnIndex: Int,
    firstVisibleIndex: Int,
    firstVisibleOffset: Int,
    lastVisibleIndex: Int,
    lastVisibleEndOffset: Int,
    viewportStartOffset: Int,
    viewportEndOffset: Int,
    mainAxisItemSpacing: Int = 0,
    revealMarginPx: Int = 8,
): Float? = when {
    targetColumnIndex == lastVisibleIndex + 1 -> {
        val nextItemStart = lastVisibleEndOffset + mainAxisItemSpacing
        val overhang = (nextItemStart - viewportEndOffset).coerceAtLeast(0)
        (overhang + revealMarginPx).toFloat()
    }
    targetColumnIndex == firstVisibleIndex - 1 -> {
        val prevItemEnd = firstVisibleOffset - mainAxisItemSpacing
        val overhang = (viewportStartOffset - prevItemEnd).coerceAtLeast(0)
        -(overhang + revealMarginPx).toFloat()
    }
    else -> null
}

const val DASHBOARD_RETURN_HERO_SECTION = "hero"

val DASHBOARD_TYPE_ORDER = listOf(
    ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE,
    ItemType.SEASON, ItemType.MUSIC, ItemType.OTHER,
)

data class DashboardSectionEntry(
    val sectionKey: String,
    val columnIndex: Int,
    val itemKeys: List<String>,
    val hasViewAllTail: Boolean = false,
)
