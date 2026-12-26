package app.cineark.tv.feature.server

import kotlinx.serialization.Serializable

/** 片头/片尾跳过区间。 */
@Serializable
enum class IntroKind { OP, ED }

@Serializable
data class IntroSegment(
    val kind: IntroKind,
    val startMs: Long,
    val endMs: Long,
    val label: String? = null,        // 如「OP1」「ED2」「片头」「片尾」
    val source: String,               // manual | server | chapter | ass_style | introdb | aniskip | theotherdb | seekr
    val confidence: Float = 1f,
)

/** 一个条目的全部跳过区间。 */
data class IntroMap(
    val itemId: String,
    val segments: List<IntroSegment>,
    val autoSkip: Boolean = true,
)

/** 统一片头片尾查询请求（汇总本地、服务端与公网众包源所需参数）。 */
data class IntroLookupRequest(
    val itemId: String,
    val title: String? = null,
    val seriesId: String? = null,
    val tvdbId: String? = null,
    val tmdbId: String? = null,
    val imdbId: String? = null,
    val anilistId: String? = null,
    val malId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val fileHash: String? = null,
    val durationMs: Long = 0L,
    val isAnimeHint: Boolean = false,
    val preferredSource: String? = null,
    val manualSegments: List<IntroSegment> = emptyList(),
    val serverSegments: List<IntroSegment> = emptyList(),
    val chapterSegments: List<IntroSegment> = emptyList(),
    val assSegments: List<IntroSegment> = emptyList(),
)
