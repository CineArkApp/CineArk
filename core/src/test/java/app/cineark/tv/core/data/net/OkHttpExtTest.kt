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

    @Test
    fun requestBackoffDoesNotBlockPlaybackInfoOnPeripheralReadOr429Backoff() = runBlocking {
        var now = 100_000L
        var hits = 0
        var mode = "503"
        val client = OkHttpClient.Builder()
            .addInterceptor(RequestBackoff(clockMs = { now }))
            .addInterceptor { chain ->
                hits++
                val req = chain.request()
                val path = req.url.encodedPath
                if (mode == "io" && !path.endsWith("/PlaybackInfo")) {
                    throw IOException("transient poster io error")
                }
                val (code, retryAfter) = when {
                    path.endsWith("/PlaybackInfo") && mode == "pb429" -> 429 to "30"
                    path.endsWith("/PlaybackInfo") -> 200 to null
                    mode == "503" -> 503 to null
                    mode == "429" -> 429 to "120"
                    else -> 200 to null
                }
                val builder = Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("mock")
                    .body(object : ResponseBody() {
                        override fun contentType() = null
                        override fun contentLength() = 0L
                        override fun source() = Buffer()
                    })
                if (retryAfter != null) builder.header("Retry-After", retryAfter)
                builder.build()
            }
            .build()

        // 1. 外围 GET 503 与 IOException 触发 read:$origin 冷却后，POST PlaybackInfo 不应被阻断。
        val posterReq = Request.Builder().url("https://emby.test/emby/Items/1/Images/Primary").build()
        assertEquals(503, client.execute(posterReq) { it.code })
        assertTrue("外围读请求应进入 read 冷却", runCatching { client.execute(posterReq) { it.code } }.isFailure)

        val taggedPbReq = Request.Builder()
            .url("https://emby.test/emby/Items/m1/PlaybackInfo")
            .tag(PlaybackSetupRequest::class.java, PlaybackSetupRequest)
            .post(ByteArray(0).toRequestBody())
            .build()
        assertEquals(200, client.execute(taggedPbReq) { it.code })

        // 2. 外围 GET 429 触发 origin 120s 冷却后，外围请求被拦，但 PlaybackInfo（含未打标路径匹配）仍放行。
        now += 5_000L
        mode = "429"
        assertEquals(429, client.execute(posterReq) { it.code })
        assertTrue("外围请求应受 429 origin 冷却", runCatching { client.execute(posterReq) { it.code } }.isFailure)

        val untaggedPbReq = Request.Builder()
            .url("https://emby.test/Items/m1/PlaybackInfo")
            .post(ByteArray(0).toRequestBody())
            .build()
        assertEquals(200, client.execute(untaggedPbReq) { it.code })
        assertEquals(200, client.execute(taggedPbReq) { it.code })

        // 3. 外围 IOException 冷却也不得阻塞 PlaybackInfo。
        now += 130_000L
        mode = "io"
        assertTrue(runCatching { client.execute(posterReq) { it.code } }.isFailure)
        assertEquals(200, client.execute(taggedPbReq) { it.code })

        // 4. PlaybackInfo 自身收到 429 时才遵守其 Retry-After 冷却，冷却结束后自动恢复。
        mode = "pb429"
        assertEquals(429, client.execute(taggedPbReq) { it.code })
        val hitsBeforeCooldown = hits
        val backoffFailure = runCatching { client.execute(taggedPbReq) { it.code } }.exceptionOrNull()
        assertTrue("本地熔断应抛出 RequestBackoffException", backoffFailure is RequestBackoffException)
        assertEquals("自身 429 冷却期内不应重复打到服务端", hitsBeforeCooldown, hits)
        now += 30_000L
        mode = "ok"
        assertEquals(200, client.execute(taggedPbReq) { it.code })
    }

    @Test
    fun requestBackoffExemptsPlaybackSetupGetsAndIsolatesBackgroundPlaybackLookup() = runBlocking {
        var now = 200_000L
        var mode = "429"
        val client = OkHttpClient.Builder()
            .addInterceptor(RequestBackoff(clockMs = { now }))
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val (code, retryAfter) = when {
                    path.endsWith("/Images/Primary") && mode == "503" -> 503 to null
                    path.endsWith("/Images/Primary") && mode == "429" -> 429 to "120"
                    path.endsWith("/PlaybackInfo") && req.tag(BackgroundPlaybackLookupRequest::class.java) != null && mode == "bg429" -> 429 to "60"
                    else -> 200 to null
                }
                val builder = Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("mock")
                    .body(object : ResponseBody() {
                        override fun contentType() = null
                        override fun contentLength() = 0L
                        override fun source() = Buffer()
                    })
                if (retryAfter != null) builder.header("Retry-After", retryAfter)
                builder.build()
            }
            .build()

        // 1. 外围海报 429 后，带 PlaybackSetupRequest 标记的起播前 GET（季/集/详情）不受外围退避阻断，
        //    而后台预告片探测（BackgroundPlaybackLookupRequest）仍应遵守外围 429。
        val posterReq = Request.Builder().url("https://srv.test/emby/Items/p1/Images/Primary").build()
        assertEquals(429, client.execute(posterReq) { it.code })

        val setupSeasonsReq = Request.Builder()
            .url("https://srv.test/emby/Shows/s1/Seasons")
            .tag(PlaybackSetupRequest::class.java, PlaybackSetupRequest)
            .build()
        assertEquals(200, client.execute(setupSeasonsReq) { it.code })

        val bgTrailerPbReq = Request.Builder()
            .url("https://srv.test/emby/Items/tr1/PlaybackInfo")
            .tag(BackgroundPlaybackLookupRequest::class.java, BackgroundPlaybackLookupRequest)
            .post(ByteArray(0).toRequestBody())
            .build()
        val bgBlocked = runCatching { client.execute(bgTrailerPbReq) { it.code } }.exceptionOrNull()
        assertTrue("后台预告片 PlaybackInfo 应受外围 429 退避", bgBlocked is RequestBackoffException)

        // 2. 外围 429 冷却结束后，后台预告片 PlaybackInfo 自身收到 429 也不应污染真实起播 PlaybackInfo 冷却槽。
        now += 130_000L
        mode = "bg429"
        assertEquals(429, client.execute(bgTrailerPbReq) { it.code })
        val realPbReq = Request.Builder()
            .url("https://srv.test/emby/Items/m1/PlaybackInfo")
            .tag(PlaybackSetupRequest::class.java, PlaybackSetupRequest)
            .post(ByteArray(0).toRequestBody())
            .build()
        assertEquals(200, client.execute(realPbReq) { it.code })

        // 3. 外围 GET 503 后，起播前 GET 详情同样免受 read:$origin 冷却阻塞。
        now += 70_000L
        mode = "503"
        assertEquals(503, client.execute(posterReq) { it.code })
        assertEquals(200, client.execute(setupSeasonsReq) { it.code })
    }

    @Test
    fun requestBackoffIsolatesImageRequestsFromApiReadAnd429Backoff() = runBlocking {
        var now = 300_000L
        var mode = "img_io"
        val client = OkHttpClient.Builder()
            .addInterceptor(RequestBackoff(clockMs = { now }))
            .addInterceptor { chain ->
                val req = chain.request()
                val isImg = req.tag(ImageRequest::class.java) != null
                if (isImg && mode == "img_io") throw IOException("poster read timeout")
                val (code, retryAfter) = when {
                    isImg && mode == "img_503" -> 503 to null
                    isImg && mode == "img_429" -> 429 to "60"
                    !isImg && req.tag(PlaybackSetupRequest::class.java) == null && mode == "api_429" -> 429 to "45"
                    else -> 200 to null
                }
                val builder = Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("mock")
                    .body(object : ResponseBody() {
                        override fun contentType() = null
                        override fun contentLength() = 0L
                        override fun source() = Buffer()
                    })
                if (retryAfter != null) builder.header("Retry-After", retryAfter)
                builder.build()
            }
            .build()

        val imgReq = Request.Builder()
            .url("https://emby.test/emby/Items/1/Images/Primary")
            .tag(ImageRequest::class.java, ImageRequest)
            .build()
        val apiDetailReq = Request.Builder()
            .url("https://emby.test/emby/Users/u1/Items/1?Fields=MediaSources")
            .build()

        // 1. 图片 IOException 只冷却 image:$origin，绝不阻断普通 API 详情请求。
        assertTrue(runCatching { client.execute(imgReq) { it.code } }.isFailure)
        assertTrue("同源图片应进入 image 退避", runCatching { client.execute(imgReq) { it.code } }.exceptionOrNull() is RequestBackoffException)
        assertEquals("前景 API 不应被图片 IO 退避误伤", 200, client.execute(apiDetailReq) { it.code })

        // 2. 图片 503 同样只冷却 image:$origin，API 正常放行。
        now += 5_000L
        mode = "img_503"
        assertEquals(503, client.execute(imgReq) { it.code })
        assertTrue(runCatching { client.execute(imgReq) { it.code } }.exceptionOrNull() is RequestBackoffException)
        assertEquals(200, client.execute(apiDetailReq) { it.code })

        // 3. 图片 429 只冷却 image429:$origin，不污染 API origin 限流槽。
        now += 5_000L
        mode = "img_429"
        assertEquals(429, client.execute(imgReq) { it.code })
        assertTrue(runCatching { client.execute(imgReq) { it.code } }.exceptionOrNull() is RequestBackoffException)
        assertEquals(200, client.execute(apiDetailReq) { it.code })

        // 4. 真实 API 429 时，API 与图片均退避，但带 PlaybackSetupRequest 标记的详情仍放行。
        now += 70_000L
        mode = "api_429"
        assertEquals(429, client.execute(apiDetailReq) { it.code })
        assertTrue(runCatching { client.execute(apiDetailReq) { it.code } }.exceptionOrNull() is RequestBackoffException)
        assertTrue(runCatching { client.execute(imgReq) { it.code } }.exceptionOrNull() is RequestBackoffException)
        val fgDetailReq = Request.Builder()
            .url("https://emby.test/emby/Users/u1/Items/1?Fields=MediaSources")
            .tag(PlaybackSetupRequest::class.java, PlaybackSetupRequest)
            .build()
        assertEquals(200, client.execute(fgDetailReq) { it.code })
    }
}
