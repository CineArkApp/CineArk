package app.cineark.tv.feature.metadata

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** 聚合元数据（多源合并结果）。 */
@Immutable
@Serializable
data class AggregatedMetadata(
    val title: String,
    val originalTitle: String? = null,
    val originalLanguage: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val posterUrl: String? = null,     // image.tmdb.org/t/p/...
    val backdropUrl: String? = null,
    val genres: List<String> = emptyList(),
    val ratings: Ratings = Ratings(),
    val externalIds: ExternalIds = ExternalIds(),
    val cast: List<CastMember> = emptyList(),
    val trailers: List<Trailer> = emptyList(),
)

/** 演职员（TMDB credits.cast 或服务器 People 摘要）。 */
@Immutable
@Serializable
data class CastMember(
    val name: String,
    val character: String? = null,
    val profileUrl: String? = null,   // image.tmdb.org/t/p/w185/... 或服务器人物头像
    val serverPersonId: String? = null,
    val tmdbPersonId: Long? = null,
)

/** 预告片/花絮（TMDB videos.results 摘要）。 */
@Immutable
@Serializable
data class Trailer(
    val name: String,
    val site: String,                 // YouTube 等
    val key: String,                  // YouTube video key
    val publishedAt: String? = null,
)

@Immutable
@Serializable
data class Ratings(
    val tmdb: Double? = null,          // /10
    val imdb: Double? = null,          // /10
    val douban: Double? = null,        // /10
    val RT: Int? = null,               // %
    val bangumi: Double? = null,       // /10
)

@Immutable
@Serializable
data class ExternalIds(
    val tmdb: String? = null,
    val imdb: String? = null,          // tt...
    val douban: String? = null,
    val bangumi: String? = null,
)
