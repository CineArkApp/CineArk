package app.cineark.tv.feature.server

import app.cineark.tv.feature.account.QrLoginServer
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class QrLoginPasswordTest {
    @Test
    fun qrLoginServerPreservesLeadingAndTrailingSpacesInPassword() {
        val server = QrLoginServer(callbackDispatcher = Dispatchers.Unconfined)
        try {
            val latch = CountDownLatch(1)
            var captured: QrLoginServer.QrLoginResult? = null
            val qrUrl = server.start { res ->
                captured = res
                latch.countDown()
            }
            val token = qrUrl.substringAfterLast('/')
            val rawPassword = "  my secret pass  "
            val payload = listOf(
                "url=" + URLEncoder.encode("emby.example.com", "UTF-8"),
                "name=" + URLEncoder.encode("影库", "UTF-8"),
                "user=" + URLEncoder.encode(" alice ", "UTF-8"),
                "pass=" + URLEncoder.encode(rawPassword, "UTF-8"),
            ).joinToString("&")
            val conn = (URL("http://127.0.0.1:${server.port}/submit/$token").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            assertEquals(200, conn.responseCode)
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            assertEquals("alice", captured?.username)
            assertEquals(rawPassword, captured?.password)
        } finally {
            server.shutdown()
        }
    }
}
