package app.cineark.tv.feature.library

import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem

/** 媒体库排序维度（Emby/Jellyfin SortBy API 排序项）。 */
enum class LibrarySortBy(val label: String, val apiValue: String) {
    PLAYLIST_ORDER("片单顺序", "PlaylistOrder"),
    NAME("名称", "SortName"),
    ADDED("添加日期", "DateCreated"),
    PREMIERE("首播日期", "PremiereDate"),
    COMMUNITY_RATING("社区评分", "CommunityRating"),
    CRITIC_RATING("媒体评分", "CriticRating"),
    LAST_PLAYED("上次播放", "DatePlayed"),
    DURATION("时长", "Runtime"),
    ;

    companion object {
        /** 可选排序列表：仅在播放列表容器内露出「片单顺序」。 */
        fun availableOptions(isPlaylistContainer: Boolean): List<LibrarySortBy> =
            if (isPlaylistContainer) entries else entries.filter { it != PLAYLIST_ORDER }

        /** 将设置项「媒体库默认排序」映射为排序字段与默认升降序。 */
        fun fromSetting(label: String): Pair<LibrarySortBy, Boolean> = when (label.trim()) {
            "名称" -> NAME to false
            "年份", "首播日期" -> PREMIERE to true
            "时长" -> DURATION to true
            else -> ADDED to true
        }
    }
}

/** 媒体库状态筛选（API Filters 状态筛选项）。 */
enum class LibraryStatusFilter(val label: String, val apiFilter: String?) {
    ALL("全部", null),
    PLAYED("已播放", "IsPlayed"),
    UNPLAYED("未播放", "IsUnplayed"),
    RESUMABLE("未看完", "IsResumable"),
    FAVORITE("我的最爱", "IsFavorite"),
}

enum class LibrarySidePanel { FILTER, SORT, OPTIONS }

/** 纯逻辑筛选与排序器（供本地测试或离线兜底）。 */
object LibraryQuery {
    fun apply(
        items: List<LibraryItem>,
        sortBy: LibrarySortBy = LibrarySortBy.ADDED,
        descending: Boolean = true,
        status: LibraryStatusFilter = LibraryStatusFilter.ALL,
        typeFilter: ItemType? = null,
        onlyWithPoster: Boolean = false,
    ): List<LibraryItem> {
        val unfiltered = typeFilter == null && !onlyWithPoster && status == LibraryStatusFilter.ALL
        val filtered = if (unfiltered) items else items.filter { item ->
            val typeOk = typeFilter == null || item.type == typeFilter
            val posterOk = !onlyWithPoster || !item.imageTag.isNullOrBlank()
            val statusOk = when (status) {
                LibraryStatusFilter.ALL -> true
                LibraryStatusFilter.PLAYED -> item.userDataPlayed
                LibraryStatusFilter.UNPLAYED -> !item.userDataPlayed
                LibraryStatusFilter.RESUMABLE -> !item.userDataPlayed && (item.playbackPositionTicks ?: 0L) > 0L
                LibraryStatusFilter.FAVORITE -> item.userDataFavorite
            }
            typeOk && posterOk && statusOk
        }
        fun <T : Comparable<T>> sortNullable(value: (LibraryItem) -> T?): List<LibraryItem> {
            val order = if (descending) reverseOrder<T>() else naturalOrder<T>()
            return filtered.sortedWith(compareBy(nullsLast(order), value))
        }
        return when (sortBy) {
            LibrarySortBy.PLAYLIST_ORDER -> if (descending) filtered.reversed() else filtered
            LibrarySortBy.ADDED -> if (filtered.any { it.dateCreatedMs != null }) {
                sortNullable { it.dateCreatedMs }
            } else if (descending) filtered else filtered.reversed()
            LibrarySortBy.COMMUNITY_RATING -> sortNullable { it.communityRating }
            LibrarySortBy.CRITIC_RATING -> sortNullable { it.criticRating }
            LibrarySortBy.LAST_PLAYED -> sortNullable { it.lastPlayedMs }
            LibrarySortBy.NAME -> if (descending) {
                filtered.sortedByDescending { it.name.lowercase() }
            } else {
                filtered.sortedBy { it.name.lowercase() }
            }
            LibrarySortBy.PREMIERE -> if (descending) {
                filtered.sortedByDescending { it.year ?: Int.MIN_VALUE }
            } else {
                filtered.sortedBy { it.year ?: Int.MAX_VALUE }
            }
            LibrarySortBy.DURATION -> if (descending) {
                filtered.sortedByDescending { it.runTicks ?: 0L }
            } else {
                filtered.sortedBy { it.runTicks ?: Long.MAX_VALUE }
            }
        }
    }
}


fun itemTypeLabel(t: ItemType): String = when (t) {
    ItemType.MOVIE -> "电影"
    ItemType.SERIES -> "剧集"
    ItemType.EPISODE -> "单集"
    ItemType.SEASON -> "剧季"
    ItemType.MUSIC -> "音乐"
    ItemType.OTHER -> "其他"
}

