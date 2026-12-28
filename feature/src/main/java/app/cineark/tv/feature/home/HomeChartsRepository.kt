package app.cineark.tv.feature.home

import android.content.Context
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CoalescingTtlCache
import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.HomeChart
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.data.net.credentialFingerprint
import app.cineark.tv.feature.metadata.providers.DoubanProvider
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File

/**
 * 首页公共影视榜单仓库（TMDB + 豆瓣聚合 + 分榜差异化 TTL & SWR 缓存）：
 * - 热门榜（今日热门电影/剧集、热门国产剧、热门动画）：6h 软过期 SWR，72h 硬过期。
 * - 高分榜（高分电影 Top250、高分剧集）：48h 软过期 SWR，7天硬过期。
 */
class HomeChartsRepository(
    private val http: OkHttpClient,
    private val tmdbKeyProvider: () -> String,
    private val languageProvider: () -> String = { "zh-CN" },
    private val cacheDir: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val douban = DoubanProvider(http)
    private val json = Json { ignoreUnknownKeys = true }
    private val loads = CoalescingTtlCache.inFlightOnly<List<HomeChartRow>>()
    private val cacheWrites = Mutex()

    @Serializable
    internal data class CachedChartsSnapshot(
        val fetchedAtMs: Long,
        val hasTmdbKey: Boolean,
        val language: String,
        val rows: List<HomeChartRow>,
        val chartFetchedAtMs: Map<String, Long> = emptyMap(),
        val tmdbKeyFingerprint: String? = null,
    )

    data class ChartsCacheSnapshot(
        val rows: List<HomeChartRow>,
        val staleCharts: Set<HomeChart>,
    )

    private fun cacheFile(): File? = cacheDir?.let { File(File(it, "home_cache"), "home_charts.json") }

    private fun softTtlFor(chart: HomeChart): Long = when (chart) {
        HomeChart.TOP_RATED_MOVIES, HomeChart.TOP_RATED_SERIES -> CachePolicy.CHART_TOP_SOFT_TTL_MS
        else -> CachePolicy.CHART_HOT_SOFT_TTL_MS
    }

    private fun hardTtlFor(chart: HomeChart): Long = when (chart) {
        HomeChart.TOP_RATED_MOVIES, HomeChart.TOP_RATED_SERIES -> CachePolicy.CHART_TOP_HARD_TTL_MS
        else -> CachePolicy.CHART_HOT_HARD_TTL_MS
    }

    private fun keyFingerprintFor(rawKey: String = tmdbKeyProvider()): String {
        val trimmed = rawKey.trim()
        return if (trimmed.isEmpty()) "" else trimmed.credentialFingerprint()
    }

    private suspend fun readRawSnapshot(
        keyFingerprint: String = keyFingerprintFor(),
        lang: String = languageProvider(),
    ): CachedChartsSnapshot? = withContext(Dispatchers.IO) {
        val file = cacheFile() ?: return@withContext null
        if (!file.exists()) return@withContext null
        val hasKey = keyFingerprint.isNotEmpty()
        runCatching {
            val snap = json.decodeFromString(CachedChartsSnapshot.serializer(), file.readText())
            val keyMatches = if (hasKey) {
                snap.hasTmdbKey && snap.tmdbKeyFingerprint == keyFingerprint
            } else {
                !snap.hasTmdbKey
            }
            if (keyMatches && snap.language == lang && snap.rows.isNotEmpty()) snap else null
        }.getOrNull()
    }

    /** 读取 SWR 快照：返回仍在硬过期内的全部榜单及需要后台刷新的软过期榜单集合。 */
    suspend fun readCachedSnapshot(): ChartsCacheSnapshot? = readRawSnapshot()?.let { snapshot(it, clockMs()) }

    private fun snapshot(snap: CachedChartsSnapshot, now: Long): ChartsCacheSnapshot? {
        val rowByKey = snap.rows.associateBy { it.key }
        val hardValidRows = mutableListOf<HomeChartRow>()
        val staleCharts = linkedSetOf<HomeChart>()

        for (chart in HomeChart.entries) {
            if (chart == HomeChart.TOP_RATED_SERIES && !snap.hasTmdbKey) continue
            val row = rowByKey[chart.name]
            val fetchedAt = snap.chartFetchedAtMs[chart.name] ?: snap.fetchedAtMs
            val age = now - fetchedAt
            if (row != null && age in 0L until hardTtlFor(chart)) {
                hardValidRows += row
                if (age >= softTtlFor(chart)) staleCharts += chart
            } else {
                staleCharts += chart
            }
        }
        return if (hardValidRows.isEmpty()) null else ChartsCacheSnapshot(hardValidRows, staleCharts)
    }

    /** 兼容旧签名：仅当存在有效缓存且均未超出软过期（或指定 ttlMs）时返回。 */
    suspend fun readCached(ttlMs: Long = CACHE_TTL_MS): List<HomeChartRow>? {
        val snap = readRawSnapshot() ?: return null
        val now = clockMs()
        if (ttlMs != CACHE_TTL_MS) {
            return snap.rows.takeIf { rows ->
                rows.all { now - (snap.chartFetchedAtMs[it.key] ?: snap.fetchedAtMs) in 0L until ttlMs }
            }
        }
        val swr = snapshot(snap, now) ?: return null
        return if (swr.staleCharts.isEmpty()) swr.rows else null
    }

    private fun writeTextAtomic(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp.${System.nanoTime()}")
        try {
            tmp.writeText(content)
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeText(content)
                    tmp.delete()
                }
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    private suspend fun writeCache(
        rows: List<HomeChartRow>,
        keyFingerprint: String,
        lang: String,
        chartTimestamps: Map<String, Long>,
    ) = withContext(Dispatchers.IO) {
        val file = cacheFile() ?: return@withContext
        runCatching {
            val payload = CachedChartsSnapshot(
                fetchedAtMs = clockMs(),
                hasTmdbKey = keyFingerprint.isNotEmpty(),
                language = lang,
                rows = rows,
                chartFetchedAtMs = chartTimestamps,
                tmdbKeyFingerprint = keyFingerprint.takeIf { it.isNotEmpty() },
            )
            writeTextAtomic(file, json.encodeToString(CachedChartsSnapshot.serializer(), payload))
        }
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        cacheWrites.withLock {
            loads.clear()
            runCatching { cacheFile()?.delete() }
        }
        Unit
    }

    /**
     * 加载首页 6 个公共榜单：
     * - 未软过期直接返回缓存（零网络）。
     * - 仅刷新已软过期的榜单，未过期榜单直接复用。
     * - 若网络刷新某榜失败或返回空，自动回退仍在硬过期内的旧缓存，避免白屏。
     */
    suspend fun loadCharts(forceRefresh: Boolean = false): List<HomeChartRow> {
        val keySnapshot = tmdbKeyProvider().trim()
        val keyFp = keyFingerprintFor(keySnapshot)
        val lang = languageProvider()
        return loads.getOrLoad("$keyFp|$lang", forceRefresh) { isStale ->
            loadChartsOnce(forceRefresh, keySnapshot, keyFp, lang, isStale)
        }
    }

    private suspend fun loadChartsOnce(
        forceRefresh: Boolean,
        keySnapshot: String,
        keyFingerprint: String,
        lang: String,
        isStale: () -> Boolean,
    ): List<HomeChartRow> {
        val hasKey = keyFingerprint.isNotEmpty()
        val rawSnap = readRawSnapshot(keyFingerprint, lang)
        val now = clockMs()
        val swrSnap = rawSnap?.let { snapshot(it, now) }
        if (!forceRefresh && swrSnap != null && swrSnap.staleCharts.isEmpty()) {
            return swrSnap.rows
        }

        val chartsToFetch = if (!forceRefresh && swrSnap != null) {
            swrSnap.staleCharts.toList()
        } else {
            HomeChart.entries
        }
        val tmdbClient = if (hasKey) TmdbProvider(http, keySnapshot) else null
        val fetchedMap = coroutineScope {
            chartsToFetch.map { chart ->
                async { chart.name to fetchOne(chart, tmdbClient, lang) }
            }.awaitAll().toMap()
        }

        val oldRowByKey = swrSnap?.rows?.associateBy { it.key }.orEmpty()
        val receivedAt = clockMs()
        val mergedRows = mutableListOf<HomeChartRow>()
        val nextTimestamps = LinkedHashMap<String, Long>()
        for (chart in HomeChart.entries) {
            val key = chart.name
            val fresh = fetchedMap[key]
            if (fresh != null) {
                mergedRows += fresh
                nextTimestamps[key] = receivedAt
            } else {
                val fallback = oldRowByKey[key]
                val oldTs = rawSnap?.chartFetchedAtMs?.get(key) ?: rawSnap?.fetchedAtMs ?: 0L
                if (fallback != null && receivedAt - oldTs in 0L until hardTtlFor(chart)) {
                    mergedRows += fallback
                    nextTimestamps[key] = oldTs
                }
            }
        }
        if (fetchedMap.values.any { it != null }) {
            cacheWrites.withLock {
                if (!isStale() && keyFingerprint == keyFingerprintFor() && lang == languageProvider()) {
                    writeCache(mergedRows, keyFingerprint, lang, nextTimestamps)
                }
            }
        }
        return mergedRows
    }

    private suspend fun fetchOne(chart: HomeChart, tmdbClient: TmdbProvider?, lang: String): HomeChartRow? {
        val (works, isLandscape) = when (chart) {
            HomeChart.DOMESTIC_SERIES -> {
                douban.fetchCollection("tv_domestic", ChartMediaType.SERIES) to false
            }
            HomeChart.ANIMATION -> {
                douban.fetchCollection("tv_animation", ChartMediaType.SERIES) to false
            }
            HomeChart.TRENDING_MOVIES -> {
                val tmdbList = tmdbClient?.fetchChart(chart, lang).orEmpty()
                if (tmdbList.isNotEmpty()) {
                    tmdbList to true
                } else {
                    douban.fetchCollection("movie_real_time_hotest", ChartMediaType.MOVIE) to false
                }
            }
            HomeChart.TRENDING_SERIES -> {
                val tmdbList = tmdbClient?.fetchChart(chart, lang).orEmpty()
                if (tmdbList.isNotEmpty()) {
                    tmdbList to true
                } else {
                    douban.fetchCollection("tv_hot", ChartMediaType.SERIES) to false
                }
            }
            HomeChart.TOP_RATED_MOVIES -> {
                val tmdbList = tmdbClient?.fetchChart(chart, lang).orEmpty()
                if (tmdbList.isNotEmpty()) {
                    tmdbList to true
                } else {
                    douban.fetchCollection("movie_top250", ChartMediaType.MOVIE) to false
                }
            }
            HomeChart.TOP_RATED_SERIES -> {
                val tmdbList = tmdbClient?.fetchChart(chart, lang).orEmpty()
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
        const val CACHE_TTL_MS = CachePolicy.CHART_HOT_SOFT_TTL_MS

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
