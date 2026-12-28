package app.cineark.tv.feature.server.discovery

import app.cineark.tv.core.auth.store.db.ServerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class LanServerDiscoveryTest {

    @Test
    fun parseJellyfinDiscoverySupportsLegacyAndJsonPayloads() {
        val discovery = LanServerDiscovery()

        val legacy = discovery.parseJellyfinDiscovery(
            "Jellyfin-Server-Name=客厅媒体;Id=jf-1;Address=192.168.1.10;Port=8096",
            "192.168.1.10",
        )
        assertEquals("jf-1", legacy?.id)
        assertEquals("客厅媒体", legacy?.name)
        assertEquals("http://192.168.1.10:8096", legacy?.baseUrl)
        assertEquals(ServerType.JELLYFIN, legacy?.type)

        val ipFallback = discovery.parseJellyfinDiscovery("Name=NAS;Id=jf-2", "192.168.1.20")
        assertEquals("http://192.168.1.20:8096", ipFallback?.baseUrl)

        val jsonPayload = discovery.parseJellyfinDiscovery(
            """{"Id":"jf-3","Name":"Studio","Address":"http://192.168.1.30:8096/"}""",
            "192.168.1.30",
        )
        assertEquals("jf-3", jsonPayload?.id)
        assertEquals("Studio", jsonPayload?.name)
        assertEquals("http://192.168.1.30:8096", jsonPayload?.baseUrl)

        assertNull(discovery.parseJellyfinDiscovery("invalid payload", "192.168.1.10"))
    }

    @Test
    fun parseEmbySsdpMatchesEmbyOnlyAndFallsBackToSenderIp() {
        val discovery = LanServerDiscovery()

        val valid = """
            HTTP/1.1 200 OK
            SERVER: Linux/5.15 UPnP/1.0 Emby/4.8
            LOCATION: http://192.168.1.50:8096/dlna/description.xml
            USN: uuid:emby1234-abcd-5678::urn:schemas-upnp-org:device:MediaServer:1
        """.trimIndent()
        val parsed = discovery.parseEmbySsdp(valid, "192.168.1.50")
        assertEquals("emby1234", parsed?.id)
        assertEquals("Emby", parsed?.name)
        assertEquals("http://192.168.1.50:8096/dlna", parsed?.baseUrl)
        assertEquals(ServerType.EMBY, parsed?.type)

        val noUsn = """
            HTTP/1.1 200 OK
            SERVER: Emby Server
            LOCATION: http://192.168.1.51:8096/description.xml
        """.trimIndent()
        assertEquals("192.168.1.51", discovery.parseEmbySsdp(noUsn, "192.168.1.51")?.id)

        val nonEmby = """
            HTTP/1.1 200 OK
            SERVER: GenericRouter/1.0
            LOCATION: http://192.168.1.1:1900/rootDesc.xml
        """.trimIndent()
        assertNull(discovery.parseEmbySsdp(nonEmby, "192.168.1.1"))
    }

    @Test
    fun discoversMultipleServersInSingleProbeAndDeduplicatesById() = runBlocking {
        val loopback = InetAddress.getLoopbackAddress()
        val responder = DatagramSocket(0, loopback)
        val silentSink = DatagramSocket(0, loopback)
        val responderReady = CountDownLatch(1)
        val responderThread = thread(isDaemon = true, name = "test-jf-udp") {
            responderReady.countDown()
            try {
                responder.soTimeout = 3_000
                val buf = ByteArray(512)
                val req = DatagramPacket(buf, buf.size)
                responder.receive(req)
                val replies = listOf(
                    "Jellyfin-Server-Name=HomeOld;Id=jf-1;Address=192.168.1.10;Port=8096",
                    """{"Id":"jf-2","Name":"OfficeJF","Address":"http://192.168.1.20:8096"}""",
                    "Jellyfin-Server-Name=HomeUpdated;Id=jf-1;Address=192.168.1.10;Port=8096",
                )
                for (r in replies) {
                    val bytes = r.toByteArray(Charsets.UTF_8)
                    responder.send(DatagramPacket(bytes, bytes.size, req.address, req.port))
                }
            } catch (_: Exception) {
            }
        }

        val discovery = LanServerDiscovery(
            probeWindowMs = 800L,
            maxPacketsPerProtocol = 16,
            jellyfinTarget = "127.0.0.1" to responder.localPort,
            embyTarget = "127.0.0.1" to silentSink.localPort,
            dispatcher = Dispatchers.IO,
        )
        try {
            assertTrue(responderReady.await(2, TimeUnit.SECONDS))
            discovery.start()
            val list = withTimeout(2_500L) {
                discovery.found.first { found ->
                    found.size == 2 &&
                        found.any { it.id == "jf-1" && it.name == "HomeUpdated" } &&
                        found.any { it.id == "jf-2" && it.name == "OfficeJF" }
                }
            }
            assertEquals(2, list.size)
            assertEquals("http://192.168.1.10:8096", list.first { it.id == "jf-1" }.baseUrl)
            assertEquals("http://192.168.1.20:8096", list.first { it.id == "jf-2" }.baseUrl)
        } finally {
            discovery.stop()
            responder.close()
            silentSink.close()
            responderThread.join(1_000)
        }
    }

    @Test
    fun startCancelsPreviousProbesAndStopUnblocksSocketsPromptly() = runBlocking {
        val loopback = InetAddress.getLoopbackAddress()
        val silentA = DatagramSocket(0, loopback)
        val silentB = DatagramSocket(0, loopback)
        val discovery = LanServerDiscovery(
            probeWindowMs = 10_000L,
            maxPacketsPerProtocol = 16,
            jellyfinTarget = "127.0.0.1" to silentA.localPort,
            embyTarget = "127.0.0.1" to silentB.localPort,
            dispatcher = Dispatchers.IO,
        )
        try {
            discovery.start()
            val firstBatch = discovery.activeProbeJobs()
            assertEquals(2, firstBatch.size)

            // 再次 start() 必须取消上一批探测任务，确保幂等不叠加
            discovery.start()
            val secondBatch = discovery.activeProbeJobs()
            assertEquals(2, secondBatch.size)
            withTimeout(2_000L) {
                firstBatch.forEach { it.join() }
            }
            assertTrue(firstBatch.all { it.isCancelled })

            // stop() 立即关闭活跃 socket 并结束阻塞 receive，无需等待 10s 超时窗口
            discovery.stop()
            assertTrue(discovery.activeProbeJobs().isEmpty())
            withTimeout(2_000L) {
                secondBatch.forEach { it.join() }
            }
            assertTrue(secondBatch.all { it.isCancelled })

            // 显式等待第 3 批发出探测包并进入 10s 阻塞 receive，再验证 stop() 跨平台立刻解除阻塞
            val drainBuf = ByteArray(2048)
            for (sink in listOf(silentA, silentB)) {
                sink.soTimeout = 20
                while (true) {
                    try {
                        sink.receive(DatagramPacket(drainBuf, drainBuf.size))
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                }
                sink.soTimeout = 2_000
            }
            discovery.start()
            val thirdBatch = discovery.activeProbeJobs()
            assertEquals(2, thirdBatch.size)
            silentA.receive(DatagramPacket(drainBuf, drainBuf.size))
            silentB.receive(DatagramPacket(drainBuf, drainBuf.size))

            discovery.stop()
            assertTrue(discovery.activeProbeJobs().isEmpty())
            withTimeout(2_000L) {
                thirdBatch.forEach { it.join() }
            }
            assertTrue(thirdBatch.all { it.isCancelled })
        } finally {
            discovery.stop()
            silentA.close()
            silentB.close()
        }
    }
}
