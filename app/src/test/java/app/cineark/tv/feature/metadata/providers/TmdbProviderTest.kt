package app.cineark.tv.feature.metadata.providers

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TmdbProvider 单元测试：mock HTTP 验证搜索/详情解析、空 key 短路、HTTP 失败容错。
 */
class TmdbProviderTest {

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
    fun searchMoviesParsesHitsAndSkipsBlankTitles() = runBlocking {
        val urls = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val started = java.util.concurrent.CountDownLatch(2)
        val http = mockHttp { req ->
            urls.add(req.url.toString())
            started.countDown()
            check(started.await(5, java.util.concurrent.TimeUnit.SECONDS))
            200 to """
                {"results":[
                  {"id":550,"title":"Fight Club","release_date":"1999-10-15","vote_average":8.4,"poster_path":"/p1.jpg","overview":"soap"},
                  {"id":0,"title":"","name":"","original_title":""},
                  {"id":157336,"name":"Interstellar","release_date":"2014-11-05","vote_average":0}
                ]}
            """.trimIndent()
        }
        val p = TmdbProvider(http, "key-abc")

        val hits = p.searchMovies("fight")

        assertEquals(2, urls.size)
        assertTrue(urls.all { it.contains("api_key=key-abc") && it.contains("query=fight") })
        assertTrue(urls.any { it.contains("/search/tv") })
        assertTrue(urls.any { it.contains("/search/movie") })
        assertEquals(listOf("movie", "movie", "tv", "tv"), hits.map { it.mediaType })
        // searchMovies 现在合并 movie + tv 两个端点：mock 对两者返回同一响应 →
        // movie 2 条 + tv 2 条 = 4 条（id 相同但 mediaType 不同，按 mediaType:id 去重后仍 4 条）。
        assertEquals(4, hits.size)
        assertEquals("Fight Club", hits[0].title)
        assertEquals(1999, hits[0].year)
        assertEquals(8.4, hits[0].tmdbRating ?: 0.0, 0.001)
        assertEquals("https://image.tmdb.org/t/p/w185/p1.jpg", hits[0].posterUrl)
        assertEquals("Interstellar", hits[1].title)
        assertNull("vote_average=0 应视为无评分", hits[1].tmdbRating)
    }

    @Test
    fun emptyApiKeyShortCircuitsWithoutHttp() = runBlocking {
        val http = mockHttp { error("不应发起 HTTP 请求") }
        val p = TmdbProvider(http, "   ")

        assertTrue(p.searchMovies("anything").isEmpty())
        assertNull(p.search("anything", null))
        assertNull(p.detail(1L))
    }

    @Test
    fun detailParsesAggregatedFieldsAndHandlesHttpFailure() = runBlocking {
        val okHttp = mockHttp {
            200 to """
                {
                  "id":550,"title":"Fight Club","original_title":"Fight Club",
                  "release_date":"1999-10-15","overview":"soap",
                  "poster_path":"/pp.jpg","backdrop_path":"/bb.jpg",
                  "genres":[{"name":"Drama"},{"name":""}],
                  "vote_average":8.4,"external_ids":{"imdb_id":"tt0137523","tvtv_id":""}
                }
            """.trimIndent()
        }
        val errHttp = mockHttp { 404 to "not found" }

        val md = TmdbProvider(okHttp, "k").detail(550)
        val failed = TmdbProvider(errHttp, "k").detail(550)

        assertEquals("Fight Club", md?.title)
        assertEquals(1999, md?.year)
        assertEquals(listOf("Drama"), md?.genres)
        assertEquals(8.4, md?.ratings?.tmdb ?: 0.0, 0.001)
        assertEquals("tt0137523", md?.externalIds?.imdb)
        assertEquals("550", md?.externalIds?.tmdb)
        assertNull("HTTP 404 应返回 null", failed)
    }

    @Test
    fun tvDetailUsesTvEndpointAndFirstAirDate() = runBlocking {
        val urls = mutableListOf<String>()
        val http = mockHttp { req ->
            urls += req.url.toString()
            200 to """
                {
                  "id": 95396,
                  "name": "Severance",
                  "original_name": "Severance",
                  "first_air_date": "2022-02-18",
                  "overview": "Lumon Industries",
                  "poster_path": "/tv.jpg",
                  "backdrop_path": "/tvbg.jpg",
                  "genres": [{"name": "Drama"}],
                  "vote_average": 8.4,
                  "external_ids": {"imdb_id": "tt11280740"}
                }
            """.trimIndent()
        }
        val md = TmdbProvider(http, "k").detail(95396, isTv = true, language = "zh-CN")
        assertTrue(urls.first().contains("/3/tv/95396"))
        assertEquals("Severance", md?.title)
        assertEquals(2022, md?.year)
        assertEquals("tt11280740", md?.externalIds?.imdb)
    }

    @Test
    fun searchRoutesMovieAndTvEndpointsWithProperYearParamsAndBearerToken() = runBlocking {
        val requests = mutableListOf<Request>()
        val http = mockHttp { req ->
            requests += req
            val url = req.url.toString()
            when {
                "/3/search/tv" in url -> 200 to """{"results":[{"id":95396}]}"""
                "/3/search/movie" in url -> 200 to """{"results":[{"id":550}]}"""
                else -> 404 to "{}"
            }
        }

        val v3 = TmdbProvider(http, "k")
        val tvId = v3.search("Severance", year = 2022, isTv = true, language = "zh-CN")
        assertEquals(95396L, tvId)
        val tvUrl = requests.last().url.toString()
        assertTrue(tvUrl.contains("/3/search/tv"))
        assertTrue(tvUrl.contains("first_air_date_year=2022"))
        assertTrue(tvUrl.contains("language=zh-CN"))
        assertTrue(tvUrl.contains("api_key=k"))
        assertTrue(!tvUrl.contains("&year="))

        val movieId = v3.search("Fight Club", year = 1999, isTv = false, language = "zh-CN")
        assertEquals(550L, movieId)
        val movieUrl = requests.last().url.toString()
        assertTrue(movieUrl.contains("/3/search/movie"))
        assertTrue(movieUrl.contains("year=1999"))
        assertTrue(movieUrl.contains("language=zh-CN"))
        assertTrue(movieUrl.contains("api_key=k"))

        val bearerToken = "eyJhbGciOiJIUzI1NiJ9.payload.signature_token_padding_12345"
        val v4 = TmdbProvider(http, bearerToken)
        val bearerTvId = v4.search("Severance", year = 2022, isTv = true, language = "zh-CN")
        assertEquals(95396L, bearerTvId)
        val bearerReq = requests.last()
        assertEquals("Bearer $bearerToken", bearerReq.header("Authorization"))
        assertTrue(!bearerReq.url.toString().contains("api_key="))
    }
}
