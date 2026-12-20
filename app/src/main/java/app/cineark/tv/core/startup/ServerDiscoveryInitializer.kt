package app.cineark.tv.core.startup

import android.content.Context
import androidx.startup.Initializer
import app.cineark.tv.feature.server.discovery.LanServerDiscovery

/**
 * androidx.startup 初始化器（清单 InitializationProvider meta-data 注册）。
 * 启动时发起局域网媒体服务器发现（Jellyfin/Emby 的 UDP 广播 / SSDP）。
 */
class ServerDiscoveryInitializer : Initializer<LanServerDiscovery> {

    override fun create(context: Context): LanServerDiscovery {
        val discovery = LanServerDiscovery()
        discovery.start()
        return discovery
    }

    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}