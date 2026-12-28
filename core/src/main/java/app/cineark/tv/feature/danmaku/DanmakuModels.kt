package app.cineark.tv.feature.danmaku

import kotlinx.serialization.Serializable

/** 弹幕显示模式（对齐弹弹play / XML 弹幕 mode 字段）。 */
@Serializable
enum class DanmakuMode(val code: Int) {
    ROLLING(0),   // 滚动
    TOP(1),       // 顶部
    BOTTOM(2),    // 底部
    REVERSE(3),   // 逆向
    ADVANCED(4),  // 高级
    COLOR(5),     // 彩色
    ;
    companion object { fun of(code: Int) = entries.firstOrNull { it.code == code } ?: ROLLING }
}

/** 一条弹幕。 */
@Serializable
data class Danmaku(
    val id: String,
    val text: String,
    val timeMs: Long,          // 出现时间
    val durationMs: Long,      // 持续时长
    val mode: DanmakuMode,
    val color: Int,            // ARGB
    val author: String? = null,
)

/** 一部番剧在某一集的弹幕集。 */
data class DanmakuEpisode(
    val animeId: String,
    val episode: Int,
    val items: List<Danmaku>,
    val matchedTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    val sourceLabel: String? = null,
    val statusMessage: String? = null,
)

/** 手动搜片返回的单集候选。 */
data class DanmakuCandidateEpisode(
    val episodeId: String,
    val episodeTitle: String,
    val episodeNumber: Int? = null,
)

/** 手动搜片返回的候选作品（统一封装 v2 剧集列表与 v3 兼容源）。 */
data class DanmakuCandidateAnime(
    val animeId: String,
    val animeTitle: String,
    val sourceLabel: String,
    val apiRoot: String,
    val useV2: Boolean,
    val typeLabel: String? = null,
    val episodes: List<DanmakuCandidateEpisode>,
)