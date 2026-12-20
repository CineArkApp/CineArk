package app.cineark.tv.core.data.home

import android.content.Context
import app.cineark.tv.feature.metadata.providers.DoubanProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File

/**
 * 首页公共影视榜单仓库（TMDB + 豆瓣聚合 + 磁盘 6h SWR 缓存）：
 * - 今日热门电影（TMDB trending/movie/day，无 Key/失败回退豆瓣实时热门 movie_real_time_hotest）
 * - 热门国产剧（豆瓣 tv_domestic，2:3 竖版）
 * - 今日热门剧集（TMDB trending/tv/day，无 Key/失败回退豆瓣热门剧集 tv_hot）
 * - 高分电影（TMDB discover/movie，无 Key/失败回退豆瓣 Top250 movie_top250）
 * - 热门动画（豆瓣 tv_animation，2:3 竖版）
 * - 高分剧集（TMDB discover/tv）
 */
class HomeChartsRepository(
    http: OkHttpClient,
    private val tmdbKeyProvider: () -> String,
    private val languageProvider: () -> String = { "zh-CN" },
    private val cacheDir: File? = null,
) {
    private val tmdb = TmdbProvider(http, tmdbKeyProvider)
    private val douban = DoubanProvider(http)
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    internal data class CachedChartsSnapshot(
        val fetchedAtMs: Long,
        val hasTmdbKey: Boolean,
        val language: String,
        val rows: List<HomeChartRow>,
    )

    private fun cacheFile(): File? = cacheDir?.let { File(File(it, "home_cache"), "home_charts.json") }

    suspend fun readCached(ttlMs: Long = CACHE_TTL_MS): List<HomeChartRow>? = withContext(Dispatchers.IO) {
        val file = cacheFile() ?: return@withContext null
        if (!file.exists()) return@withContext null
        runCatching {
            val snap = json.decodeFromString(CachedChartsSnapshot.serializer(), file.readText())
            val hasKey = tmdbKeyProvider().trim().isNotEmpty()
            val lang = languageProvider()
            val fresh = System.currentTimeMillis() - snap.fetchedAtMs < ttlMs &&
                snap.hasTmdbKey == hasKey &&
                snap.language == lang
            if (fresh && snap.rows.isNotEmpty()) snap.rows else null
        }.getOrNull()
    }

    private suspend fun writeCache(rows: List<HomeChartRow>, hasTmdbKey: Boolean, lang: String) =
        withContext(Dispatchers.IO) {
            val file = cacheFile() ?: return@withContext
            runCatching {
                file.parentFile?.mkdirs()
                val payload = CachedChartsSnapshot(
                    fetchedAtMs = System.currentTimeMillis(),
                    hasTmdbKey = hasTmdbKey,
                    language = lang,
                    rows = rows,
                )
                file.writeText(json.encodeToString(CachedChartsSnapshot.serializer(), payload))
            }
        }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        runCatching { cacheFile()?.delete() }
        Unit
    }

    /** 加载首页 6 个公共榜单；命中有效缓存直接返回，否则并发拉取并落盘。 */
    suspend fun loadCharts(forceRefresh: Boolean = false): List<HomeChartRow> {
        if (!forceRefresh) {
            readCached()?.let { return it }
        }
        val hasKey = tmdbKeyProvider().trim().isNotEmpty()
        val lang = languageProvider()
        val rows = coroutineScope {
            HomeChart.entries.map { chart ->
                async { fetchOne(chart, hasKey, lang) }
            }.awaitAll().filterNotNull()
        }
        if (rows.isNotEmpty()) {
            writeCache(rows, hasKey, lang)
        }
        return rows
    }

    private suspend fun fetchOne(chart: HomeChart, hasKey: Boolean, lang: String): HomeChartRow? {
        val (works, isLandscape) = when (chart) {
            HomeChart.DOMESTIC_SERIES -> {
                douban.fetchCollection("tv_domestic", ChartMediaType.SERIES) to false
            }
            HomeChart.ANIMATION -> {
                douban.fetchCollection("tv_animation", ChartMediaType.SERIES) to false
            }
            HomeChart.TRENDING_MOVIES -> {
                val tmdbList = if (hasKey) tmdb.fetchChart(chart, lang) else emptyList()
                if (tmdbList.isNotEmpty()) {
                    tmdbList to true
                } else {
                    douban.fetchCollection("movie_real_time_hotest", ChartMediaType.MOVIE) to false
                }
            }
            HomeChart.TRENDING_SERIES -> {
                val tmdbList = if (hasKey) tmdb.fetchChart(chart, lang) else emptyList()
                if (tmdbList.isNotEmpty()) {
                    tmdbList to true
                } else {
                    douban.fetchCollection("tv_hot", ChartMediaType.SERIES) to false
                }
            }
            HomeChart.TOP_RATED_MOVIES -> {
                val tmdbList = if (hasKey) tmdb.fetchChart(chart, lang) else emptyList()
                if (tmdbList.isNotEmpty()) {
                    tmdbList to true
                } else {
                    douban.fetchCollection("movie_top250", ChartMediaType.MOVIE) to false
                }
            }
            HomeChart.TOP_RATED_SERIES -> {
                val tmdbList = if (hasKey) tmdb.fetchChart(chart, lang) else emptyList()
                tmdbList to true
            }
        }
        if (works.isEmpty()) return null
        return HomeChartRow(
            key = chart.name,
            title = chart.title,
            isLandscape = isLandscape,
            works = works,
        )
    }

    companion object {
        const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L

        fun fromContext(
            ctx: Context,
            http: OkHttpClient,
            tmdbKeyProvider: () -> String,
            languageProvider: () -> String,
        ): HomeChartsRepository = HomeChartsRepository(
            http = http,
            tmdbKeyProvider = tmdbKeyProvider,
            languageProvider = languageProvider,
            cacheDir = ctx.filesDir,
        )
    }
}
