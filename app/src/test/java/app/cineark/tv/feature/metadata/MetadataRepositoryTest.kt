package app.cineark.tv.feature.metadata

import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.settings.AppSettingsStore
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataRepositoryTest {

    private class FakeMetadataCacheDao : MetadataCacheDao {
        private val store = LinkedHashMap<Pair<String, String>, MetadataCache>()
        override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
        override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
        override suspend fun prune(cutoff: Long) { store.entries.removeAll { it.value.cachedAt < cutoff } }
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
}
