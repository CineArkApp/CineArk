package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.net.RequestBackoff
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.MediaBrowserApiClient.Companion.applyMediaBrowserHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

data class RouteProbeResult(
    val url: String,
    val reachable: Boolean,
    val latencyMs: Long? = null,
    val physicalServerId: String? = null,
    val serverType: ServerType? = null,
    val identityMismatch: Boolean = false,
    val errorMessage: String? = null,
    val identityUnverified: Boolean = false,
    val invalidUrl: Boolean = false,
) {
    val eligibleForFailover: Boolean
        get() = reachable && !identityMismatch && !identityUnverified && !invalidUrl
}

/** 格式化线路胶囊右侧尾标（组合测速延迟与当前选中 ✓ 标记）。 */
fun formatRouteProbeTrailing(
    isSelected: Boolean,
    probe: RouteProbeResult?,
    testing: Boolean,
): String? {
    val statusPart = when {
        probe != null && probe.identityMismatch -> "身份不符"
        probe != null && probe.identityUnverified -> "身份待确认"
        probe != null && !probe.reachable -> "不可达"
        probe?.latencyMs != null -> "${probe.latencyMs} ms"
        testing -> "测速中…"
        else -> null
    }
    return when {
        statusPart != null && isSelected -> "$statusPart · ✓"
        statusPart != null -> statusPart
        isSelected -> "✓"
        else -> null
    }
}

/**
 * 计算「谁在看」公益服保号天数徽标文案与预警等级：
 * - severity = 0：常规（今日已看 / 1..14 天前观看）
 * - severity = 1：注意保号（15..24 天未观看）
 * - severity = 2：亟需保号（≥ 25 天未观看）
 */
fun formatKeepAliveWatchStatus(
    lastWatchedAtMs: Long?,
    nowMs: Long = System.currentTimeMillis(),
): Pair<String, Int>? {
    val ts = lastWatchedAtMs?.takeIf { it > 0L } ?: return null
    val elapsedMs = (nowMs - ts).coerceAtLeast(0L)
    val days = (elapsedMs / 86_400_000L).toInt()
    return when {
        days <= 0 -> "今日已看" to 0
        days < 15 -> "${days} 天前观看" to 0
        days < 25 -> "距上次 ${days} 天 · 注意保号" to 1
        else -> "距上次 ${days} 天 · 亟需保号" to 2
    }
}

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

