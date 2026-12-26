package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.net.RequestBackoff
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.MediaBrowserApiClient.Companion.applyMediaBrowserHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal data class RouteHealth(
    val url: String,
    val lastLatencyMs: Long? = null,
    val consecutiveFailures: Int = 0,
    val disabledUntilMs: Long = 0L,
)

internal data class RouteProbeResult(
    val url: String,
    val reachable: Boolean,
    val latencyMs: Long? = null,
    val physicalServerId: String? = null,
    val serverType: ServerType? = null,
    val identityMismatch: Boolean = false,
    val errorMessage: String? = null,
)

/** 判定 URL 是否指向局域网或本地地址（自动容灾优先尝试内网路线）。 */
internal fun isLanOrLocalUrl(rawUrl: String): Boolean {
    val host = rawUrl.trim().toHttpUrlOrNull()?.host?.lowercase() ?: return false
    if (host == "localhost" || host == "::1" || host == "127.0.0.1" || host.startsWith("127.")) return true
    if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal")) return true
    val parts = host.split('.')
    if (parts.size == 4) {
        val octets = parts.mapNotNull { it.toIntOrNull() }
        if (octets.size == 4 && octets.all { it in 0..255 }) {
            if (octets[0] == 10) return true
            if (octets[0] == 192 && octets[1] == 168) return true
            if (octets[0] == 172 && octets[1] in 16..31) return true
        }
    }
    return false
}

/** 线路健康度与延迟追踪器（内存态，按 serverId + 规范化 URL 统计）。 */
internal class ServerRouteHealthTracker(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val healthMap = ConcurrentHashMap<String, RouteHealth>()

    private fun key(serverId: String, url: String): String =
        "$serverId|${ServerRepository.normalizeRouteUrl(url).lowercase()}"

    fun recordSuccess(serverId: String, url: String, latencyMs: Long) {
        val norm = ServerRepository.normalizeRouteUrl(url)
        healthMap[key(serverId, norm)] = RouteHealth(
            url = norm,
            lastLatencyMs = latencyMs.coerceAtLeast(0L),
            consecutiveFailures = 0,
            disabledUntilMs = 0L,
        )
    }

    fun recordFailure(serverId: String, url: String) {
        val norm = ServerRepository.normalizeRouteUrl(url)
        val k = key(serverId, norm)
        val now = clockMs()
        healthMap.compute(k) { _, prev ->
            val failures = (prev?.consecutiveFailures ?: 0) + 1
            val cooldownMs = when {
                failures >= 3 -> FAILURE_COOLDOWN_LONG_MS
                failures >= 2 -> FAILURE_COOLDOWN_SHORT_MS
                else -> 0L
            }
            RouteHealth(
                url = norm,
                lastLatencyMs = prev?.lastLatencyMs,
                consecutiveFailures = failures,
                disabledUntilMs = if (cooldownMs > 0L) now + cooldownMs else 0L,
            )
        }
    }

    fun isDisabled(serverId: String, url: String): Boolean {
        val entry = healthMap[key(serverId, url)] ?: return false
        return entry.disabledUntilMs > clockMs()
    }

    fun getHealth(serverId: String, url: String): RouteHealth? = healthMap[key(serverId, url)]

    fun clearServer(serverId: String) {
        val prefix = "$serverId|"
        healthMap.keys.removeIf { it.startsWith(prefix) }
    }

    /** 列出候选备用线路：排除当前失败线路，健康线路优先于熔断线路，内网优先，再按已知低延迟排序。 */
    fun prioritizeBackupRoutes(server: MediaServer, excludeUrl: String? = server.baseUrl): List<String> {
        val excludedNorm = excludeUrl?.let { ServerRepository.normalizeRouteUrl(it) }?.lowercase()
        val seen = LinkedHashSet<String>()
        val candidates = mutableListOf<String>()
        val rawList = listOf(server.defaultBaseUrl) + server.routes.map { it.url }
        rawList.forEach { raw ->
            val norm = ServerRepository.normalizeRouteUrl(raw)
            if (norm.isBlank()) return@forEach
            val lower = norm.lowercase()
            if (excludedNorm != null && lower == excludedNorm) return@forEach
            if (seen.add(lower)) {
                candidates += norm
            }
        }
        if (candidates.isEmpty()) return emptyList()
        val now = clockMs()
        val comparator = compareBy<String>(
            { !isLanOrLocalUrl(it) },
            { healthMap[key(server.id, it)]?.lastLatencyMs ?: Long.MAX_VALUE },
        )
        val healthy = candidates.filter { (healthMap[key(server.id, it)]?.disabledUntilMs ?: 0L) <= now }
        return if (healthy.isNotEmpty()) {
            healthy.sortedWith(comparator)
        } else {
            candidates.sortedWith(comparator)
        }
    }

    companion object {
        const val FAILURE_COOLDOWN_SHORT_MS = 2L * 60_000L
        const val FAILURE_COOLDOWN_LONG_MS = 5L * 60_000L
    }
}

