package app.cineark.tv.feature.server

import androidx.compose.runtime.Immutable

/** 跨服务器搜索分组结果（携带所属服务器以便跨服直开详情与播放）。 */
@Immutable
data class CrossServerSearchGroup(
    val server: MediaServer,
    val items: List<LibraryItem>,
)

/** 详情页「搜索其它版本」候选条目（跨服务器同源匹配结果）。 */
@Immutable
data class CrossServerVersionCandidate(
    val key: String,
    val server: MediaServer,
    val item: LibraryItem,
    val version: MediaVersion? = null,
    val serverLabel: String,
    val displayName: String,
    val resolutionSpec: String,
    val detailSpec: String,
)
