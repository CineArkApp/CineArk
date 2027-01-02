package app.cineark.tv.core.data.net

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * 全应用共享的流媒体专用调度器与连接池（与 API/图片队列完全隔离，零逐次建池/线程泄漏）。
 * 保证 `MediaPrefetcher` 预热的 TCP/TLS 连接能被 `PlayerController` 直接复用。
 */
object StreamingHttpPool {
    private const val CONSCRYPT_FACTORY_CLASS = "com.android.org.conscrypt.OpenSSLSocketFactoryImpl"
    private const val CONSCRYPT_HELPER_CLASS = "com.android.org.conscrypt.Conscrypt"

    private val fdFactoryLock = Any()
    private val fdFactoryCache = WeakHashMap<X509TrustManager, SSLSocketFactory>()
    private val fdAttempted = AtomicBoolean(false)
    @Volatile
    private var fdSupported: Boolean = true

    val sharedStreamingDispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 6
        }
    }

    val sharedStreamingConnectionPool: ConnectionPool by lazy {
        ConnectionPool(6, 5, TimeUnit.MINUTES)
    }

    /**
     * 在 Android 11+ Conscrypt 环境下，为流媒体派生独立的 `ConscryptFileDescriptorSocket` 工厂
     * （原生 BoringSSL `SSL_read` 直读 fd，跳过 `ConscryptEngineSocket` 的 Java `SocketInputStream`
     * + `DirectByteBuffer`/BIO 多次拷贝）；若被系统 hidden-API 拦截或非 Conscrypt 环境则静默返回 `null` 回退默认实现。
     * 按 `X509TrustManager` 实例缓存，保证预取/播放/预告片共享同一 `SSLSocketFactory` 实例以复用连接池。
     */
    internal fun resolveConscryptFdSslSocketFactory(
        baseClient: OkHttpClient,
        onDiagnostic: ((String) -> Unit)? = null,
    ): Pair<SSLSocketFactory, X509TrustManager>? {
        if (!fdSupported) return null
        val baseFactory = runCatching { baseClient.sslSocketFactory }.getOrNull() ?: return null
        if (baseFactory.javaClass.name != CONSCRYPT_FACTORY_CLASS) return null
        val trustManager = runCatching { baseClient.x509TrustManager }.getOrNull() ?: return null
        synchronized(fdFactoryLock) {
            if (!fdSupported) return null
            fdFactoryCache[trustManager]?.let { return it to trustManager }
            val result = runCatching {
                val ctx = SSLContext.getInstance("TLS")
                ctx.init(null, arrayOf<TrustManager>(trustManager), null)
                val freshFactory = ctx.socketFactory
                if (!tryDisableConscryptEngineSocket(freshFactory)) {
                    throw UnsupportedOperationException("setUseEngineSocket unavailable")
                }
                freshFactory
            }
            return result.fold(
                onSuccess = { factory ->
                    fdFactoryCache[trustManager] = factory
                    if (fdAttempted.compareAndSet(false, true)) {
                        onDiagnostic?.invoke("Conscrypt fd-socket enabled for streaming")
                    }
                    factory to trustManager
                },
                onFailure = { err ->
                    fdSupported = false
                    if (fdAttempted.compareAndSet(false, true)) {
                        onDiagnostic?.invoke("Conscrypt fd-socket fallback to engine socket: ${err.javaClass.simpleName}: ${err.message}")
                    }
                    null
                },
            )
        }
    }

    internal fun tryDisableConscryptEngineSocket(factory: SSLSocketFactory): Boolean {
        val helperAttempt = runCatching {
            val helper = Class.forName(CONSCRYPT_HELPER_CLASS)
            val method = helper.getMethod("setUseEngineSocket", SSLSocketFactory::class.java, Boolean::class.javaPrimitiveType)
            method.invoke(null, factory, false)
            true
        }
        if (helperAttempt.getOrDefault(false)) return true
        val directAttempt = runCatching {
            val method = factory.javaClass.getMethod("setUseEngineSocket", Boolean::class.javaPrimitiveType)
            method.invoke(factory, false)
            true
        }
        return directAttempt.getOrDefault(false)
    }
}
