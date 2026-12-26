package app.cineark.tv.feature.state

import app.cineark.tv.feature.server.ItemType

/**
 * Dashboard 主导航标签（顶栏/底栏呈现：首页 / 历史 / 收藏）。
 * 保留 [LIBRARY] 兼容旧单测与历史路由入口，不再作为顶栏/底栏标签展示。
 */
enum class DashboardTab { HOME, HISTORY, FAVORITES, LIBRARY }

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

internal fun orderFavoriteDashboardTypes(
    favGroups: Map<ItemType, *>,
    typeOrder: List<ItemType> = FAVORITES_TYPE_ORDER,
): List<ItemType> =
    typeOrder.filter { favGroups.containsKey(it) } +
        favGroups.keys.filterNot { it in typeOrder }
