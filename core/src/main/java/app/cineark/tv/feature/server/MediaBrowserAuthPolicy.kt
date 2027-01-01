package app.cineark.tv.feature.server

import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.data.net.MediaNetworkPolicy
import app.cineark.tv.core.data.net.execute
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

internal object MediaBrowserAuthPolicy {
        internal val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val SCHEME_REGEX = Regex("^(?i)(https?)://")
        private val TRAILING_WEB_REGEX = Regex("(?i)(?:/web(?:/index\\.html)?)+$")
        private val TRAILING_EMBY_REGEX = Regex("(?i)/emby$")
        private val HTML_TITLE_REGEX = Regex("(?is)<title[^>]*>(.*?)</title>")
        private val HTML_TAG_REGEX = Regex("(?s)<[^>]+>")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)

        private val FORBIDDEN_REQUIRED_HEADERS = setOf(
            "host",
            "content-length",
            "transfer-encoding",
            "range",
            "connection",
            "keep-alive",
            "upgrade",
            "proxy-connection",
            "te",
            "trailer",
        )

        private fun splitAuthorityAndPath(cleaned: String): Pair<String, String> {
            val schemeMatch = SCHEME_REGEX.find(cleaned)
            val pathStart = if (schemeMatch != null) {
                cleaned.indexOf('/', startIndex = schemeMatch.range.last + 1)
            } else {
                cleaned.indexOf('/')
            }
            return if (pathStart < 0) cleaned to "" else cleaned.substring(0, pathStart) to cleaned.substring(pathStart)
        }

        /**
         * 规范化服务器基地址：
         * - 去除空白、片段 `#...` 与查询串 `?...`；
         * - 自动剥离用户从浏览器复制带来的 `/web`、`/web/index.html` 与重复 `/emby` 尾路径；
         * - 小写化 `http://` / `https://` scheme（Coil 3 Uri 区分大小写）。
         */
        internal fun normalizeScheme(url: String): String {
            val cleaned = url.trim()
                .replace('：', ':')
                .replace('／', '/')
                .replace('．', '.')
                .substringBefore('#')
                .substringBefore('?')
                .trimEnd('/')
            val (authority, rawPath) = splitAuthorityAndPath(cleaned)
            var path = rawPath
            var prev: String
            do {
                prev = path
                path = path
                    .replace(TRAILING_WEB_REGEX, "")
                    .trimEnd('/')
                    .replace(TRAILING_EMBY_REGEX, "")
                    .trimEnd('/')
            } while (path != prev)
            return (authority + path).replace(SCHEME_REGEX) { it.groupValues[1].lowercase() + "://" }
        }

        /** 判断原始地址是否显式包含 `/emby` 路径后缀（用于在探测无结论时优先按 Emby 识别）。 */
        internal fun hasExplicitEmbySuffix(rawUrl: String): Boolean {
            val cleaned = rawUrl.trim()
                .substringBefore('#')
                .substringBefore('?')
                .trimEnd('/')
            val (_, rawPath) = splitAuthorityAndPath(cleaned)
            if (rawPath.isEmpty()) return false
            val path = rawPath
                .replace(TRAILING_WEB_REGEX, "")
                .trimEnd('/')
            return TRAILING_EMBY_REGEX.containsMatchIn(path)
        }

        internal fun sanitizeDeviceId(raw: String?): String {
            val cleaned = raw.orEmpty()
                .trim()
                .filter { it.code in 0x21..0x7E && it != '"' && it != '\\' }
            return cleaned.ifEmpty { clientPlatform.embyDeviceId }
        }

        internal fun buildMediaBrowserAuthHeader(
            deviceId: String = clientPlatform.embyDeviceId,
            token: String? = null,
        ): String {
            val safeDeviceId = sanitizeDeviceId(deviceId)
            val baseAuth =
                """MediaBrowser Client="CineArk", Device="${clientPlatform.embyDeviceName}", DeviceId="$safeDeviceId", Version="${clientPlatform.versionName}""""
            val cleanToken = token?.trim()?.takeIf { it.isNotEmpty() && isSafeHeaderValue(it) }
            return if (cleanToken != null) """$baseAuth, Token="$cleanToken"""" else baseAuth
        }

        /**
         * 统一注入 Emby / Jellyfin 标准鉴权与客户端元信息请求头：
         * - 补齐 `X-Emby-Client` / `X-Emby-Device-Name` / `X-Emby-Device-Id` / `X-Emby-Client-Version` / `Accept`；
         * - 始终携带 `X-Emby-Authorization`；
         * - 仅在 Jellyfin 链路携带标准 `Authorization`，避免 Emby 反代网关（HTTP Basic/Bearer）将其误判为网关认证失败（401）。
         */
        internal fun Request.Builder.applyMediaBrowserHeaders(
            deviceId: String = clientPlatform.embyDeviceId,
            token: String? = null,
            includeStandardAuthorization: Boolean,
        ): Request.Builder {
            val safeDeviceId = sanitizeDeviceId(deviceId)
            val authValue = buildMediaBrowserAuthHeader(safeDeviceId, token)
            token?.trim()?.takeIf { it.isNotEmpty() && isSafeHeaderValue(it) }?.let {
                header("X-Emby-Token", it)
            }
            header("X-Emby-Authorization", authValue)
            if (includeStandardAuthorization) {
                header("Authorization", authValue)
            }
            header("X-Emby-Client", "CineArk")
            header("X-Emby-Device-Name", clientPlatform.embyDeviceName)
            header("X-Emby-Device-Id", safeDeviceId)
            header("X-Emby-Client-Version", clientPlatform.versionName)
            header("Accept", "application/json")
            header("User-Agent", "CineArk/${clientPlatform.versionName}")
            return this
        }

        /**
         * 校验登录 POST 重定向目标是否允许继续携带明文账号密码请求体：
         * - 严禁任何 HTTPS → HTTP 降级；
         * - 仅允许同主机、同可注册主域名（如 `entry.example.com` → `node1.example.com:8443`）或双方均为内网/组网地址的跳转。
         */
        internal fun canForwardAuthCredentials(initial: HttpUrl, next: HttpUrl): Boolean {
            if (initial.isHttps && !next.isHttps) return false
            if (!(next.scheme.equals("http", ignoreCase = true) || next.scheme.equals("https", ignoreCase = true))) {
                return false
            }
            if (initial.host.equals(next.host, ignoreCase = true)) return true
            if (MediaNetworkPolicy.isLocalOrMeshHost(initial.host) &&
                MediaNetworkPolicy.isLocalOrMeshHost(next.host)
            ) {
                return true
            }
            val domainA = runCatching { initial.topPrivateDomain() }.getOrNull()
            val domainB = runCatching { next.topPrivateDomain() }.getOrNull()
            return !domainA.isNullOrBlank() && domainA.equals(domainB, ignoreCase = true)
        }

        /**
         * 执行登录 POST 请求并手动跟随 301/302/303/307/308 重定向：
         * - 避免 OkHttp 在 301/302 时将 POST 改写为 GET 并丢弃凭据请求体；
         * - 避免跨 Host/端口/协议跳转时剥离 Authorization / X-Emby-Authorization 头（拒绝 HTTPS → HTTP 降级与跨外部主域名重定向以免泄露密码）；
         * - 返回最终落地的 URL 以便登录成功后持久化真实线路地址。
         */
        internal suspend fun executeAuthPostFollowingRedirects(
            http: OkHttpClient,
            initialUrl: String,
            maxRedirects: Int = 3,
            buildRequest: (String) -> Request,
        ): MediaBrowserApiClient.AuthPostResult {
            val initialParsed = initialUrl.toHttpUrlOrNull()
            val noRedirectHttp = http.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            var currentUrl = initialUrl
            var hop = 0
            while (true) {
                val step = noRedirectHttp.execute(buildRequest(currentUrl)) { resp ->
                    val location = resp.header("Location")?.trim()?.takeIf { it.isNotEmpty() }
                    val currentIsHttps = resp.request.url.scheme.equals("https", ignoreCase = true)
                    val candidateNext = if (resp.code in REDIRECT_STATUS_CODES && location != null && hop < maxRedirects) {
                        resp.request.url.resolve(location)
                    } else {
                        null
                    }
                    val schemeAllowed = candidateNext != null && if (currentIsHttps) {
                        candidateNext.scheme.equals("https", ignoreCase = true)
                    } else {
                        candidateNext.scheme.equals("http", ignoreCase = true) ||
                            candidateNext.scheme.equals("https", ignoreCase = true)
                    }
                    if (schemeAllowed && initialParsed != null &&
                        !canForwardAuthCredentials(initialParsed, candidateNext)
                    ) {
                        throw IllegalStateException("登录地址重定向至不受信任的外部域名 (${candidateNext.host})，已停止发送账号密码")
                    }
                    val resolvedNext = candidateNext?.takeIf { schemeAllowed }?.toString()
                    if (resolvedNext != null) {
                        resolvedNext to null
                    } else {
                        null to MediaBrowserApiClient.AuthPostResult(
                            code = resp.code,
                            isSuccessful = resp.isSuccessful,
                            body = resp.body?.string().orEmpty(),
                            finalUrl = resp.request.url.toString(),
                            serverHeader = resp.header("Server"),
                            cfRayHeader = resp.header("CF-Ray"),
                        )
                    }
                }
                val nextUrl = step.first
                val terminal = step.second
                if (terminal != null) return terminal
                currentUrl = nextUrl!!
                hop++
            }
        }

        /** 从请求最终落地的完整 URL 剥离已知端点路径，还原规范化的服务器基地址。 */
        internal fun extractBaseUrlFromEndpoint(finalUrl: String, suffixes: List<String>): String? {
            val parsed = finalUrl.trim().toHttpUrlOrNull() ?: return null
            val path = parsed.encodedPath
            val matchedSuffix = suffixes.firstOrNull { path.endsWith(it, ignoreCase = true) } ?: return null
            val basePath = path.dropLast(matchedSuffix.length).trimEnd('/')
            val origin = buildString {
                append(parsed.scheme.lowercase())
                append("://")
                val host = parsed.host
                if (':' in host && !host.startsWith("[")) append("[$host]") else append(host)
                val defaultPort = if (parsed.scheme.equals("https", ignoreCase = true)) 443 else 80
                if (parsed.port != defaultPort) append(":${parsed.port}")
            }
            return normalizeScheme(origin + basePath)
        }

        /** 统一格式化登录认证失败文案：保留响应体摘要，并在 401/403 时透出 Cloudflare / 反代网关线索。 */
        internal fun formatAuthFailure(
            prefix: String,
            code: Int,
            rawBody: String,
            serverHeader: String? = null,
            cfRayHeader: String? = null,
        ): String {
            val cleanServer = serverHeader?.trim().orEmpty()
            val isCloudflare = !cfRayHeader.isNullOrBlank() ||
                cleanServer.contains("cloudflare", ignoreCase = true) ||
                rawBody.contains("cf-error-details", ignoreCase = true) ||
                rawBody.contains("Attention Required! | Cloudflare", ignoreCase = true)
            val snippet = summarizeAuthBody(rawBody)
            val gatewayHint = when {
                isCloudflare -> "Cloudflare"
                (code == 401 || code == 403) && cleanServer.isNotBlank() &&
                    !cleanServer.contains("kestrel", ignoreCase = true) &&
                    !cleanServer.contains("emby", ignoreCase = true) &&
                    !cleanServer.contains("jellyfin", ignoreCase = true) -> "Server: $cleanServer"
                else -> null
            }
            return buildString {
                append(prefix)
                append(code)
                if (!gatewayHint.isNullOrBlank()) {
                    append(" [")
                    append(gatewayHint)
                    append(']')
                }
                if (snippet.isNotBlank()) {
                    append(": ")
                    append(snippet)
                }
            }
        }

        private fun summarizeAuthBody(rawBody: String): String {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) return ""
            val looksHtml = trimmed.startsWith("<") &&
                (trimmed.contains("<html", ignoreCase = true) ||
                    trimmed.contains("<!doctype", ignoreCase = true) ||
                    trimmed.contains("<title", ignoreCase = true) ||
                    trimmed.contains("<body", ignoreCase = true))
            val text = if (looksHtml) {
                val title = HTML_TITLE_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val stripped = HTML_TAG_REGEX.replace(trimmed, " ").replace(WHITESPACE_REGEX, " ").trim()
                when {
                    title.isNotBlank() && stripped.isNotBlank() && !stripped.equals(title, ignoreCase = true) ->
                        if (stripped.startsWith(title, ignoreCase = true)) stripped else "$title - $stripped"
                    title.isNotBlank() -> title
                    else -> stripped
                }
            } else {
                trimmed.replace(WHITESPACE_REGEX, " ")
            }
            return text.take(120)
        }

        internal fun isHttpUrl(url: String): Boolean {
            val trimmed = url.trim()
            return trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
        }

        /** 仅规整空白与协议大小写，保留签名直链等 URL 末尾可能存在的 `/`。 */
        internal fun normalizeStreamUrl(url: String): String =
            url.trim().replace(SCHEME_REGEX) { it.groupValues[1].lowercase() + "://" }

        /** 播放、预读和每一跳重定向共用。外站原生 HLS 仍可播放。 */
        internal fun allowsOriginalMediaRequest(url: okhttp3.HttpUrl): Boolean {
            // 代理可能合并重复斜杠或解码路径分隔符。按同一规则校验每个媒体端点。
            val path = url.pathSegments.flatMap { it.lowercase().split('/', '\\') }.filter { it.isNotEmpty() }
            val params = (0 until url.querySize).map {
                url.queryParameterName(it).lowercase() to url.queryParameterValue(it)?.lowercase()
            }
            if (params.any { (key, value) ->
                    key == "transcodingreasons" || key == "transcode" && value != "false" ||
                        key == "enabletranscoding" && value != "false"
                }) return false
            for (i in 0 until path.size - 2) {
                if (path[i] != "videos" && path[i] != "audio") continue
                val endpoint = path[i + 2]
                if (endpoint == "stream" || endpoint.startsWith("stream.")) {
                    if (params.filter { it.first == "static" }.map { it.second } != listOf("true")) return false
                }
                if (endpoint.startsWith("hls") || endpoint.startsWith("dash") ||
                    endpoint.endsWith(".m3u8") || endpoint.endsWith(".mpd") || endpoint.startsWith("transcode")
                ) return false
            }
            return true
        }

        internal fun sameUrlHost(a: String, b: String): Boolean {
            val urlA = a.trim().toHttpUrlOrNull() ?: return false
            val urlB = b.trim().toHttpUrlOrNull() ?: return false
            return urlA.scheme == urlB.scheme && urlA.host == urlB.host && urlA.port == urlB.port
        }

        internal fun isSafeHeaderName(name: String): Boolean =
            name.isNotEmpty() && name.all { it.code in 0x21..0x7E && it != ':' }

        internal fun isSafeHeaderValue(value: String): Boolean =
            value.isNotEmpty() && value.all { it == '\t' || it.code in 0x20..0x7E }

        /** 过滤非法/逐跳/分帧请求头，并按大小写不敏感去重（保留最后一条）。 */
        internal fun sanitizeRequiredHttpHeaders(headers: Map<String, String>): Map<String, String> {
            if (headers.isEmpty()) return emptyMap()
            val orderedByLowerKey = LinkedHashMap<String, Pair<String, String>>()
            headers.forEach { (rawKey, rawValue) ->
                val key = rawKey.trim()
                val value = rawValue.trim()
                val lowerKey = key.lowercase()
                if (lowerKey in FORBIDDEN_REQUIRED_HEADERS) return@forEach
                if (!isSafeHeaderName(key) || !isSafeHeaderValue(value)) return@forEach
                orderedByLowerKey.remove(lowerKey)
                orderedByLowerKey[lowerKey] = key to value
            }
            if (orderedByLowerKey.isEmpty()) return emptyMap()
            return LinkedHashMap<String, String>(orderedByLowerKey.size).apply {
                orderedByLowerKey.values.forEach { (k, v) -> put(k, v) }
            }
        }

        /** 解析 MediaSources[].RequiredHttpHeaders 对象（忽略 JsonNull、空白与不安全头）。 */
        internal fun parseRequiredHttpHeaders(src: JsonObject): Map<String, String> {
            val obj = src["RequiredHttpHeaders"] as? JsonObject ?: return emptyMap()
            val raw = LinkedHashMap<String, String>(obj.size)
            obj.forEach { (k, v) ->
                val prim = (v as? JsonPrimitive)?.takeIf { it !is JsonNull } ?: return@forEach
                raw[k] = prim.content
            }
            return sanitizeRequiredHttpHeaders(raw)
        }

        internal fun buildStreamUrl(
            endpoint: String,
            token: String?,
            extraParams: List<String> = emptyList(),
        ): String {
            val params = buildList {
                token?.takeIf { it.isNotBlank() }?.let { add("api_key=${URLEncoder.encode(it, "UTF-8")}") }
                addAll(extraParams)
            }
            return if (params.isEmpty()) endpoint else "$endpoint?${params.joinToString("&")}"
        }

        /** 拼接相对流地址，防止 `/emby` 或 `/jellyfin` 等子路径重复，并确保缺少 `api_key` 时自动补齐。 */
        internal fun resolveRelativeStreamUrl(baseUrl: String, relativePath: String, token: String?): String {
            val cleanBase = baseUrl.trimEnd('/')
            val rel = if (relativePath.startsWith("/")) relativePath else "/$relativePath"
            val basePath = cleanBase.toHttpUrlOrNull()?.encodedPath?.trimEnd('/').orEmpty()
            val dedupRel = when {
                basePath.isNotEmpty() && rel.startsWith("$basePath/", ignoreCase = true) ->
                    rel.substring(basePath.length).ifEmpty { "/" }
                cleanBase.endsWith("/emby", ignoreCase = true) && rel.startsWith("/emby/", ignoreCase = true) ->
                    rel.removePrefix("/emby").ifEmpty { "/" }
                else -> rel
            }
            val joined = "$cleanBase$dedupRel"
            val tok = token?.takeIf { it.isNotBlank() } ?: return joined
            if (joined.contains("api_key=", ignoreCase = true)) return joined
            val sep = if (joined.contains('?')) "&" else "?"
            return "$joined${sep}api_key=${URLEncoder.encode(tok, "UTF-8")}"
        }
}