/** 线路物理服务器身份核验与自动容灾探测（全程不携带任何账号令牌）。 */
internal object ServerRouteFailover {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun probeRouteIdentity(
        http: OkHttpClient,
        rawUrl: String,
        expectedType: ServerType,
        expectedPhysicalServerId: String?,
        deviceId: String,
        timeoutSec: Long = 4L,
    ): RouteProbeResult {
        val base = ServerRepository.normalizeRouteUrl(rawUrl)
        if (base.isBlank() || base.toHttpUrlOrNull() == null) {
            return RouteProbeResult(
                url = base,
                reachable = false,
                errorMessage = "无效的服务器地址",
            )
        }
        val probeHttp = http.newBuilder()
            .apply { interceptors().removeAll { it is RequestBackoff } }
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()
        val endpoints = if (expectedType == ServerType.EMBY) {
            listOf("$base/emby/System/Info/Public", "$base/System/Info/Public")
        } else {
            listOf("$base/System/Info/Public", "$base/emby/System/Info/Public")
        }
        var lastError: String? = null
        for (endpoint in endpoints) {
            val req = Request.Builder()
                .url(endpoint)
                .applyMediaBrowserHeaders(
                    deviceId = deviceId,
                    token = null,
                    includeStandardAuthorization = false,
                )
                .build()
            val startNs = System.nanoTime()
            try {
                val parsed = probeHttp.execute(req) { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "HTTP ${resp.code}"
                        return@execute null
                    }
                    val body = resp.body?.string().orEmpty().trim()
                    if (!body.startsWith("{") || !body.endsWith("}")) {
                        lastError = "非 JSON 响应"
                        return@execute null
                    }
                    val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                    if (obj == null) {
                        lastError = "响应解析失败"
                        return@execute null
                    }
                    val remoteId = (obj["Id"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    val productName = (obj["ProductName"] as? JsonPrimitive)?.contentOrNull?.lowercase().orEmpty()
                    val serverName = (obj["ServerName"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    val version = (obj["Version"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    val hasMediaBrowserField = remoteId != null || serverName != null || version != null
                    val detectedType = when {
                        "jellyfin" in productName -> ServerType.JELLYFIN
                        "emby" in productName -> ServerType.EMBY
                        hasMediaBrowserField && endpoint.contains("/emby/System/Info/Public", ignoreCase = true) -> ServerType.EMBY
                        else -> null
                    }
                    if (remoteId == null && detectedType == null && serverName == null) {
                        lastError = "非 Emby/Jellyfin 服务器响应"
                        return@execute null
                    }
                    remoteId to detectedType
                }
                if (parsed != null) {
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                    val (remoteId, detectedType) = parsed
                    val idMismatch = !expectedPhysicalServerId.isNullOrBlank() &&
                        (remoteId.isNullOrBlank() || !remoteId.equals(expectedPhysicalServerId, ignoreCase = true))
                    val typeMismatch = detectedType != null && detectedType != expectedType
                    val mismatch = idMismatch || typeMismatch
                    return RouteProbeResult(
                        url = base,
                        reachable = true,
                        latencyMs = latencyMs,
                        physicalServerId = remoteId,
                        serverType = detectedType,
                        identityMismatch = mismatch,
                        errorMessage = when {
                            idMismatch -> "物理服务器 ID 不匹配"
                            typeMismatch -> "服务器类型不匹配（检测到 $detectedType）"
                            else -> null
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
            }
        }
        return RouteProbeResult(
            url = base,
            reachable = false,
            errorMessage = lastError ?: "无法连接目标线路",
        )
    }

    suspend fun findHealthyBackupRoute(
        server: MediaServer,
        failedUrl: String,
        expectedPhysicalServerId: String?,
        http: OkHttpClient,
        tracker: ServerRouteHealthTracker,
        deviceId: String,
    ): RouteProbeResult? {
        tracker.recordFailure(server.id, failedUrl)
        val candidates = tracker.prioritizeBackupRoutes(server, excludeUrl = failedUrl)
        for (candidate in candidates) {
            val probe = probeRouteIdentity(
                http = http,
                rawUrl = candidate,
                expectedType = server.type,
                expectedPhysicalServerId = expectedPhysicalServerId,
                deviceId = deviceId,
            )
            if (probe.reachable && !probe.identityMismatch) {
                tracker.recordSuccess(server.id, probe.url, probe.latencyMs ?: 0L)
                return probe
            }
            tracker.recordFailure(server.id, candidate)
        }
        return null
    }
}
