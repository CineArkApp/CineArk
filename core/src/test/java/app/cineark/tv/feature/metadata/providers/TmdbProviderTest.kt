package app.cineark.tv.feature.metadata.providers

import app.cineark.tv.core.data.net.RequestBackoff
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TmdbProvider 单元测试：mock HTTP 验证搜索/详情解析、Bearer/v3 认证、特殊字符编码、无 Key 回退与 HTTP 失败容错。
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
        val requests = ConcurrentLinkedQueue<Request>()
        val started = CountDownLatch(2)
        val concurrentReached = AtomicBoolean(true)
        val http = mockHttp { req ->
            requests.add(req)
            started.countDown()
            if (!started.await(5, TimeUnit.SECONDS)) {
                concurrentReached.set(false)
            }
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

        assertTrue("movie 与 tv 搜索应并发执行", concurrentReached.get())
        assertEquals(2, requests.size)
        assertTrue(requests.all {
            it.url.queryParameter("api_key") == "key-abc" &&
                it.url.queryParameter("query") == "fight" &&
                it.header("Authorization") == null
        })
        assertTrue(requests.any { it.url.encodedPath == "/3/search/tv" })
        assertTrue(requests.any { it.url.encodedPath == "/3/search/movie" })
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
    fun searchMoviesWithBearerTokenUsesAuthorizationHeaderForBothMovieAndTv() = runBlocking {
        val token = "test.only." + "x".repeat(45)
        val requests = ConcurrentLinkedQueue<Request>()
        var gateConcurrency = false
        val started = CountDownLatch(2)
        val concurrentReached = AtomicBoolean(true)
        val http = mockHttp { req ->
            requests.add(req)
            if (gateConcurrency) {
                started.countDown()
                if (!started.await(5, TimeUnit.SECONDS)) {
                    concurrentReached.set(false)
                }
            }
            when (req.url.encodedPath) {
                "/3/search/movie" -> 200 to """{"results":[{"id":9,"title":"Movie A"},{"id":9,"title":"Movie A Dup"}]}"""
                "/3/search/tv" -> 200 to """{"results":[{"id":9,"name":"Show A"},{"id":10,"name":"Show B"},{"id":10,"name":"Show B Dup"}]}"""
                else -> 404 to "{}"
            }
        }
        val provider = TmdbProvider(http, token)

        assertEquals(9L, provider.search("Movie A", null))
        val control = requests.remove()
        assertTrue("单条 search 的 Authorization 头应携带 Bearer 令牌", control.header("Authorization") == "Bearer $token")
        assertNull("单条 search 不得在 URL 中携带 api_key", control.url.queryParameter("api_key"))
        assertFalse("单条 search URL 不得包含令牌明文", token in control.url.toString())

        gateConcurrency = true
        val hits = provider.searchMovies("test")

        assertTrue("movie 与 tv 列表搜索应并发执行", concurrentReached.get())
        assertEquals(listOf("movie" to 9L, "tv" to 9L, "tv" to 10L), hits.map { it.mediaType to it.id })
        val captured = requests.toList()
        assertEquals(2, captured.size)
        assertEquals(setOf("/3/search/movie", "/3/search/tv"), captured.map { it.url.encodedPath }.toSet())
        assertEquals("Bearer 列表搜索 URL 中 api_key 参数数量必须为 0", 0, captured.count { it.url.queryParameter("api_key") != null })
        assertEquals("Bearer 列表搜索 URL 不得包含 api_key 字样", 0, captured.count { "api_key" in it.url.toString() })
        assertEquals("Bearer 列表搜索 URL 不得包含令牌明文", 0, captured.count { token in it.url.toString() })
        assertEquals("movie 与 tv 两个分支均必须携带 Bearer Authorization 头", 2, captured.count { it.header("Authorization") == "Bearer $token" })
        assertTrue("movie 与 tv 两个分支均应携带 Accept: application/json", captured.all { it.header("Accept") == "application/json" })
        assertTrue("查询词应正确传递给双分支", captured.all { it.url.queryParameter("query") == "test" })
    }

    @Test
    fun searchMoviesWithV3KeyUsesApiKeyQueryParamWithoutAuthorizationHeader() = runBlocking {
        val requests = ConcurrentLinkedQueue<Request>()
        val http = mockHttp { req ->
            requests.add(req)
            200 to """{"results":[{"id":9,"title":"Test"}]}"""
        }
        val provider = TmdbProvider(http, "demo-key")

        val hits = provider.searchMovies("test")

        assertEquals(2, hits.size)
        assertEquals(listOf("movie", "tv"), hits.map { it.mediaType })
        val captured = requests.toList()
        assertEquals(2, captured.size)
        assertEquals(setOf("/3/search/movie", "/3/search/tv"), captured.map { it.url.encodedPath }.toSet())
        assertTrue(captured.all {
            it.url.queryParameter("api_key") == "demo-key" &&
                it.url.queryParameter("query") == "test" &&
                it.header("Authorization") == null &&
                it.header("Accept") == "application/json"
        })
    }

    @Test
    fun searchMoviesEncodesSpacesChineseAndAmpersandForBearerAndV3() = runBlocking {
        val query = "Dune & 沙丘 2"
        val token = "test.only." + "x".repeat(45)
        val requests = ConcurrentLinkedQueue<Request>()
        val http = mockHttp { req ->
            requests.add(req)
            200 to """{"results":[{"id":438631,"title":"Dune"}]}"""
        }

        val bearerHits = TmdbProvider(http, token).searchMovies(query)
        assertTrue(bearerHits.isNotEmpty())
        val bearerCaptured = requests.toList()
        assertEquals(2, bearerCaptured.size)
        assertEquals(setOf("/3/search/movie", "/3/search/tv"), bearerCaptured.map { it.url.encodedPath }.toSet())
        assertEquals("Bearer 分支 URL 不得包含 api_key 字样", 0, bearerCaptured.count { "api_key" in it.url.toString() })
        assertEquals("Bearer 分支 URL 不得包含令牌明文", 0, bearerCaptured.count { token in it.url.toString() })
        assertEquals("Bearer 两个分支均必须携带 Authorization 头", 2, bearerCaptured.count { it.header("Authorization") == "Bearer $token" })
        for (req in bearerCaptured) {
            assertEquals(query, req.url.queryParameter("query"))
            assertEquals(setOf("query"), req.url.queryParameterNames)
            val encodedQuery = req.url.encodedQuery.orEmpty()
            assertTrue("查询词中的 & 必须被 percent-encode", "%26" in encodedQuery)
            assertTrue("查询词中的中文必须被 percent-encode", "%E6%B2%99%E4%B8%98" in encodedQuery)
            assertFalse("编码后的 query 不得包含 api_key", "api_key" in encodedQuery)
            assertFalse("编码后的 query 不得包含令牌明文", token in encodedQuery)
        }

        requests.clear()
        val v3Hits = TmdbProvider(http, "demo-key").searchMovies(query)
        assertTrue(v3Hits.isNotEmpty())
        val v3Captured = requests.toList()
        assertEquals(2, v3Captured.size)
        assertEquals(setOf("/3/search/movie", "/3/search/tv"), v3Captured.map { it.url.encodedPath }.toSet())
        for (req in v3Captured) {
            assertEquals(query, req.url.queryParameter("query"))
            assertEquals("demo-key", req.url.queryParameter("api_key"))
            assertEquals(setOf("query", "api_key"), req.url.queryParameterNames)
            val encodedQuery = req.url.encodedQuery.orEmpty()
            assertTrue("查询词中的 & 必须被 percent-encode", "%26" in encodedQuery)
            assertTrue("查询词中的中文必须被 percent-encode", "%E6%B2%99%E4%B8%98" in encodedQuery)
            assertNull(req.header("Authorization"))
        }
    }

    @Test
    fun emptyApiKeyShortCircuitsSearchAndDetailWithoutHttp() = runBlocking {
        val requests = ConcurrentLinkedQueue<Request>()
        val http = mockHttp { req ->
            requests.add(req)
            200 to "{}"
        }
        val p = TmdbProvider(http, "   ")

        assertNull(p.search("anything", null))
        assertNull(p.search("anything", 2024, isTv = true))
        assertNull(p.detail(1L))
        assertNull(p.detail(1L, isTv = true))
        assertTrue("无 Key 时 search/detail 不得发起任何 HTTP 请求", requests.isEmpty())
    }

    @Test
    fun emptyApiKeySearchMoviesUsesZhWikipediaOnlyWhenZhHits() = runBlocking {
        val requests = ConcurrentLinkedQueue<Request>()
        val http = mockHttp { req ->
            requests.add(req)
            if (req.url.host == "zh.wikipedia.org") {
                200 to """{"query":{"search":[{"title":"沙丘","snippet":"2021年<span>科幻</span>电影"}]}}"""
            } else {
                200 to """{"query":{"search":[]}}"""
            }
        }
        val p = TmdbProvider(http, "   ")

        val hits = p.searchMovies("沙丘")

        assertEquals(1, hits.size)
        assertEquals("沙丘", hits[0].title)
        assertEquals("wiki", hits[0].mediaType)
        assertEquals("2021年科幻电影", hits[0].overview)
        assertEquals(listOf("zh.wikipedia.org"), requests.map { it.url.host })
        assertTrue("无 Key 时不得访问 TMDB", requests.none { "themoviedb.org" in it.url.host })
    }

    @Test
    fun emptyApiKeySearchMoviesFallsBackToEnWikipediaWhenZhMisses() = runBlocking {
        val requests = ConcurrentLinkedQueue<Request>()
        var enBody = """{"query":{"search":[{"title":"Dune","snippet":"2021 <b>sci-fi</b> film"}]}}"""
        val http = mockHttp { req ->
            requests.add(req)
            when (req.url.host) {
                "zh.wikipedia.org" -> 200 to """{"query":{"search":[]}}"""
                "en.wikipedia.org" -> 200 to enBody
                else -> 404 to "{}"
            }
        }
        val p = TmdbProvider(http, "   ")

        // 场景 A：zh 未命中，en 命中
        val enHits = p.searchMovies("Dune")
        assertEquals(1, enHits.size)
        assertEquals("Dune", enHits[0].title)
        assertEquals("wiki", enHits[0].mediaType)
        assertEquals("2021 sci-fi film", enHits[0].overview)
        assertEquals(listOf("zh.wikipedia.org", "en.wikipedia.org"), requests.map { it.url.host })
        assertTrue("无 Key 时不得访问 TMDB", requests.none { "themoviedb.org" in it.url.host })

        // 场景 B：zh 与 en 均未命中
        requests.clear()
        enBody = """{"query":{"search":[]}}"""
        assertTrue(p.searchMovies("test").isEmpty())
        assertEquals(listOf("zh.wikipedia.org", "en.wikipedia.org"), requests.map { it.url.host })
        assertTrue("无 Key 时不得访问 TMDB", requests.none { "themoviedb.org" in it.url.host })

        // 场景 C：空白查询词不发起请求
        requests.clear()
        assertTrue(p.searchMovies("   ").isEmpty())
        assertTrue(requests.isEmpty())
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
        val urls = CopyOnWriteArrayList<String>()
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
        val requests = CopyOnWriteArrayList<Request>()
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
        assertTrue("Authorization 头应携带 Bearer 令牌", bearerReq.header("Authorization") == "Bearer $bearerToken")
        assertNull(bearerReq.url.queryParameter("api_key"))
        assertFalse(bearerToken in bearerReq.url.toString())
    }

    private fun assertSafeFailureMessage(
        ex: TmdbSearchException,
        secretValues: List<String> = emptyList(),
    ) {
        assertNull("TmdbSearchException 不得携带底层 cause", ex.cause)
        val combined = listOfNotNull(ex.message, ex.toString()).joinToString("\n")
        assertFalse("错误消息不得泄露 URL", "https://" in combined || "themoviedb.org" in combined)
        assertFalse("错误消息不得泄露 api_key 参数", "api_key" in combined)
        assertFalse("错误消息不得泄露 Authorization 头名称", "Authorization" in combined)
        assertFalse("错误消息不得泄露 Bearer 头内容", "Bearer" in combined)
        for (secret in secretValues) {
            if (secret.isNotBlank()) {
                assertFalse("错误消息不得泄露敏感值", secret in combined)
            }
        }
    }

    private fun checkSearchFailureCase(
        code: Int,
        partial: Boolean = false,
        apiKey: String = "demo-key",
        expectedReason: TmdbSearchFailureReason? = null,
        expectedStatusCode: Int? = null,
        expectedMessageSnippet: String? = null,
        secretBody: String = "sensitive-response-body",
        rawIoMessage: String = "simulated offline",
    ) {
        val total = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            total.incrementAndGet()
            val hit = partial && req.url.encodedPath.endsWith("/movie")
            if (!hit && code == 0) throw IOException(rawIoMessage)
            val data = when {
                hit -> """{"results":[{"id":1,"title":"Example"}]}"""
                code == 200 -> """{"results":[]}"""
                else -> """{"status_message":"$secretBody"}"""
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(if (hit) 200 else code)
                .message("mock").body(data.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val result = runCatching { runBlocking { TmdbProvider(client, apiKey).searchMovies("Inception") } }
        assertEquals(2, total.get())
        if (partial) {
            assertEquals("Example", result.getOrThrow().single().title)
        } else if (code == 200) {
            assertTrue(result.getOrThrow().isEmpty())
        } else {
            val ex = result.exceptionOrNull() as? TmdbSearchException
            assertTrue(
                "Total failure should throw TmdbSearchException instead of returning emptyList",
                ex != null,
            )
            val failure = ex!!
            if (expectedReason != null) assertEquals(expectedReason, failure.reason)
            assertEquals(expectedStatusCode, failure.statusCode)
            if (expectedMessageSnippet != null) {
                assertTrue("预期错误文案包含 [$expectedMessageSnippet]，实际：${failure.message}", expectedMessageSnippet in failure.message)
            }
            assertSafeFailureMessage(failure, secretValues = listOf(apiKey, secretBody, rawIoMessage))
        }
    }

    @Test
    fun searchMoviesValidEmptyResultsReturnsEmptyList() = checkSearchFailureCase(200)

    @Test
    fun searchMoviesOneSuccessfulBranchStillUsableWhenTvFails() = checkSearchFailureCase(503, partial = true)

    @Test
    fun searchMoviesBothUnauthorizedFails() {
        checkSearchFailureCase(
            code = 401,
            apiKey = "demo-key",
            expectedReason = TmdbSearchFailureReason.UNAUTHORIZED,
            expectedStatusCode = 401,
            expectedMessageSnippet = "认证失败",
        )
        val bearerToken = "test.only." + "z".repeat(45)
        checkSearchFailureCase(
            code = 401,
            apiKey = bearerToken,
            expectedReason = TmdbSearchFailureReason.UNAUTHORIZED,
            expectedStatusCode = 401,
            expectedMessageSnippet = "认证失败",
        )
    }

    @Test
    fun searchMoviesBothRateLimitedFails() = checkSearchFailureCase(
        code = 429,
        expectedReason = TmdbSearchFailureReason.RATE_LIMITED,
        expectedStatusCode = 429,
        expectedMessageSnippet = "过于频繁",
    )

    @Test
    fun searchMoviesBothUnavailableFails() = checkSearchFailureCase(
        code = 503,
        expectedReason = TmdbSearchFailureReason.SERVICE_UNAVAILABLE,
        expectedStatusCode = 503,
        expectedMessageSnippet = "暂时不可用",
    )

    @Test
    fun searchMoviesBothOfflineFails() = checkSearchFailureCase(
        code = 0,
        expectedReason = TmdbSearchFailureReason.NETWORK_ERROR,
        expectedStatusCode = null,
        expectedMessageSnippet = "网络错误",
        rawIoMessage = "simulated offline secret-host.internal",
    )

    @Test
    fun searchMoviesBothSucceedMergesMovieFirstDedupesPerTypeAndReadsKeyOnce() = runBlocking {
        val keyReads = AtomicInteger()
        val requests = ConcurrentLinkedQueue<Request>()
        val started = CountDownLatch(2)
        val concurrentReached = AtomicBoolean(true)
        val http = mockHttp { req ->
            requests.add(req)
            started.countDown()
            if (!started.await(5, TimeUnit.SECONDS)) {
                concurrentReached.set(false)
            }
            when (req.url.encodedPath) {
                "/3/search/movie" -> 200 to """{"results":[{"id":1,"title":"Movie 1"},{"id":1,"title":"Movie 1 Dup"},{"id":2,"title":"Movie 2"}]}"""
                "/3/search/tv" -> 200 to """{"results":[{"id":1,"name":"Show 1"},{"id":3,"name":"Show 3"},{"id":3,"name":"Show 3 Dup"}]}"""
                else -> 404 to "{}"
            }
        }
        val provider = TmdbProvider(http) {
            keyReads.incrementAndGet()
            "demo-key"
        }

        val hits = provider.searchMovies("Inception")

        assertTrue("movie 与 tv 应并发请求", concurrentReached.get())
        assertEquals("每次列表搜索只能读取一次 Key", 1, keyReads.get())
        assertEquals(2, requests.size)
        assertEquals(
            listOf("movie" to 1L, "movie" to 2L, "tv" to 1L, "tv" to 3L),
            hits.map { it.mediaType to it.id },
        )
    }

    @Test
    fun searchMoviesSingleBranchFailureDoesNotCancelSiblingAndKeepsEmptySuccess() = runBlocking {
        // Case A: movie 先快速 503 失败，tv 被阻塞，确认 tv 未被提前取消且正常返回结果。
        val movieFailed = CountDownLatch(1)
        val tvStarted = CountDownLatch(1)
        val tvRelease = CountDownLatch(1)
        val tvCancelled = AtomicBoolean(false)
        val callsA = AtomicInteger()
        val httpA = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            callsA.incrementAndGet()
            if (req.url.encodedPath.endsWith("/movie")) {
                movieFailed.countDown()
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(503).message("ERR")
                    .body("""{"status_message":"down"}""".toResponseBody("application/json".toMediaType())).build()
            } else {
                tvStarted.countDown()
                tvRelease.await(5, TimeUnit.SECONDS)
                if (chain.call().isCanceled()) tvCancelled.set(true)
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"results":[{"id":42,"name":"Surviving Show"}]}""".toResponseBody("application/json".toMediaType())).build()
            }
        }.build()
        val jobA = async(Dispatchers.IO) { TmdbProvider(httpA, "demo-key").searchMovies("Inception") }
        try {
            assertTrue(movieFailed.await(5, TimeUnit.SECONDS))
            assertTrue(tvStarted.await(5, TimeUnit.SECONDS))
            Thread.sleep(50)
            tvRelease.countDown()
            val hitsA = jobA.await()
            assertEquals(2, callsA.get())
            assertFalse("movie 分支失败不得提前取消 tv 分支", tvCancelled.get())
            assertEquals(listOf("tv" to 42L), hitsA.map { it.mediaType to it.id })
        } finally {
            tvRelease.countDown()
        }

        // Case B: movie 合法空结果 + tv 503 -> 保留 movie 空列表成功结果
        val callsB = AtomicInteger()
        val httpB = mockHttp { req ->
            callsB.incrementAndGet()
            if (req.url.encodedPath.endsWith("/movie")) 200 to """{"results":[]}""" else 503 to "{}"
        }
        assertTrue(TmdbProvider(httpB, "demo-key").searchMovies("Inception").isEmpty())
        assertEquals(2, callsB.get())

        // Case C: tv 合法空结果 + movie IOException -> 保留 tv 空列表成功结果
        val callsC = AtomicInteger()
        val httpC = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            callsC.incrementAndGet()
            if (req.url.encodedPath.endsWith("/movie")) throw IOException("movie offline")
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"results":[]}""".toResponseBody("application/json".toMediaType())).build()
        }.build()
        assertTrue(TmdbProvider(httpC, "demo-key").searchMovies("Inception").isEmpty())
        assertEquals(2, callsC.get())

        // Case D: movie 返回非法 JSON + tv 返回 200 命中 -> 保留 tv 命中
        val callsD = AtomicInteger()
        val httpD = mockHttp { req ->
            callsD.incrementAndGet()
            if (req.url.encodedPath.endsWith("/movie")) 200 to "<html>gateway-error</html>"
            else 200 to """{"results":[{"id":7,"name":"TV Hit"}]}"""
        }
        val hitsD = TmdbProvider(httpD, "demo-key").searchMovies("Inception")
        assertEquals(2, callsD.get())
        assertEquals(listOf("TV Hit"), hitsD.map { it.title })
    }

    @Test
    fun searchMoviesInvalidResponsesFailInsteadOfEmptyResults() = runBlocking {
        val payloads = listOf(
            "<html>secret-body-html</html>",
            "",
            "[]",
            "{}",
            """{"results":null}""",
            """{"results":"bad"}""",
        )
        for (payload in payloads) {
            val calls = AtomicInteger()
            val http = mockHttp {
                calls.incrementAndGet()
                200 to payload
            }
            val result = runCatching { TmdbProvider(http, "demo-key").searchMovies("Inception") }
            assertEquals("payload=$payload 应同时请求 movie 与 tv", 2, calls.get())
            val ex = result.exceptionOrNull() as? TmdbSearchException
            assertTrue("payload=$payload 应抛出 TmdbSearchException", ex != null)
            assertEquals(TmdbSearchFailureReason.INVALID_RESPONSE, ex!!.reason)
            assertNull(ex.statusCode)
            assertTrue("响应异常文案应清晰: ${ex.message}", "响应数据异常" in ex.message)
            assertSafeFailureMessage(ex, secretValues = listOf("demo-key", "secret-body-html", payload.takeIf { it.length > 3 }.orEmpty()))
        }
    }

    @Test
    fun searchMoviesMixedFailuresPrioritizeActionableReasonAndSanitizeMessage() = runBlocking {
        val bearerToken = "test.only." + "w".repeat(45)
        val secretBody = "secret-invalid-token-details"
        val httpMixed = mockHttp { req ->
            if (req.url.encodedPath.endsWith("/movie")) 503 to """{"error":"$secretBody"}"""
            else 401 to """{"status_message":"$secretBody"}"""
        }
        val mixedEx = runCatching {
            TmdbProvider(httpMixed, bearerToken).searchMovies("Inception")
        }.exceptionOrNull() as? TmdbSearchException
        assertTrue("混合失败应抛出 TmdbSearchException", mixedEx != null)
        assertEquals(TmdbSearchFailureReason.UNAUTHORIZED, mixedEx!!.reason)
        assertEquals(401, mixedEx.statusCode)
        assertSafeFailureMessage(mixedEx, secretValues = listOf(bearerToken, secretBody))

        val secretTimeout = "connect-timed-out-to-secret-node.internal"
        val httpTimeout = OkHttpClient.Builder().addInterceptor {
            throw SocketTimeoutException(secretTimeout)
        }.build()
        val timeoutEx = runCatching {
            TmdbProvider(httpTimeout, "demo-key").searchMovies("Inception")
        }.exceptionOrNull() as? TmdbSearchException
        assertTrue("双路超时应抛出 TmdbSearchException", timeoutEx != null)
        assertEquals(TmdbSearchFailureReason.NETWORK_ERROR, timeoutEx!!.reason)
        assertNull(timeoutEx.statusCode)
        assertTrue("超时消息应区分超时: ${timeoutEx.message}", "超时" in timeoutEx.message)
        assertSafeFailureMessage(timeoutEx, secretValues = listOf("demo-key", secretTimeout))
    }

    @Test
    fun searchMoviesPropagatesCancellationWithoutConvertingToFailure() = runBlocking {
        val bothEntered = CountDownLatch(2)
        val release = CountDownLatch(1)
        val insideOutcome = AtomicReference<Result<List<TmdbProvider.SearchHit>>?>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            bothEntered.countDown()
            release.await(5, TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"results":[]}""".toResponseBody("application/json".toMediaType())).build()
        }.build()
        val job = launch(Dispatchers.IO) {
            try {
                insideOutcome.set(Result.success(TmdbProvider(http, "demo-key").searchMovies("Inception")))
            } catch (t: Throwable) {
                insideOutcome.set(Result.failure(t))
                throw t
            }
        }
        try {
            assertTrue("movie 与 tv 均应已进入拦截器", bothEntered.await(5, TimeUnit.SECONDS))
            job.cancel()
            job.join()
            val outcome = insideOutcome.get()
            assertTrue("协程体内应记录 searchMovies 退出结果", outcome != null && outcome.isFailure)
            val thrown = outcome!!.exceptionOrNull()
            assertTrue("取消必须继续抛出 CancellationException，实际：$thrown", thrown is CancellationException)
            assertFalse("取消不得转为 TmdbSearchException", thrown is TmdbSearchException)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun searchMoviesClassifiesRequestBackoffCooldownAccurately() = runBlocking {
        val bearerToken = "test.only." + "b".repeat(45)
        val secretBody = "secret-backoff-body"
        var nowMs = 1_000_000L
        var statusToReturn = 401
        val upstreamCalls = AtomicInteger()
        val http = OkHttpClient.Builder()
            .addInterceptor(RequestBackoff(clockMs = { nowMs }))
            .addInterceptor { chain ->
                upstreamCalls.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(statusToReturn)
                    .message("ERR")
                    .body("""{"status_message":"$secretBody"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val provider = TmdbProvider(http, bearerToken)

        // 1. 401 认证失败及 10s 冷却期内重试
        statusToReturn = 401
        val callsBefore401 = upstreamCalls.get()
        val first401 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        val callsAfter401 = upstreamCalls.get()
        assertTrue("401 首次应有 1~2 次上游请求", callsAfter401 - callsBefore401 in 1..2)
        assertTrue(first401 != null)
        assertEquals(TmdbSearchFailureReason.UNAUTHORIZED, first401!!.reason)
        assertEquals(401, first401.statusCode)
        assertSafeFailureMessage(first401, listOf(bearerToken, secretBody))

        nowMs += 2_000L
        val second401 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        assertEquals("401 冷却期内不得新增上游请求", callsAfter401, upstreamCalls.get())
        assertTrue(second401 != null)
        assertEquals(TmdbSearchFailureReason.UNAUTHORIZED, second401!!.reason)
        assertEquals(401, second401.statusCode)
        assertTrue("认证失败" in second401.message)
        assertSafeFailureMessage(second401, listOf(bearerToken, secretBody))

        // 2. 403 无权限及 10s 冷却期内重试
        nowMs += 20_000L
        statusToReturn = 403
        val callsBefore403 = upstreamCalls.get()
        val first403 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        val callsAfter403 = upstreamCalls.get()
        assertTrue("403 首次应有 1~2 次上游请求", callsAfter403 - callsBefore403 in 1..2)
        assertTrue(first403 != null)
        assertEquals(TmdbSearchFailureReason.UNAUTHORIZED, first403!!.reason)
        assertEquals(403, first403.statusCode)
        assertSafeFailureMessage(first403, listOf(bearerToken, secretBody))

        nowMs += 2_000L
        val second403 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        assertEquals("403 冷却期内不得新增上游请求", callsAfter403, upstreamCalls.get())
        assertTrue(second403 != null)
        assertEquals(TmdbSearchFailureReason.UNAUTHORIZED, second403!!.reason)
        assertEquals(403, second403.statusCode)
        assertTrue("认证失败" in second403.message)
        assertSafeFailureMessage(second403, listOf(bearerToken, secretBody))

        // 3. 429 限流及 60s 冷却期内重试
        nowMs += 20_000L
        statusToReturn = 429
        val callsBefore429 = upstreamCalls.get()
        val first429 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        val callsAfter429 = upstreamCalls.get()
        assertTrue("429 首次应有 1~2 次上游请求", callsAfter429 - callsBefore429 in 1..2)
        assertTrue(first429 != null)
        assertEquals(TmdbSearchFailureReason.RATE_LIMITED, first429!!.reason)
        assertEquals(429, first429.statusCode)
        assertSafeFailureMessage(first429, listOf(bearerToken, secretBody))

        nowMs += 5_000L
        val second429 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        assertEquals("429 冷却期内不得新增上游请求", callsAfter429, upstreamCalls.get())
        assertTrue(second429 != null)
        assertEquals(TmdbSearchFailureReason.RATE_LIMITED, second429!!.reason)
        assertEquals(429, second429.statusCode)
        assertTrue("过于频繁" in second429.message)
        assertSafeFailureMessage(second429, listOf(bearerToken, secretBody))

        // 4. 503 服务不可用及 3s 冷却期内重试
        nowMs += 120_000L
        statusToReturn = 503
        val callsBefore503 = upstreamCalls.get()
        val first503 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        val callsAfter503 = upstreamCalls.get()
        assertTrue("503 首次应有 1~2 次上游请求", callsAfter503 - callsBefore503 in 1..2)
        assertTrue(first503 != null)
        assertEquals(TmdbSearchFailureReason.SERVICE_UNAVAILABLE, first503!!.reason)
        assertEquals(503, first503.statusCode)
        assertSafeFailureMessage(first503, listOf(bearerToken, secretBody))

        nowMs += 1_000L
        val second503 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
        assertEquals("503 冷却期内不得新增上游请求", callsAfter503, upstreamCalls.get())
        assertTrue(second503 != null)
        assertEquals(TmdbSearchFailureReason.SERVICE_UNAVAILABLE, second503!!.reason)
        assertNull(second503.statusCode)
        assertTrue("暂时不可用" in second503.message)
        assertSafeFailureMessage(second503, listOf(bearerToken, secretBody))
    }

    @Test
    fun searchMoviesPreservesHttpStatusCodeAcrossBothBackoffRaceOrders() = runBlocking {
        val bearerToken = "test.only." + "c".repeat(45)
        val secretBody = "secret-race-body"
        for (tvFirst in listOf(true, false)) {
            var nowMs = 2_000_000L
            val upstreamCalls = AtomicInteger()
            val firstRecorded = CountDownLatch(1)
            val http = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val path = chain.request().url.encodedPath
                    val isSecond = if (tvFirst) path.endsWith("/search/movie") else path.endsWith("/search/tv")
                    if (isSecond) {
                        assertTrue("先行分支应完成冷却写入 (tvFirst=$tvFirst)", firstRecorded.await(5, TimeUnit.SECONDS))
                        chain.proceed(chain.request())
                    } else {
                        try {
                            chain.proceed(chain.request())
                        } finally {
                            firstRecorded.countDown()
                        }
                    }
                }
                .addInterceptor(RequestBackoff(clockMs = { nowMs }))
                .addInterceptor { chain ->
                    upstreamCalls.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("ERR")
                        .body("""{"status_message":"$secretBody"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()
            val provider = TmdbProvider(http, bearerToken)

            val ex = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
            assertEquals("tvFirst=$tvFirst 应仅发 1 次上游请求，另一分支命中冷却", 1, upstreamCalls.get())
            assertTrue("tvFirst=$tvFirst 应抛出 TmdbSearchException", ex != null)
            assertEquals(TmdbSearchFailureReason.SERVICE_UNAVAILABLE, ex!!.reason)
            assertEquals("tvFirst=$tvFirst 应保留真实 HTTP 503 状态码", 503, ex.statusCode)
            assertTrue("(HTTP 503)" in ex.message)
            assertSafeFailureMessage(ex, listOf(bearerToken, secretBody))

            // 冷却期内再次请求（+1s < 3s）：不得新增上游请求，返回冷却期无状态码错误
            nowMs += 1_000L
            val ex2 = runCatching { provider.searchMovies("Inception") }.exceptionOrNull() as? TmdbSearchException
            assertEquals("tvFirst=$tvFirst 冷却期内不得新增上游请求", 1, upstreamCalls.get())
            assertTrue(ex2 != null)
            assertEquals(TmdbSearchFailureReason.SERVICE_UNAVAILABLE, ex2!!.reason)
            assertNull(ex2.statusCode)
            assertTrue("暂时不可用" in ex2.message)
            assertSafeFailureMessage(ex2, listOf(bearerToken, secretBody))
        }
    }

    @Test
    fun searchMoviesNonEmptyResultsWithoutObjectsFailAndPreserveValidEdgeCases() = runBlocking {
        // 1. 双路非空数组仅含非对象元素：全部判定为 INVALID_RESPONSE 且脱敏
        val invalidArrayPayloads = listOf(
            """{"results":[null,42,"bad"]}""",
            """{"results":[null]}""",
            """{"results":[true,false]}""",
            """{"results":[[]]}""",
        )
        for (payload in invalidArrayPayloads) {
            val calls = AtomicInteger()
            val http = mockHttp {
                calls.incrementAndGet()
                200 to payload
            }
            val result = runCatching { TmdbProvider(http, "demo-key").searchMovies("Inception") }
            assertEquals("payload=$payload 应同时请求 movie 与 tv", 2, calls.get())
            val ex = result.exceptionOrNull() as? TmdbSearchException
            assertTrue("payload=$payload 应抛出 TmdbSearchException", ex != null)
            assertEquals(TmdbSearchFailureReason.INVALID_RESPONSE, ex!!.reason)
            assertNull(ex.statusCode)
            assertTrue("响应异常文案应清晰: ${ex.message}", "响应数据异常" in ex.message)
            assertSafeFailureMessage(ex, secretValues = listOf("demo-key", payload))
        }

        // 2. 单路非对象数组 + 另一路可用命中：保留可用分支
        val callsWithHit = AtomicInteger()
        val httpWithHit = mockHttp { req ->
            callsWithHit.incrementAndGet()
            if (req.url.encodedPath.endsWith("/movie")) 200 to """{"results":[null,42,"bad"]}"""
            else 200 to """{"results":[{"id":7,"name":"TV Hit"}]}"""
        }
        val hitFromOtherBranch = TmdbProvider(httpWithHit, "demo-key").searchMovies("Inception")
        assertEquals(2, callsWithHit.get())
        assertEquals(listOf("TV Hit"), hitFromOtherBranch.map { it.title })

        // 3. 单路非对象数组 + 另一路合法空数组：保留合法空分支结果
        val callsWithEmpty = AtomicInteger()
        val httpWithEmpty = mockHttp { req ->
            callsWithEmpty.incrementAndGet()
            if (req.url.encodedPath.endsWith("/movie")) 200 to """{"results":[]}"""
            else 200 to """{"results":[null,42,"bad"]}"""
        }
        assertTrue(TmdbProvider(httpWithEmpty, "demo-key").searchMovies("Inception").isEmpty())
        assertEquals(2, callsWithEmpty.get())

        // 4. 单路非对象数组 + 另一路 401：保持更可操作的认证失败优先级
        val httpWith401 = mockHttp { req ->
            if (req.url.encodedPath.endsWith("/movie")) 200 to """{"results":[null,42,"bad"]}"""
            else 401 to """{"status_message":"secret-401-body"}"""
        }
        val ex401 = runCatching {
            TmdbProvider(httpWith401, "demo-key").searchMovies("Inception")
        }.exceptionOrNull() as? TmdbSearchException
        assertTrue(ex401 != null)
        assertEquals(TmdbSearchFailureReason.UNAUTHORIZED, ex401!!.reason)
        assertEquals(401, ex401.statusCode)
        assertSafeFailureMessage(ex401, secretValues = listOf("demo-key", "secret-401-body"))

        // 5. 双路有效空数组：返回空列表不报错
        val httpValidEmpty = mockHttp { 200 to """{"results":[]}""" }
        assertTrue(TmdbProvider(httpValidEmpty, "demo-key").searchMovies("Inception").isEmpty())

        // 6. 混合数据（合法对象混有非法值）：跳过非法值并保留合法命中
        val httpMixed = mockHttp {
            200 to """{"results":[null,42,{"id":101,"title":"Inception"},"bad",true]}"""
        }
        val mixedHits = TmdbProvider(httpMixed, "demo-key").searchMovies("Inception")
        assertEquals(listOf("movie" to "Inception", "tv" to "Inception"), mixedHits.map { it.mediaType to it.title })

        // 7. 含对象的字段缺失/空标题响应：保留跳过空标题约定，不误判为 INVALID_RESPONSE
        val blankTitleObjectPayloads = listOf(
            """{"results":[{"id":1}]}""",
            """{"results":[{"id":1,"title":"","name":"","original_title":""}]}""",
            """{"results":[null,{"id":1}]}""",
        )
        for (payload in blankTitleObjectPayloads) {
            val httpBlank = mockHttp { 200 to payload }
            assertTrue("payload=$payload 应返回空列表而非异常", TmdbProvider(httpBlank, "demo-key").searchMovies("Inception").isEmpty())
        }
    }

    @Test
    fun searchAcceptsBoundedCjkToLatinCrossScriptTopCandidateAndRejectsWrongYear() = runBlocking {
        // 中文查询词匹配 TMDB 仅返回拉丁/英文片名且年份匹配的首选候选
        val httpOk = mockHttp {
            200 to """{"results":[
              {"id":9901,"title":"Severance","original_title":"Severance","first_air_date":"2022-02-18"}
            ]}"""
        }
        val matchedId = TmdbProvider(httpOk, "demo-key").search("人生切割术", year = 2022, isTv = true)
        assertEquals("跨文字但年份精准命中的首个候选应被接受", 9901L, matchedId)

        // 年份偏差超过 1 年的跨文字候选必须拒绝，防止误匹配错片
        val httpWrongYear = mockHttp {
            200 to """{"results":[
              {"id":9902,"title":"Unrelated Film","original_title":"Unrelated Film","release_date":"2015-06-01"}
            ]}"""
        }
        val rejectedId = TmdbProvider(httpWrongYear, "demo-key").search("沙丘2", year = 2024, isTv = false)
        assertNull("跨文字且年份偏差 > 1 年的候选不得被误采信", rejectedId)
    }
}