/** 新地址只做匿名探测，已保存线路可在公开接口受限时回退到鉴权探测。 */
internal object ServerRouteFailover {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun probeRouteIdentity(
        http: OkHttpClient,
        rawUrl: String,
        expectedType: ServerType,
        expectedPhysicalServerId: String?,
        deviceId: String,
        timeoutSec: Long = 4L,
        allowInsecureHttp: Boolean = true,
    ): RouteProbeResult {
        val base = ServerRepository.normalizeRouteUrl(rawUrl)
        if (base.isBlank() || base.toHttpUrlOrNull() == null) {
            return RouteProbeResult(
                url = base,
                reachable = false,
                errorMessage = "无效的服务器地址",
                invalidUrl = true,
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
                .allowServerCleartextIf(allowInsecureHttp && endpoint.startsWith("http://", ignoreCase = true))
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
                    val typeMismatch = detectedType != null && detectedType != expectedType
                    val explicitIdMismatch = !expectedPhysicalServerId.isNullOrBlank() &&
                        !remoteId.isNullOrBlank() &&
                        !remoteId.equals(expectedPhysicalServerId, ignoreCase = true)
                    val missingPublicId = !expectedPhysicalServerId.isNullOrBlank() &&
                        remoteId.isNullOrBlank() &&
                        !typeMismatch
                    val mismatch = explicitIdMismatch || typeMismatch
                    return RouteProbeResult(
                        url = base,
                        reachable = true,
                        latencyMs = latencyMs,
                        physicalServerId = remoteId,
                        serverType = detectedType,
                        identityMismatch = mismatch,
                        identityUnverified = missingPublicId,
                        errorMessage = when {
                            explicitIdMismatch -> "物理服务器 ID 不匹配"
                            typeMismatch -> "服务器类型不匹配（检测到 $detectedType）"
                            missingPublicId -> "服务端未返回物理服务器 ID，无法自动核验身份"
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

    /**
     * 针对账号已保存的信任线路探测可达性与延迟：
     * 优先走无 Token 的 `/System/Info/Public`；若公益服反爬 WAF 屏蔽了公开探测（401/403/404/非 JSON 且非身份冲突），
     * 自动降级使用当前账号凭据探测已保存线路的受保护端点，解决防测绘公益服多线路容灾与测速失效问题。
     */
    suspend fun probeSavedRouteHealth(
        http: OkHttpClient,
        server: MediaServer,
        rawUrl: String,
        expectedPhysicalServerId: String?,
        deviceId: String,
        timeoutSec: Long = 4L,
    ): RouteProbeResult {
        val publicProbe = probeRouteIdentity(
            http = http,
            rawUrl = rawUrl,
            expectedType = server.type,
            expectedPhysicalServerId = expectedPhysicalServerId,
            deviceId = deviceId,
            timeoutSec = timeoutSec,
            allowInsecureHttp = true,
        )
        val needsId = !expectedPhysicalServerId.isNullOrBlank()
        // 公开接口可能隐藏 Id。仅对已保存且类型未冲突的线路继续尝试鉴权接口。
        val missingPublicId = publicProbe.reachable && needsId && publicProbe.physicalServerId == null &&
            (publicProbe.serverType == null || publicProbe.serverType == server.type)
        if (!missingPublicId && (publicProbe.reachable || publicProbe.identityMismatch)) {
            return publicProbe
        }
        var fallback = if (missingPublicId) {
            publicProbe.copy(identityMismatch = false, identityUnverified = true, errorMessage = "未返回物理服务器 ID")
        } else publicProbe
        val tok = server.accessToken?.trim()?.takeIf { it.isNotEmpty() } ?: return fallback
        val base = ServerRepository.normalizeRouteUrl(rawUrl)
        if (base.isBlank() || base.toHttpUrlOrNull() == null) return publicProbe
        val probeHttp = http.newBuilder()
            .apply { interceptors().removeAll { it is RequestBackoff } }
            .connectTimeout(timeoutSec, TimeUnit.SECONDS)
            .readTimeout(timeoutSec, TimeUnit.SECONDS)
            .build()
        val isEmby = server.type == ServerType.EMBY
        val apiRoot = if (isEmby) "$base/emby" else base
        val encodedTok = java.net.URLEncoder.encode(tok, "UTF-8")
        val apiKeyQuery = if (isEmby) "?api_key=$encodedTok" else ""
        val uid = server.userId?.trim()?.takeIf { it.isNotEmpty() }
        val userEndpoint = uid?.let { "$apiRoot/Users/$it$apiKeyQuery" }
        for (endpoint in listOfNotNull("$apiRoot/System/Info$apiKeyQuery", userEndpoint)) {
            val req = Request.Builder()
                .url(endpoint)
                .allowServerCleartextIf(endpoint.startsWith("http://", ignoreCase = true))
                .applyMediaBrowserHeaders(
                    deviceId = deviceId,
                    token = tok,
                    includeStandardAuthorization = !isEmby,
                )
                .build()
            val startNs = System.nanoTime()
            try {
                val authedResult = probeHttp.execute(req) { resp ->
                    if (!resp.isSuccessful) return@execute null
                    val body = resp.body?.string().orEmpty().trim()
                    if (!body.startsWith("{") || !body.endsWith("}")) return@execute null
                    val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                        ?: return@execute null
                    val remoteId = if (endpoint == userEndpoint) {
                        val returnedUid = (obj["Id"] as? JsonPrimitive)?.contentOrNull?.trim()
                        if (returnedUid.isNullOrBlank()) return@execute null
                        if (!returnedUid.equals(uid, ignoreCase = true)) {
                            return@execute RouteProbeResult(
                                url = base,
                                reachable = true,
                                identityMismatch = true,
                                errorMessage = "用户 ID 不匹配",
                            )
                        }
                        (obj["ServerId"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    } else {
                        val id = (obj["Id"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                        val serverName = (obj["ServerName"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                        val version = (obj["Version"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                        if (id == null && serverName == null && version == null) return@execute null
                        id
                    }
                    val mismatch = needsId && remoteId != null && !remoteId.equals(expectedPhysicalServerId, ignoreCase = true)
                    val unverified = needsId && remoteId == null
                    RouteProbeResult(
                        url = base, reachable = true, physicalServerId = remoteId, serverType = server.type,
                        identityMismatch = mismatch, identityUnverified = unverified,
                        errorMessage = when {
                            mismatch -> "物理服务器 ID 不匹配"
                            unverified -> "未返回物理服务器 ID"
                            else -> null
                        },
                    )
                }
                if (authedResult != null) {
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                    val result = authedResult.copy(latencyMs = latencyMs)
                    if (!result.identityUnverified) return result
                    fallback = result
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // ignore and fall through
            }
        }
        return fallback
    }

    /** 并发测速该账号名下的默认线路与全部自定义线路，并同步更新线路健康度缓存。 */
    suspend fun probeAllServerRoutes(
        server: MediaServer,
        expectedPhysicalServerId: String?,
        http: OkHttpClient,
        tracker: ServerRouteHealthTracker,
        deviceId: String,
    ): Map<String, RouteProbeResult> {
        val uniqueUrls = LinkedHashSet<String>()
        val defNorm = ServerRepository.normalizeRouteUrl(server.defaultBaseUrl.ifBlank { server.baseUrl })
        if (defNorm.isNotBlank()) uniqueUrls += defNorm
        server.routes.forEach { r ->
            val norm = ServerRepository.normalizeRouteUrl(r.url)
            if (norm.isNotBlank()) uniqueUrls += norm
        }
        if (uniqueUrls.isEmpty()) return emptyMap()
        val pairs = coroutineScope {
            uniqueUrls.map { url ->
                async {
                    val res = probeSavedRouteHealth(
                        http = http,
                        server = server,
                        rawUrl = url,
                        expectedPhysicalServerId = expectedPhysicalServerId,
                        deviceId = deviceId,
                    )
                    if (res.eligibleForFailover) {
                        tracker.recordSuccess(server.id, url, res.latencyMs ?: 0L)
                    } else {
                        tracker.recordFailure(server.id, url)
                    }
                    url.lowercase() to res
                }
            }.awaitAll()
        }
        return pairs.toMap()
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
            val probe = probeSavedRouteHealth(
                http = http,
                server = server,
                rawUrl = candidate,
                expectedPhysicalServerId = expectedPhysicalServerId,
                deviceId = deviceId,
            )
            if (probe.eligibleForFailover) {
                tracker.recordSuccess(server.id, probe.url, probe.latencyMs ?: 0L)
                return probe
            }
            tracker.recordFailure(server.id, candidate)
        }
        return null
    }
}
