package app.cineark.tv.core.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.EventListener
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class OkHttpExtTest {
    @Test
    fun alreadyCancelledCallerDoesNotEnqueueFallbackRequests() = runBlocking {
        val calls = AtomicInteger()
        val http = OkHttpClient.Builder().eventListenerFactory {
            calls.incrementAndGet()
            EventListener.NONE
        }.addInterceptor { throw IOException("cancelled") }.build()
        val request = Request.Builder().url("https://example.test/").build()
        launch {
            cancel()
            repeat(64) { runCatching { http.execute(request) { it.code } } }
        }.join()
        assertEquals(0, calls.get())
    }

    @Test
    fun readsOffCallerThreadAndClosesBodyEvenWhenParsingFails() = runBlocking {
        val caller = Thread.currentThread()
        var closed = false
        val request = Request.Builder().url("https://example.test/").build()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val source = object : ForwardingSource(Buffer().writeUtf8("test")) {
                override fun close() {
                    closed = true
                    super.close()
                }
            }.buffer()
            val body = object : ResponseBody() {
                override fun contentType() = null
                override fun contentLength() = 4L
                override fun source() = source
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body).build()
        }.build()

        val failure = runCatching {
            client.execute<Unit>(request) { response ->
                assertNotSame(caller, Thread.currentThread())
                assertEquals("test", response.body!!.source().readUtf8())
                error("invalid JSON")
            }
        }.exceptionOrNull()
        assertEquals("invalid JSON", failure?.message)
        assertTrue(closed)
    }

    @Test
    fun cancellingCoroutineCancelsInFlightOkHttpCall() = runBlocking {
        val started = CountDownLatch(1)
        val observedCancel = AtomicBoolean(false)
        val finished = CountDownLatch(1)
        val request = Request.Builder().url("https://example.test/slow").build()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                Thread.sleep(10)
            }
            observedCancel.set(chain.call().isCanceled())
            finished.countDown()
            throw IOException("Canceled")
        }.build()

        val job = launch(Dispatchers.Default) {
            runCatching { client.execute(request) { it.code } }
        }
        assertTrue("请求应已进入 OkHttp 调度", started.await(3, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue("底层请求应感知取消并结束", finished.await(3, TimeUnit.SECONDS))
        assertTrue("协程取消必须立刻取消底层 OkHttp Call", observedCancel.get())
    }

    @Test
    fun requestBackoffExtractsMediaBrowserTokenAndHandles401AndRetryAfterBounds() = runBlocking {
        var now = 10_000L
        var hits = 0
        var nextStatus = 401
        var retryAfterHeader: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(RequestBackoff(clockMs = { now }))
            .addInterceptor { chain ->
                hits++
                val builder = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(nextStatus)
                    .message("mock")
                    .body(ByteArray(0).let { okio.Buffer().write(it) }.let {
                        object : ResponseBody() {
                            override fun contentType() = null
                            override fun contentLength() = 0L
                            override fun source() = it
                        }
                    })
                if (retryAfterHeader != null) builder.header("Retry-After", retryAfterHeader!!)
                builder.build()
            }
            .build()

        // 1. X-Emby-Token 触发 401 后，携带相同 Token="..." 的 Authorization 头也应共享 401 退避
        val apiReq = Request.Builder().url("https://jf.test/Users/u/Items").header("X-Emby-Token", "expired").build()
        assertEquals(401, client.execute(apiReq) { it.code })
        val thumbReq = Request.Builder()
            .url("https://jf.test/Videos/1/Trickplay/320/0.jpg")
            .header("Authorization", "MediaBrowser Client=\"CineArk\", Token=\"expired\"")
            .build()
        assertTrue(runCatching { client.execute(thumbReq) { it.code } }.isFailure)
        assertEquals(1, hits)

        // 2. 不含 Token 的登录 POST 请求不得被旧 token 的 401 退避阻塞
        nextStatus = 200
        val loginReq = Request.Builder()
            .url("https://jf.test/Users/AuthenticateByName")
            .header("Authorization", "MediaBrowser Client=\"CineArk\", Device=\"TV\"")
            .post(ByteArray(0).toRequestBody())
            .build()
        assertEquals(200, client.execute(loginReq) { it.code })
        assertEquals(2, hits)

        // 3. 无凭据 GET 返回 401 时也应短周期退避同一端点
        nextStatus = 401
        val anonReq = Request.Builder().url("https://dm.test/api/v2/search/episodes").build()
        assertEquals(401, client.execute(anonReq) { it.code })
        assertTrue(runCatching { client.execute(anonReq) { it.code } }.isFailure)
        assertEquals(3, hits)

        // 4. 503 携带空白 Retry-After 时回落 3 秒而非 60 秒
        nextStatus = 503
        retryAfterHeader = "   "
        val readReq = Request.Builder().url("https://srv503.test/Items").build()
        assertEquals(503, client.execute(readReq) { it.code })
        now += 2_999L
        assertTrue(runCatching { client.execute(readReq) { it.code } }.isFailure)
        now += 1L
        nextStatus = 200
        retryAfterHeader = null
        assertEquals(200, client.execute(readReq) { it.code })

        // 5. 429 超大 Retry-After 被封顶在 15 分钟内，避免永久锁死
        nextStatus = 429
        retryAfterHeader = "999999"
        val limitReq = Request.Builder().url("https://limit.test/Items").build()
        assertEquals(429, client.execute(limitReq) { it.code })
        now += 14L * 60_000L
        assertTrue(runCatching { client.execute(limitReq) { it.code } }.isFailure)
        now += 60_000L
        nextStatus = 200
        retryAfterHeader = null
        assertEquals(200, client.execute(limitReq) { it.code })
    }
}
