package app.cineark.tv.feature.player.audio

/** 纯 Kotlin 音频路由设备描述，便于 JVM 单元测试。 */
data class AudioRouteDeviceInfo(
    val type: Int,
    val encodings: Set<Int> = emptySet(),
    val channelCounts: Set<Int> = emptySet(),
    val sampleRates: Set<Int> = emptySet(),
    val productName: String = "",
    val id: Int = 0,
)
