package app.cineark.tv.feature.player

import app.cineark.tv.feature.server.PlaySource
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

class MediaPrefetcherTest {

    @Test
    fun sourceCacheRespectsTtlAndClear() {
        var clock = 1_000L
        val prefetcher = MediaPrefetcher(OkHttpClient(), nowMs = { clock })
        val src = PlaySource("item1", "https://example.com/v.mp4", "mp4", directPlay = true)

        prefetcher.putSource("srv1", "item1", "ver1", src)
        assertEquals(src, prefetcher.getCachedSource("srv1", "item1", "ver1"))

        clock += MediaPrefetcher.SOURCE_TTL_MS + 1L
        assertNull(prefetcher.getCachedSource("srv1", "item1", "ver1"))

        prefetcher.putSource("srv1", "item1", null, src)
        assertNotNull(prefetcher.getCachedSource("srv1", "item1", null))
        prefetcher.clear()
        assertNull(prefetcher.getCachedSource("srv1", "item1", null))
    }

    @Test
    fun warmStreamHeadSendsBoundedRangeAndDeduplicates() = runBlocking {
        val requests = mutableListOf<Request>()
        var clock = 10_000L
        val bigBytes = ByteArray(MediaPrefetcher.MAX_HEAD_BYTES * 2) { 1 }
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                requests += req
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .body(bigBytes.toResponseBody("video/mp4".toMediaType()))
                    .build()
            })
            .build()

        val prefetcher = MediaPrefetcher(http, nowMs = { clock })
        val mp4 = PlaySource("m1", "https://cdn.example.com/movie.mkv", "mkv", directPlay = true)
        assertTrue(prefetcher.warmStreamHead(mp4))
        assertEquals(1, requests.size)
        assertEquals("bytes=0-${MediaPrefetcher.MAX_HEAD_BYTES - 1}", requests[0].header("Range"))

        // 短时间内同一 URL 不重复预热。
        assertFalse(prefetcher.warmStreamHead(mp4))
        assertEquals(1, requests.size)

        // HLS 清单不附带 Range。
        val hls = PlaySource("h1", "https://cdn.example.com/master.m3u8", "m3u8", directPlay = false)
        assertTrue(prefetcher.warmStreamHead(hls))
        assertEquals(2, requests.size)
        assertNull(requests[1].header("Range"))
    }

    @Test
    fun warmStreamHeadForwardsRequestAndRequiredHeadersAndOverridesUserAgent() = runBlocking {
        var captured: Request? = null
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                captured = req
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .body(ByteArray(1024).toResponseBody("video/mp4".toMediaType()))
                    .build()
            })
            .build()
        val prefetcher = MediaPrefetcher(http, nowMs = { 10_000L })
        val source = PlaySource(
            itemId = "m-strm",
            streamUrl = "https://cdn.example.com/strm.mkv",
            container = "mkv",
            directPlay = true,
            requestHeaders = mapOf("X-Emby-Token" to "srv-tok"),
            requiredHttpHeaders = mapOf(
                "user-agent" to "PlayerX/2.0",
                "Referer" to "https://cdn.example.com/",
                "Host" to "ignored.host",
                "Range" to "bytes=0-1",
            ),
        )
        assertTrue(prefetcher.warmStreamHead(source))
        val req = requireNotNull(captured)
        assertEquals("srv-tok", req.header("X-Emby-Token"))
        assertEquals("PlayerX/2.0", req.header("User-Agent"))
        assertEquals("https://cdn.example.com/", req.header("Referer"))
        assertNull(req.header("Host"))
        assertEquals("bytes=0-${MediaPrefetcher.MAX_HEAD_BYTES - 1}", req.header("Range"))
    }
}
