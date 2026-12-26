package app.cineark.tv.core.data.net

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import java.util.concurrent.TimeUnit

/**
 * 全应用共享的流媒体专用调度器与连接池（与 API/图片队列完全隔离，零逐次建池/线程泄漏）。
 * 保证 `MediaPrefetcher` 预热的 TCP/TLS 连接能被 `PlayerController` 直接复用。
 */
object StreamingHttpPool {
    internal val sharedStreamingDispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 6
        }
    }

    internal val sharedStreamingConnectionPool: ConnectionPool by lazy {
        ConnectionPool(6, 5, TimeUnit.MINUTES)
    }
}
