package app.cineark.tv.core.data.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ProtocolException
import java.net.Proxy

/** 显式标记用户主动配置的 `http://` 服务器原始 Origin 允许明文访问（含系统代理环境），不赋予 HTTPS→HTTP 降级或跨源明文重定向权限。 */
object AllowServerCleartextTag

fun Request.Builder.allowServerCleartextIf(enabled: Boolean): Request.Builder = apply {
    if (enabled) tag(AllowServerCleartextTag::class.java, AllowServerCleartextTag)
}

/** 专供流媒体播放与预取：允许视频直链明文 HTTP 及跨协议 302 跳转（跨源凭据剥离由流媒体拦截器保障）。 */
object AllowStreamingCleartextTag

fun Request.Builder.allowStreamingCleartext(enabled: Boolean = true): Request.Builder = apply {
    if (enabled) tag(AllowStreamingCleartextTag::class.java, AllowStreamingCleartextTag)
}

/** Check the connected peer before sending HTTP headers or body, including on each redirect. */
internal object MediaNetworkPolicy : Interceptor {
    private val STRICT_HTTPS_DOMAINS = setOf(
        "github.com",
        "githubusercontent.com",
        "themoviedb.org",
        "tmdb.org",
        "douban.com",
        "doubanio.com",
        "imdb.com",
        "dandanplay.net",
    )

    private val SENSITIVE_REDIRECT_HEADERS = listOf(
        "X-Emby-Token",
        "X-Emby-Authorization",
        "X-MediaBrowser-Token",
        "Authorization",
        "Proxy-Authorization",
        "Cookie",
        "Cookie2",
    )

    private val IPV4_LITERAL_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    @Volatile
    private var allowedCleartextOrigins: Set<String> = emptySet()

    internal fun updateAllowedCleartextOrigins(urls: Collection<String>) {
        if (urls.isEmpty()) {
            allowedCleartextOrigins = emptySet()
            return
        }
        val next = LinkedHashSet<String>(urls.size)
        for (raw in urls) {
            val parsed = raw.trim().toHttpUrlOrNull() ?: continue
            if (parsed.scheme.equals("http", ignoreCase = true)) {
                next += "http://${parsed.host.lowercase()}:${parsed.port}"
            }
        }
        allowedCleartextOrigins = next
    }

    internal fun isOriginAllowedCleartext(url: HttpUrl): Boolean {
        if (!url.scheme.equals("http", ignoreCase = true)) return false
        val origins = allowedCleartextOrigins
        if (origins.isEmpty()) return false
        return "http://${url.host.lowercase()}:${url.port}" in origins
    }

