package app.cineark.tv.feature.home

import androidx.compose.runtime.Immutable
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val layoutJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

@Immutable
@Serializable
data class ServerLibraryLayoutConfig(
    val hiddenIds: Set<String> = emptySet(),
    val orderedIds: List<String> = emptyList(),
) {
    val isCustomized: Boolean
        get() = hiddenIds.isNotEmpty() || orderedIds.isNotEmpty()
}

fun parseAllServerLibraryLayouts(raw: String): Map<String, ServerLibraryLayoutConfig> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyMap()
    return runCatching {
        layoutJson.decodeFromString<Map<String, ServerLibraryLayoutConfig>>(trimmed)
    }.getOrDefault(emptyMap())
}

fun encodeAllServerLibraryLayouts(layouts: Map<String, ServerLibraryLayoutConfig>): String {
    val cleaned = layouts.mapNotNull { (serverId, cfg) ->
        if (serverId.isBlank()) return@mapNotNull null
        val normHidden = cfg.hiddenIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val normOrdered = cfg.orderedIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (normHidden.isEmpty() && normOrdered.isEmpty()) null
        else serverId to ServerLibraryLayoutConfig(hiddenIds = normHidden, orderedIds = normOrdered)
    }.toMap()
    return if (cleaned.isEmpty()) "" else layoutJson.encodeToString(cleaned)
}

fun resolveServerLibraryLayout(
    raw: String,
    serverId: String?,
): ServerLibraryLayoutConfig {
    if (serverId.isNullOrBlank()) return ServerLibraryLayoutConfig()
    return parseAllServerLibraryLayouts(raw)[serverId] ?: ServerLibraryLayoutConfig()
}

/** 按用户自定义顺序排列全部媒体库（含隐藏项），未出现在 orderedIds 中的新库保留服务端原始顺序追加在末尾。 */
fun applyServerLibraryOrder(
    views: List<MediaLibraryView>,
    orderedIds: List<String>,
): List<MediaLibraryView> {
    if (views.size <= 1 || orderedIds.isEmpty()) return views
    val byId = views.associateBy { it.id }
    val orderedSet = HashSet<String>(orderedIds.size)
    val head = orderedIds.mapNotNull { id ->
        byId[id]?.takeIf { orderedSet.add(id) }
    }
    val tail = views.filterNot { it.id in orderedSet }
    return head + tail
}

/** 按服务器配置过滤掉已隐藏媒体库并套用自定义排序。 */
fun applyServerLibraryLayout(
    views: List<MediaLibraryView>,
    config: ServerLibraryLayoutConfig,
): List<MediaLibraryView> {
    if (!config.isCustomized || views.isEmpty()) return views
    val ordered = applyServerLibraryOrder(views, config.orderedIds)
    return if (config.hiddenIds.isEmpty()) ordered else ordered.filterNot { it.id in config.hiddenIds }
}

/** 按服务器配置过滤首页媒体库栏目并套用同一自定义排序。 */
fun applyServerSectionLayout(
    sections: List<HomeLibrarySection>,
    config: ServerLibraryLayoutConfig,
): List<HomeLibrarySection> {
    if (!config.isCustomized || sections.isEmpty()) return sections
    val visible = if (config.hiddenIds.isEmpty()) {
        sections
    } else {
        sections.filterNot { it.view.id in config.hiddenIds }
    }
    if (visible.size <= 1 || config.orderedIds.isEmpty()) return visible
    val byId = visible.associateBy { it.view.id }
    val orderedSet = HashSet<String>(config.orderedIds.size)
    val head = config.orderedIds.mapNotNull { id ->
        byId[id]?.takeIf { orderedSet.add(id) }
    }
    val tail = visible.filterNot { it.view.id in orderedSet }
    return head + tail
}

private const val HOME_SECTION_PREVIEW_CAP = 14

/**
 * 排除归属于已隐藏媒体库栏目的首页 Hero 轮播项，避免被隐藏库的内容穿透至顶栏大图：
 * - [loading] 且 [rawSections] 尚未返回时暂不展示未验明归属的全局条目，防止首屏 1–2 秒闪现隐藏库内容；
 * - 若被隐藏栏目达到单栏 14 条上限（其第 15..24 条可能溢出在全局 browse 池中），严格仅保留已确认属于可见栏目的条目；
 * - 若过滤后原 Hero 池为空但仍有可见栏目，自动从可见栏目中按用户排序挑选带剧照条目补位，避免顶栏大图塌陷。
 */
fun filterHeroItemsExcludingHiddenSections(
    heroItems: List<LibraryItem>,
    rawSections: List<HomeLibrarySection>,
    config: ServerLibraryLayoutConfig,
    loading: Boolean = false,
): List<LibraryItem> {
    if (config.hiddenIds.isEmpty()) return heroItems
    if (rawSections.isEmpty()) return if (loading) emptyList() else heroItems
    val visibleSections = applyServerSectionLayout(rawSections, config)
    if (visibleSections.isEmpty()) return emptyList()
    val hiddenSections = rawSections.filter { it.view.id in config.hiddenIds }
    if (hiddenSections.isEmpty()) return heroItems
    val visibleItemIds = visibleSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .toSet()
    val hiddenMayOverflowPreview = hiddenSections.any { it.items.size >= HOME_SECTION_PREVIEW_CAP }
    val hiddenOnlyIds = hiddenSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .filterNot { it in visibleItemIds }
        .toSet()
    val kept = heroItems.filter { item ->
        if (hiddenMayOverflowPreview) {
            item.id in visibleItemIds
        } else {
            item.id !in hiddenOnlyIds
        }
    }
    if (kept.isNotEmpty()) return kept
    val fallbackPool = visibleSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .distinctBy { it.id }
        .toList()
    val withBackdrop = fallbackPool.filter { !it.backdropUrl.isNullOrBlank() }
    return (withBackdrop.ifEmpty { fallbackPool }).take(12)
}

