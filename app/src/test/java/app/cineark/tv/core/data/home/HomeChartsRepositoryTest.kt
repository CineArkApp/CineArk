package app.cineark.tv.core.data.home

import app.cineark.tv.feature.home.HomeChartsRepository
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HomeChartsRepositoryTest {

    private fun mockHttp(handler: (Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    @Test
    fun simultaneousChartLoadsShareRequestsAndClearPreventsLateWrites() = runBlocking {
        val dir = Files.createTempDirectory("charts_concurrent").toFile()
        val started = CompletableDeferred<Unit>()
        val gate = CountDownLatch(1)
        val calls = AtomicInteger()
        val http = mockHttp {
            calls.incrementAndGet()
            started.complete(Unit)
            gate.await(10, TimeUnit.SECONDS)
            200 to """{"subject_collection_items":[{"id":"1","title":"test","pic":{"large":"https://img/a.jpg"}}]}"""
        }
        val repo = HomeChartsRepository(http, { "" }, cacheDir = dir)
        try {
            val readers = List(32) {
                async(start = CoroutineStart.UNDISPATCHED) { repo.loadCharts() }
            }
            withTimeout(5_000) { started.await() }
            repo.clearCache()
            gate.countDown()
            assertTrue(readers.awaitAll().all { it.size == 5 })
            assertEquals(5, calls.get())
            assertNull(repo.readCachedSnapshot())
        } finally {
            gate.countDown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun loadsTmdbAndDoubanChartsWithCacheAndKeyInvalidation() = runBlocking {
        val tempDir = Files.createTempDirectory("home_charts_test").toFile()
        try {
            var key = "tmdb-key-1"
            val requested = java.util.concurrent.ConcurrentLinkedQueue<String>()
            val http = mockHttp { req ->
                val url = req.url.toString()
                requested += url
                when {
                    "trending/movie/day" in url -> 200 to """
                        {"results":[{"id":101,"title":"沙丘2","release_date":"2024-02-28","vote_average":8.2,"poster_path":"/p1.jpg","backdrop_path":"/b1.jpg","overview":"Dune"}]}
                    """.trimIndent()
                    "trending/tv/day" in url -> 200 to """
                        {"results":[{"id":202,"name":"人生切割术","first_air_date":"2022-02-18","vote_average":8.4,"poster_path":"/p2.jpg","backdrop_path":"/b2.jpg"}]}
                    """.trimIndent()
                    "discover/movie" in url -> 200 to """
                        {"results":[{"id":303,"title":"星际穿越","release_date":"2014-11-05","vote_average":8.4,"poster_path":"/p3.jpg","backdrop_path":"/b3.jpg"}]}
                    """.trimIndent()
                    "discover/tv" in url -> 200 to """
                        {"results":[{"id":404,"name":"绝命毒师","first_air_date":"2008-01-20","vote_average":8.9,"poster_path":"/p4.jpg","backdrop_path":"/b4.jpg"}]}
                    """.trimIndent()
                    "subject_collection/tv_domestic" in url -> {
                        assertEquals("https://m.douban.com/", req.header("Referer"))
                        200 to """
                            {"subject_collection_items":[{"id":"37069655","type":"tv","title":"逐玉","year":"2026","pic":{"large":"https://img3.doubanio.com/a.jpg"},"rating":{"count":1200,"value":7.8},"photos":["https://img3.doubanio.com/bg.jpg"]}]}
                        """.trimIndent()
                    }
                    "subject_collection/tv_animation" in url -> 200 to """
                        {"subject_collection_items":[{"id":"9988","type":"tv","title":"葬送的芙莉莲","year":"2023","pic":{"normal":"https://img3.doubanio.com/b.jpg"},"rating":{"count":50000,"value":9.4}}]}
                    """.trimIndent()
                    "subject_collection/movie_real_time_hotest" in url -> 200 to """
                        {"subject_collection_items":[{"id":"111","type":"movie","title":"豆瓣热门电影","year":"2025","pic":{"large":"https://img3.doubanio.com/c.jpg"},"rating":{"count":100,"value":7.5}}]}
                    """.trimIndent()
                    "subject_collection/movie_top250" in url -> 200 to """
                        {"subject_collection_items":[{"id":"1292052","type":"movie","title":"肖申克的救赎","card_subtitle":"1994 / 美国 / 剧情","pic":{"large":"https://img3.doubanio.com/d.jpg"},"rating":{"count":3000000,"value":9.7}}]}
                    """.trimIndent()
                    "subject_collection/tv_hot" in url -> 200 to """
                        {"subject_collection_items":[{"id":"222","type":"tv","title":"豆瓣热门剧集","year":"2025","pic":{"large":"https://img3.doubanio.com/e.jpg"},"rating":{"count":200,"value":8.0}}]}
                    """.trimIndent()
                    else -> 404 to "{}"
                }
            }

            val repo = HomeChartsRepository(http, { key }, { "zh-CN" }, cacheDir = tempDir)
            val rows = repo.loadCharts()
            assertEquals(
                listOf("今日热门电影", "热门国产剧", "今日热门剧集", "高分电影", "热门动画", "高分剧集"),
                rows.map { it.title },
            )
            assertTrue(rows[0].isLandscape)
            assertFalse(rows[1].isLandscape)
            assertEquals("沙丘2", rows[0].works.first().title)
            assertEquals(101L, rows[0].works.first().tmdbId)
            assertEquals("逐玉", rows[1].works.first().title)
            assertEquals("https://img3.doubanio.com/bg.jpg", rows[1].works.first().backdropUrl)

            // 命中缓存不再发网络请求。
            val callsBeforeCacheHit = requested.size
            val cachedRows = repo.loadCharts()
            assertEquals(rows, cachedRows)
            assertEquals(callsBeforeCacheHit, requested.size)

            // 清空 TMDB Key 后缓存自动失效并无缝回退豆瓣公共电影/剧集榜。
            key = ""
            val fallbackRows = repo.loadCharts()
            assertTrue(fallbackRows.any { it.title == "今日热门电影" && !it.isLandscape && it.works.first().title == "豆瓣热门电影" })
            assertTrue(fallbackRows.any { it.title == "高分电影" && it.works.first().year == 1994 })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun homeChartLayoutPolicySupportsPresetsOverridesAndSafeParsing() {
        assertEquals("", HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.AUTO))
        assertEquals(HomeChartLayoutPreset.AUTO, HomeChartLayoutPolicy.detectPreset(""))
        assertEquals(
            HomeChartLayoutPreset.ALTERNATING,
            HomeChartLayoutPolicy.detectPreset(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALTERNATING)),
        )
        assertEquals(
            HomeChartLayoutPreset.ALL_LANDSCAPE,
            HomeChartLayoutPolicy.detectPreset(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALL_LANDSCAPE)),
        )
        assertEquals(
            HomeChartLayoutPreset.ALL_PORTRAIT,
            HomeChartLayoutPolicy.detectPreset(HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALL_PORTRAIT)),
        )

        val altRaw = HomeChartLayoutPolicy.presetConfig(HomeChartLayoutPreset.ALTERNATING)
        assertTrue(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.TRENDING_MOVIES.name, false, altRaw))
        assertFalse(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.DOMESTIC_SERIES.name, true, altRaw))
        assertTrue(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.TRENDING_SERIES.name, false, altRaw))
        assertFalse(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.TOP_RATED_MOVIES.name, true, altRaw))

        val noisyParsed = HomeChartLayoutPolicy.parse("UNKNOWN:landscape, DOMESTIC_SERIES=landscape，TRENDING_MOVIES:invalid, ANIMATION:portrait")
        val reEncoded = HomeChartLayoutPolicy.encode(noisyParsed)
        assertEquals("DOMESTIC_SERIES:landscape,ANIMATION:portrait", reEncoded)
        assertNull(HomeChartLayoutPolicy.detectPreset(reEncoded))
        assertTrue(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.DOMESTIC_SERIES.name, false, reEncoded))
        assertFalse(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.ANIMATION.name, true, reEncoded))
        assertTrue(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.TRENDING_MOVIES.name, true, reEncoded))
        assertFalse(HomeChartLayoutPolicy.resolveIsLandscape(HomeChart.TRENDING_MOVIES.name, false, reEncoded))
        assertTrue(HomeChartLayoutPolicy.resolveIsLandscape("NON_EXISTENT_CHART", true, reEncoded))

        val cleared = HomeChartLayoutPolicy.withChartOrientation(reEncoded, HomeChart.DOMESTIC_SERIES, ChartCardOrientation.AUTO)
        assertEquals("ANIMATION:portrait", cleared)
        val backToAuto = HomeChartLayoutPolicy.withChartOrientation(cleared, HomeChart.ANIMATION, ChartCardOrientation.AUTO)
        assertEquals("", backToAuto)
        assertEquals(HomeChartLayoutPreset.AUTO, HomeChartLayoutPolicy.detectPreset(backToAuto))
    }

    @Test
    fun tmdbFetchChartLeavesBackdropNullWhenOnlyPosterPresent() = runBlocking {
        val http = mockHttp {
            200 to """
                {"results":[
                  {"id":501,"title":"仅竖图电影","release_date":"2025-01-01","vote_average":7.9,"poster_path":"/only_poster.jpg","backdrop_path":null},
                  {"id":502,"title":"双图电影","release_date":"2025-02-02","vote_average":8.1,"poster_path":"/p2.jpg","backdrop_path":"/b2.jpg"}
                ]}
            """.trimIndent()
        }
        val works = TmdbProvider(http, "k").fetchChart(HomeChart.TRENDING_MOVIES, "zh-CN")
        assertEquals(2, works.size)
        assertEquals("https://image.tmdb.org/t/p/w342/only_poster.jpg", works[0].posterUrl)
        assertNull(works[0].backdropUrl)
        assertEquals("https://image.tmdb.org/t/p/w780/b2.jpg", works[1].backdropUrl)
    }

    @Test
    fun chartSourceLabelPrefersActualWorkSourceThenFallsBackToEnum() {
        val tmdbWork = ChartWork(ChartSource.TMDB, ChartMediaType.MOVIE, "1", "沙丘2")
        val doubanWork = ChartWork(ChartSource.DOUBAN, ChartMediaType.MOVIE, "2", "豆瓣热映")

        val tmdbRow = HomeChartRow(HomeChart.TRENDING_MOVIES.name, "今日热门电影", true, listOf(tmdbWork))
        assertEquals(ChartSource.TMDB, tmdbRow.resolveEffectiveSource())
        assertEquals("TMDB", formatChartSourceLabel(tmdbRow))

        // TMDB 榜单在无 Key 回退豆瓣时，数据来源应准确反映实际作品来源
        val fallbackRow = HomeChartRow(HomeChart.TRENDING_MOVIES.name, "今日热门电影", false, listOf(doubanWork))
        assertEquals(ChartSource.DOUBAN, fallbackRow.resolveEffectiveSource())
        assertEquals("豆瓣", formatChartSourceLabel(fallbackRow))

        val emptyKnownRow = HomeChartRow(HomeChart.DOMESTIC_SERIES.name, "热门国产剧", false, emptyList())
        assertEquals(ChartSource.DOUBAN, emptyKnownRow.resolveEffectiveSource())
        assertEquals("豆瓣", formatChartSourceLabel(emptyKnownRow))

        val emptyUnknownRow = HomeChartRow("UNKNOWN_CHART", "未知榜单", false, emptyList())
        assertNull(emptyUnknownRow.resolveEffectiveSource())
        assertNull(formatChartSourceLabel(emptyUnknownRow))
    }

    @Test
    fun perChartTtlAndSwrFallbackServeStaleDataWhenRefreshFails() = runBlocking {
        val tempDir = Files.createTempDirectory("home_charts_swr_test").toFile()
        try {
            var nowMs = 1_767_225_600_000L
            var failHot = false
            val requested = java.util.concurrent.ConcurrentLinkedQueue<String>()
            val http = mockHttp { req ->
                val url = req.url.toString()
                requested += url
                when {
                    failHot && ("trending/" in url || "tv_domestic" in url || "tv_animation" in url) -> 500 to "{}"
                    "trending/movie/day" in url -> 200 to """{"results":[{"id":1,"title":"热映电影","poster_path":"/p.jpg"}]}"""
                    "trending/tv/day" in url -> 200 to """{"results":[{"id":2,"name":"热映剧集","poster_path":"/p.jpg"}]}"""
                    "discover/movie" in url -> 200 to """{"results":[{"id":3,"title":"高分电影","poster_path":"/p.jpg"}]}"""
                    "discover/tv" in url -> 200 to """{"results":[{"id":4,"name":"高分剧集","poster_path":"/p.jpg"}]}"""
                    "tv_domestic" in url -> 200 to """{"subject_collection_items":[{"id":"11","type":"tv","title":"国产剧","pic":{"large":"https://img/a.jpg"}}]}"""
                    "tv_animation" in url -> 200 to """{"subject_collection_items":[{"id":"12","type":"tv","title":"动画","pic":{"large":"https://img/b.jpg"}}]}"""
                    else -> 404 to "{}"
                }
            }
            val repo = HomeChartsRepository(http, { "k" }, { "zh-CN" }, cacheDir = tempDir, clockMs = { nowMs })
            val initial = repo.loadCharts()
            assertEquals(6, initial.size)

            // 推进 8 小时：热门榜软过期需刷新，高分榜（48h TTL）仍新鲜不发请求
            nowMs += 8L * 3_600_000L
            val swr = repo.readCachedSnapshot()
            assertTrue(swr != null)
            assertEquals(6, swr!!.rows.size)
            assertTrue(HomeChart.TRENDING_MOVIES in swr.staleCharts)
            assertFalse(HomeChart.TOP_RATED_MOVIES in swr.staleCharts)
            assertFalse(HomeChart.TOP_RATED_SERIES in swr.staleCharts)

            // 热门榜刷新失败时，自动回退硬过期内旧缓存而不返回空列表
            requested.clear()
            failHot = true
            val afterFail = repo.loadCharts()
            assertEquals(6, afterFail.size)
            assertTrue(requested.none { "discover/movie" in it || "discover/tv" in it })
            assertTrue(afterFail.any { it.key == HomeChart.TRENDING_MOVIES.name && it.works.first().title == "热映电影" })
            assertEquals(initial, repo.loadCharts(forceRefresh = true))
            assertTrue(HomeChart.TRENDING_MOVIES in requireNotNull(repo.readCachedSnapshot()).staleCharts)
            nowMs += 65L * 3_600_000L
            assertTrue(repo.loadCharts(forceRefresh = true).none { it.key == HomeChart.TRENDING_MOVIES.name })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun atomicCacheWriteOverwritesCleanlyAndLeavesNoTmpFiles() = runBlocking {
        val tempDir = Files.createTempDirectory("home_charts_atomic_test").toFile()
        try {
            var version = 1
            val http = mockHttp { req ->
                val url = req.url.toString()
                when {
                    "trending/movie/day" in url -> 200 to """{"results":[{"id":$version,"title":"电影V$version","poster_path":"/p.jpg"}]}"""
                    "trending/tv/day" in url -> 200 to """{"results":[{"id":2,"name":"剧集V$version","poster_path":"/p.jpg"}]}"""
                    "discover/movie" in url -> 200 to """{"results":[{"id":3,"title":"高分电影","poster_path":"/p.jpg"}]}"""
                    "discover/tv" in url -> 200 to """{"results":[{"id":4,"name":"高分剧集","poster_path":"/p.jpg"}]}"""
                    "tv_domestic" in url -> 200 to """{"subject_collection_items":[{"id":"11","type":"tv","title":"国产剧","pic":{"large":"https://img/a.jpg"}}]}"""
                    "tv_animation" in url -> 200 to """{"subject_collection_items":[{"id":"12","type":"tv","title":"动画","pic":{"large":"https://img/b.jpg"}}]}"""
                    else -> 404 to "{}"
                }
            }
            val repo = HomeChartsRepository(http, { "k" }, { "zh-CN" }, cacheDir = tempDir)
            assertEquals("电影V1", repo.loadCharts().first { it.key == HomeChart.TRENDING_MOVIES.name }.works.first().title)

            val cacheDir = java.io.File(tempDir, "home_cache")
            assertTrue(java.io.File(cacheDir, "home_charts.json").isFile)
            assertTrue(cacheDir.listFiles().orEmpty().none { ".tmp" in it.name })

            // 二次强刷覆盖已有文件后，读回新版本且无残留 .tmp 文件
            version = 2
            assertEquals("电影V2", repo.loadCharts(forceRefresh = true).first { it.key == HomeChart.TRENDING_MOVIES.name }.works.first().title)
            assertTrue(cacheDir.listFiles().orEmpty().none { ".tmp" in it.name })

            val readerRepo = HomeChartsRepository(http, { "k" }, { "zh-CN" }, cacheDir = tempDir)
            val cached = requireNotNull(readerRepo.readCached())
            assertEquals("电影V2", cached.first { it.key == HomeChart.TRENDING_MOVIES.name }.works.first().title)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun replacingInvalidTmdbKeyWithValidKeyInvalidatesFallbackCache() = runBlocking {
        val tempDir = Files.createTempDirectory("home_charts_key_swap").toFile()
        try {
            var currentKey = "bad-key"
            val http = mockHttp { req ->
                val url = req.url.toString()
                when {
                    "api.themoviedb.org" in url && "api_key=bad-key" in url -> 401 to """{"status_message":"Invalid API key"}"""
                    "trending/movie/day" in url -> 200 to """{"results":[{"id":777,"title":"TMDB热映","poster_path":"/p.jpg"}]}"""
                    "trending/tv/day" in url -> 200 to """{"results":[{"id":778,"name":"TMDB剧集","poster_path":"/p.jpg"}]}"""
                    "discover/movie" in url -> 200 to """{"results":[{"id":779,"title":"TMDB高分片","poster_path":"/p.jpg"}]}"""
                    "discover/tv" in url -> 200 to """{"results":[{"id":780,"name":"TMDB高分剧","poster_path":"/p.jpg"}]}"""
                    "subject_collection/" in url -> 200 to """{"subject_collection_items":[{"id":"d1","type":"movie","title":"豆瓣兜底","pic":{"large":"https://img/d.jpg"}}]}"""
                    else -> 404 to "{}"
                }
            }
            val repo = HomeChartsRepository(http, { currentKey }, { "zh-CN" }, cacheDir = tempDir)
            val fallbackRows = repo.loadCharts()
            assertEquals("豆瓣兜底", fallbackRows.first { it.key == HomeChart.TRENDING_MOVIES.name }.works.first().title)
            assertTrue("无效 Key 下高分剧集应缺失", fallbackRows.none { it.key == HomeChart.TOP_RATED_SERIES.name })

            // 将无效非空 Key 替换为有效 Key：旧快照的 key 指纹不匹配，必须自动失效并拉取真实 TMDB 榜单
            currentKey = "good-key"
            assertNull("更换不同非空 TMDB Key 后旧快照不得被当作命中", repo.readCachedSnapshot())
            val freshRows = repo.loadCharts()
            assertEquals("TMDB热映", freshRows.first { it.key == HomeChart.TRENDING_MOVIES.name }.works.first().title)
            assertTrue("有效 Key 应正常拉回高分剧集榜", freshRows.any { it.key == HomeChart.TOP_RATED_SERIES.name })
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
