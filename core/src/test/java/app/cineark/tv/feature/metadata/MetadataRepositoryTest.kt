package app.cineark.tv.feature.metadata

import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.settings.AppSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MetadataRepositoryTest {

    private class FakeMetadataCacheDao : MetadataCacheDao {
        private val store = ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        fun snapshot(): Map<Pair<String, String>, MetadataCache> = HashMap(store)
        override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
        override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
        override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
        override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
        override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
        override suspend fun clearAllTables() { store.clear() }
    }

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
    fun encodeAndDecodePreserveAllFieldsIncludingSpecialCharacters() {
        val repo = MetadataRepository(FakeMetadataCacheDao())
        val original = AggregatedMetadata(
            title = "盗梦空间 \"Inception\"",
            originalTitle = "Inception",
            year = 2010,
            overview = "Line 1\nLine \"2\" \\ slash",
            posterUrl = "https://image.tmdb.org/t/p/w500/poster.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w1280/backdrop.jpg",
            genres = listOf("Sci-Fi", "Thriller"),
            ratings = Ratings(tmdb = 8.4, imdb = 8.8, douban = 9.4, RT = 87),
            externalIds = ExternalIds(tmdb = "27205", imdb = "tt1375666", douban = "3541415"),
        )

        val encoded = repo.encode(original)
        val decoded = repo.decode(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun decodeSupportsLegacyFlatCacheFormatAndRejectsCorruptedJson() {
        val repo = MetadataRepository(FakeMetadataCacheDao())
        val legacy = """{"title":"Matrix","year":1999,"tmdb":8.2,"imdb":8.7}"""

        val decoded = repo.decode(legacy)
        assertNotNull(decoded)
        assertEquals("Matrix", decoded!!.title)
        assertEquals(1999, decoded.year)
        assertEquals(8.2, decoded.ratings.tmdb!!, 1e-6)
        assertEquals(8.7, decoded.ratings.imdb!!, 1e-6)

        assertNull(repo.decode("{not-json"))
    }

    @Test
    fun blankTmdbKeySkipsNetworkAndDynamicKeyCachesFullMetadata() = runBlocking {
        val dao = FakeMetadataCacheDao()
        var dynamicKey = "   "
        val requestedUrls = java.util.concurrent.ConcurrentLinkedQueue<String>()

        val http = mockHttp { req ->
            val url = req.url.toString()
            requestedUrls += url
            when {
                url.contains("/3/search/movie") -> 200 to """
                    {"results":[{"id":157336,"title":"Interstellar","release_date":"2014-11-05","vote_average":8.4,"poster_path":"/p.jpg","overview":"Space"}]}
                """.trimIndent()
                url.contains("/3/movie/157336") -> 200 to """
                    {
                      "id": 157336,
                      "title": "Interstellar",
                      "original_title": "Interstellar",
                      "release_date": "2014-11-05",
                      "overview": "A team of explorers travel through a wormhole.",
                      "poster_path": "/p.jpg",
                      "backdrop_path": "/b.jpg",
                      "vote_average": 8.4,
                      "genres": [{"name": "Sci-Fi"}, {"name": "Drama"}],
                      "external_ids": {"imdb_id": "tt0816692"}
                    }
                """.trimIndent()
                // 空 Key 兜底：Wikipedia 搜索/摘要（zh 命中）。
                url.contains("wikipedia.org/w/api.php") -> 200 to """
                    {"query":{"search":[{"title":"星际穿越","snippet":"2014 年科幻电影 <i>Interstellar</i>"}]}}
                """.trimIndent()
                url.contains("wikipedia.org/api/rest_v1/page/summary") -> 200 to """
                    {"title":"星际穿越","extract":"《星际穿越》是 2014 年的科幻电影。","thumbnail":{"source":"https://zh.wikipedia.org/wiki/Special:FilePath/Interstellar.jpg"},"content_url":"https://zh.wikipedia.org/wiki/星际穿越"}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }

        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { dynamicKey })

        // 1. 空 Key：搜索走 Wikipedia 兜底；详情同时走 Wikipedia + 公开免登录评分源。
        val wikiHits = repo.search("Interstellar")
        assertTrue(wikiHits.isNotEmpty())
        assertEquals("wiki", wikiHits.first().mediaType)
        val wiki = repo.fetch("Interstellar", 2014)
        assertNotNull(wiki)
        assertEquals("星际穿越", wiki!!.title)
        assertTrue(requestedUrls.none { it.contains("themoviedb.org") })
        assertTrue(requestedUrls.any { it.contains("wikipedia.org") })
        // 兜底结果也进缓存：第二次 fetch 无新增 HTTP。
        val wikiCalls = requestedUrls.size
        assertEquals(wiki, repo.fetch("Interstellar", 2014))
        assertEquals(wikiCalls, requestedUrls.size)
        requestedUrls.clear()

        // 2. Key injected dynamically -> fetches TMDB and caches lossless metadata
        dynamicKey = "live-tmdb-key-123"
        // 注意：步骤 1 已把 wiki 结果写进 "Interstellar|2014" 缓存；换源验证用新 key。
        val first = repo.fetch("Interstellar", 2015)
        assertNotNull(first)
        assertEquals("Interstellar", first!!.title)
        assertEquals("A team of explorers travel through a wormhole.", first.overview)
        assertEquals(listOf("Sci-Fi", "Drama"), first.genres)
        assertEquals("tt0816692", first.externalIds.imdb)
        assertTrue(requestedUrls.any { it.contains("api_key=live-tmdb-key-123") })

        // 3. Second fetch hits cache and preserves overview / genres / externalIds without extra HTTP
        val callsBeforeSecond = requestedUrls.size
        val second = repo.fetch("Interstellar", 2015)
        assertEquals(first, second)
        assertEquals(callsBeforeSecond, requestedUrls.size)
    }

    @Test
    fun fetchHitRoutesTvSearchHitsToTvDetailEndpoint() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val urls = mutableListOf<String>()
        val http = mockHttp { req ->
            val u = req.url.toString()
            urls += u
            if ("/3/tv/1399" in u) {
                200 to """
                    {"id":1399,"name":"Game of Thrones","first_air_date":"2011-04-17","vote_average":8.4,"genres":[{"name":"Drama"}]}
                """.trimIndent()
            } else 404 to "{}"
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })
        val md = repo.fetchHit(
            app.cineark.tv.feature.metadata.providers.TmdbProvider.SearchHit(
                id = 1399L,
                title = "Game of Thrones",
                year = 2011,
                tmdbRating = 8.4,
                posterUrl = null,
                overview = null,
                mediaType = "tv",
            ),
        )
        assertNotNull(md)
        assertEquals("Game of Thrones", md?.title)
        assertTrue(urls.any { "/3/tv/1399" in it })
    }

    @Test
    fun noTmdbKeyStillFetchesPublicRatingsFromDoubanImdbRtAndBangumi() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val http = mockHttp { req ->
            val u = req.url.toString()
            when {
                u.contains("wikipedia.org") -> 404 to "{}"
                u.contains("v3.sg.media-imdb.com/suggestion") -> 200 to """
                    {"d":[
                      {"id":"tt26743760","l":"The Apothecary Diaries","qid":"tvSeries","y":2023,"rank":120}
                    ]}
                """.trimIndent()
                u.contains("api.graphql.imdb.com") -> 200 to """
                    {"data":{"title":{"id":"tt26743760","titleText":{"text":"The Apothecary Diaries"},"originalTitleText":{"text":"Kusuriya no hitorigoto"},"ratingsSummary":{"aggregateRating":8.6,"voteCount":30733},"releaseYear":{"year":2023},"genres":{"genres":[{"text":"Animation"}]}}}}
                """.trimIndent()
                u.contains("m.douban.com/rexxar/api/v2/search/weixin") -> 200 to """
                    {"items":[
                      {"layout":"subject","target_type":"tv","target":{"id":"37896865","title":"药屋少女的呢喃 真人版","year":"2028","rating":{"value":0,"count":0}}},
                      {"layout":"subject","target_type":"tv","target":{"id":"35256419","title":"药屋少女的呢喃","year":"2023","rating":{"value":8.3,"count":24351}}}
                    ]}
                """.trimIndent()
                u.contains("api.bgm.tv/v0/search/subjects") -> 200 to """
                    {"data":[
                      {"id":420628,"name_cn":"药屋少女的呢喃","name":"薬屋のひとりごと","date":"2023-10-21","rating":{"score":7.5}}
                    ]}
                """.trimIndent()
                u.contains("rottentomatoes.com/tv/the_apothecary_diaries") -> 200 to """
                    <html><script type="application/ld+json">{"aggregateRating":{"ratingValue":96}}</script></html>
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "" })
        val md = repo.fetchForItem(
            title = "药屋少女的呢喃",
            year = 2023,
            isTv = true,
            genres = listOf("动画", "剧情"),
            enabledRatingSources = AppSettingsStore.ALL_RATING_SOURCES.toSet(),
        )
        assertNotNull(md)
        assertEquals(8.3, md!!.ratings.douban!!, 1e-6)
        assertEquals(8.6, md.ratings.imdb!!, 1e-6)
        assertEquals(96, md.ratings.RT)
        assertEquals(7.5, md.ratings.bangumi!!, 1e-6)
        assertEquals("tt26743760", md.externalIds.imdb)
        assertEquals("35256419", md.externalIds.douban)
        assertEquals("420628", md.externalIds.bangumi)
    }

    @Test
    fun rottenTomatoesParserDoesNotMultiplyPercentageByTen() {
        assertEquals(73, app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider.parseCriticScorePercent("""{"ratingValue":"73"}"""))
        assertEquals(96, app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider.parseCriticScorePercent("""{"ratingValue":96}"""))
        assertEquals(85, app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider.parseCriticScorePercent("""{"ratingValue":8.5}"""))
        assertNull(app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider.toSlug("星际穿越"))
        assertEquals("the_apothecary_diaries", app.cineark.tv.feature.metadata.providers.RottenTomatoesProvider.toSlug("The Apothecary Diaries"))
    }

    @Test
    fun fetchForItemWithoutTmdbIdRoutesTvToTvSearchAndDetail() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val urls = mutableListOf<String>()
        val http = mockHttp { req ->
            val u = req.url.toString()
            urls += u
            when {
                "/3/search/tv" in u -> 200 to """{"results":[{"id":95396}]}"""
                "/3/tv/95396" in u -> 200 to """
                    {"id":95396,"name":"人生切割术","first_air_date":"2022-02-18","vote_average":8.4,"genres":[{"name":"Drama"}]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })
        val md = repo.fetchForItem(
            title = "人生切割术",
            year = 2022,
            isTv = true,
            enabledRatingSources = setOf("TMDB"),
        )
        assertNotNull(md)
        assertTrue(urls.none { "/3/search/movie" in it })
        assertTrue(urls.any { "/3/search/tv" in it && "first_air_date_year=2022" in it })
        assertTrue(urls.any { "/3/tv/95396" in it })
        assertEquals(8.4, md?.ratings?.tmdb ?: 0.0, 1e-6)
        assertEquals("95396", md?.externalIds?.tmdb)
    }

    @Test
    fun fetchForItemWithNullIsTvFallsBackFromMovieToTvSearch() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val urls = mutableListOf<String>()
        val http = mockHttp { req ->
            val u = req.url.toString()
            urls += u
            when {
                "/3/search/movie" in u -> 200 to """{"results":[]}"""
                "/3/search/tv" in u -> 200 to """{"results":[{"id":95396}]}"""
                "/3/tv/95396" in u -> 200 to """
                    {"id":95396,"name":"人生切割术","first_air_date":"2022-02-18","vote_average":8.4,"genres":[{"name":"Drama"}]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })
        val md = repo.fetchForItem(
            title = "人生切割术",
            year = 2022,
            isTv = null,
            enabledRatingSources = setOf("TMDB"),
        )
        assertNotNull(md)
        assertTrue(urls.any { "/3/search/movie" in it })
        assertTrue(urls.any { "/3/search/tv" in it })
        assertTrue(urls.any { "/3/tv/95396" in it })
        assertEquals(8.4, md?.ratings?.tmdb ?: 0.0, 1e-6)
    }

    @Test
    fun defaultRatingSourcesSkipOptInProvidersAcrossEntryPoints() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val urls = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val http = mockHttp { req ->
            val u = req.url.toString()
            urls += u
            when {
                "/3/search/movie" in u -> 200 to """{"results":[{"id":157336,"title":"Interstellar","release_date":"2014-11-05"}]}"""
                "/3/movie/157336" in u -> 200 to """
                    {"id":157336,"title":"Interstellar","release_date":"2014-11-05","vote_average":8.4,"genres":[{"name":"Sci-Fi"}]}
                """.trimIndent()
                "/3/tv/1399" in u -> 200 to """
                    {"id":1399,"name":"Game of Thrones","first_air_date":"2011-04-17","vote_average":8.4,"genres":[{"name":"Drama"}]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })

        assertNotNull(repo.fetch("Interstellar", 2014))
        assertNotNull(repo.fetchByTmdbId(1399L, isTv = true, fallbackTitle = "Game of Thrones", year = 2011))
        assertNotNull(
            repo.fetchHit(
                app.cineark.tv.feature.metadata.providers.TmdbProvider.SearchHit(
                    id = 157336L,
                    title = "Interstellar",
                    year = 2014,
                    tmdbRating = 8.4,
                    posterUrl = null,
                    overview = null,
                    mediaType = "movie",
                ),
            ),
        )

        val joined = urls.joinToString("\n")
        assertTrue("Unexpected Douban request:\n$joined", urls.none { "douban.com" in it })
        assertTrue("Unexpected IMDb request:\n$joined", urls.none { "imdb.com" in it })
        assertTrue("Unexpected Rotten Tomatoes request:\n$joined", urls.none { "rottentomatoes.com" in it })
    }

    @Test
    fun doubanImdbLookupRejectsUnrelatedLowScoreAndMatchesSeasonSuffix() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val http = mockHttp { req ->
            val u = req.url.toString()
            when {
                u.contains("wikipedia.org") -> 404 to "{}"
                u.contains("q=tt3568924") -> 200 to """
                    {"items":[
                      {"layout":"subject","target_type":"movie","target":{"id":"9999999","title":"无关低分片","year":"2025","rating":{"value":3.1,"count":42}}},
                      {"layout":"subject","target_type":"movie","target":{"id":"35689244","title":"F1：狂飙飞车","year":"2025","rating":{"value":8.7,"count":555075}}}
                    ]}
                """.trimIndent()
                u.contains("q=%E6%B5%8B%E8%AF%95%E7%94%B5%E5%BD%B1") -> 200 to """
                    {"items":[
                      {"layout":"subject","target_type":"movie","target":{"id":"1111111","title":"完全不相关的烂片","year":"2025","rating":{"value":3.1,"count":120}}}
                    ]}
                """.trimIndent()
                u.contains("subject_suggest") -> 200 to """
                    [
                      {"id":"2222222","type":"celebrity","title":"测试电影导演","sub_title":"","year":""},
                      {"id":"3333333","type":"movie","title":"无关推荐","sub_title":"","year":"2025"}
                    ]
                """.trimIndent()
                u.contains("q=%E7%BB%9D%E5%91%BD%E6%AF%92%E5%B8%88") -> 200 to """
                    {"items":[
                      {"layout":"subject","target_type":"tv","target":{"id":"2373195","title":"绝命毒师 第一季","year":"2008","rating":{"value":9.2,"count":398692}}}
                    ]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val provider = app.cineark.tv.feature.metadata.providers.DoubanProvider(http)

        // 无标题交集的 3.1 分无关片必须被硬门槛拒绝（返回 Int.MIN_VALUE）
        assertEquals(
            Int.MIN_VALUE,
            provider.scoreCandidate(
                query = "F1：狂飙飞车",
                queryYear = 2025,
                queryIsTv = false,
                title = "完全无关烂片",
                year = 2025,
                targetType = "movie",
                rating = 3.1,
                ratingCount = 120,
            ),
        )

        // 标题未命中且 subject_suggest 只有 celebrity/无关片时不得返回错分
        assertNull(provider.search("测试电影", year = 2025, isTv = false))

        // 剧集名剥离季后缀后可准确命中第一季
        val bb = provider.search("绝命毒师", year = 2008, isTv = true)
        assertNotNull(bb)
        assertEquals("2373195", bb?.id)
        assertEquals(9.2, bb?.rating ?: 0.0, 1e-6)

        // MetadataRepository 通过 IMDb tt ID 精确直查豆瓣 8.7 分正片
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "" })
        val md = repo.fetchForItem(
            title = "F1",
            year = 2025,
            isTv = false,
            imdbId = "tt3568924",
            enabledRatingSources = setOf("豆瓣"),
        )
        assertNotNull(md)
        assertEquals("35689244", md?.externalIds?.douban)
        assertEquals(8.7, md?.ratings?.douban ?: 0.0, 1e-6)
    }

    @Test
    fun decoupledBaseAndRatingCacheRespectsLanguageTtlAndNegativeCache() = runBlocking {
        val dao = FakeMetadataCacheDao()
        var nowMs = 1_767_225_600_000L // 2026-01-01T00:00:00Z
        var lang = "zh-CN"
        val urls = java.util.concurrent.CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            val u = req.url.toString()
            urls += u
            when {
                "/3/movie/100" in u && "language=zh-CN" in u -> 200 to """
                    {"id":100,"title":"盗梦空间","original_title":"Inception","release_date":"2010-07-16","vote_average":8.4,"genres":[{"name":"Sci-Fi"}]}
                """.trimIndent()
                "/3/movie/100" in u && "language=en-US" in u -> 200 to """
                    {"id":100,"title":"Inception","original_title":"Inception","release_date":"2010-07-16","vote_average":8.4,"genres":[{"name":"Sci-Fi"}]}
                """.trimIndent()
                "m.douban.com/rexxar/api/v2/search/weixin" in u -> 200 to """
                    {"items":[{"layout":"subject","target_type":"movie","target":{"id":"3541415","title":"盗梦空间","year":"2010","rating":{"value":9.4,"count":2000000}}}]}
                """.trimIndent()
                "/3/person/6193" in u -> 200 to """
                    {"id":6193,"name":"Leonardo DiCaprio","biography":"Actor","birthday":"1974-11-11","combined_credits":{"cast":[]}}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" }, languageProvider = { lang }, clockMs = { nowMs })

        // 1. 仅启 TMDB 拉取一次老片（2010）：写入 30d/90d 长期基础资料缓存
        val onlyTmdb = repo.fetchByTmdbId(100L, isTv = false, fallbackTitle = "盗梦空间", year = 2010, enabledRatingSources = setOf("TMDB"))
        assertEquals("盗梦空间", onlyTmdb?.title)
        assertEquals(1, urls.count { "/3/movie/100" in it })

        // 2. 随后开启豆瓣评分：必须复用 TMDB 基础缓存（不再重拉 /3/movie/100）
        val withDouban = repo.fetchByTmdbId(100L, isTv = false, fallbackTitle = "盗梦空间", year = 2010, enabledRatingSources = setOf("TMDB", "豆瓣"))
        assertEquals(1, urls.count { "/3/movie/100" in it })
        assertEquals(9.4, withDouban?.ratings?.douban ?: 0.0, 1e-6)
        assertEquals(1, urls.count { "douban.com" in it })

        // 3. 切换语言到 en-US：基础资料按语言隔离重新拉取，但豆瓣评分缓存仍保持独立
        lang = "en-US"
        val enMeta = repo.fetchByTmdbId(100L, isTv = false, fallbackTitle = "盗梦空间", year = 2010, enabledRatingSources = setOf("TMDB"))
        assertEquals("Inception", enMeta?.title)
        assertEquals(2, urls.count { "/3/movie/100" in it })

        // 4. 未命中片名写入 12h 负缓存，短时间二次请求不打网络
        urls.clear()
        assertNull(repo.fetchForItem(title = "不存在的冷门片XYZ", year = 2025, isTv = false, enabledRatingSources = setOf("TMDB")))
        val callsAfterMiss = urls.size
        assertTrue(callsAfterMiss > 0)
        assertNull(repo.fetchForItem(title = "不存在的冷门片XYZ", year = 2025, isTv = false, enabledRatingSources = setOf("TMDB")))
        assertEquals(callsAfterMiss, urls.size)

        // 5. 推进 13h 后负缓存失效，但 2010 年老片基础缓存依然命中
        nowMs += 13L * 3_600_000L
        assertEquals("Inception", repo.fetchByTmdbId(100L, isTv = false, fallbackTitle = "盗梦空间", year = 2010, enabledRatingSources = setOf("TMDB"))?.title)
        assertEquals(0, urls.count { "/3/movie/100" in it })

        // 6. 演员档案长期缓存
        val p1 = repo.fetchPersonDetail(6193L, "Leonardo DiCaprio")
        val p2 = repo.fetchPersonDetail(6193L, "Leonardo DiCaprio")
        assertEquals("Leonardo DiCaprio", p1?.name)
        assertEquals(p1, p2)
        assertEquals(1, urls.count { "/3/person/6193" in it })
    }

    @Test
    fun transientErrorsDoNotPoisonNegativeCacheAcrossBaseRatingsAndPerson() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val mode = AtomicInteger(0) // 0 = IOException, 1 = HTTP 503, 2 = 200 OK
        val http = mockHttp { req ->
            val u = req.url.toString()
            when (mode.get()) {
                0 -> throw IOException("simulated timeout")
                1 -> 503 to """{"error":"unavailable"}"""
                else -> when {
                    "/3/movie/777" in u -> 200 to """
                        {"id":777,"title":"测试番剧电影","original_title":"Test Anime Film","release_date":"2024-05-01","vote_average":8.5,"genres":[{"name":"动画"}]}
                    """.trimIndent()
                    "v3.sg.media-imdb.com/suggestion" in u -> 200 to """
                        {"d":[{"id":"tt9900777","l":"Test Anime Film","qid":"movie","y":2024,"rank":50}]}
                    """.trimIndent()
                    "api.graphql.imdb.com" in u -> 200 to """
                        {"data":{"title":{"id":"tt9900777","titleText":{"text":"Test Anime Film"},"ratingsSummary":{"aggregateRating":8.2,"voteCount":1000},"releaseYear":{"year":2024}}}}
                    """.trimIndent()
                    "m.douban.com/rexxar/api/v2/search/weixin" in u -> 200 to """
                        {"items":[{"layout":"subject","target_type":"movie","target":{"id":"9900777","title":"测试番剧电影","year":"2024","rating":{"value":8.9,"count":50000}}}]}
                    """.trimIndent()
                    "rottentomatoes.com/m/test_anime_film" in u -> 200 to """
                        <html><script type="application/ld+json">{"aggregateRating":{"ratingValue":92}}</script></html>
                    """.trimIndent()
                    "api.bgm.tv/v0/search/subjects" in u -> 200 to """
                        {"data":[{"id":777001,"name_cn":"测试番剧电影","name":"Test Anime Film","date":"2024-05-01","rating":{"score":7.9}}]}
                    """.trimIndent()
                    "/3/person/888" in u -> 200 to """
                        {"id":888,"name":"Jane Doe","biography":"Director","combined_credits":{"cast":[]}}
                    """.trimIndent()
                    else -> 404 to "{}"
                }
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })

        // 1. 网络 IOException：基础资料、多源评分与演员详情均不得写入负缓存
        assertNull(
            repo.fetchForItem(
                title = "测试番剧电影",
                year = 2024,
                isTv = false,
                tmdbId = 777L,
                genres = listOf("动画"),
                originalTitle = "Test Anime Film",
                enabledRatingSources = AppSettingsStore.ALL_RATING_SOURCES.toSet(),
            ),
        )
        assertNull(repo.fetchPersonDetail(888L, "Jane Doe"))
        assertTrue(
            "IOException 不得写入任何负缓存行：${dao.snapshot().values}",
            dao.snapshot().values.none { it.isNegative },
        )

        // 2. HTTP 503 服务端瞬态故障：同样不得写入负缓存
        mode.set(1)
        assertNull(
            repo.fetchForItem(
                title = "测试番剧电影",
                year = 2024,
                isTv = false,
                tmdbId = 777L,
                genres = listOf("动画"),
                originalTitle = "Test Anime Film",
                enabledRatingSources = AppSettingsStore.ALL_RATING_SOURCES.toSet(),
            ),
        )
        assertNull(repo.fetchPersonDetail(888L, "Jane Doe"))
        assertTrue(
            "HTTP 503 不得写入任何负缓存行：${dao.snapshot().values}",
            dao.snapshot().values.none { it.isNegative },
        )

        // 3. 网络恢复后重试立即命中完整基础资料、全评分源与演员详情
        mode.set(2)
        val recovered = repo.fetchForItem(
            title = "测试番剧电影",
            year = 2024,
            isTv = false,
            tmdbId = 777L,
            genres = listOf("动画"),
            originalTitle = "Test Anime Film",
            enabledRatingSources = AppSettingsStore.ALL_RATING_SOURCES.toSet(),
        )
        assertNotNull(recovered)
        assertEquals("测试番剧电影", recovered!!.title)
        assertEquals(8.5, recovered.ratings.tmdb!!, 1e-6)
        assertEquals(8.2, recovered.ratings.imdb!!, 1e-6)
        assertEquals(8.9, recovered.ratings.douban!!, 1e-6)
        assertEquals(92, recovered.ratings.RT)
        assertEquals(7.9, recovered.ratings.bangumi!!, 1e-6)

        val person = repo.fetchPersonDetail(888L, "Jane Doe")
        assertNotNull(person)
        assertEquals("Jane Doe", person!!.name)
    }

    @Test
    fun authoritativeCleanMissesWriteNegativeCacheAndSkipSubsequentNetwork() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val calls = AtomicInteger(0)
        val http = mockHttp { req ->
            calls.incrementAndGet()
            val u = req.url.toString()
            when {
                "/3/search/" in u -> 200 to """{"results":[]}"""
                "v3.sg.media-imdb.com" in u -> 200 to """{"d":[]}"""
                "m.douban.com/rexxar/api/v2/search/weixin" in u -> 200 to """{"items":[]}"""
                "movie.douban.com/j/subject_suggest" in u -> 200 to """[]"""
                "api.bgm.tv/v0/search/subjects" in u -> 200 to """{"data":[]}"""
                else -> 404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })

        assertNull(
            repo.fetchForItem(
                title = "Authoritative Miss Anime",
                year = 2024,
                isTv = false,
                genres = listOf("动画"),
                originalTitle = "Authoritative Miss Anime",
                enabledRatingSources = AppSettingsStore.ALL_RATING_SOURCES.toSet(),
            ),
        )
        assertNull(repo.fetchPersonDetail(404404L, "Unknown Person"))

        val callsAfterFirst = calls.get()
        assertTrue(callsAfterFirst > 0)
        assertTrue(dao.snapshot().values.any { it.provider == MetadataRepository.PROVIDER_BASE && it.isNegative })
        assertTrue(dao.snapshot().values.any { it.provider == MetadataRepository.PROVIDER_RATING_IMDB && it.isNegative })
        assertTrue(dao.snapshot().values.any { it.provider == MetadataRepository.PROVIDER_RATING_DOUBAN && it.isNegative })
        assertTrue(dao.snapshot().values.any { it.provider == MetadataRepository.PROVIDER_RATING_RT && it.isNegative })
        assertTrue(dao.snapshot().values.any { it.provider == MetadataRepository.PROVIDER_RATING_BANGUMI && it.isNegative })
        assertTrue(dao.snapshot().values.any { it.provider == MetadataRepository.PROVIDER_PERSON && it.isNegative })

        // 二次请求全部命中负缓存：零新增网络请求
        assertNull(
            repo.fetchForItem(
                title = "Authoritative Miss Anime",
                year = 2024,
                isTv = false,
                genres = listOf("动画"),
                originalTitle = "Authoritative Miss Anime",
                enabledRatingSources = AppSettingsStore.ALL_RATING_SOURCES.toSet(),
            ),
        )
        assertNull(repo.fetchPersonDetail(404404L, "Unknown Person"))
        assertEquals(callsAfterFirst, calls.get())
    }

    @Test
    fun concurrentColdMissesCoalesceIntoSingleUpstreamFetchAndSurvivePartialCancel() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val tmdbStarted = CountDownLatch(1)
        val tmdbRelease = CountDownLatch(1)
        val doubanStarted = CountDownLatch(1)
        val doubanRelease = CountDownLatch(1)
        val tmdbCalls = AtomicInteger(0)
        val doubanCalls = AtomicInteger(0)

        val http = mockHttp { req ->
            val u = req.url.toString()
            when {
                "/3/movie/157336" in u -> {
                    tmdbCalls.incrementAndGet()
                    tmdbStarted.countDown()
                    tmdbRelease.await(5, TimeUnit.SECONDS)
                    200 to """
                        {"id":157336,"title":"星际穿越","original_title":"Interstellar","release_date":"2014-11-05","vote_average":8.4,"genres":[{"name":"Sci-Fi"}]}
                    """.trimIndent()
                }
                "m.douban.com/rexxar/api/v2/search/weixin" in u -> {
                    doubanCalls.incrementAndGet()
                    doubanStarted.countDown()
                    doubanRelease.await(5, TimeUnit.SECONDS)
                    200 to """
                        {"items":[{"layout":"subject","target_type":"movie","target":{"id":"1889243","title":"星际穿越","year":"2014","rating":{"value":9.4,"count":1500000}}}]}
                    """.trimIndent()
                }
                else -> 404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })

        try {
            val d1 = async(Dispatchers.IO) {
                repo.fetchByTmdbId(157336L, isTv = false, fallbackTitle = "星际穿越", year = 2014, enabledRatingSources = setOf("TMDB", "豆瓣"))
            }
            assertTrue(tmdbStarted.await(5, TimeUnit.SECONDS))
            val d2 = async(Dispatchers.IO) {
                repo.fetchByTmdbId(157336L, isTv = false, fallbackTitle = "星际穿越", year = 2014, enabledRatingSources = setOf("TMDB", "豆瓣"))
            }
            val d3 = async(Dispatchers.IO) {
                repo.fetchByTmdbId(157336L, isTv = false, fallbackTitle = "星际穿越", year = 2014, enabledRatingSources = setOf("TMDB", "豆瓣"))
            }
            delay(100)
            // 取消其中一个并发等待方（如 Hero 切入详情页取消 Hero 预取），其余等待方仍共享同一在途请求
            d3.cancelAndJoin()
            tmdbRelease.countDown()

            assertTrue(doubanStarted.await(5, TimeUnit.SECONDS))
            delay(100)
            doubanRelease.countDown()

            val r1 = d1.await()
            val r2 = d2.await()
            assertNotNull(r1)
            assertEquals(r1, r2)
            assertEquals(8.4, r1!!.ratings.tmdb!!, 1e-6)
            assertEquals(9.4, r1.ratings.douban!!, 1e-6)
            assertEquals(1, tmdbCalls.get())
            assertEquals(1, doubanCalls.get())
        } finally {
            tmdbRelease.countDown()
            doubanRelease.countDown()
        }
    }

    @Test
    fun cancellingOnlyWaiterDoesNotWriteNegativeCache() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger(0)

        val http = mockHttp { req ->
            val u = req.url.toString()
            if ("/3/movie/27205" in u) {
                val n = calls.incrementAndGet()
                if (n == 1) {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
                200 to """
                    {"id":27205,"title":"盗梦空间","release_date":"2010-07-16","vote_average":8.4,"genres":[{"name":"Sci-Fi"}]}
                """.trimIndent()
            } else {
                404 to "{}"
            }
        }
        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "k" })

        try {
            val job = async(Dispatchers.IO) {
                repo.fetchByTmdbId(27205L, isTv = false, fallbackTitle = "盗梦空间", year = 2010, enabledRatingSources = setOf("TMDB"))
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            job.cancelAndJoin()
            assertFalse(job.isActive)
        } finally {
            release.countDown()
        }
        delay(50)
        assertTrue("取消请求不得写入负缓存", dao.snapshot().values.none { it.isNegative })

        val retry = repo.fetchByTmdbId(27205L, isTv = false, fallbackTitle = "盗梦空间", year = 2010, enabledRatingSources = setOf("TMDB"))
        assertNotNull(retry)
        assertEquals("盗梦空间", retry!!.title)
    }

    @Test
    fun varietyShowRejectsAmericanMovieImdbMismatchAndRetainsUnratedDoubanId() = runBlocking {
        val dao = FakeMetadataCacheDao()
        val http = mockHttp { req ->
            val u = req.url.toString()
            when {
                u.contains("wikipedia.org") -> 404 to "{}"
                u.contains("v3.sg.media-imdb.com/suggestion") -> 200 to """
                    {"d":[
                      {"id":"tt0093894","l":"The Running Man","qid":"movie","y":1987,"rank":320},
                      {"id":"tt1234567","l":"Unrelated American Comedy","qid":"movie","y":2024,"rank":500},
                      {"id":"tt7654321","l":"Random US Reality TV","qid":"tvSeries","y":2024,"rank":120}
                    ]}
                """.trimIndent()
                u.contains("m.douban.com/rexxar/api/v2/search/weixin") -> 200 to """
                    {"items":[
                      {"layout":"subject","target_type":"tv","target":{"id":"36888888","title":"奔跑吧 第十二季","year":"2024","rating":{"value":0,"count":0}}}
                    ]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val movieOnlyHttp = mockHttp { req ->
            if (req.url.toString().contains("v3.sg.media-imdb.com/suggestion")) {
                200 to """
                    {"d":[
                      {"id":"tt0093894","l":"The Running Man","qid":"movie","y":1987,"rank":320},
                      {"id":"tt1234567","l":"Unrelated American Comedy","qid":"movie","y":2024,"rank":500}
                    ]}
                """.trimIndent()
            } else 404 to "{}"
        }
        val imdbProvider = app.cineark.tv.feature.metadata.providers.ImdbProvider(movieOnlyHttp)
        assertNull(imdbProvider.searchId("奔跑吧 第十二季", year = 2024, isTv = true))
        assertNull(imdbProvider.searchId("Keep Running", year = 2024, isTv = true))

        val repo = MetadataRepository(dao, http, tmdbKeyProvider = { "" })
        val md = repo.fetchForItem(
            title = "奔跑吧 第十二季",
            year = 2024,
            isTv = true,
            genres = listOf("真人秀", "综艺"),
            enabledRatingSources = setOf("豆瓣", "IMDb"),
        )
        assertNotNull(md)
        assertEquals("36888888", md?.externalIds?.douban)
        assertNull(md?.externalIds?.imdb)
        assertNull(md?.ratings?.douban)
    }

    @Test
    fun tmdbSearchRejectsUnrelatedFirstResultAndPicksMatchingTitle() = runBlocking {
        val http = mockHttp { req ->
            val u = req.url.toString()
            when {
                "/3/search/tv" in u && "query=%E5%93%88%E5%93%88" in u -> 200 to """
                    {"results":[
                      {"id":11111,"name":"Completely Unrelated US Show","original_name":"Completely Unrelated US Show","first_air_date":"2024-01-01"},
                      {"id":22222,"name":"哈哈哈哈哈","original_name":"哈哈哈哈哈","first_air_date":"2024-03-23"}
                    ]}
                """.trimIndent()
                "/3/search/tv" in u -> 200 to """
                    {"results":[
                      {"id":99999,"name":"Totally Different Movie","original_name":"Totally Different Movie","first_air_date":"2018-05-01"}
                    ]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val tmdb = app.cineark.tv.feature.metadata.providers.TmdbProvider(http, "test-key")
        assertEquals(22222L, tmdb.search("哈哈哈哈哈", year = 2024, isTv = true))
        assertNull(tmdb.search("某冷门国内综艺", year = 2025, isTv = true))
    }
}
