package app.cineark.tv.feature.player.audio

import androidx.compose.runtime.Immutable
import app.cineark.tv.core.settings.AudioOutputMode

/** 播放时实际生效的音频输出路径。 */
enum class ActiveAudioOutputPath {
    IEC61937_ACTIVE,
    SYSTEM_PASSTHROUGH,
    SYSTEM_PCM,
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
            ActiveAudioOutputPath.SYSTEM_PCM -> {
                val reason = fallbackReason?.takeIf { it.isNotBlank() }
                if (configuredMode != AudioOutputMode.PCM && reason != null) {
                    "系统解码 PCM（$reason）"
                } else {
                    "系统解码 PCM"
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
