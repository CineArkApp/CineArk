package app.cineark.tv.core.settings

/**
 * 音频输出三档模式：
 * - [IEC61937]：FFmpeg `spdif` 封装为标准 IEC61937 源码直通，保留 DTS-HD MA / TrueHD 无损（仅 TV 端开放）；
 * - [SYSTEM]：Android 系统原生输出，不支持的音轨自动软解；
 * - [PCM]：FFmpeg 全程软解为多声道 PCM，适合内置喇叭、耳机及排障。
 */
enum class AudioOutputMode(
    val prefValue: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val description: String,
) {
    IEC61937(
        prefValue = "iec61937",
        label = "IEC 源码直通",
        shortLabel = "IEC 直通",
        subtitle = "HDMI / 光纤功放直通无损音轨",
        description = "直通 DTS-HD MA / TrueHD 等无损音轨；非 HDMI 或光纤输出时自动降级。",
    ),
    SYSTEM(
        prefValue = "system",
        label = "系统直通",
        shortLabel = "系统直通",
        subtitle = "系统原生输出，不支持的格式自动软解",
        description = "交由系统原生输出，不支持的音轨自动转为软解。",
    ),
    PCM(
        prefValue = "pcm",
        label = "PCM 软解",
        shortLabel = "PCM 软解",
        subtitle = "全程软解，适合自带扬声器、耳机或无声排查",
        description = "将所有音轨软解为 PCM 输出，兼容耳机、蓝牙与倍速播放。",
    ),
    ;

    fun labelFor(isTv: Boolean): String = when (this) {
        IEC61937 -> label
        SYSTEM -> if (isTv) label else "系统默认"
        PCM -> if (isTv) label else "软件解码"
    }

    fun shortLabelFor(isTv: Boolean): String = when (this) {
        IEC61937 -> shortLabel
        SYSTEM -> if (isTv) shortLabel else "系统默认"
        PCM -> if (isTv) shortLabel else "软件解码"
    }

    fun subtitleFor(isTv: Boolean): String = when (this) {
        IEC61937 -> "HDMI / 光纤功放直通无损音轨"
        SYSTEM -> "系统原生输出，不支持的格式自动软解"
        PCM -> if (isTv) "全程软解，适合自带扬声器、耳机或无声排查" else "全程软解，适合耳机、蓝牙或无声排查"
    }

    fun descriptionFor(isTv: Boolean): String = when (this) {
        IEC61937 -> description
        SYSTEM -> "交由系统原生输出，不支持的音轨自动转为软解。"
        PCM -> "将所有音轨软解为 PCM 输出，兼容耳机、蓝牙与倍速播放。"
    }

    companion object {
        fun defaultForPlatform(isTv: Boolean): AudioOutputMode = if (isTv) IEC61937 else SYSTEM

        fun entriesForPlatform(isTv: Boolean): List<AudioOutputMode> =
            if (isTv) entries else listOf(SYSTEM, PCM)

        fun effectiveForPlatform(mode: AudioOutputMode, isTv: Boolean): AudioOutputMode =
            if (!isTv && mode == IEC61937) SYSTEM else mode

        fun fromPrefValueOrNull(raw: String?): AudioOutputMode? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.prefValue == normalized }
        }

        fun fromPrefValue(raw: String?, isTv: Boolean): AudioOutputMode =
            fromPrefValueOrNull(raw) ?: defaultForPlatform(isTv)
    }
}
