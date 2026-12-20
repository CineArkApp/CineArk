package app.cineark.tv.core.data.home

import kotlinx.serialization.Serializable

@Serializable
enum class ChartSource { TMDB, DOUBAN }

@Serializable
enum class ChartMediaType { MOVIE, SERIES }

/**
 * 首页公共影视榜单定义。
 */
enum class HomeChart(
    val title: String,
    val mediaType: ChartMediaType,
    val source: ChartSource,
    val defaultLandscape: Boolean,
) {
    TRENDING_MOVIES("今日热门电影", ChartMediaType.MOVIE, ChartSource.TMDB, true),
    DOMESTIC_SERIES("热门国产剧", ChartMediaType.SERIES, ChartSource.DOUBAN, false),
    TRENDING_SERIES("今日热门剧集", ChartMediaType.SERIES, ChartSource.TMDB, true),
    TOP_RATED_MOVIES("高分电影", ChartMediaType.MOVIE, ChartSource.TMDB, true),
    ANIMATION("热门动画", ChartMediaType.SERIES, ChartSource.DOUBAN, false),
    TOP_RATED_SERIES("高分剧集", ChartMediaType.SERIES, ChartSource.TMDB, true),
}

/** 公共榜单单条影视作品。 */
@Serializable
data class ChartWork(
    val source: ChartSource,
    val mediaType: ChartMediaType,
    val id: String,
    val title: String,
    val year: Int? = null,
    val rating: Double? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String? = null,
    val tmdbId: Long? = null,
    val doubanId: String? = null,
)

/** 首页公共榜单单行数据模型。 */
@Serializable
data class HomeChartRow(
    val key: String,
    val title: String,
    val isLandscape: Boolean,
    val works: List<ChartWork>,
)
