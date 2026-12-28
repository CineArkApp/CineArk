package app.cineark.tv.feature.server.emby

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
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyClientTest {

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
    fun authenticateSendsEmbyHeadersAndRunsOffCallerThread() = runBlocking {
        var capturedAuth = ""
        var capturedUrl = ""
        var execThreadName = ""
        val callerThread = Thread.currentThread().name
        val server = MediaServer(
            id = "emby-1",
            name = "My Emby",
            baseUrl = "https://example.emby.test:443/",
            type = ServerType.EMBY,
        )
        val http = mockHttp { req ->
            capturedAuth = req.header("X-Emby-Authorization").orEmpty()
            capturedUrl = req.url.toString()
            execThreadName = Thread.currentThread().name
            200 to """{"User":{"Id":"u-77"},"AccessToken":"tok-abc"}"""
        }

        val (uid, tok) = EmbyClient(server, http).authenticate("alice", "pass")

        assertEquals("https://example.emby.test/emby/Users/AuthenticateByName", capturedUrl)
        assertTrue(capturedAuth.contains("MediaBrowser Client=\"CineArk\""))
        assertTrue("OkHttp execute must dispatch to IO thread, got $execThreadName", execThreadName != callerThread)
        assertEquals("u-77", uid)
        assertEquals("tok-abc", tok)
    }

    @Test
    fun authenticateRetriesWithoutPrefixOnlyForMissingEndpoint() = runBlocking {
        val server = MediaServer("1", "Test", "https://example.emby.test", ServerType.EMBY)
        val paths = mutableListOf<String>()
        var firstCode = 404
        val client = EmbyClient(server, mockHttp { request ->
            val path = request.url.encodedPath
            paths += path
            if (path.startsWith("/emby/")) firstCode to "{}"
            else 200 to """{"User":{"Id":"u"},"AccessToken":"t"}"""
        })
        assertEquals("u" to "t", client.authenticate("viewer", ""))
        assertEquals(listOf("/emby/Users/AuthenticateByName", "/Users/AuthenticateByName"), paths)

        paths.clear()
        firstCode = 401
        val error = runCatching { client.authenticate("viewer", "") }.exceptionOrNull()
        assertTrue(error is IllegalStateException && error.message.orEmpty().contains("401"))
        assertEquals(listOf("/emby/Users/AuthenticateByName"), paths)
    }

    @Test
    fun browseLibraryUsesUserScopedEndpointAndParsesItems() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "emby-1",
            name = "My Emby",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                {
                  "Items": [
                    {
                      "Id": "m-1",
                      "Name": "Dune",
                      "Type": "Movie",
                      "ProductionYear": 2021,
                      "RunTimeTicks": 93000000000,
                      "ImageTags": {"Primary": "tag-1"}
                    }
                  ]
                }
            """.trimIndent()
        }

        val items = EmbyClient(server, http).browseLibrary()

        assertTrue(capturedUrl.startsWith("https://example.emby.test/emby/Users/u-77/Items?"))
        assertEquals(1, items.size)
        assertEquals("Dune", items[0].name)
        assertEquals(ItemType.MOVIE, items[0].type)
        // imageTag 列表使用缩略图尺寸参数（maxWidth=400&quality=80）显著提速海报加载。
        assertEquals(
            "https://example.emby.test/emby/Items/m-1/Images/Primary?api_key=tok-abc&tag=tag-1&maxWidth=400&quality=80",
            items[0].imageTag,
        )
        assertEquals(93000000000L, items[0].runTicks)
    }

    @Test
    fun parsesResumeViewsSimilarAndMediaBadges() = runBlocking {
        val server = MediaServer(
            id = "emby-1",
            name = "My Emby",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/Views") -> 200 to """
                    {"Items":[{"Id":"v-1","Name":"动画电影","CollectionType":"movies","ImageTags":{"Primary":"vt1"}}]}
                """.trimIndent()
                path.endsWith("/Items/Resume") -> 200 to """
                    {
                      "Items": [
                        {
                          "Id": "ep-1",
                          "Name": "第 1 集",
                          "SeriesName": "恶魔纹章",
                          "Type": "Episode",
                          "ParentIndexNumber": 1,
                          "IndexNumber": 1,
                          "OfficialRating": "TV-MA",
                          "Studios": [{"Name": "LAIKA"}],
                          "People": [{"Name": "张三"}, {"Name": "李四"}],
                          "UserData": {"Played": false, "PlaybackPositionTicks": 5000000000},
                          "MediaSources": [{
                            "MediaStreams": [
                              {"Type": "Video", "Width": 3840, "Height": 2160, "VideoRange": "DOVI"},
                              {"Type": "Audio", "Codec": "truehd", "Channels": 8}
                            ]
                          }]
                        }
                      ]
                    }
                """.trimIndent()
                path.endsWith("/Similar") -> 200 to """
                    {"Items":[{"Id":"sim-1","Name":"相似电影","Type":"Movie","ProductionYear":2024}]}
                """.trimIndent()
                else -> 404 to "{}"
            }
        }
        val client = EmbyClient(server, http)

        val views = client.userViews()
        assertEquals(1, views.size)
        assertEquals("动画电影", views[0].name)
        assertTrue(views[0].imageUrl!!.contains("/Items/v-1/Images/Primary"))
        assertTrue(views[0].imageUrl!!.contains("maxWidth=640&quality=80"))

        val resume = client.resumeItems()
        assertEquals(1, resume.size)
        val ep = resume[0]
        assertEquals("恶魔纹章", ep.seriesName)
        assertEquals("TV-MA", ep.officialRating)
        assertEquals("4K", ep.resolution)
        assertEquals("DV", ep.videoRange)
        assertEquals("TrueHD | 7.1", ep.audioSummary)
        assertEquals(listOf("LAIKA"), ep.studios)
        assertEquals(listOf("张三", "李四"), ep.people)

        val sim = client.similarItems("ep-1")
        assertEquals(1, sim.size)
        assertEquals("相似电影", sim[0].name)
    }

    @Test
    fun syncAccountProfilePopulatesRealUsernameServerNameAndAvatar() = runBlocking {
        val server = MediaServer(
            id = "emby-1",
            name = "https://example.emby.test:443",
            baseUrl = "https://example.emby.test:443",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/Users/u-77") -> 200 to """{"Id":"u-77","Name":"demo_user","PrimaryImageTag":"av-99"}"""
                path.endsWith("/System/Info/Public") -> 200 to """{"ServerName":"家庭媒体库","Id":"srv-real"}"""
                else -> 404 to "{}"
            }
        }
        val profile = EmbyClient(server, http).fetchAccountProfile()
        assertEquals("demo_user", profile?.username)
        assertEquals("家庭媒体库", profile?.serverName)
        assertEquals("av-99", profile?.avatarTag)
    }

    @Test
    fun parsesMediaVersionsExternalSubtitlesAndReportsPlaybackEvents() = runBlocking {
        val postedPaths = mutableListOf<String>()
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/Items/m-4k") -> 200 to """
                    {
                      "Id": "m-4k",
                      "Name": "Dune",
                      "Type": "Movie",
                      "MediaSources": [
                        {
                          "Id": "src-4k",
                          "Name": "Dune.2160p.DV",
                          "Container": "mkv",
                          "Bitrate": 24000000,
                          "Size": 10737418240,
                          "MediaStreams": [
                            {"Type": "Video", "Width": 3840, "Codec": "hevc", "VideoRange": "DOVI"},
                            {"Type": "Subtitle", "Index": 5, "IsExternal": true, "Codec": "srt", "Language": "chi", "DisplayTitle": "简体中文", "DeliveryUrl": "/emby/Videos/m-4k/src-4k/Subtitles/5/Stream.srt"}
                          ]
                        },
                        {
                          "Id": "src-1080",
                          "Name": "Dune.1080p",
                          "Container": "mp4",
                          "Bitrate": 5600000,
                          "MediaStreams": [
                            {"Type": "Video", "Width": 1920, "Codec": "h264", "VideoRange": "SDR"}
                          ]
                        }
                      ]
                    }
                """.trimIndent()
                path.contains("/Sessions/Playing") || path.contains("/PlayedItems/") -> {
                    postedPaths += "${req.method} $path"
                    204 to ""
                }
                else -> 404 to "{}"
            }
        }
        val client = EmbyClient(server, http)

        val detail = client.itemDetail("m-4k")!!
        assertEquals(2, detail.mediaVersions.size)
        assertEquals("src-4k", detail.mediaVersions[0].id)
        assertEquals("4K", detail.mediaVersions[0].resolution)
        assertEquals("HEVC", detail.mediaVersions[0].videoCodec)
        assertEquals(1, detail.mediaVersions[0].externalSubtitles.size)
        assertEquals("简体中文", detail.mediaVersions[0].externalSubtitles[0].title)
        assertEquals(
            "https://example.emby.test/emby/Videos/m-4k/src-4k/Subtitles/5/Stream.srt",
            detail.mediaVersions[0].externalSubtitles[0].url,
        )

        val playSrc = client.playSource("m-4k", "src-4k", detail.mediaVersions[0].externalSubtitles)
        assertTrue(playSrc.streamUrl.contains("MediaSourceId=src-4k"))
        assertEquals(1, playSrc.externalSubtitles.size)

        assertTrue(client.reportPlaybackStart("m-4k", "src-4k", 0L))
        assertTrue(client.reportPlaybackProgress("m-4k", "src-4k", 300_000_000L, isPaused = false))
        assertTrue(client.reportPlaybackStopped("m-4k", "src-4k", 600_000_000L))
        assertTrue(client.setPlayed("m-4k", true))
        assertTrue(client.setPlayed("m-4k", false))

        assertEquals(
            listOf(
                "POST /emby/Sessions/Playing",
                "POST /emby/Sessions/Playing/Progress",
                "POST /emby/Sessions/Playing/Stopped",
                "POST /emby/Users/u-77/PlayedItems/m-4k",
                "DELETE /emby/Users/u-77/PlayedItems/m-4k",
            ),
            postedPaths,
        )
    }

    @Test
    fun searchItemsAndBackdropClearLogoParsingWork() = runBlocking {
        var capturedQuery = ""
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedQuery = req.url.query.orEmpty()
            200 to """
                {
                  "Items": [
                    {
                      "Id": "m-1",
                      "Name": "沙丘",
                      "Type": "Movie",
                      "ProductionYear": 2021,
                      "BackdropImageTags": ["bd-1"],
                      "ImageTags": {"Primary": "p-1", "Logo": "lg-1"}
                    },
                    {
                      "Id": "ep-2",
                      "Name": "第 2 集",
                      "Type": "Episode",
                      "ParentBackdropItemId": "ser-9",
                      "ParentBackdropImageTags": ["pbd-9"],
                      "ParentLogoItemId": "ser-9",
                      "ParentLogoImageTag": "plg-9"
                    }
                  ]
                }
            """.trimIndent()
        }
        val hits = EmbyClient(server, http).searchItems("沙丘")
        assertTrue("应携带 SearchTerm 参数: $capturedQuery", capturedQuery.contains("SearchTerm="))
        assertEquals(2, hits.size)
        assertTrue(hits[0].backdropUrl!!.contains("/Items/m-1/Images/Backdrop/0"))
        assertTrue(hits[0].backdropUrl!!.contains("maxWidth=1920"))
        assertTrue(hits[0].logoUrl!!.contains("/Items/m-1/Images/Logo"))
        assertTrue(hits[1].backdropUrl!!.contains("/Items/ser-9/Images/Backdrop/0"))
        assertTrue(hits[1].logoUrl!!.contains("/Items/ser-9/Images/Logo"))
    }

    @Test
    fun browseLibraryPageReturnsTotalCountAndFallsBackPosterOrNull() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                {
                  "TotalRecordCount": 4079,
                  "Items": [
                    {
                      "Id": "ep-1",
                      "Name": "第 1 集",
                      "Type": "Episode",
                      "SeriesId": "ser-5",
                      "SeriesPrimaryImageTag": "stag-5",
                      "ImageTags": {}
                    },
                    {
                      "Id": "m-empty",
                      "Name": "无图电影",
                      "Type": "Movie",
                      "ImageTags": {}
                    }
                  ]
                }
            """.trimIndent()
        }
        val page = EmbyClient(server, http).browseLibraryPage(parentId = "lib-foreign", startIndex = 200, limit = 100)
        assertTrue(capturedUrl.contains("ParentId=lib-foreign"))
        assertTrue(capturedUrl.contains("StartIndex=200"))
        assertTrue(capturedUrl.contains("Limit=100"))
        assertEquals(4079, page.totalCount)
        assertEquals(2, page.items.size)
        assertEquals(
            "https://example.emby.test/emby/Items/ser-5/Images/Primary?api_key=tok-abc&tag=stag-5&maxWidth=400&quality=80",
            page.items[0].imageTag,
        )
        assertEquals(null, page.items[1].imageTag)
    }

    @Test
    fun uppercaseHttpsSchemeInBaseUrlIsNormalizedToLowercaseForCoil() = runBlocking {
        val server = MediaServer(
            id = "emby-upper",
            name = "家庭媒体库",
            baseUrl = "HTTPS://media.example.com:443/",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp {
            200 to """
                {
                  "TotalRecordCount": 1,
                  "Items": [
                    {
                      "Id": "m-9",
                      "Name": "测试电影",
                      "Type": "Movie",
                      "ImageTags": {"Primary": "tag-9"}
                    }
                  ]
                }
            """.trimIndent()
        }
        val page = EmbyClient(server, http).browseLibraryPage()
        assertTrue(page.items[0].imageTag!!.startsWith("https://media.example.com:443/"))
    }

    @Test
    fun latestItemsParsesRootJsonArrayForHomeLibrarySections() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                [
                  {
                    "Id": "ser-1",
                    "Name": "国产好剧",
                    "Type": "Series",
                    "ProductionYear": 2026,
                    "ImageTags": {"Primary": "p-ser1"},
                    "BackdropImageTags": ["bd-ser1"]
                  }
                ]
            """.trimIndent()
        }
        val items = EmbyClient(server, http).latestItems(parentId = "view-cn", limit = 14)
        assertTrue(capturedUrl.contains("/emby/Users/u-77/Items/Latest"))
        assertTrue(capturedUrl.contains("ParentId=view-cn"))
        assertEquals(1, items.size)
        assertEquals("国产好剧", items[0].name)
        assertEquals(ItemType.SERIES, items[0].type)
        assertTrue(items[0].backdropUrl!!.contains("/Items/ser-1/Images/Backdrop/0"))
    }

    @Test
    fun browseLibraryPageSupportsServerSideSortOrderCollapseAndFilters() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """{"TotalRecordCount":0,"Items":[]}"""
        }
        EmbyClient(server, http).browseLibraryPage(
            parentId = "lib-1",
            sortBy = "CommunityRating",
            sortOrder = "Ascending",
            collapseBoxSetItems = true,
            filters = "IsUnplayed",
        )
        assertTrue(capturedUrl.contains("SortBy=CommunityRating"))
        assertTrue(capturedUrl.contains("SortOrder=Ascending"))
        assertTrue(capturedUrl.contains("CollapseBoxSetItems=true"))
        assertTrue(capturedUrl.contains("Filters=IsUnplayed"))
    }

    @Test
    fun latestItemsRequestsCommunityRatingAndParsesUnplayedCountStatusAndThumbFallback() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                [
                  {
                    "Id": "m-1",
                    "Name": "梦想照相馆",
                    "Type": "Movie",
                    "ProductionYear": 2025,
                    "CommunityRating": 5.0,
                    "ImageTags": {"Primary": "p-m1", "Thumb": "th-m1"},
                    "UserData": {"Played": false}
                  },
                  {
                    "Id": "s-1",
                    "Name": "国产热剧",
                    "Type": "Series",
                    "ProductionYear": 2024,
                    "Status": "Continuing",
                    "EndDate": "2026-01-01T00:00:00Z",
                    "BackdropImageTags": ["bd-s1"],
                    "UserData": {"Played": false, "UnplayedItemCount": 80}
                  }
                ]
            """.trimIndent()
        }
        val items = EmbyClient(server, http).latestItems(parentId = "view-cn", limit = 14)
        assertTrue(capturedUrl.contains("CommunityRating"))
        assertTrue(capturedUrl.contains("EndDate"))
        assertTrue(capturedUrl.contains("Status"))
        assertEquals(2, items.size)
        assertEquals(5.0, items[0].communityRating ?: 0.0, 0.01)
        assertTrue(items[0].backdropUrl!!.contains("/Items/m-1/Images/Thumb"))
        assertTrue(items[0].backdropUrl!!.contains("maxWidth=640&quality=80"))
        assertEquals(80, items[1].unplayedItemCount)
        assertEquals("Continuing", items[1].status)
        assertEquals(2026, items[1].endYear)
    }

    @Test
    fun browseUrlUsesDirectChildrenWhenTypesEmptyForParentDirectory() {
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val url = EmbyClient(server, mockHttp { 200 to "{}" })
            .browseUrl(parentId = "box-1", types = emptyList())
        assertTrue(url.contains("Recursive=false"))
        assertTrue(!url.contains("IncludeItemTypes="))
        assertTrue(url.contains("ParentId=box-1"))
    }

    @Test
    fun itemsByGenresPassesParamsAndExcludesSelfClientSide() = runBlocking {
        var capturedUrl = ""
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            200 to """
                {
                  "Items": [
                    {"Id": "self-1", "Name": "自己", "Type": "Movie"},
                    {"Id": "rec-1", "Name": "推荐A", "Type": "Movie", "ProductionYear": 2024},
                    {"Id": "rec-1", "Name": "推荐A重复", "Type": "Movie"}
                  ]
                }
            """.trimIndent()
        }
        val list = EmbyClient(server, http).itemsByGenres(
            genres = listOf("科幻", "动作"),
            types = listOf(ItemType.MOVIE),
            excludeItemIds = setOf("self-1"),
            limit = 6,
        )
        assertTrue(capturedUrl.contains("Genres="))
        assertTrue(capturedUrl.contains("IncludeItemTypes=Movie"))
        assertTrue(capturedUrl.contains("ExcludeItemIds=self-1"))
        assertEquals(listOf("rec-1"), list.map { it.id })
    }

    @Test
    fun playbackInfoCapturesPlaySessionIdAndReportingIncludesFieldsAndFallbacks() = runBlocking {
        val capturedBodies = mutableMapOf<String, String>()
        val capturedUrls = mutableListOf<String>()
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            capturedUrls += "${req.method} ${req.url}"
            when {
                path.endsWith("/Items/ep-9/PlaybackInfo") -> 200 to """
                    {
                      "PlaySessionId": "sess-xyz-123",
                      "MediaSources": [
                        {
                          "Id": "src-9",
                          "Container": "mkv",
                          "DirectStreamUrl": "/emby/Videos/ep-9/stream?static=true"
                        }
                      ]
                    }
                """.trimIndent()
                path.endsWith("/Sessions/Playing") -> {
                    val buf = okio.Buffer()
                    req.body?.writeTo(buf)
                    capturedBodies["start"] = buf.readUtf8()
                    204 to ""
                }
                path.endsWith("/Sessions/Playing/Progress") -> {
                    val buf = okio.Buffer()
                    req.body?.writeTo(buf)
                    capturedBodies["progress"] = buf.readUtf8()
                    204 to ""
                }
                path.endsWith("/Sessions/Playing/Stopped") -> 404 to "{}"
                path.endsWith("/Users/u-77/PlayingItems/ep-9") && req.method == "DELETE" -> 204 to ""
                else -> 404 to "{}"
            }
        }
        val client = EmbyClient(server, http)
        val src = client.playSource("ep-9", "src-9")
        assertEquals("sess-xyz-123", src.playSessionId)

        assertTrue(client.reportPlaybackStart("ep-9", src.mediaSourceId, 120_000_000L, src.playSessionId))
        assertTrue(client.reportPlaybackProgress("ep-9", src.mediaSourceId, 240_000_000L, isPaused = true, playSessionId = src.playSessionId))
        assertTrue(client.reportPlaybackStopped("ep-9", src.mediaSourceId, 600_000_000L, playSessionId = src.playSessionId))

        assertTrue(capturedBodies["start"]!!.contains("\"PlaySessionId\":\"sess-xyz-123\""))
        assertTrue(capturedBodies["progress"]!!.contains("\"EventName\":\"Pause\""))
        assertTrue(capturedBodies["progress"]!!.contains("\"PlaySessionId\":\"sess-xyz-123\""))
        assertTrue(
            "Stopped 返回 404 时应回退 DELETE PlayingItems",
            capturedUrls.any { it.startsWith("DELETE https://example.emby.test/emby/Users/u-77/PlayingItems/ep-9?PositionTicks=600000000") && it.contains("PlaySessionId=sess-xyz-123") },
        )
        assertTrue(
            "Sessions/Playing 应携带 api_key",
            capturedUrls.any { it.startsWith("POST https://example.emby.test/emby/Sessions/Playing?api_key=tok-abc") },
        )
    }

    @Test
    fun playbackInfoRequestsDirectPlayOnlyAndRefusesTranscodeFallbackWhenDirectSupported() = runBlocking {
        var capturedBody = ""
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            if (req.url.encodedPath.endsWith("/Items/m-4k/PlaybackInfo")) {
                val buf = okio.Buffer()
                req.body?.writeTo(buf)
                capturedBody = buf.readUtf8()
                200 to """
                    {
                      "PlaySessionId": "sess-dp-1",
                      "MediaSources": [
                        {
                          "Id": "src-4k",
                          "Container": "mkv",
                          "SupportsDirectPlay": true,
                          "SupportsDirectStream": true,
                          "TranscodingUrl": "/emby/Videos/m-4k/master.m3u8"
                        }
                      ]
                    }
                """.trimIndent()
            } else {
                404 to "{}"
            }
        }
        val src = EmbyClient(server, http).playSource("m-4k", "src-4k")
        assertTrue("应显式启用 DirectPlay", capturedBody.contains("\"EnableDirectPlay\":true"))
        assertTrue("应显式禁止转码", capturedBody.contains("\"EnableTranscoding\":false"))
        assertTrue("应携带 DirectPlayProfiles", capturedBody.contains("\"DirectPlayProfiles\""))
        assertTrue("支持直连时不得回落到 TranscodingUrl", !src.streamUrl.contains("master.m3u8"))
        assertTrue("应回落静态直连流", src.streamUrl.contains("/emby/Videos/m-4k/stream?api_key=tok-abc&static=true&MediaSourceId=src-4k"))
        assertTrue(src.directPlay)
        assertEquals("sess-dp-1", src.playSessionId)
    }

    @Test
    fun playbackInfoStrmDirectUrlForwardsRequiredHeadersWithoutLeakingEmbyAuth() = runBlocking {
        val server = MediaServer(
            id = "emby-1",
            name = "家庭媒体库",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-secret",
            userId = "u-77",
        )
        val http = mockHttp { req ->
            if (req.url.encodedPath.endsWith("/Items/m-strm/PlaybackInfo")) {
                200 to """
                    {
                      "PlaySessionId": "sess-strm-1",
                      "MediaSources": [
                        {
                          "Id": "src-strm-1",
                          "Protocol": "Http",
                          "Container": "mkv",
                          "Path": "https://cdn-115.example.net/file.mkv?sig=abc/",
                          "RequiredHttpHeaders": {
                            "User-Agent": "Lavf/60.3.100",
                            "Referer": "https://115.example.net/",
                            "Cookie": "UID=1; CID=2",
                            "Host": "evil.example",
                            "Range": "bytes=0-10",
                            "NullVal": null,
                            "BlankVal": "   ",
                            "BadLine": "a\r\nb"
                          }
                        }
                      ]
                    }
                """.trimIndent()
            } else {
                404 to "{}"
            }
        }
        val src = EmbyClient(server, http).playSource("m-strm", "src-strm-1")
        assertEquals("https://cdn-115.example.net/file.mkv?sig=abc/", src.streamUrl)
        assertTrue(src.directPlay)
        assertEquals("sess-strm-1", src.playSessionId)
        assertTrue("外部 CDN 直链不得携带 Emby 鉴权头", src.requestHeaders.isEmpty())
        assertEquals(
            mapOf(
                "User-Agent" to "Lavf/60.3.100",
                "Referer" to "https://115.example.net/",
                "Cookie" to "UID=1; CID=2",
            ),
            src.requiredHttpHeaders,
        )
    }

    @Test
    fun itemDetailUsesStandardPosterWidthAndNullTokenNeverProducesApiKeyNull() = runBlocking {
        val authedServer = MediaServer(
            id = "emby-authed",
            name = "Emby",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = "tok-abc",
            userId = "u-77",
        )
        val authedDetail = EmbyClient(
            authedServer,
            mockHttp {
                200 to """{"Id":"m-1","Name":"Movie","Type":"Movie","ImageTags":{"Primary":"p-1"}}"""
            },
        ).itemDetail("m-1")!!
        assertEquals(
            "https://example.emby.test/emby/Items/m-1/Images/Primary?api_key=tok-abc&tag=p-1&maxWidth=400&quality=80",
            authedDetail.imageTag,
        )

        val capturedRequests = mutableListOf<Request>()
        var playbackInfoReturnsDirect = false
        val nullTokenServer = MediaServer(
            id = "emby-notok",
            name = "Public Emby",
            baseUrl = "https://example.emby.test",
            type = ServerType.EMBY,
            accessToken = null,
            userId = "u-77",
        )
        val http = mockHttp { req ->
            capturedRequests += req
            val path = req.url.encodedPath
            when {
                path.endsWith("/Users/u-77/Items/m-1") -> 200 to """
                    {
                      "Id": "m-1",
                      "Name": "NoTokenEmby",
                      "Type": "Movie",
                      "ImageTags": {"Primary": "p-1", "Thumb": "th-1", "Logo": "lg-1"},
                      "MediaSources": [{
                        "Id": "src-1",
                        "MediaStreams": [
                          {"Type": "Subtitle", "Index": 1, "IsExternal": true, "Codec": "srt"}
                        ]
                      }]
                    }
                """.trimIndent()
                path.endsWith("/Views") ->
                    200 to """{"Items":[{"Id":"v-1","Name":"电影","ImageTags":{"Primary":"vt-1"}}]}"""
                path.endsWith("/Seasons") -> 200 to """{"Items":[]}"""
                path.endsWith("/LocalTrailers") -> 200 to "[]"
                path.endsWith("/PlaybackInfo") && playbackInfoReturnsDirect -> 200 to """
                    {
                      "PlaySessionId": "sess-notok",
                      "MediaSources": [
                        {"Id": "src-1", "Container": "mkv", "SupportsDirectPlay": true}
                      ]
                    }
                """.trimIndent()
                path.endsWith("/PlaybackInfo") -> 404 to "{}"
                else -> 200 to "{}"
            }
        }
        val client = EmbyClient(nullTokenServer, http)
        val detail = requireNotNull(client.itemDetail("m-1"))
        val views = client.userViews()
        client.seasons("ser-1")
        client.localTrailers("m-1")
        client.setFavorite("m-1", true)
        client.setPlayed("m-1", true)
        val fallbackPlay = client.playSource("m-1", "src-1")
        playbackInfoReturnsDirect = true
        val directPlay = client.playSource("m-1", "src-1")

        val allUrls = capturedRequests.map { it.url.toString() } + listOfNotNull(
            detail.imageTag,
            detail.backdropUrl,
            detail.logoUrl,
            detail.mediaVersions.first().externalSubtitles.first().url,
            views.first().imageUrl,
            fallbackPlay.streamUrl,
            directPlay.streamUrl,
        )
        for (u in allUrls) {
            assertFalse("Emby URL 在空 token 下不得包含 api_key=null 或空 api_key: $u", u.contains("api_key="))
        }
        assertTrue(capturedRequests.any { it.url.toString() == "https://example.emby.test/emby/Shows/ser-1/Seasons?UserId=u-77" })
        assertEquals("https://example.emby.test/emby/Items/m-1/Images/Primary?tag=p-1&maxWidth=400&quality=80", detail.imageTag)
        assertEquals("https://example.emby.test/emby/Items/m-1/Images/Thumb?tag=th-1&maxWidth=640&quality=80", detail.backdropUrl)
        assertEquals("https://example.emby.test/emby/Items/m-1/Images/Logo?tag=lg-1&maxWidth=600", detail.logoUrl)
        assertEquals("https://example.emby.test/emby/Items/v-1/Images/Primary?tag=vt-1&maxWidth=640&quality=80", views.first().imageUrl)
        assertEquals("https://example.emby.test/emby/Videos/m-1/src-1/Subtitles/1/Stream.srt", detail.mediaVersions.first().externalSubtitles.first().url)
        assertEquals("https://example.emby.test/emby/Videos/m-1/stream?static=true&MediaSourceId=src-1", fallbackPlay.streamUrl)
        assertEquals("https://example.emby.test/emby/Videos/m-1/stream?static=true&MediaSourceId=src-1", directPlay.streamUrl)
        for (req in capturedRequests) {
            assertNull(req.header("X-Emby-Token"))
            assertFalse(req.header("Authorization").orEmpty().contains("Token="))
            assertFalse(req.header("X-Emby-Authorization").orEmpty().contains("Token="))
        }
    }

    @Test
    fun playSourceRetriesOnceOnTransientPlaybackInfoErrorAndPreservesStrmDirectUrl() = runBlocking {
        val server = MediaServer(
            id = "emby-retry",
            name = "Emby Retry",
            baseUrl = "https://emby-retry.test",
            type = ServerType.EMBY,
            accessToken = "tok-retry",
            userId = "u-1",
        )
        val strmPayload = """
            {
              "PlaySessionId": "sess-recovered",
              "MediaSources": [
                {
                  "Id": "src-strm",
                  "Protocol": "Http",
                  "IsRemote": true,
                  "Container": "mkv",
                  "Path": "https://cdn.fast.example/movie.mkv?sig=ok",
                  "RequiredHttpHeaders": {
                    "User-Agent": "FastUA/1.0",
                    "Referer": "https://cdn.fast.example/"
                  }
                }
              ]
            }
        """.trimIndent()

        // 1. 首次 503 -> 重试一次成功拿到 .strm 直链与 RequiredHttpHeaders，不静默降级为服务端代理流。
        var calls503 = 0
        val http503 = mockHttp {
            calls503++
            if (calls503 == 1) 503 to "Service Unavailable" else 200 to strmPayload
        }
        val recovered503 = EmbyClient(server, http503).playSource("m-1", "src-strm")
        assertEquals(2, calls503)
        assertEquals("https://cdn.fast.example/movie.mkv?sig=ok", recovered503.streamUrl)
        assertEquals("FastUA/1.0", recovered503.requiredHttpHeaders["User-Agent"])
        assertEquals("https://cdn.fast.example/", recovered503.requiredHttpHeaders["Referer"])

        // 2. 首次 IOException -> 重试一次成功。
        var callsIo = 0
        val httpIo = OkHttpClient.Builder()
            .addInterceptor { chain ->
                callsIo++
                if (callsIo == 1) throw java.io.IOException("connection reset")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(strmPayload.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val recoveredIo = EmbyClient(server, httpIo).playSource("m-1", "src-strm")
        assertEquals(2, callsIo)
        assertEquals("https://cdn.fast.example/movie.mkv?sig=ok", recoveredIo.streamUrl)

        // 3. 永久错误 403/404 不重试（只发 1 次）立即回退静态直连流。
        var calls403 = 0
        val fallback403 = EmbyClient(server, mockHttp { calls403++; 403 to "{}" }).playSource("m-1", "src-strm")
        assertEquals(1, calls403)
        assertTrue(fallback403.streamUrl.contains("/emby/Videos/m-1/stream"))

        // 4. 连续两次 503 仅重试 1 次（共 2 次）后安全回退。
        var callsAlways503 = 0
        val fallback503 = EmbyClient(server, mockHttp { callsAlways503++; 503 to "{}" }).playSource("m-1", "src-strm")
        assertEquals(2, callsAlways503)
        assertTrue(fallback503.streamUrl.contains("/emby/Videos/m-1/stream"))

        // 5. 本地 RequestBackoffException（如自身 429 冷却期内）立即回退，不做无意义的 300ms 重试等待；
        //    且后台预告片 forPlaybackSetup=false 受外围 429 约束且不污染真实起播冷却槽。
        var now = 80_000L
        var networkCalls = 0
        val backoffHttp = OkHttpClient.Builder()
            .addInterceptor(app.cineark.tv.core.data.net.RequestBackoff(clockMs = { now }))
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                networkCalls++
                val (code, body, retryAfter) = when {
                    path.endsWith("/Images/Primary") -> Triple(429, "{}", "60")
                    path.endsWith("/Items/m-429/PlaybackInfo") -> Triple(429, "{}", "60")
                    else -> Triple(200, strmPayload, null)
                }
                val builder = Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("mock")
                    .body(body.toResponseBody("application/json".toMediaType()))
                if (retryAfter != null) builder.header("Retry-After", retryAfter)
                builder.build()
            }
            .build()
        val embyBackoffClient = EmbyClient(server, backoffHttp)
        // 先触发外围 429
        val posterReq = Request.Builder().url("https://emby-retry.test/emby/Items/p1/Images/Primary").build()
        assertEquals(429, backoffHttp.newCall(posterReq).execute().use { it.code })
        // 后台预告片 forPlaybackSetup=false 被外围 429 拦截并立刻回退（无额外网络请求、无 300ms 延迟）
        val callsBeforeBg = networkCalls
        val tBgStart = System.nanoTime()
        val bgFallback = embyBackoffClient.playSource("tr-1", forPlaybackSetup = false)
        val bgElapsedMs = (System.nanoTime() - tBgStart) / 1_000_000L
        assertEquals(callsBeforeBg, networkCalls)
        assertTrue("RequestBackoffException 应立即回退，不应睡眠 300ms（实际 ${bgElapsedMs}ms）", bgElapsedMs < 200L)
        assertTrue(bgFallback.streamUrl.contains("/emby/Videos/tr-1/stream"))
        // 真实起播 forPlaybackSetup=true 不受外围 429 阻断
        val realOk = embyBackoffClient.playSource("m-1", "src-strm", forPlaybackSetup = true)
        assertEquals("https://cdn.fast.example/movie.mkv?sig=ok", realOk.streamUrl)
        // 真实 PlaybackInfo 自身收到 429 后，下一次请求直接命中本地 RequestBackoffException 且无 300ms 睡眠
        embyBackoffClient.playSource("m-429", "src-strm", forPlaybackSetup = true)
        val callsBeforeCooldown = networkCalls
        val tCooldownStart = System.nanoTime()
        embyBackoffClient.playSource("m-429", "src-strm", forPlaybackSetup = true)
        val cooldownElapsedMs = (System.nanoTime() - tCooldownStart) / 1_000_000L
        assertEquals(callsBeforeCooldown, networkCalls)
        assertTrue("本地 429 冷却不应睡眠 300ms（实际 ${cooldownElapsedMs}ms）", cooldownElapsedMs < 200L)
    }
}
