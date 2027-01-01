package app.cineark.tv.core.data.net

import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.util.concurrent.TimeUnit

class MediaNetworkPolicyTest {
    @Test fun onlyDirectLocalPeersMayUseHttp() {
        for (ip in listOf(
            "127.0.0.1", "10.0.0.1", "172.16.0.1", "172.31.255.254", "192.168.1.8",
            "100.64.0.1", "100.127.255.254",
            "169.254.1.2", "::1", "fe80::2", "fc00::1", "fd12::2",
        )) {
            val address = InetAddress.getByName(ip)
            assertTrue(ip, MediaNetworkPolicy.allowsHttp(address, Proxy.Type.DIRECT))
            assertFalse(ip, MediaNetworkPolicy.allowsHttp(address, Proxy.Type.HTTP))
            assertFalse(ip, MediaNetworkPolicy.allowsHttp(address, Proxy.Type.SOCKS))
        }
        for (ip in listOf(
            "0.0.0.0", "100.63.255.254", "100.128.0.1", "172.15.1.1", "172.32.1.1", "192.169.1.2", "203.0.113.2",
            "::", "2001:db8::1", "ff02::1", "::ffff:203.0.113.2",
        )) {
            assertFalse(ip, MediaNetworkPolicy.allowsHttp(InetAddress.getByName(ip), Proxy.Type.DIRECT))
        }
        assertFalse(MediaNetworkPolicy.allowsHttp(null, Proxy.Type.DIRECT))
        assertTrue(MediaNetworkPolicy.isLocalOrMeshHost("100.100.10.5"))
        assertTrue(MediaNetworkPolicy.isLocalOrMeshHost("nas.tailnet.ts.net"))
        assertFalse(MediaNetworkPolicy.isLocalOrMeshHost("emby.example.com"))
    }

    @Test fun localServerAndLocalRedirectWorkWithInheritedClient() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/library"))
            server.enqueue(MockResponse().setBody("ok"))
            val parent = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).restrictCleartextToLan().build()
            val client = parent.newBuilder().restrictCleartextToLan().build()
            assertEquals(1, client.networkInterceptors.count { it === MediaNetworkPolicy })
            val request = Request.Builder().url(server.url("/start")).build()
            client.newCall(request).execute().use { assertEquals("ok", it.body?.string()) }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun evenALocalProxyCannotReceivePlaintextRequests() {
        MockWebServer().use { proxy ->
            proxy.enqueue(MockResponse())
            val target = InetSocketAddress(proxy.hostName, proxy.port)
            val client = OkHttpClient.Builder().proxy(Proxy(Proxy.Type.HTTP, target))
                .restrictCleartextToLan().build()
            val req = Request.Builder().url("http://example.invalid/test").build()
            assertThrows(ProtocolException::class.java) { client.newCall(req).execute().close() }
            assertEquals(0, proxy.requestCount)
        }
    }

    @Test fun strictHttpsDomainsRejectCleartextEvenWhenTagged() {
        MockWebServer().use { proxy ->
            val target = InetSocketAddress(proxy.hostName, proxy.port)
            val client = OkHttpClient.Builder().proxy(Proxy(Proxy.Type.HTTP, target))
                .restrictCleartextToLan().build()
            for (url in listOf(
                "http://api.themoviedb.org/3/movie/550",
                "http://github.com/cineark/releases",
                "http://api.dandanplay.net/api/v2/comment",
            )) {
                val serverTagged = Request.Builder().url(url).allowServerCleartextIf(true).build()
                assertThrows(ProtocolException::class.java) { client.newCall(serverTagged).execute().close() }
                val streamTagged = Request.Builder().url(url).allowStreamingCleartext(true).build()
                assertThrows(ProtocolException::class.java) { client.newCall(streamTagged).execute().close() }
            }
            assertEquals(0, proxy.requestCount)
        }
    }

    @Test fun crossOriginRedirectStripsEmbyCredentialsAndLeakedApiKey() {
        MockWebServer().use { origin ->
            MockWebServer().use { target ->
                origin.enqueue(
                    MockResponse()
                        .setResponseCode(302)
                        .setHeader("Location", target.url("/cdn/poster.jpg?api_key=emby-secret-tok&v=1").toString()),
                )
                target.enqueue(MockResponse().setBody("img-ok"))

                val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).restrictCleartextToLan().build()
                val req = Request.Builder()
                    .url(origin.url("/emby/Items/1/Images/Primary?api_key=emby-secret-tok"))
                    .tag(ImageRequest::class.java, ImageRequest)
                    .header("X-Emby-Token", "emby-secret-tok")
                    .header("X-Emby-Authorization", """MediaBrowser Client="CineArk", Token="emby-secret-tok"""")
                    .header("Cookie", "sid=secret")
                    .build()

                client.newCall(req).execute().use { resp ->
                    assertEquals("img-ok", resp.body?.string())
                }
                val redirected = target.takeRequest()
                assertNull(redirected.getHeader("X-Emby-Token"))
                assertNull(redirected.getHeader("X-Emby-Authorization"))
                assertNull(redirected.getHeader("Cookie"))
                assertFalse(redirected.path.orEmpty().contains("emby-secret-tok"))
                assertTrue(redirected.path.orEmpty().contains("v=1"))
            }
        }
    }

    @Test fun httpsToHttpDowngradeBlockedForApiEvenWhenTaggedButAllowedForStreamingExceptStrictHosts() {
        val dummyClient = OkHttpClient()
        fun runRedirectCheck(initialReq: Request, location: String): Response {
            val dummyCall: Call = dummyClient.newCall(initialReq)
            val chain = object : Interceptor.Chain {
                override fun request(): Request = initialReq
                override fun proceed(request: Request): Response =
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", location)
                        .body("".toResponseBody(null))
                        .build()
                override fun connection(): Connection? = null
                override fun call(): Call = dummyCall
                override fun connectTimeoutMillis(): Int = 5_000
                override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
                override fun readTimeoutMillis(): Int = 5_000
                override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
                override fun writeTimeoutMillis(): Int = 5_000
                override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            }
            return MediaNetworkPolicy.intercept(chain)
        }

        MediaNetworkPolicy.updateAllowedCleartextOrigins(listOf("http://line2.example.com:8096"))
        try {
            val apiReq = Request.Builder()
                .url("https://emby.example.com/emby/Items")
                .allowServerCleartextIf(true)
                .build()
            assertThrows(ProtocolException::class.java) {
                runRedirectCheck(apiReq, "http://line2.example.com:8096/emby/Items").close()
            }

            val streamReq = Request.Builder()
                .url("https://emby.example.com/emby/Videos/1/stream.mkv")
                .allowStreamingCleartext(true)
                .build()
            runRedirectCheck(streamReq, "http://pan-cdn.example.net:8088/d/movie.mkv").use { resp ->
                assertEquals(302, resp.code)
            }

            assertThrows(ProtocolException::class.java) {
                runRedirectCheck(streamReq, "http://github.com/cineark/evil.apk").close()
            }
        } finally {
            MediaNetworkPolicy.updateAllowedCleartextOrigins(emptySet())
        }
    }
}
