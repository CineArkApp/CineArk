package app.cineark.tv.core.data.net

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Enumeration

/** 电视局域网 IP（优先活跃网卡 192.168./10./172.16-31 私有段；失败回 127.0.0.1）。 */
fun localLanIpAddress(): String {
    val fallback = runCatching { InetAddress.getByName(null).hostAddress }.getOrNull() ?: "127.0.0.1"
    val candidates = runCatching {
        val list = mutableListOf<String>()
        val ifaces: Enumeration<NetworkInterface> = NetworkInterface.getNetworkInterfaces()
        while (ifaces.hasMoreElements()) {
            val iface = ifaces.nextElement()
            if (runCatching { !iface.isUp || iface.isLoopback }.getOrDefault(false)) continue
            val addrs: Enumeration<InetAddress> = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    addr.hostAddress?.let { list.add(it) }
                }
            }
        }
        list
    }.getOrDefault(emptyList())
    return candidates.firstOrNull { ip ->
        ip.startsWith("192.168.") || ip.startsWith("10.") || isPrivate172(ip)
    } ?: candidates.firstOrNull() ?: fallback
}

private fun isPrivate172(ip: String): Boolean {
    if (!ip.startsWith("172.")) return false
    val second = ip.removePrefix("172.").substringBefore('.').toIntOrNull() ?: return false
    return second in 16..31
}
