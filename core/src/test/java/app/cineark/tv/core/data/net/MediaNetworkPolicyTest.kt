package app.cineark.tv.core.data.net

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy

class MediaNetworkPolicyTest {
    @Test fun onlyDirectLocalPeersMayUseHttp() {
        for (ip in listOf("127.0.0.1", "10.0.0.1", "172.16.0.1", "172.31.255.254", "192.168.1.8",
            "169.254.1.2", "::1", "fe80::2", "fc00::1", "fd12::2")) {
            val address = InetAddress.getByName(ip)
            assertTrue(ip, MediaNetworkPolicy.allowsHttp(address, Proxy.Type.DIRECT))
            assertFalse(MediaNetworkPolicy.allowsHttp(address, Proxy.Type.HTTP))
            assertFalse(MediaNetworkPolicy.allowsHttp(address, Proxy.Type.SOCKS))
        }
        for (ip in listOf("0.0.0.0", "172.15.1.1", "172.32.1.1", "192.169.1.2", "203.0.113.2",
            "::", "2001:db8::1", "ff02::1", "::ffff:203.0.113.2")) {
            assertFalse(ip, MediaNetworkPolicy.allowsHttp(InetAddress.getByName(ip), Proxy.Type.DIRECT))
        }
        assertFalse(MediaNetworkPolicy.allowsHttp(null, Proxy.Type.DIRECT))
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
}
