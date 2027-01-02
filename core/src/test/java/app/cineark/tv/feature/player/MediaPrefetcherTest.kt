package app.cineark.tv.feature.player

import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class MediaPrefetcherTest {

    @Test
    fun sourceCacheRespectsTtlAndClear() {
        assertEquals(60_000L, MediaPrefetcher.SOURCE_TTL_MS)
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
                    .header("Content-Range", "bytes 0-${MediaPrefetcher.MAX_HEAD_BYTES - 1}/${bigBytes.size}")
                    .body(
                        (if (req.url.encodedPath == "/oversized.mkv") bigBytes else bigBytes.copyOf(MediaPrefetcher.MAX_HEAD_BYTES))
                            .toResponseBody("video/mp4".toMediaType()),
                    )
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
        assertFalse(prefetcher.warmStreamHead(hls))
        assertEquals(1, requests.size)
        assertTrue(prefetcher.warmStreamHead(hls.copy(directPlay = true)))
        assertEquals(2, requests.size)
        assertNull(requests[1].header("Range"))

        assertTrue(prefetcher.warmStreamHead(mp4, "alice"))
        assertNull(prefetcher.consumePrefetchedHead(mp4.streamUrl, "bob"))
        assertTrue(prefetcher.warmStreamHead(mp4, "bob"))
        assertNotNull(prefetcher.consumePrefetchedHead(mp4.streamUrl, "alice"))
        assertNotNull(prefetcher.consumePrefetchedHead(mp4.streamUrl, "bob"))

        // 返回体超过声明的首段，不能把截取后的前缀当成已校验的首段。
        val oversized = mp4.copy(streamUrl = "https://cdn.example.com/oversized.mkv")
        assertTrue(prefetcher.warmStreamHead(oversized))
        assertNull(prefetcher.consumePrefetchedHead(oversized.streamUrl))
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

    @Test
    fun warmStreamHeadCancelsUnderlyingOkHttpCallOnCoroutineCancellation() = runBlocking {
        val started = CountDownLatch(1)
        val observedCancel = AtomicBoolean(false)
        val finished = CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                started.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                    Thread.sleep(10)
                }
                observedCancel.set(chain.call().isCanceled())
                finished.countDown()
                throw IOException("Canceled")
            })
            .build()
        val prefetcher = MediaPrefetcher(http, nowMs = { 20_000L })
        val source = PlaySource("m-cancel", "https://cdn.example.com/slow.mkv", "mkv", directPlay = true)

        val job = launch(Dispatchers.Default) {
            prefetcher.warmStreamHead(source)
        }
        assertTrue("warmStreamHead 请求应进入 OkHttp", started.await(3, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue("底层 OkHttp 请求应感知取消并结束", finished.await(3, TimeUnit.SECONDS))
        assertTrue("取消协程必须立刻 cancel 底层 OkHttp Call", observedCancel.get())
    }

    @Test
    fun warmStreamHeadStripsRequestBackoffAndDoesNotPoisonPeripheralApiBackoff() = runBlocking {
        var now = 50_000L
        var apiHits = 0
        val baseHttp = OkHttpClient.Builder()
            .addInterceptor(app.cineark.tv.core.data.net.RequestBackoff(clockMs = { now }))
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                if (path.endsWith("/stream.mkv")) {
                    throw IOException("prefetch stream aborted")
                }
                apiHits++
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val prefetcher = MediaPrefetcher(baseHttp, nowMs = { now })
        val src = PlaySource("m-fail", "https://emby.shared.test/emby/Videos/1/stream.mkv", "mkv", directPlay = true)
        assertFalse(prefetcher.warmStreamHead(src))

        // warmStreamHead 应剥离共享 RequestBackoff，失败后不得污染同源 API 的 3s read 冷却。
        val apiReq = Request.Builder().url("https://emby.shared.test/emby/Items").build()
        val code = baseHttp.newCall(apiReq).execute().use { it.code }
        assertEquals(200, code)
        assertEquals(1, apiHits)
    }

    @Test
    fun warmStreamHeadCapturesResolved302UrlAndSeedsRedirectCache() = runBlocking {
        val originalUrl = "https://emby.home.test/Videos/42/stream.mkv?Static=true"
        val resolvedEdgeUrl = "https://edge-cdn.example.net/signed/titanic.mkv?token=edge123"
        val payload = ByteArray(MediaPrefetcher.MAX_HEAD_BYTES) { (it and 0xFF).toByte() }
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val redirectedReq = req.newBuilder().url(resolvedEdgeUrl).build()
                Response.Builder()
                    .request(redirectedReq)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes 0-${payload.size - 1}/${payload.size * 10L}")
                    .body(payload.toResponseBody("video/x-matroska".toMediaType()))
                    .build()
            })
            .build()
        val prefetcher = MediaPrefetcher(http, nowMs = { 30_000L })
        val src = PlaySource("m-302", originalUrl, "mkv", directPlay = true)
        assertTrue(prefetcher.warmStreamHead(src, accountScope = "srv-1"))

        val chunk = prefetcher.consumePrefetchedHead(originalUrl, accountScope = "srv-1")
        assertNotNull(chunk)
        assertEquals(resolvedEdgeUrl, chunk!!.resolvedUrl)

        val redirectCache = java.util.concurrent.ConcurrentHashMap<String, android.net.Uri>()
        assertTrue(
            seedRedirectCacheFromPrefetchedHead(
                redirectCache = redirectCache,
                streamUrl = originalUrl,
                prefetchedHead = chunk,
                uriParser = { android.net.TestUri(it) },
            ),
        )
        assertEquals(resolvedEdgeUrl, redirectCache[originalUrl]?.toString())
        // URL 不匹配时不得污染重定向缓存
        assertFalse(
            seedRedirectCacheFromPrefetchedHead(
                redirectCache = redirectCache,
                streamUrl = "https://emby.home.test/Videos/99/stream.mkv?Static=true",
                prefetchedHead = chunk,
                uriParser = { android.net.TestUri(it) },
            ),
        )
    }
}
