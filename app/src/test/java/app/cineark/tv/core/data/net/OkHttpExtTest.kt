package app.cineark.tv.core.data.net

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
}
