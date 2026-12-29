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

/** 显式标记用户已为该媒体服务器授权放行明文 HTTP、代理访问及 HTTPS→HTTP 跨协议直链重定向。 */
object AllowServerCleartextTag

fun Request.Builder.allowServerCleartextIf(enabled: Boolean): Request.Builder = apply {
    if (enabled) tag(AllowServerCleartextTag::class.java, AllowServerCleartextTag)
}

/** Check the connected peer before sending HTTP headers or body, including on each redirect. */
internal object MediaNetworkPolicy : Interceptor {
    @Volatile
    private var allowedCleartextOrigins: Set<String> = emptySet()

    internal fun updateAllowedCleartextOrigins(urls: Collection<String>) {
        if (urls.isEmpty()) {
            allowedCleartextOrigins = emptySet()
            return
        }
        val next = LinkedHashSet<String>(urls.size * 2)
        for (raw in urls) {
            val parsed = raw.trim().toHttpUrlOrNull() ?: continue
            val host = parsed.host.lowercase()
            next += "${parsed.scheme.lowercase()}://$host:${parsed.port}"
            if (parsed.scheme.equals("http", ignoreCase = true)) {
                next += "http://$host:${parsed.port}"
            }
        }
        allowedCleartextOrigins = next
    }

    internal fun isOriginAllowedCleartext(url: HttpUrl): Boolean {
        val origins = allowedCleartextOrigins
        if (origins.isEmpty()) return false
        return "${url.scheme.lowercase()}://${url.host.lowercase()}:${url.port}" in origins
    }

    internal fun allowsHttp(address: InetAddress?, proxy: Proxy.Type): Boolean {
        if (proxy != Proxy.Type.DIRECT || address == null) return false
        return address.isLoopbackAddress || address.isLinkLocalAddress ||
            (address is Inet4Address && address.isSiteLocalAddress) ||
            (address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc)
    }

    private fun isServerCleartextAuthorized(request: Request, callRequest: Request): Boolean =
        request.tag(AllowServerCleartextTag::class.java) != null ||
            callRequest.tag(AllowServerCleartextTag::class.java) != null ||
            isOriginAllowedCleartext(request.url) ||
            isOriginAllowedCleartext(callRequest.url)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val callRequest = chain.call().request()
        val authorized = isServerCleartextAuthorized(request, callRequest)
        if (!request.isHttps && !authorized) {
            val connection = chain.connection()
            if (callRequest.isHttps || connection == null ||
                !allowsHttp(connection.socket().inetAddress, connection.route().proxy.type())
            ) {
                throw ProtocolException("仅局域网直连允许 HTTP，请使用 HTTPS 地址（或在该服务器线路设置中开启明文 HTTP）")
            }
        }
        val response = chain.proceed(request)
        if (!authorized && request.isHttps && response.isRedirect &&
            response.header("Location")?.let { request.url.resolve(it) }?.isHttps == false
        ) {
            response.close()
            throw ProtocolException("拒绝从 HTTPS 重定向到 HTTP")
        }
        return response
    }
}

/** newBuilder() inherits network interceptors from the shared application client. */
fun OkHttpClient.Builder.restrictCleartextToLan(): OkHttpClient.Builder = apply {
    if (MediaNetworkPolicy !in networkInterceptors()) addNetworkInterceptor(MediaNetworkPolicy)
}
