package app.cineark.tv.feature.player.audio

import androidx.compose.runtime.Immutable

/**
 * 音频输出三档模式（Design A，无老配置兼容）：
 * - [IEC61937]：FFmpeg `spdif` 封装为标准 IEC61937 源码直通，保留 DTS-HD MA / TrueHD 无损；
 * - [SYSTEM]：Android 系统原生直通，兼容性优先；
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
        subtitle = "HDMI 功放 / 回音壁（极光盒子推荐，保留 DTS-HD MA / TrueHD 无损）",
        description = "通过 IEC61937 封装直通无损高清音轨（DTS-HD MA / TrueHD / Atmos）。非 HDMI/SPDIF 设备自动避让并降级，防止白噪音。",
    ),
    SYSTEM(
        prefValue = "system",
        label = "系统直通",
        shortLabel = "系统直通",
        subtitle = "Android 原生直通（常规电视 / 兼容优先，不支持的音轨自动软解）",
        description = "交由系统 AudioTrack 原生直通，不支持直通的格式自动回退 FFmpeg 软解。",
    ),
    PCM(
        prefValue = "pcm",
        label = "PCM 软解",
        shortLabel = "PCM 软解",
        subtitle = "FFmpeg 全程软解为多声道 PCM（电视自带喇叭 / 耳机 / 解决无声）",
        description = "使用内置 FFmpeg 将所有音轨软解为 PCM 输出，兼容耳机、蓝牙与倍速播放。",
    ),
    ;

    companion object {
        fun defaultForPlatform(isTv: Boolean): AudioOutputMode = if (isTv) IEC61937 else SYSTEM

        fun fromPrefValueOrNull(raw: String?): AudioOutputMode? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.prefValue == normalized }
        }

        fun fromPrefValue(raw: String?, isTv: Boolean): AudioOutputMode =
            fromPrefValueOrNull(raw) ?: defaultForPlatform(isTv)
    }
}

/** 播放时实际生效的音频输出路径。 */
enum class ActiveAudioOutputPath {
    IEC61937_ACTIVE,
    SYSTEM_PASSTHROUGH,
    FFMPEG_PCM,
}

/** 音频输出运行态快照（供播放信息 HUD 展示实际生效路径与降级原因）。 */
@Immutable
data class AudioOutputRuntimeState(
    val configuredMode: AudioOutputMode,
    val activePath: ActiveAudioOutputPath,
    val carrierLabel: String? = null,
    val fallbackReason: String? = null,
) {
    fun formatHudSummary(
        speedForcedPcm: Boolean = false,
        recoveryForcedPcm: Boolean = false,
    ): String {
        if (speedForcedPcm) return "FFmpeg 软解 PCM（倍速临时切换）"
        if (recoveryForcedPcm) return "FFmpeg 软解 PCM（异常自动降级）"
        return when (activePath) {
            ActiveAudioOutputPath.IEC61937_ACTIVE -> {
                val carrier = carrierLabel?.takeIf { it.isNotBlank() }
                if (carrier != null) "IEC 源码直通 · $carrier" else "IEC 源码直通"
            }
            ActiveAudioOutputPath.SYSTEM_PASSTHROUGH -> {
                val reason = fallbackReason?.takeIf { it.isNotBlank() }
                if (configuredMode == AudioOutputMode.IEC61937 && reason != null) {
                    "系统直通（$reason）"
                } else {
                    "系统直通"
                }
            }
            ActiveAudioOutputPath.FFMPEG_PCM -> {
                val reason = fallbackReason?.takeIf { it.isNotBlank() }
                if (configuredMode != AudioOutputMode.PCM && reason != null) {
                    "FFmpeg 软解 PCM（$reason）"
                } else {
                    "FFmpeg 软解 PCM"
                }
            }
        }
    }
}
