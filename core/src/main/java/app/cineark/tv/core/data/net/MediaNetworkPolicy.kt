package app.cineark.tv.core.data.net

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ProtocolException
import java.net.Proxy

/** Check the connected peer before sending HTTP headers or body, including on each redirect. */
internal object MediaNetworkPolicy : Interceptor {
    internal fun allowsHttp(address: InetAddress?, proxy: Proxy.Type): Boolean {
        if (proxy != Proxy.Type.DIRECT || address == null) return false
        return address.isLoopbackAddress || address.isLinkLocalAddress ||
            (address is Inet4Address && address.isSiteLocalAddress) ||
            (address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.isHttps) {
            val connection = chain.connection()
            if (chain.call().request().isHttps || connection == null ||
                !allowsHttp(connection.socket().inetAddress, connection.route().proxy.type())
            ) {
                throw ProtocolException("仅局域网直连允许 HTTP，请使用 HTTPS 地址")
            }
        }
        val response = chain.proceed(request)
        if (request.isHttps && response.isRedirect &&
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