    internal fun isStrictHttpsHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimStart('[').trimEnd(']').lowercase()
        if (host.isEmpty()) return false
        return STRICT_HTTPS_DOMAINS.any { domain ->
            host == domain || host.endsWith(".$domain")
        }
    }

    private fun isIpv4CgNat(address: Inet4Address): Boolean {
        val raw = address.address
        val b0 = raw[0].toInt() and 0xff
        val b1 = raw[1].toInt() and 0xff
        return b0 == 100 && (b1 and 0xc0) == 64
    }

    internal fun isLocalOrMeshHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimStart('[').trimEnd(']').lowercase()
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "::1" ||
            host.endsWith(".local") || host.endsWith(".lan") ||
            host.endsWith(".internal") || host.endsWith(".home.arpa") ||
            host.endsWith(".ts.net")
        ) {
            return true
        }
        val v4 = IPV4_LITERAL_REGEX.matchEntire(host)
        if (v4 != null) {
            val octets = (1..4).map { v4.groupValues[it].toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (a, b) = octets[0] to octets[1]
            return a == 127 || a == 10 ||
                (a == 192 && b == 168) ||
                (a == 172 && b in 16..31) ||
                (a == 169 && b == 254) ||
                (a == 100 && b in 64..127)
        }
        if (':' in host) {
            return host.startsWith("fe80:") ||
                host.startsWith("fc") ||
                host.startsWith("fd")
        }
        return false
    }

    internal fun allowsHttp(address: InetAddress?, proxy: Proxy.Type): Boolean {
        if (proxy != Proxy.Type.DIRECT || address == null) return false
        return address.isLoopbackAddress || address.isLinkLocalAddress ||
            (address is Inet4Address && (address.isSiteLocalAddress || isIpv4CgNat(address))) ||
            (address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc)
    }

    internal fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme.equals(b.scheme, ignoreCase = true) &&
            a.host.equals(b.host, ignoreCase = true) &&
            a.port == b.port

    private fun isStreamingRequest(request: Request, callRequest: Request): Boolean =
        request.tag(AllowStreamingCleartextTag::class.java) != null ||
            callRequest.tag(AllowStreamingCleartextTag::class.java) != null

    private fun isImageOrPreviewRequest(request: Request, callRequest: Request): Boolean =
        request.tag(ImageRequest::class.java) != null ||
            callRequest.tag(ImageRequest::class.java) != null ||
            request.tag(PreviewRequest::class.java) != null ||
            callRequest.tag(PreviewRequest::class.java) != null

    private fun isCleartextAuthorizedForHop(
        request: Request,
        callRequest: Request,
        isStreaming: Boolean,
        isImage: Boolean,
    ): Boolean {
        if (isStrictHttpsHost(request.url.host)) return false
        if (isStreaming) return true
        val sameInitialOrigin = sameOrigin(request.url, callRequest.url)
        val hasServerTag = request.tag(AllowServerCleartextTag::class.java) != null ||
            callRequest.tag(AllowServerCleartextTag::class.java) != null
        if (isImage) {
            // 外部图床 302 跳转将在发送前剥离全部认证头与同值 api_key，允许兼容公益服 HTTP 图床。
            return if (sameInitialOrigin) {
                hasServerTag || isOriginAllowedCleartext(request.url)
            } else {
                true
            }
        }
        // 登录、服务器 API、预览与固定接口严禁从初始 HTTPS 降级到明文 HTTP。
        if (callRequest.isHttps) return false
        return (sameInitialOrigin && hasServerTag) || isOriginAllowedCleartext(request.url)
    }

    private fun stripCrossOriginCredentials(request: Request, callRequest: Request): Request {
        val initialApiKey = callRequest.url.queryParameter("api_key")?.trim()?.takeIf { it.isNotEmpty() }
        val sanitizedUrl = if (initialApiKey != null && request.url.querySize > 0) {
            val matchingNames = LinkedHashSet<String>()
            for (i in 0 until request.url.querySize) {
                if (request.url.queryParameterValue(i) == initialApiKey) {
                    matchingNames += request.url.queryParameterName(i)
                }
            }
            if (matchingNames.isNotEmpty()) {
                request.url.newBuilder().apply {
                    matchingNames.forEach { removeAllQueryParameters(it) }
                }.build()
            } else {
                null
            }
        } else {
            null
        }
        return request.newBuilder().apply {
            if (sanitizedUrl != null) url(sanitizedUrl)
            SENSITIVE_REDIRECT_HEADERS.forEach { removeHeader(it) }
        }.build()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val rawRequest = chain.request()
        val callRequest = chain.call().request()
        val isStreaming = isStreamingRequest(rawRequest, callRequest)
        val isImage = isImageOrPreviewRequest(rawRequest, callRequest)
        val request = if (!isStreaming && !sameOrigin(rawRequest.url, callRequest.url)) {
            stripCrossOriginCredentials(rawRequest, callRequest)
        } else {
            rawRequest
        }
        val authorized = isCleartextAuthorizedForHop(request, callRequest, isStreaming, isImage)
        if (!request.isHttps && !authorized) {
            val connection = chain.connection()
            if (callRequest.isHttps || isStrictHttpsHost(request.url.host) || connection == null ||
                !allowsHttp(connection.socket().inetAddress, connection.route().proxy.type())
            ) {
                val msg = if (isStrictHttpsHost(request.url.host)) {
                    "固定公网接口仅允许 HTTPS，未授权的明文 HTTP 请求已拦截"
                } else {
                    "未授权的公网明文 HTTP 请求已拦截（仅允许局域网直连或已显式授权的服务器/媒体流）"
                }
                throw ProtocolException(msg)
            }
        }
        val response = chain.proceed(request)
        if (request.isHttps && response.isRedirect) {
            val nextUrl = response.header("Location")?.let { request.url.resolve(it) }
            if (nextUrl != null && !nextUrl.isHttps) {
                val allowDowngradeRedirect = (isStreaming || isImage) && !isStrictHttpsHost(nextUrl.host)
                if (!allowDowngradeRedirect) {
                    response.close()
                    throw ProtocolException("拒绝从 HTTPS 重定向到 HTTP")
                }
            }
        }
        return response
    }
}

/** newBuilder() inherits network interceptors from the shared application client. */
fun OkHttpClient.Builder.restrictCleartextToLan(): OkHttpClient.Builder = apply {
    if (MediaNetworkPolicy !in networkInterceptors()) addNetworkInterceptor(MediaNetworkPolicy)
}
