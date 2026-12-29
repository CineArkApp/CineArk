package app.cineark.tv.feature.details

import app.cineark.tv.feature.metadata.CastMember

/** 详情页跳离后再返回时的目标分区。 */
enum class DetailsReturnSection {
    PLAY,
    CROSS_SERVER,
    EPISODE,
    CAST,
    TRAILER,
    SIMILAR,
}

/** 详情页返回焦点目标（记录分区、条目键、兜底索引、纵滚位置及选集视图模式）。 */
data class DetailsReturnFocus(
    val section: DetailsReturnSection,
    val itemKey: String = "",
    val fallbackIndex: Int = 0,
    val scrollY: Int = 0,
    val episodeViewModeGrid: Boolean = false,
    val episodeDescending: Boolean = false,
)

/** 演职员详情页跳离后再返回时的目标分区。 */
enum class PersonReturnSection {
    WORK,
    TMDB_CREDIT,
    EPISODE,
}

/** 演职员详情页返回焦点目标（记录分区、作品键、兜底索引及纵滚位置）。 */
data class PersonReturnFocus(
    val section: PersonReturnSection,
    val itemKey: String,
    val fallbackIndex: Int = 0,
    val scrollY: Int = 0,
)

internal fun castMemberReturnKey(member: CastMember): String =
    member.serverPersonId?.takeIf { it.isNotBlank() }
        ?: member.tmdbPersonId?.toString()
        ?: member.name
