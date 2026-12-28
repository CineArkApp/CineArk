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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalVideoProviderTest {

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
    fun imdbPlaybackQueriesTitlePrimaryVideosOnApiGraphqlAndPrioritizesMp4720p() = runBlocking {
        var capturedUrl = ""
        var capturedClientHeader = ""
        var capturedBody = ""
        val http = mockHttp { req ->
            capturedUrl = req.url.toString()
            capturedClientHeader = req.header("x-imdb-client-name").orEmpty()
            val buf = okio.Buffer()
            req.body?.writeTo(buf)
            capturedBody = buf.readUtf8()
            200 to """
                {
                  "data": {
                    "title": {
                      "primaryVideos": {
                        "edges": [
                          {
                            "node": {
                              "id": "vi1",
                              "name": { "value": "Behind the Scenes Clip" },
                              "contentType": { "displayName": { "value": "Clip" } },
                              "playbackURLs": [
                                { "url": "https://imdb-video.media-imdb.com/clip-720.mp4", "videoMimeType": "MP4", "videoDefinition": "DEF_720p" }
                              ]
                            }
                          },
                          {
                            "node": {
                              "id": "vi2",
                              "name": { "value": "Official Trailer" },
                              "contentType": { "displayName": { "value": "Trailer" } },
                              "thumbnail": { "url": "https://m.media-amazon.com/images/M/official-trailer.jpg" },
                              "playbackURLs": [
                                { "url": "https://imdb-video.media-imdb.com/master.m3u8", "videoMimeType": "M3U8", "videoDefinition": "DEF_AUTO" },
                                { "url": "https://imdb-video.media-imdb.com/sd.mp4", "videoMimeType": "MP4", "videoDefinition": "DEF_SD" },
                                { "url": "https://imdb-video.media-imdb.com/hd720.mp4", "videoMimeType": "MP4", "videoDefinition": "DEF_720p" },
                                { "url": "https://imdb-video.media-imdb.com/hd480.mp4", "videoMimeType": "MP4", "videoDefinition": "DEF_480p" }
                              ]
                            }
                          }
                        ]
                      }
                    }
                  }
                }
            """.trimIndent()
        }

        val (videos, transientFailure) = ExternalVideoProvider(http).imdbPlaybackWithStatus("tt1375666")
        assertFalse(transientFailure)
        assertEquals("https://api.graphql.imdb.com/", capturedUrl)
        assertEquals("imdb-web-next", capturedClientHeader)
        assertTrue(capturedBody.contains("primaryVideos"))
        assertTrue(capturedBody.contains("thumbnail"))
        assertEquals(2, videos.size)
        assertEquals("Official Trailer", videos[0].title)
        assertEquals("https://imdb-video.media-imdb.com/hd720.mp4", videos[0].url)
        assertEquals("DEF_720p", videos[0].quality)
        assertEquals("https://m.media-amazon.com/images/M/official-trailer.jpg", videos[0].thumbnailUrl)
    }

    @Test
    fun doubanTrailersUsesRexxarApiRespectsIsTvAndPrioritizesTypeATrailers() = runBlocking {
        val requestedPaths = mutableListOf<String>()
        var capturedReferer = ""
        val http = mockHttp { req ->
            requestedPaths += req.url.encodedPath
            capturedReferer = req.header("Referer").orEmpty()
            200 to """
                {
                  "trailers": [
                    { "title": "幕后花絮", "type": "B", "type_name": "花絮", "video_url": "https://vt3.doubanio.com/clip.mp4" },
                    { "title": "中国预告片", "type": "A", "type_name": "预告片", "cover_url": "https://img1.doubanio.com/trailer.jpg", "video_url": "https://vt3.doubanio.com/trailer.mp4" }
                  ]
                }
            """.trimIndent()
        }

        val (videos, transientFailure) = ExternalVideoProvider(http).doubanTrailersWithStatus("3016187", isTv = true)
        assertFalse(transientFailure)
        assertEquals(listOf("/rexxar/api/v2/tv/3016187/trailers"), requestedPaths)
        assertEquals("https://m.douban.com/movie/subject/3016187/", capturedReferer)
        assertEquals(listOf("https://vt3.doubanio.com/trailer.mp4", "https://vt3.doubanio.com/clip.mp4"), videos.map { it.url })
        assertEquals("https://img1.doubanio.com/trailer.jpg", videos[0].thumbnailUrl)
    }

    @Test
    fun doubanTrailersStopsAfterAuthoritativeEmptyListAndFlagsTransient503() = runBlocking {
        val emptyPaths = mutableListOf<String>()
        val emptyHttp = mockHttp { req ->
            emptyPaths += req.url.encodedPath
            200 to """{"trailers":[]}"""
        }
        val (emptyList, emptyFailed) = ExternalVideoProvider(emptyHttp).doubanTrailersWithStatus("12345", isTv = false)
        assertTrue(emptyList.isEmpty())
        assertFalse(emptyFailed)
        assertEquals("合法 200 空列表不应重复试探其余端点", listOf("/rexxar/api/v2/movie/12345/trailers"), emptyPaths)

        val errorHttp = mockHttp { 503 to "Service Unavailable" }
        val (errList, errFailed) = ExternalVideoProvider(errorHttp).doubanTrailersWithStatus("12345", isTv = false)
        assertTrue(errList.isEmpty())
        assertTrue("503 应标记为瞬时失败而非权威无预告片", errFailed)
    }

    @Test
    fun doubanTrailersStopsImmediatelyOnTransientErrorOr200HtmlWithoutFallbackCascade() = runBlocking {
        for ((code, body) in listOf(
            429 to "Too Many Requests",
            500 to "Internal Error",
            200 to "<html><body>Anti-bot verification</body></html>",
        )) {
            val hits = mutableListOf<String>()
            val http = mockHttp { req ->
                hits += req.url.encodedPath
                code to body
            }
            val (videos, failed) = ExternalVideoProvider(http).doubanTrailersWithStatus("12345", isTv = false)
            assertTrue(videos.isEmpty())
            assertTrue("HTTP $code 应标记为瞬时失败", failed)
            assertEquals("HTTP $code 不应继续级联试探其余端点: $hits", 1, hits.size)
        }
    }
}
