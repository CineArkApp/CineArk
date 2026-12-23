package app.cineark.tv.core.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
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

class OkHttpExtTest {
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
}
