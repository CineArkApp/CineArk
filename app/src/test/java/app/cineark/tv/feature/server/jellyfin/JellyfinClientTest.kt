package app.cineark.tv.feature.server.jellyfin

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
        assertEquals("item-99", item.id)
        assertEquals("Interstellar", item.name)
        assertEquals(ItemType.MOVIE, item.type)
        assertEquals(2014, item.year)
        assertEquals(101400000000L, item.runTicks)
        // imageTag 现在是海报直载 URL（/Items/{id}/Images/Primary?tag=...）。
        assertEquals(
            "http://192.168.1.10:8096/Items/item-99/Images/Primary?tag=img-tag-primary-1",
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
        assertEquals("https://jf.test/Items/film/Images/Primary?tag=art", film.imageTag)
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
        assertTrue(capturedAuth.all { it.contains("DeviceId=\"cineark-tv\"") && it.contains("Token=\"tok-jf\"") })
        assertTrue(capturedBodies[0].contains("\"PlaySessionId\":\"ps-1\""))
        assertTrue(capturedBodies[1].contains("\"EventName\":\"TimeUpdate\""))
        assertTrue(capturedBodies[2].contains("\"Failed\":false"))
        assertTrue(capturedBodies[2].contains("\"PositionTicks\":900000000"))
    }
}
