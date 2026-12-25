package app.cineark.tv.feature.server.jellyfin

import app.cineark.tv.BuildConfig
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaServer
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class JellyfinClientTest {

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
    fun itemUsesUserIdPathNotAccessTokenAndParsesNestedImageTags() = runBlocking {
        var capturedUrl = ""
        var capturedToken = ""
        var capturedAuth = ""
        val server = MediaServer(
            id = "srv-1",
            name = "Home JF",
            baseUrl = "http://192.168.1.10:8096/",
            type = ServerType.JELLYFIN,
            accessToken = "secret-token-xyz",
            userId = "user-42",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            capturedToken = req.header("X-Emby-Token").orEmpty()
            capturedAuth = req.header("Authorization").orEmpty()
            200 to """
                {
                  "Id": "item-99",
                  "Name": "Interstellar",
                  "Type": "Movie",
                  "ProductionYear": 2014,
                  "Overview": "Space journey",
                  "RunTimeTicks": 101400000000,
                  "ImageTags": { "Primary": "img-tag-primary-1" }
                }
            """.trimIndent()
        }

        val item = JellyfinClient(server, http).item("item-99")

        assertEquals("http://192.168.1.10:8096/Users/user-42/Items/item-99", capturedUrl)
        assertFalse(capturedUrl.contains("secret-token-xyz"))
        assertEquals("secret-token-xyz", capturedToken)
        assertTrue(capturedAuth.contains("Token=\"secret-token-xyz\""))
        assertEquals("item-99", item.id)
        assertEquals("Interstellar", item.name)
        assertEquals(ItemType.MOVIE, item.type)
        assertEquals(2014, item.year)
        assertEquals(101400000000L, item.runTicks)
        // imageTag 统一复用 400px 海报桶（与首页/媒体库/详情共享 Coil 缓存）。
        assertEquals(
            "http://192.168.1.10:8096/Items/item-99/Images/Primary?tag=img-tag-primary-1&maxWidth=400&quality=80",
            item.imageTag,
        )
    }

    @Test
    fun detailPreservesMediaVersionsAndExternalSubtitleUrls() = runBlocking {
        val server = MediaServer("1", "Test", "https://jf.test/", ServerType.JELLYFIN, "abc", "u")
        val http = mockHttp {
            200 to """{
                "Id":"film", "Name":"Test", "ImageTags.Primary":"art",
                "MediaSources":[
                    {"Id":"v1", "MediaStreams":[
                        {"Type":"Video", "Width":1920, "Codec":"h264"},
                        {"Type":"Subtitle", "Index":0, "IsExternal":false},
                        {"Type":"Subtitle", "Index":1, "IsExternal":true, "Language":"und"},
                        {"Type":"Subtitle", "Index":2, "IsExternal":true, "DeliveryUrl":"/sub.vtt"}
                    ]},
                    {"MediaStreams":[
                        {"Type":"Subtitle", "Index":3, "IsExternal":true, "DeliveryUrl":"https://sub.test/s.ass"}
                    ]}
                ]
            }"""
        }
        val film = requireNotNull(JellyfinClient(server, http).itemDetail("film"))
        assertEquals("https://jf.test/Items/film/Images/Primary?tag=art&maxWidth=400&quality=80", film.imageTag)
        assertEquals(listOf("v1", "film"), film.mediaVersions.map { it.id })
        assertEquals("1080p", film.mediaVersions.first().resolution)
        val subtitles = film.mediaVersions.flatMap { it.externalSubtitles }
        assertEquals(listOf(1, 2, 3), subtitles.map { it.index })
        assertNull(subtitles.first().language)
        assertEquals("https://jf.test/Videos/film/v1/Subtitles/1/Stream.srt?api_key=" + server.accessToken, subtitles[0].url)
        assertEquals("https://jf.test/sub.vtt", subtitles[1].url)
        assertEquals("https://sub.test/s.ass", subtitles[2].url)
    }

    @Test
    fun itemUrlFallsBackToItemsEndpointWhenUserIdBlank() {
        val server = MediaServer(
            id = "srv-2",
            name = "NoUid",
            baseUrl = "http://jf.local:8096",
            type = ServerType.JELLYFIN,
            accessToken = "tok-only",
            userId = "  ",
        )
        val client = JellyfinClient(server, OkHttpClient())
        assertEquals("http://jf.local:8096/Items/abc", client.itemUrl("abc"))
    }

    @Test
    fun browseLibraryPageParsesTotalCountAndPosterFallbacks() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "srv-1",
            name = "Home JF",
            baseUrl = "http://192.168.1.10:8096",
            type = ServerType.JELLYFIN,
            accessToken = "tok-1",
            userId = "user-1",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                {
                  "TotalRecordCount": 723,
                  "Items": [
                    {
                      "Id": "ep-1",
                      "Name": "Episode 1",
                      "Type": "Episode",
                      "SeriesId": "ser-10",
                      "SeriesPrimaryImageTag": "ser-tag-10",
                      "ImageTags": {}
                    },
                    {
                      "Id": "ep-2",
                      "Name": "Episode 2",
                      "Type": "Episode",
                      "ParentThumbItemId": "sea-20",
                      "ParentThumbImageTag": "thumb-20",
                      "ImageTags": {}
                    },
                    {
                      "Id": "m-no-img",
                      "Name": "No Poster",
                      "Type": "Movie",
                      "ImageTags": {}
                    }
                  ]
                }
            """.trimIndent()
        }

        val page = JellyfinClient(server, http).browseLibraryPage(startIndex = 100, limit = 100)

        assert(capturedUrl.contains("StartIndex=100"))
        assert(capturedUrl.contains("Limit=100"))
        assertEquals(723, page.totalCount)
        assertEquals(3, page.items.size)
        assertEquals(
            "http://192.168.1.10:8096/Items/ser-10/Images/Primary?tag=ser-tag-10&maxWidth=400&quality=80",
            page.items[0].imageTag,
        )
        assertEquals(
            "http://192.168.1.10:8096/Items/sea-20/Images/Thumb?tag=thumb-20&maxWidth=400&quality=80",
            page.items[1].imageTag,
        )
        assertNull(page.items[2].imageTag)
    }

    @Test
    fun latestItemsParsesRootJsonArray() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "srv-1",
            name = "Home JF",
            baseUrl = "http://192.168.1.10:8096",
            type = ServerType.JELLYFIN,
            accessToken = "tok-1",
            userId = "user-1",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                [
                  {
                    "Id": "m-1",
                    "Name": "New Movie",
                    "Type": "Movie",
                    "ProductionYear": 2025,
                    "ImageTags": {"Primary": "pm-1"}
                  }
                ]
            """.trimIndent()
        }
        val list = JellyfinClient(server, http).latestItems(parentId = "v-movies", limit = 14)
        assert(capturedUrl.contains("/Users/user-1/Items/Latest"))
        assert(capturedUrl.contains("ParentId=v-movies"))
        assertEquals(1, list.size)
        assertEquals("New Movie", list[0].name)
    }

    @Test
    fun itemsByGenresPassesParamsAndExcludesSelfClientSide() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "srv-1",
            name = "Home JF",
            baseUrl = "http://192.168.1.10:8096",
            type = ServerType.JELLYFIN,
            accessToken = "tok-1",
            userId = "user-1",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                {
                  "Items": [
                    {"Id": "self-1", "Name": "Self", "Type": "Series"},
                    {"Id": "rec-2", "Name": "Rec B", "Type": "Series"}
                  ]
                }
            """.trimIndent()
        }
        val list = JellyfinClient(server, http).itemsByGenres(
            genres = listOf("动画"),
            types = listOf(ItemType.SERIES),
            excludeItemIds = setOf("self-1"),
            limit = 5,
        )
        assert(capturedUrl.contains("Genres="))
        assert(capturedUrl.contains("IncludeItemTypes=Series"))
        assert(capturedUrl.contains("ExcludeItemIds=self-1"))
        assertEquals(listOf("rec-2"), list.map { it.id })
    }

    @Test
    fun playbackReportingSendsAuthorizationDeviceIdAndSessionPayload() = runBlocking {
        val capturedAuth = mutableListOf<String>()
        val capturedBodies = mutableListOf<String>()
        val server = MediaServer(
            id = "jf-1",
            name = "Home JF",
            baseUrl = "https://jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-jf",
            userId = "u-1",
        )
        val http = mockHttp { req ->
            capturedAuth += req.header("Authorization").orEmpty()
            val buf = okio.Buffer()
            req.body?.writeTo(buf)
            capturedBodies += buf.readUtf8()
            204 to ""
        }
        val client = JellyfinClient(server, http)
        assertTrue(client.reportPlaybackStart("ep-1", "src-1", 0L, "ps-1"))
        assertTrue(client.reportPlaybackProgress("ep-1", "src-1", 50_000_000L, isPaused = false, playSessionId = "ps-1"))
        assertTrue(client.reportPlaybackStopped("ep-1", "src-1", 900_000_000L, "ps-1"))

        assertEquals(3, capturedAuth.size)
        assertTrue(capturedAuth.all { it.contains("DeviceId=\"${BuildConfig.EMBY_DEVICE_ID}\"") && it.contains("Token=\"tok-jf\"") })
        assertTrue(capturedBodies[0].contains("\"PlaySessionId\":\"ps-1\""))
        assertTrue(capturedBodies[1].contains("\"EventName\":\"TimeUpdate\""))
        assertTrue(capturedBodies[2].contains("\"Failed\":false"))
        assertTrue(capturedBodies[2].contains("\"PositionTicks\":900000000"))
    }

    @Test
    fun playSourceResolvesStrmPathAndRequiredHeadersViaPlaybackInfo() = runBlocking {
        var capturedUrl = ""
        var capturedAuth = ""
        var capturedToken = ""
        var capturedBody = ""
        val server = MediaServer(
            id = "jf-1",
            name = "Home JF",
            baseUrl = "https://jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-jf",
            userId = "u-1",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            capturedAuth = req.header("Authorization").orEmpty()
            capturedToken = req.header("X-Emby-Token").orEmpty()
            val buf = okio.Buffer()
            req.body?.writeTo(buf)
            capturedBody = buf.readUtf8()
            200 to """
                {
                  "PlaySessionId": "jf-sess-strm",
                  "MediaSources": [
                    {
                      "Id": "dynamic-strm-id",
                      "Protocol": "Http",
                      "IsRemote": true,
                      "Container": "mkv",
                      "Path": "HTTPS://cdn.alist.example/media/film.mkv?sign=xyz/",
                      "RequiredHttpHeaders": {
                        "User-Agent": "Mozilla/5.0 CineArk-Custom",
                        "Referer": "https://alist.example/",
                        "Host": "blocked.example",
                        "Range": "bytes=0-1",
                        "Content-Length": "999",
                        "NullHeader": null
                      }
                    }
                  ]
                }
            """.trimIndent()
        }
        val src = JellyfinClient(server, http).playSource("m-strm", mediaSourceId = "requested-src")
        assertEquals("https://jf.test/Items/m-strm/PlaybackInfo?UserId=u-1", capturedUrl)
        assertTrue(capturedAuth.contains("Token=\"tok-jf\""))
        assertEquals("tok-jf", capturedToken)
        assertTrue(capturedBody.contains("\"EnableDirectPlay\":true"))
        assertTrue(capturedBody.contains("\"EnableTranscoding\":false"))
        assertTrue(capturedBody.contains("\"UserId\":\"u-1\""))
        assertEquals("https://cdn.alist.example/media/film.mkv?sign=xyz/", src.streamUrl)
        assertTrue(src.directPlay)
        assertEquals("dynamic-strm-id", src.mediaSourceId)
        assertEquals("jf-sess-strm", src.playSessionId)
        assertTrue("外部直链不得泄漏 Jellyfin 鉴权头", src.requestHeaders.isEmpty())
        assertEquals(
            mapOf(
                "User-Agent" to "Mozilla/5.0 CineArk-Custom",
                "Referer" to "https://alist.example/",
            ),
            src.requiredHttpHeaders,
        )
    }

    @Test
    fun playSourceResolvesSameHostDirectStreamUrlWithAuthHeadersAndSubpathDedup() = runBlocking {
        val server = MediaServer(
            id = "jf-sub",
            name = "Proxy JF",
            baseUrl = "https://jf.test/jellyfin",
            type = ServerType.JELLYFIN,
            accessToken = "tok-jf",
            userId = "u-1",
        )
        val http = mockHttp {
            200 to """
                {
                  "PlaySessionId": "jf-sess-local",
                  "MediaSources": [
                    {
                      "Id": "src-local",
                      "Container": "mkv",
                      "DirectStreamUrl": "/jellyfin/Videos/m-local/stream.mkv?Static=true",
                      "RequiredHttpHeaders": {
                        "X-Custom-Edge": "edge-1"
                      }
                    }
                  ]
                }
            """.trimIndent()
        }
        val src = JellyfinClient(server, http).playSource("m-local", mediaSourceId = "src-local")
        assertEquals(
            "https://jf.test/jellyfin/Videos/m-local/stream.mkv?Static=true",
            src.streamUrl,
        )
        assertTrue(src.directPlay)
        assertEquals("jf-sess-local", src.playSessionId)
        assertEquals("tok-jf", src.requestHeaders["X-Emby-Token"])
        assertTrue(src.requestHeaders["Authorization"].orEmpty().contains("Token=\"tok-jf\""))
        assertEquals(mapOf("X-Custom-Edge" to "edge-1"), src.requiredHttpHeaders)
    }

    @Test
    fun playSourceFallsBackToStaticStreamWhenPlaybackInfoFailsAndPreservesHlsMode() = runBlocking {
        var calls = 0
        val server = MediaServer(
            id = "jf-1",
            name = "Home JF",
            baseUrl = "https://jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-jf",
            userId = "u-1",
        )
        val http = mockHttp {
            calls++
            404 to "{}"
        }
        val client = JellyfinClient(server, http)
        val fallback = client.playSource("m-1", mediaSourceId = "src-1")
        assertEquals(1, calls)
        assertEquals("https://jf.test/Videos/m-1/stream?static=true&MediaSourceId=src-1", fallback.streamUrl)
        assertTrue(fallback.directPlay)
        assertEquals("tok-jf", fallback.requestHeaders["X-Emby-Token"])
        assertTrue(fallback.requestHeaders["Authorization"].orEmpty().contains("Token=\"tok-jf\""))

        val hls = client.playSource("m-1", deviceProfile = "hls", mediaSourceId = "src-1")
        assertEquals("HLS 模式不应请求 PlaybackInfo", 1, calls)
        assertEquals("https://jf.test/videos/m-1/master.m3u8?MediaSourceId=src-1", hls.streamUrl)
        assertEquals("tok-jf", hls.requestHeaders["X-Emby-Token"])
        assertFalse(hls.directPlay)
        assertEquals("ts", hls.container)
    }

    @Test
    fun constructorReusesPassedOkHttpClientWithoutRebuilding() {
        val server = MediaServer("jf-reuse", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u-1")
        val customHttp = OkHttpClient.Builder()
            .connectTimeout(1_234, TimeUnit.MILLISECONDS)
            .readTimeout(5_678, TimeUnit.MILLISECONDS)
            .build()
        val client = JellyfinClient(server, customHttp)
        assertSame(customHttp, client.httpClientForTest)
        assertEquals(1_234, client.httpClientForTest.connectTimeoutMillis)
        assertEquals(5_678, client.httpClientForTest.readTimeoutMillis)
    }

    @Test
    fun authenticateAndUserActionsSendHeadersWithoutApiKeyQuery() = runBlocking {
        val capturedRequests = mutableListOf<Request>()
        val server = MediaServer(
            id = "jf-1",
            name = "Home JF",
            baseUrl = "https://jf.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-jf",
            userId = "u-1",
        )
        val http = mockHttp { req ->
            capturedRequests += req
            val path = req.url.encodedPath
            when {
                path.endsWith("/Users/AuthenticateByName") ->
                    200 to """{"User":{"Id":"u-1"},"AccessToken":"tok-new","ServerId":"jf-1"}"""
                path.endsWith("/Views") ->
                    200 to """{"Items":[{"Id":"v-1","Name":"电影","CollectionType":"movies","ImageTags":{"Primary":"vt-1"}}]}"""
                path.endsWith("/Items/Resume") ->
                    200 to """{"Items":[{"Id":"ep-1","Name":"第1集","Type":"Episode","ImageTags":{"Primary":"ep-tag"}}]}"""
                path.endsWith("/Seasons") ->
                    200 to """{"Items":[{"Id":"sea-1","Name":"第1季","Type":"Season","ImageTags":{"Primary":"sea-tag"}}]}"""
                path.endsWith("/LocalTrailers") ->
                    200 to """[{"Id":"tr-1","Name":"预告","Type":"Movie","ImageTags":{"Primary":"tr-tag"}}]"""
                else -> 200 to "{}"
            }
        }
        val client = JellyfinClient(server, http)

        val auth = client.authenticate("alice", "pw")
        assertEquals("tok-new", auth.accessToken)
        val authReq = capturedRequests.first()
        assertFalse(authReq.url.toString().contains("api_key="))
        assertTrue(authReq.header("Authorization").orEmpty().contains("DeviceId=\"${BuildConfig.EMBY_DEVICE_ID}\""))
        assertFalse(authReq.header("Authorization").orEmpty().contains("Token="))

        capturedRequests.clear()
        val seasons = client.seasons("ser-1")
        val trailers = client.localTrailers("m-1")
        assertTrue(client.setFavorite("m-1", true))
        assertTrue(client.setPlayed("m-1", true))
        val views = client.userViews()
        val resume = client.resumeItems()

        assertEquals(6, capturedRequests.size)
        assertEquals("https://jf.test/Shows/ser-1/Seasons?UserId=u-1", capturedRequests[0].url.toString())
        assertEquals("https://jf.test/Users/u-1/Items/m-1/LocalTrailers", capturedRequests[1].url.toString())
        assertEquals("https://jf.test/Users/u-1/FavoriteItems/m-1", capturedRequests[2].url.toString())
        assertEquals("https://jf.test/Users/u-1/PlayedItems/m-1", capturedRequests[3].url.toString())
        for (req in capturedRequests) {
            assertFalse("Jellyfin URL 不应泄漏 api_key: ${req.url}", req.url.toString().contains("api_key="))
            assertEquals("tok-jf", req.header("X-Emby-Token"))
            assertTrue(req.header("Authorization").orEmpty().contains("Token=\"tok-jf\""))
        }
        assertEquals("https://jf.test/Items/v-1/Images/Primary?tag=vt-1&maxWidth=640&quality=80", views.first().imageUrl)
        assertEquals("https://jf.test/Items/ep-1/Images/Primary?tag=ep-tag&maxWidth=400&quality=80", resume.first().imageTag)
        assertEquals("https://jf.test/Items/sea-1/Images/Primary?tag=sea-tag&maxWidth=400&quality=80", seasons.first().imageTag)
        assertEquals("https://jf.test/Items/tr-1/Images/Primary?tag=tr-tag&maxWidth=400&quality=80", trailers.first().imageTag)
    }

    @Test
    fun nullAndBlankAccessTokenNeverProduceApiKeyNull() = runBlocking {
        for (rawToken in listOf(null, "", "   ")) {
            val capturedRequests = mutableListOf<Request>()
            val server = MediaServer(
                id = "jf-notok",
                name = "Public JF",
                baseUrl = "https://jf.test",
                type = ServerType.JELLYFIN,
                accessToken = rawToken,
                userId = "u-1",
            )
            val http = mockHttp { req ->
                capturedRequests += req
                val path = req.url.encodedPath
                when {
                    path.endsWith("/Users/u-1/Items/film") -> 200 to """
                        {
                          "Id": "film",
                          "Name": "NoTokenFilm",
                          "Type": "Movie",
                          "ImageTags": {"Primary": "p1", "Thumb": "th1", "Logo": "lg1"},
                          "MediaSources": [{
                            "Id": "src-1",
                            "MediaStreams": [
                              {"Type": "Subtitle", "Index": 2, "IsExternal": true, "Codec": "srt"}
                            ]
                          }]
                        }
                    """.trimIndent()
                    path.endsWith("/PlaybackInfo") -> 404 to "{}"
                    path.endsWith("/LocalTrailers") -> 200 to "[]"
                    path.endsWith("/Seasons") -> 200 to """{"Items":[]}"""
                    else -> 200 to "{}"
                }
            }
            val client = JellyfinClient(server, http)
            val detail = requireNotNull(client.itemDetail("film"))
            client.seasons("ser-1")
            client.localTrailers("film")
            client.setFavorite("film", true)
            client.setPlayed("film", true)
            val fallback = client.playSource("film", mediaSourceId = "src-1")
            val hls = client.playSource("film", deviceProfile = "hls", mediaSourceId = "src-1")

            val allUrls = capturedRequests.map { it.url.toString() } + listOfNotNull(
                detail.imageTag,
                detail.backdropUrl,
                detail.logoUrl,
                detail.mediaVersions.first().externalSubtitles.first().url,
                fallback.streamUrl,
                hls.streamUrl,
            )
            for (u in allUrls) {
                assertFalse("URL 不得包含 api_key=null 或空 api_key: $u", u.contains("api_key="))
            }
            assertEquals("https://jf.test/Items/film/Images/Thumb?tag=th1&maxWidth=640&quality=80", detail.backdropUrl)
            assertEquals("https://jf.test/Videos/film/src-1/Subtitles/2/Stream.srt", detail.mediaVersions.first().externalSubtitles.first().url)
            assertEquals("https://jf.test/Videos/film/stream?static=true&MediaSourceId=src-1", fallback.streamUrl)
            assertEquals("https://jf.test/videos/film/master.m3u8?MediaSourceId=src-1", hls.streamUrl)
            for (req in capturedRequests) {
                assertNull(req.header("X-Emby-Token"))
                assertFalse(req.header("Authorization").orEmpty().contains("Token="))
            }
        }
    }

    @Test
    fun playSourceRetriesOnceOnTransientPlaybackInfoErrorAndBypassesPeripheralBackoff() = runBlocking {
        val server = MediaServer(
            id = "jf-retry",
            name = "JF Retry",
            baseUrl = "https://jf-retry.test",
            type = ServerType.JELLYFIN,
            accessToken = "tok-jf",
            userId = "u-1",
        )
        val strmPayload = """
            {
              "PlaySessionId": "jf-recovered",
              "MediaSources": [
                {
                  "Id": "src-strm",
                  "Protocol": "Http",
                  "IsRemote": true,
                  "Container": "mkv",
                  "Path": "https://cdn.jf.example/ep1.mkv?sign=fast",
                  "RequiredHttpHeaders": {
                    "User-Agent": "CustomJF/2.0",
                    "Referer": "https://cdn.jf.example/"
                  }
                }
              ]
            }
        """.trimIndent()

        // 1. 首次 502 -> 重试一次并成功拿到 .strm 直链与 RequiredHttpHeaders。
        var calls502 = 0
        val http502 = mockHttp {
            calls502++
            if (calls502 == 1) 502 to "Bad Gateway" else 200 to strmPayload
        }
        val recovered502 = JellyfinClient(server, http502).playSource("ep-1", mediaSourceId = "src-strm")
        assertEquals(2, calls502)
        assertEquals("https://cdn.jf.example/ep1.mkv?sign=fast", recovered502.streamUrl)
        assertEquals("CustomJF/2.0", recovered502.requiredHttpHeaders["User-Agent"])

        // 2. 首次 IOException -> 重试一次成功；且挂载 RequestBackoff 后外围 GET 503/429 不得阻断 PlaybackInfo。
        var now = 50_000L
        var pbAttempts = 0
        val backoffHttp = OkHttpClient.Builder()
            .addInterceptor(app.cineark.tv.core.data.net.RequestBackoff(clockMs = { now }))
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                if (path.endsWith("/PlaybackInfo")) {
                    pbAttempts++
                    if (pbAttempts == 1) throw java.io.IOException("socket reset")
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(strmPayload.toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(429)
                        .message("Too Many Requests")
                        .header("Retry-After", "60")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()
        // 先触发外围 429 冷却
        val posterReq = Request.Builder().url("https://jf-retry.test/Items/p1/Images/Primary").build()
        assertEquals(429, backoffHttp.newCall(posterReq).execute().use { it.code })
        val recoveredUnderBackoff = JellyfinClient(server, backoffHttp).playSource("ep-1", mediaSourceId = "src-strm")
        assertEquals(2, pbAttempts)
        assertEquals("https://cdn.jf.example/ep1.mkv?sign=fast", recoveredUnderBackoff.streamUrl)

        // 3. 永久错误 401/403 不重试；连续 503 最多 2 次后回退静态流。
        var calls401 = 0
        val fb401 = JellyfinClient(server, mockHttp { calls401++; 401 to "{}" }).playSource("ep-1", mediaSourceId = "src-strm")
        assertEquals(1, calls401)
        assertTrue(fb401.streamUrl.contains("/Videos/ep-1/stream"))

        var calls503 = 0
        val fb503 = JellyfinClient(server, mockHttp { calls503++; 503 to "{}" }).playSource("ep-1", mediaSourceId = "src-strm")
        assertEquals(2, calls503)
        assertTrue(fb503.streamUrl.contains("/Videos/ep-1/stream"))

        // 4. 后台预告片 forPlaybackSetup=false 被外围 429 拦截时通过 RequestBackoffException 立刻回退，无 300ms 睡眠。
        val callsBeforeBg = pbAttempts
        val tStart = System.nanoTime()
        val bgFallback = JellyfinClient(server, backoffHttp).playSource("tr-1", forPlaybackSetup = false)
        val elapsedMs = (System.nanoTime() - tStart) / 1_000_000L
        assertEquals(callsBeforeBg, pbAttempts)
        assertTrue("本地 RequestBackoffException 不应触发 300ms 重试等待（实际 ${elapsedMs}ms）", elapsedMs < 200L)
        assertTrue(bgFallback.streamUrl.contains("/Videos/tr-1/stream"))
    }
}
