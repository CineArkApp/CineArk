package app.cineark.tv.feature.server.discovery

import android.util.Log
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.core.auth.store.db.ServerType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * 局域网服务器发现（重写）。
 * - Jellyfin：UDP 广播 "Who is JellyfinServer?" 到 7359，回包含 Name/Address/Id。
 * - Emby：SSDP（UDP 1900）M-SEARCH，匹配 Emby 的 Server/Device 头。
 */
class LanServerDiscovery {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _found = MutableStateFlow<List<MediaServer>>(emptyList())
    val found: StateFlow<List<MediaServer>> = _found

    fun start() {
        scope.launch { jellyfinProbe() }
        scope.launch { embySsdpProbe() }
    }

    private suspend fun jellyfinProbe() = withContext(Dispatchers.IO) {
        runCatching {
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.soTimeout = 3000
                val msg = "Who is JellyfinServer?".toByteArray()
                DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), 7359)
                    .also { sock.send(it) }
                val buf = ByteArray(1024)
                val reply = DatagramPacket(buf, buf.size)
                sock.receive(reply)
                val text = String(reply.data, 0, reply.length)
                parseJellyfinDiscovery(text, reply.address.hostAddress)?.let { add(it) }
            }
        }.onFailure { Log.d(TAG, "jellyfin probe: ${it.message}") }
    }

    private suspend fun embySsdpProbe() = withContext(Dispatchers.IO) {
        runCatching {
            DatagramSocket().use { sock ->
                sock.soTimeout = 3000
                val m = ("M-SEARCH * HTTP/1.1\r\n" +
                    "HOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\n" +
                    "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n").toByteArray()
                DatagramPacket(m, m.size, InetAddress.getByName("239.255.255.250"), 1900)
                    .also { sock.send(it) }
                val buf = ByteArray(2048)
                val reply = DatagramPacket(buf, buf.size)
                sock.receive(reply)
                parseEmbySsdp(String(reply.data, 0, reply.length), reply.address.hostAddress)?.let { add(it) }
            }
        }.onFailure { Log.d(TAG, "emby ssdp: ${it.message}") }
    }

    private fun parseJellyfinDiscovery(text: String, ip: String?): MediaServer? {
        // 形如 Jellyfin-Server-Name=...;Id=...;Address=...
        val name = Regex("""Name=([^;]+)""").find(text)?.groupValues?.get(1) ?: return null
        val id = Regex("""Id=([^;]+)""").find(text)?.groupValues?.get(1) ?: return null
        val addr = Regex("""Address=([^;,]+)""").find(text)?.groupValues?.get(1) ?: ip ?: return null
        val port = Regex("""Port=(\d+)""").find(text)?.groupValues?.get(1) ?: "8096"
        return MediaServer(id, name, "http://$addr:$port", ServerType.JELLYFIN)
    }

    private fun parseEmbySsdp(text: String, ip: String?): MediaServer? {
        if (!text.contains("Emby", ignoreCase = true)) return null
        val loc = Regex("""LOCATION:\s*(\S+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1) ?: return null
        val usn = Regex("""USN:\s*uuid:([^\r\n-]+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1) ?: ip ?: "emby"
        return MediaServer(usn, "Emby", loc.substringBeforeLast("/", loc), ServerType.EMBY)
    }

    private fun add(s: MediaServer) {
        _found.update { current -> current.filterNot { it.id == s.id } + s }
    }

    companion object { private const val TAG = "CineArk.Discovery" }
}