/**
 * 按服务器隐藏库配置过滤首页回退 items 池：
 * - [loading] 且 [rawSections] 尚未返回时返回空列表，防止分段未加载完成前先闪出隐藏库条目；
 * - 当服务端存在媒体库栏目且已被用户全部隐藏时，返回空列表，防止首页回退到「按电影/剧集类型分组」重新漏出被隐藏库内容；
 * - 若被隐藏栏目达到 14 条上限，严格收敛至可见栏目条目池。
 */
fun filterHomeItemsForLibraryLayout(
    items: List<LibraryItem>,
    rawSections: List<HomeLibrarySection>,
    config: ServerLibraryLayoutConfig,
    loading: Boolean = false,
): List<LibraryItem> {
    if (config.hiddenIds.isEmpty() || items.isEmpty()) return items
    if (rawSections.isEmpty()) return if (loading) emptyList() else items
    val visibleSections = rawSections.filterNot { it.view.id in config.hiddenIds }
    if (visibleSections.isEmpty()) return emptyList()
    val hiddenSections = rawSections.filter { it.view.id in config.hiddenIds }
    if (hiddenSections.isEmpty()) return items
    val visibleItemIds = visibleSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .toSet()
    if (hiddenSections.any { it.items.size >= HOME_SECTION_PREVIEW_CAP }) {
        return items.filter { it.id in visibleItemIds }
    }
    val hiddenOnlyIds = hiddenSections
        .asSequence()
        .flatMap { it.items.asSequence() }
        .map { it.id }
        .filterNot { it in visibleItemIds }
        .toSet()
    return if (hiddenOnlyIds.isEmpty()) items else items.filterNot { it.id in hiddenOnlyIds }
}

fun toggleServerLibraryHidden(
    raw: String,
    serverId: String,
    viewId: String,
): String {
    if (serverId.isBlank() || viewId.isBlank()) return raw
    val all = parseAllServerLibraryLayouts(raw).toMutableMap()
    val cur = all[serverId] ?: ServerLibraryLayoutConfig()
    val nextHidden = if (viewId in cur.hiddenIds) cur.hiddenIds - viewId else cur.hiddenIds + viewId
    all[serverId] = cur.copy(hiddenIds = nextHidden)
    return encodeAllServerLibraryLayouts(all)
}

fun moveServerLibraryInOrder(
    raw: String,
    serverId: String,
    allViews: List<MediaLibraryView>,
    viewId: String,
    delta: Int,
): String {
    if (serverId.isBlank() || viewId.isBlank() || allViews.size <= 1 || delta == 0) return raw
    val all = parseAllServerLibraryLayouts(raw).toMutableMap()
    val cur = all[serverId] ?: ServerLibraryLayoutConfig()
    val currentOrder = applyServerLibraryOrder(allViews, cur.orderedIds).map { it.id }.toMutableList()
    val idx = currentOrder.indexOf(viewId)
    if (idx < 0) return raw
    val targetIdx = (idx + delta).coerceIn(0, currentOrder.lastIndex)
    if (targetIdx == idx) return raw
    val item = currentOrder.removeAt(idx)
    currentOrder.add(targetIdx, item)
    val defaultOrder = allViews.map { it.id }
    val savedOrder = if (currentOrder == defaultOrder) emptyList() else currentOrder
    all[serverId] = cur.copy(orderedIds = savedOrder)
    return encodeAllServerLibraryLayouts(all)
}

fun pinServerLibraryToTop(
    raw: String,
    serverId: String,
    allViews: List<MediaLibraryView>,
    viewId: String,
): String = moveServerLibraryInOrder(raw, serverId, allViews, viewId, delta = -allViews.size)

fun resetServerLibraryLayout(
    raw: String,
    serverId: String,
): String {
    if (serverId.isBlank()) return raw
    val all = parseAllServerLibraryLayouts(raw).toMutableMap()
    all.remove(serverId)
    return encodeAllServerLibraryLayouts(all)
}

fun formatServerLibraryLayoutSummary(
    raw: String,
    serverId: String?,
    totalViewsCount: Int = 0,
): String {
    val cfg = resolveServerLibraryLayout(raw, serverId)
    if (!cfg.isCustomized) {
        return if (totalViewsCount > 0) "全部显示（共 $totalViewsCount 个）· 默认排序" else "全部显示 · 默认排序"
    }
    val hiddenPart = if (cfg.hiddenIds.isNotEmpty()) "已隐藏 ${cfg.hiddenIds.size} 个" else "全部显示"
    val orderPart = if (cfg.orderedIds.isNotEmpty()) "自定义排序" else "默认排序"
    return "$hiddenPart · $orderPart"
}
