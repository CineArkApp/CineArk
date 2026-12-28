package app.cineark.tv.feature.server.discovery

import android.util.Log
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException

/**
 * 局域网服务器发现服务。
 * - Jellyfin：UDP 广播 "Who is JellyfinServer?" 到 7359，在 3 秒窗口内持续接收多台服务器回包（最多 16 包）。
 * - Emby：SSDP（UDP 1900）M-SEARCH，在 3 秒窗口内持续接收回包并匹配 Emby 头（最多 16 包）。
 * - `start()` 幂等可重入（先取消旧探测任务），`stop()` 立即取消并关闭活跃 socket。
 */
class LanServerDiscovery internal constructor(
    private val probeWindowMs: Long,
    private val maxPacketsPerProtocol: Int,
    private val jellyfinTarget: Pair<String, Int>,
    private val embyTarget: Pair<String, Int>,
    private val dispatcher: CoroutineDispatcher,
) {
    constructor() : this(
        probeWindowMs = DEFAULT_PROBE_WINDOW_MS,
        maxPacketsPerProtocol = DEFAULT_MAX_PACKETS_PER_PROTOCOL,
        jellyfinTarget = JELLYFIN_BROADCAST_HOST to JELLYFIN_PORT,
        embyTarget = EMBY_SSDP_HOST to EMBY_SSDP_PORT,
        dispatcher = Dispatchers.IO,
    )

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var probeJobs: List<Job> = emptyList()
    private val activeSockets = mutableSetOf<DatagramSocket>()
    private val _found = MutableStateFlow<List<MediaServer>>(emptyList())
    val found: StateFlow<List<MediaServer>> = _found

    fun start() {
        synchronized(lock) {
            cancelProbesLocked()
            probeJobs = listOf(
                scope.launch { jellyfinProbe() },
                scope.launch { embySsdpProbe() },
            )
        }
    }

    fun stop() {
        synchronized(lock) {
            cancelProbesLocked()
        }
    }

    internal fun activeProbeJobs(): List<Job> = synchronized(lock) { probeJobs }

    private fun cancelProbesLocked() {
        probeJobs.forEach { it.cancel() }
        probeJobs = emptyList()
        val socketsToClose = activeSockets.toList()
        activeSockets.clear()
        socketsToClose.forEach { runCatching { it.close() } }
    }

    private suspend fun jellyfinProbe() = runUdpProbe(
        label = "jellyfin",
        targetHost = jellyfinTarget.first,
        targetPort = jellyfinTarget.second,
        payload = JELLYFIN_DISCOVERY_MSG,
        bufferSize = 1024,
        enableBroadcast = true,
        parse = ::parseJellyfinDiscovery,
    )

    private suspend fun embySsdpProbe() = runUdpProbe(
        label = "emby ssdp",
        targetHost = embyTarget.first,
        targetPort = embyTarget.second,
        payload = EMBY_SSDP_MSG,
        bufferSize = 2048,
        enableBroadcast = false,
        parse = ::parseEmbySsdp,
    )

    private suspend fun runUdpProbe(
        label: String,
        targetHost: String,
        targetPort: Int,
        payload: ByteArray,
        bufferSize: Int,
        enableBroadcast: Boolean,
        parse: (String, String?) -> MediaServer?,
    ) {
        withContext(dispatcher) {
            val job = currentCoroutineContext()[Job]
            try {
                DatagramSocket().use { sock ->
                    val registered = synchronized(lock) {
                        if (job == null || !job.isActive) {
                            false
                        } else {
                            activeSockets.add(sock)
                            true
                        }
                    }
                    if (!registered) return@use
                    try {
                        if (!currentCoroutineContext().isActive) return@use
                        if (enableBroadcast) sock.broadcast = true
                        val targetAddr = InetAddress.getByName(targetHost)
                        sock.send(DatagramPacket(payload, payload.size, targetAddr, targetPort))

                        val deadlineMs = System.nanoTime() / 1_000_000L + probeWindowMs
                        val buf = ByteArray(bufferSize)
                        var packets = 0
                        while (currentCoroutineContext().isActive && packets < maxPacketsPerProtocol) {
                            val remainingMs = (deadlineMs - System.nanoTime() / 1_000_000L).toInt()
                            if (remainingMs <= 0) break
                            sock.soTimeout = remainingMs
                            val reply = DatagramPacket(buf, buf.size)
                            try {
                                sock.receive(reply)
                            } catch (_: SocketTimeoutException) {
                                break
                            } catch (e: SocketException) {
                                if (!currentCoroutineContext().isActive || sock.isClosed) break
                                throw e
                            }
                            packets++
                            val text = String(reply.data, 0, reply.length, Charsets.UTF_8)
                            parse(text, reply.address?.hostAddress)?.let(::add)
                        }
                    } finally {
                        synchronized(lock) { activeSockets.remove(sock) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.d(TAG, "$label probe: ${t.message}")
            }
        }
    }

    internal fun parseJellyfinDiscovery(text: String, ip: String?): MediaServer? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) {
            val obj = runCatching { Json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
            if (obj != null) {
                val name = (obj["Name"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                val id = (obj["Id"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                val rawAddr = (obj["Address"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    ?: ip?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return null
                val baseUrl = if (rawAddr.startsWith("http://", ignoreCase = true) || rawAddr.startsWith("https://", ignoreCase = true)) {
                    rawAddr.trimEnd('/')
                } else {
                    "http://$rawAddr:$JELLYFIN_HTTP_PORT"
                }
                return MediaServer(id, name, baseUrl, ServerType.JELLYFIN)
            }
        }
        // 形如 Jellyfin-Server-Name=...;Id=...;Address=...
        val name = JELLYFIN_NAME_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val id = JELLYFIN_ID_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val addr = JELLYFIN_ADDR_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
            ?: ip?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val port = JELLYFIN_PORT_REGEX.find(trimmed)?.groupValues?.get(1) ?: JELLYFIN_HTTP_PORT.toString()
        val baseUrl = if (addr.startsWith("http://", ignoreCase = true) || addr.startsWith("https://", ignoreCase = true)) {
            addr.trimEnd('/')
        } else {
            "http://$addr:$port"
        }
        return MediaServer(id, name, baseUrl, ServerType.JELLYFIN)
    }

    internal fun parseEmbySsdp(text: String, ip: String?): MediaServer? {
        if (!text.contains("Emby", ignoreCase = true)) return null
        val loc = EMBY_LOCATION_REGEX.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val usn = EMBY_USN_REGEX.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
            ?: ip?.trim()?.takeIf { it.isNotEmpty() }
            ?: "emby"
        return MediaServer(usn, "Emby", loc.substringBeforeLast("/", loc), ServerType.EMBY)
    }

    internal fun add(s: MediaServer) {
        _found.update { current -> current.filterNot { it.id == s.id } + s }
    }

    companion object {
        private const val TAG = "CineArk.Discovery"
        private const val DEFAULT_PROBE_WINDOW_MS = 3_000L
        private const val DEFAULT_MAX_PACKETS_PER_PROTOCOL = 16
        private const val JELLYFIN_BROADCAST_HOST = "255.255.255.255"
        private const val JELLYFIN_PORT = 7359
        private const val JELLYFIN_HTTP_PORT = 8096
        private const val EMBY_SSDP_HOST = "239.255.255.250"
        private const val EMBY_SSDP_PORT = 1900

        private val JELLYFIN_DISCOVERY_MSG = "Who is JellyfinServer?".toByteArray(Charsets.UTF_8)
        private val EMBY_SSDP_MSG = (
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "ST: urn:schemas-upnp-org:device:MediaServer:1\r\n\r\n"
            ).toByteArray(Charsets.UTF_8)

        private val JELLYFIN_NAME_REGEX = Regex("""Name=([^;]+)""")
        private val JELLYFIN_ID_REGEX = Regex("""Id=([^;]+)""")
        private val JELLYFIN_ADDR_REGEX = Regex("""Address=([^;,]+)""")
        private val JELLYFIN_PORT_REGEX = Regex("""Port=(\d+)""")
        private val EMBY_LOCATION_REGEX = Regex("""LOCATION:\s*(\S+)""", RegexOption.IGNORE_CASE)
        private val EMBY_USN_REGEX = Regex("""USN:\s*uuid:([^\r\n-]+)""", RegexOption.IGNORE_CASE)
    }
}
