package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.auth.store.db.matchesIdentity
import app.cineark.tv.core.auth.store.db.newAccountId
import app.cineark.tv.core.data.net.MediaNetworkPolicy
import app.cineark.tv.core.data.net.RequestBackoff
import app.cineark.tv.core.data.net.allowServerCleartextIf
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.feature.server.MediaBrowserApiClient.Companion.applyMediaBrowserHeaders
import app.cineark.tv.feature.server.emby.EmbyClient
import app.cineark.tv.feature.server.jellyfin.JellyfinClient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

internal class ServerAuthService(
    private val dao: ServerAccountDao,
    private val http: OkHttpClient,
    private val deviceIdProvider: () -> String,
    private val toServer: (ServerAccount) -> MediaServer,
    private val effectiveDefaultBaseUrl: (ServerAccount) -> String,
    private val onInvalidateServerCache: (String) -> Unit,
) {
    /**
     * 登录：按类型分发到 Jellyfin / Emby 客户端，并持久化重定向落地后的真实服务器地址。
     * 当 [allowTypeFallback] 为 true（自动探测无明确结论）且首选协议因 403/404/405 路径不匹配失败时，
     * 自动双向兜底另一种协议端点（`/Users/AuthenticateByName` ↔ `/emby/Users/AuthenticateByName`）。
     */
    suspend fun login(
        server: MediaServer,
        username: String,
        password: String,
        allowTypeFallback: Boolean = false,
        rawInputUrl: String = server.baseUrl,
    ): MediaServer {
        val deviceId = deviceIdProvider()
        val initialCleanUrl = probeBaseUrlCandidates(server.baseUrl).firstOrNull()
            ?: normalizeRouteUrl(server.baseUrl)
        val normalizedServer = server.copy(baseUrl = initialCleanUrl)

        var effectiveType = server.type
        var physicalId = ""
        suspend fun authenticateAs(type: ServerType, allowUnprefixedEmbyFallback: Boolean): Triple<String, String, String> =
            when (type) {
                ServerType.JELLYFIN -> {
                    val r = JellyfinClient(normalizedServer.copy(type = ServerType.JELLYFIN), http, deviceId)
                        .authenticate(username, password)
                    physicalId = r.serverId.trim()
                    Triple(r.userId, r.accessToken, r.resolvedBaseUrl.ifBlank { initialCleanUrl })
                }
                ServerType.EMBY -> {
                    val r = EmbyClient(normalizedServer.copy(type = ServerType.EMBY), http, deviceId)
                        .authenticateWithResolvedBase(
                            username = username,
                            password = password,
                            allowUnprefixedFallback = allowUnprefixedEmbyFallback,
                        )
                    physicalId = r.serverId.trim()
                    Triple(r.userId, r.accessToken, r.resolvedBaseUrl.ifBlank { initialCleanUrl })
                }
            }

        val (uid, tok, resolvedBaseRaw) = try {
            try {
                authenticateAs(effectiveType, allowUnprefixedEmbyFallback = true)
            } catch (primaryError: IllegalStateException) {
                if (!allowTypeFallback || !isEndpointMismatchAuthError(primaryError.message)) {
                    throw primaryError
                }
                val alternateType = if (effectiveType == ServerType.JELLYFIN) ServerType.EMBY else ServerType.JELLYFIN
                try {
                    // 若首选 Jellyfin 已打过 /Users/AuthenticateByName，回退 Emby 时仅尝试 /emby 前缀，避免重复提交密码。
                    authenticateAs(alternateType, allowUnprefixedEmbyFallback = false).also {
                        effectiveType = alternateType
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    throw primaryError
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw translateLoginTransportError(
                rawInputUrl = rawInputUrl,
                attemptedBaseUrl = initialCleanUrl,
                error = e,
            )
        }
        val cleanUser = username.trim()
        // 局域网发现的物理服务器 ID 可能相同，不允许用另一个用户覆盖已有账号和缓存。
        val cleanUrl = normalizeRouteUrl(resolvedBaseRaw)
        require(uid.isNotBlank() && tok.isNotBlank()) { "服务器未返回有效的用户或令牌" }
        val updated = dao.saveLogin { rows ->
            val incoming = ServerAccount(
                serverId = newAccountId(), userId = uid, name = server.name,
                baseUrl = cleanUrl, defaultBaseUrl = cleanUrl, accessToken = tok, type = effectiveType,
                username = cleanUser, physicalServerId = physicalId,
                allowInsecureHttp = server.allowInsecureHttp,
            )
            val local = rows.firstOrNull { it.serverId == server.id }
            fun matches(row: ServerAccount): Boolean =
                row.matchesIdentity(incoming) ||
                    row.matchesIdentity(incoming.copy(defaultBaseUrl = initialCleanUrl)) ||
                    (row.type == effectiveType && row.userId == uid && row.physicalServerId.isBlank() &&
                        physicalId.isNotBlank() && row.serverId == physicalId)
            val sameAccount = local?.takeIf { matches(it) } ?: rows.singleOrNull { matches(it) }
                ?: local?.takeIf { it.userId.isBlank() && it.baseUrl.trimEnd('/') == initialCleanUrl }
            val nextDefaultUrl = when {
                sameAccount == null || sameAccount.selectedUrl == null -> cleanUrl
                else -> effectiveDefaultBaseUrl(sameAccount)
            }
            val nextSelectedUrl = when {
                sameAccount?.selectedUrl == null -> null
                cleanUrl.equals(nextDefaultUrl, ignoreCase = true) -> null
                else -> cleanUrl
            }
            (sameAccount ?: incoming).copy(
                baseUrl = cleanUrl,
                defaultBaseUrl = nextDefaultUrl,
                selectedUrl = nextSelectedUrl,
                type = effectiveType,
                userId = uid,
                accessToken = tok,
                physicalServerId = physicalId.ifBlank { sameAccount?.physicalServerId.orEmpty() },
                username = cleanUser.ifBlank { sameAccount?.username.orEmpty() },
                allowInsecureHttp = server.allowInsecureHttp || (sameAccount?.allowInsecureHttp == true),
                lastUsed = System.currentTimeMillis(),
            )
        }
        onInvalidateServerCache(updated.serverId)
        return toServer(updated)
    }


    /** 自动探测服务器类型（Emby vs Jellyfin），免去手动选型错配。 */
    suspend fun detectServerType(baseUrl: String, fallback: ServerType = ServerType.JELLYFIN): ServerType =
        resolveServerEndpoint(baseUrl, fallback).type

    /**
     * 登录前自动探测协议（公网无协议域名优先试 HTTPS 再回退 HTTP）、跟随重定向提取真实落地 baseUrl，
     * 并识别服务器类型（Emby vs Jellyfin），避免 POST 301/302 变 GET 或跨主机丢鉴权头。
     */
    suspend fun resolveServerEndpoint(
        baseUrl: String,
        fallback: ServerType = ServerType.JELLYFIN,
        allowInsecureHttp: Boolean = true,
    ): ServerRepository.ServerEndpointProbe {
        val urlHintsEmby = MediaBrowserApiClient.hasExplicitEmbySuffix(baseUrl)
        val effectiveFallback = if (urlHintsEmby) ServerType.EMBY else fallback
        val candidates = probeBaseUrlCandidates(baseUrl)
        if (candidates.isEmpty()) return ServerRepository.ServerEndpointProbe(effectiveFallback, normalizeRouteUrl(baseUrl), definitive = false)
        val deviceId = deviceIdProvider()
        // 探测请求独立于主 RequestBackoff，避免探测 5xx/超时阻塞 /emby 二次探测或登录后首页加载。
        val probeHttp = http.newBuilder()
            .apply { interceptors().removeAll { it is RequestBackoff } }
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        for (candidate in candidates) {
            val candidateIsHttp = candidate.startsWith("http://", ignoreCase = true)
            val pubReq = Request.Builder()
                .url("$candidate/System/Info/Public")
                .allowServerCleartextIf(allowInsecureHttp && candidateIsHttp)
                .applyMediaBrowserHeaders(deviceId = deviceId, token = null, includeStandardAuthorization = false)
                .build()
            var pubResponded = false
            var pubFinalBase: String? = null
            var pubRedirectedToEmby = false
            val pubBody = try {
                probeHttp.execute(pubReq) { resp ->
                    pubResponded = true
                    val finalUrlStr = resp.request.url.toString()
                    val rawBody = if (resp.isSuccessful) resp.body?.string() else null
                    val validJsonBody = rawBody?.takeIf { isLikelyPublicInfoJson(it, resp.header("Content-Type")) }
                    pubRedirectedToEmby = validJsonBody != null &&
                        resp.request.url.encodedPath.endsWith("/emby/System/Info/Public", ignoreCase = true)
                    pubFinalBase = MediaBrowserApiClient.extractBaseUrlFromEndpoint(
                        finalUrlStr,
                        PUBLIC_INFO_SUFFIXES,
                    )
                    validJsonBody
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val effectiveBase = pubFinalBase ?: candidate
            productType(pubBody)?.let { return ServerRepository.ServerEndpointProbe(it, effectiveBase, definitive = true) }
            if (pubRedirectedToEmby) {
                return ServerRepository.ServerEndpointProbe(ServerType.EMBY, effectiveBase, definitive = true)
            }
            // 主机在传输层不可达时：若还有下一个候选协议（仅内网/组网 TLS 端口回退），继续尝试，否则立即短路。
            if (!pubResponded) continue

            val effectiveIsHttp = effectiveBase.startsWith("http://", ignoreCase = true)
            val embyReq = Request.Builder()
                .url("$effectiveBase/emby/System/Info/Public")
                .allowServerCleartextIf(allowInsecureHttp && effectiveIsHttp)
                .applyMediaBrowserHeaders(deviceId = deviceId, token = null, includeStandardAuthorization = false)
                .build()
            var embyFinalBase: String? = null
            val embyOk = try {
                probeHttp.execute(embyReq) { resp ->
                    embyFinalBase = MediaBrowserApiClient.extractBaseUrlFromEndpoint(
                        resp.request.url.toString(),
                        PUBLIC_INFO_SUFFIXES,
                    )
                    resp.isSuccessful && isLikelyPublicInfoJson(resp.body?.string().orEmpty(), resp.header("Content-Type"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            val resolvedBase = embyFinalBase ?: effectiveBase
            return if (embyOk) {
                ServerRepository.ServerEndpointProbe(ServerType.EMBY, resolvedBase, definitive = true)
            } else {
                ServerRepository.ServerEndpointProbe(effectiveFallback, resolvedBase, definitive = false)
            }
        }
        return ServerRepository.ServerEndpointProbe(effectiveFallback, candidates.first(), definitive = false)
    }



    companion object {
        private val PUBLIC_INFO_SUFFIXES = listOf("/emby/System/Info/Public", "/System/Info/Public")
        private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
        private val ENDPOINT_MISMATCH_STATUS_REGEX = Regex("^(?:Emby 认证失败 HTTP |认证失败 )(403|404|405)(?:\\b|$)")
        /** 常见 Cloudflare / 反向代理非 443 HTTPS 端口，登录探测阶段优先试 HTTPS 再回退 HTTP。 */
        private val TLS_PROBE_PORTS = setOf(443, 2053, 2083, 2087, 2096, 8443, 8920, 9443)

        internal fun isEndpointMismatchAuthError(message: String?): Boolean =
            !message.isNullOrBlank() && ENDPOINT_MISMATCH_STATUS_REGEX.containsMatchIn(message)

        /** 规范化服务器地址：剥离尾部的 `/web`、`/web/index.html` 与 `/emby` 路径并小写化 scheme。 */
        internal fun normalizeBaseUrl(url: String): String =
            MediaBrowserApiClient.normalizeScheme(url)

        private val EXPLICIT_SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://(.*)$")
        private val BARE_HTTP_SCHEME_REGEX = Regex("^https?:/?$", RegexOption.IGNORE_CASE)

        /** 规范化线路地址：拒绝非 http(s) 协议与空主机，无 scheme 时按主机/端口特征自动补全 `https://` 或 `http://`。 */
        fun normalizeRouteUrl(url: String): String {
            val preCleaned = url.trim()
                .replace('：', ':')
                .replace('／', '/')
                .replace('．', '.')
                .substringBefore('#')
                .substringBefore('?')
                .trim()
            if (preCleaned.isEmpty() || BARE_HTTP_SCHEME_REGEX.matches(preCleaned)) return ""
            EXPLICIT_SCHEME_REGEX.matchEntire(preCleaned)?.let { match ->
                val scheme = match.groupValues[1].lowercase()
                val rest = match.groupValues[2].trim().trimStart('/')
                if ((scheme != "http" && scheme != "https") || rest.isEmpty()) return ""
            }
            val cleaned = normalizeBaseUrl(preCleaned)
            if (cleaned.isBlank()) return ""
            return if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                cleaned
            } else if (shouldPreferHttps(cleaned)) {
                "https://$cleaned"
            } else {
                "http://$cleaned"
            }
        }

        /**
         * 生成登录前探测候选地址：
         * - 显式携带 `http://` 或 `https://` 时严格遵循用户输入；
         * - 无协议的公网域名及公网 TLS 端口仅尝试 `https://`（不静默降级为明文 HTTP，失败时提示显式填写 `http://`）；
         * - 内网/组网地址搭配常见 TLS 端口（如 `192.168.1.100:8443`）优先试 `https://` 再回退 `http://`；
         * - 非 TLS 显式端口（如 `:8096`）与普通内网地址直接使用 `http://`。
         */
        internal fun probeBaseUrlCandidates(rawUrl: String): List<String> {
            val cleaned = normalizeBaseUrl(rawUrl)
            if (cleaned.isBlank()) return emptyList()
            if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                return listOf(cleaned)
            }
            return if (shouldPreferHttps(cleaned) || extractExplicitPort(cleaned) in TLS_PROBE_PORTS) {
                if (isLocalOrMeshAuthority(cleaned)) {
                    listOf("https://$cleaned", "http://$cleaned")
                } else {
                    listOf("https://$cleaned")
                }
            } else {
                listOf("http://$cleaned")
            }
        }

        private fun extractHostFromAuthority(hostPortAndPath: String): String {
            val authority = hostPortAndPath.substringBefore('/').substringBefore('?').trim()
            if (authority.isEmpty()) return ""
            return if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close > 0) authority.substring(1, close) else authority
            } else {
                val colon = authority.lastIndexOf(':')
                if (colon > 0 && authority.indexOf(':') == colon) authority.substring(0, colon) else authority
            }
        }

        internal fun isLocalOrMeshAuthority(hostPortAndPath: String): Boolean =
            MediaNetworkPolicy.isLocalOrMeshHost(extractHostFromAuthority(hostPortAndPath))

        internal fun hasExplicitScheme(rawUrl: String): Boolean {
            val normalized = normalizeBaseUrl(rawUrl)
            return normalized.startsWith("http://") || normalized.startsWith("https://")
        }

        internal fun isTlsCertificateFailure(error: Throwable?): Boolean {
            var cur = error
            var depth = 0
            while (cur != null && depth++ < 8) {
                if (cur is CertificateException ||
                    cur is CertPathValidatorException ||
                    cur is SSLPeerUnverifiedException
                ) {
                    return true
                }
                if (cur is SSLHandshakeException) {
                    val msg = cur.message.orEmpty()
                    val looksPlaintextRecord = msg.contains("plaintext", ignoreCase = true) ||
                        msg.contains("Unrecognized SSL message", ignoreCase = true) ||
                        msg.contains("WRONG_VERSION_NUMBER", ignoreCase = true)
                    if (!looksPlaintextRecord && (
                            msg.contains("certificate", ignoreCase = true) ||
                                msg.contains("CertPath", ignoreCase = true) ||
                                msg.contains("PKIX", ignoreCase = true) ||
                                msg.contains("Chain validation", ignoreCase = true) ||
                                msg.contains("trust anchor", ignoreCase = true)
                            )
                    ) {
                        return true
                    }
                }
                cur = cur.cause
            }
            return false
        }

        internal fun translateLoginTransportError(
            rawInputUrl: String,
            attemptedBaseUrl: String,
            error: Throwable,
        ): Throwable {
            if (error is IllegalStateException) return error
            if (isTlsCertificateFailure(error)) {
                return IllegalStateException("HTTPS 证书校验失败，已停止发送账号密码（请检查服务器证书或系统时间）", error)
            }
            if (error is IOException &&
                error !is UnknownHostException &&
                attemptedBaseUrl.startsWith("https://", ignoreCase = true) &&
                !hasExplicitScheme(rawInputUrl)
            ) {
                return IllegalStateException("无法建立 HTTPS 安全连接；若该服务器仅支持明文 HTTP，请在地址前显式填写 http://", error)
            }
            return error
        }

        internal fun extractExplicitPort(hostPortAndPath: String): Int? {
            val authority = hostPortAndPath.substringBefore('/').substringBefore('?').trim()
            if (authority.isEmpty()) return null
            return if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close > 0 && close + 1 < authority.length && authority[close + 1] == ':') {
                    authority.substring(close + 2).toIntOrNull()
                } else {
                    null
                }
            } else {
                val colon = authority.lastIndexOf(':')
                if (colon > 0 && authority.indexOf(':') == colon) {
                    authority.substring(colon + 1).toIntOrNull()
                } else {
                    null
                }
            }
        }

        internal fun shouldPreferHttps(hostPortAndPath: String): Boolean {
            val authority = hostPortAndPath.substringBefore('/').substringBefore('?').trim()
            if (authority.isEmpty()) return false
            val hostRaw = if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close > 0) authority.substring(1, close) else authority
            } else {
                val colon = authority.lastIndexOf(':')
                if (colon > 0 && authority.indexOf(':') == colon) authority.substring(0, colon) else authority
            }
            val port = extractExplicitPort(hostPortAndPath)
            if (port == 443 || port == 8920) return true
            if (port != null) return false
            val host = hostRaw.lowercase()
            if (host == "localhost" || host == "::1" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".internal")) {
                return false
            }
            if (IPV4_REGEX.matches(host) || ':' in host) return false
            return '.' in host
        }

        private fun isLikelyPublicInfoJson(rawBody: String, contentType: String?): Boolean {
            val lowerType = contentType?.lowercase().orEmpty()
            if ("text/html" in lowerType || "application/xhtml" in lowerType) return false
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("{") || !trimmed.endsWith("}")) return false
            return runCatching { Json.parseToJsonElement(trimmed) is JsonObject }.getOrDefault(false)
        }

        private fun productType(publicInfoJson: String?): ServerType? {
            val lower = publicInfoJson?.lowercase().orEmpty()
            return when {
                "\"productname\":\"jellyfin" in lower.replace(" ", "") || "jellyfin" in lower -> ServerType.JELLYFIN
                "\"productname\":\"emby" in lower.replace(" ", "") || "emby" in lower -> ServerType.EMBY
                else -> null
            }
        }
    }

}
