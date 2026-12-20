package app.cineark.tv.core.data.home

import androidx.compose.runtime.Immutable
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
@Immutable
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

/**
 * 单个影视榜单卡片版式。
 */
enum class ChartCardOrientation(val code: String, val label: String) {
    AUTO("auto", "自动"),
    LANDSCAPE("landscape", "横版 16:9"),
    PORTRAIT("portrait", "竖版 2:3"),
    ;

    companion object {
        fun fromCode(raw: String?): ChartCardOrientation {
            val token = raw?.trim().orEmpty()
            if (token.isEmpty()) return AUTO
            return entries.firstOrNull {
                it.code.equals(token, ignoreCase = true) || it.name.equals(token, ignoreCase = true)
            } ?: AUTO
        }
    }
}

/**
 * 首页公共榜单版式快捷预设。
 */
enum class HomeChartLayoutPreset(val label: String, val description: String) {
    AUTO("智能混排", "TMDB 榜单用 16:9 横版，豆瓣榜单用 2:3 竖版"),
    ALTERNATING("横竖交替", "按榜单顺序横版与竖版交替排列，打破单调"),
    ALL_LANDSCAPE("全部横版", "所有影视榜单统一使用 16:9 横版卡片"),
    ALL_PORTRAIT("全部竖版", "所有影视榜单统一使用 2:3 竖版卡片"),
}

/**
 * 首页公共榜单横/竖版策略编解码与解析工具（纯 Kotlin，无 Android 依赖）。
 * 编码格式：`KEY:code,KEY2:code2`；省略 `AUTO` 项，全为 `AUTO` 时编码为空串。
 */
object HomeChartLayoutPolicy {

    fun parse(raw: String): Map<HomeChart, ChartCardOrientation> {
        val result = linkedMapOf<HomeChart, ChartCardOrientation>()
        HomeChart.entries.forEach { result[it] = ChartCardOrientation.AUTO }
        raw.split(',', '，').forEach { part ->
            val trimmed = part.trim()
            if (trimmed.isEmpty()) return@forEach
            val sepIdx = trimmed.indexOfAny(charArrayOf(':', '='))
            if (sepIdx <= 0) return@forEach
            val key = trimmed.substring(0, sepIdx).trim()
            val code = trimmed.substring(sepIdx + 1).trim()
            val chart = HomeChart.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
                ?: return@forEach
            val orientation = ChartCardOrientation.fromCode(code)
            result[chart] = orientation
        }
        return result
    }

    fun encode(map: Map<HomeChart, ChartCardOrientation>): String =
        HomeChart.entries.mapNotNull { chart ->
            val orientation = map[chart] ?: ChartCardOrientation.AUTO
            if (orientation == ChartCardOrientation.AUTO) null else "${chart.name}:${orientation.code}"
        }.joinToString(",")

    fun presetConfig(preset: HomeChartLayoutPreset): String = when (preset) {
        HomeChartLayoutPreset.AUTO -> ""
        HomeChartLayoutPreset.ALTERNATING -> encode(
            HomeChart.entries.mapIndexed { idx, chart ->
                chart to if (idx % 2 == 0) ChartCardOrientation.LANDSCAPE else ChartCardOrientation.PORTRAIT
            }.toMap(),
        )
        HomeChartLayoutPreset.ALL_LANDSCAPE -> encode(
            HomeChart.entries.associateWith { ChartCardOrientation.LANDSCAPE },
        )
        HomeChartLayoutPreset.ALL_PORTRAIT -> encode(
            HomeChart.entries.associateWith { ChartCardOrientation.PORTRAIT },
        )
    }

    fun detectPreset(raw: String): HomeChartLayoutPreset? {
        val map = parse(raw)
        val values = HomeChart.entries.map { map[it] ?: ChartCardOrientation.AUTO }
        return when {
            values.all { it == ChartCardOrientation.AUTO } -> HomeChartLayoutPreset.AUTO
            values.all { it == ChartCardOrientation.LANDSCAPE } -> HomeChartLayoutPreset.ALL_LANDSCAPE
            values.all { it == ChartCardOrientation.PORTRAIT } -> HomeChartLayoutPreset.ALL_PORTRAIT
            values.withIndex().all { (idx, v) ->
                v == if (idx % 2 == 0) ChartCardOrientation.LANDSCAPE else ChartCardOrientation.PORTRAIT
            } -> HomeChartLayoutPreset.ALTERNATING
            else -> null
        }
    }

    fun withChartOrientation(
        raw: String,
        chart: HomeChart,
        orientation: ChartCardOrientation,
    ): String {
        val map = parse(raw).toMutableMap()
        map[chart] = orientation
        return encode(map)
    }

    fun resolveIsLandscape(
        chartKey: String,
        sourceIsLandscape: Boolean,
        raw: String,
    ): Boolean {
        val chart = HomeChart.entries.firstOrNull { it.name == chartKey } ?: return sourceIsLandscape
        return when (parse(raw)[chart] ?: ChartCardOrientation.AUTO) {
            ChartCardOrientation.AUTO -> sourceIsLandscape
            ChartCardOrientation.LANDSCAPE -> true
            ChartCardOrientation.PORTRAIT -> false
        }
    }
}

/** 首页公共榜单单行数据模型。 */
@Immutable
@Serializable
data class HomeChartRow(
    val key: String,
    val title: String,
    val isLandscape: Boolean,
    val works: List<ChartWork>,
)

/** 解析首页公共榜单的实际数据来源（优先取条目实际 source，兼容无 TMDB Key 回退豆瓣）。 */
fun HomeChartRow.resolveEffectiveSource(): ChartSource? =
    works.firstOrNull()?.source
        ?: HomeChart.entries.firstOrNull { it.name == key }?.source

/** 首页公共榜单分类旁展示的数据来源小字。 */
fun formatChartSourceLabel(chart: HomeChartRow): String? =
    when (chart.resolveEffectiveSource()) {
        ChartSource.TMDB -> "数据来源：TMDB"
        ChartSource.DOUBAN -> "数据来源：豆瓣"
        null -> null
    }
