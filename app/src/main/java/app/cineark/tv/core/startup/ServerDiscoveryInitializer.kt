package app.cineark.tv.core.startup

import android.content.Context
import androidx.startup.Initializer
import app.cineark.tv.feature.server.discovery.LanServerDiscovery

/**
 * androidx.startup 初始化器（清单 InitializationProvider meta-data 注册）。
 * 启动时发起一次有界（3 秒窗口、每协议最多 16 包）的局域网媒体服务器发现，探测结束自动释放 socket；
 * 返回单例供 `MainViewModel.discovered` 订阅，亦可按需调用 `start()` 重扫或 `stop()` 主动取消。
 */
class ServerDiscoveryInitializer : Initializer<LanServerDiscovery> {

    override fun create(context: Context): LanServerDiscovery {
        val discovery = LanServerDiscovery()
        runCatching { discovery.start() }
        return discovery
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
