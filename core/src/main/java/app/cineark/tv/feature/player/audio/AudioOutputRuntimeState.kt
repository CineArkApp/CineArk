package app.cineark.tv.feature.player.audio

import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.Format
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.formatChannelLayout
import java.util.Locale

private const val ANDROID_CHANNEL_OUT_DEFAULT = 1

/** 从 Android AudioFormat 声道输出位掩码解析实际输出声道数（无有效掩码返回 0）。 */
fun resolveAudioTrackChannelCount(channelConfig: Int): Int {
    if (channelConfig <= 0 || channelConfig == ANDROID_CHANNEL_OUT_DEFAULT) return 0
    return Integer.bitCount(channelConfig)
}

/** 播放时实际生效的音频输出路径。 */
enum class ActiveAudioOutputPath {
    IEC61937_ACTIVE,
    SYSTEM_PASSTHROUGH,
    SYSTEM_PCM,
    FFMPEG_PCM,
}

/** 音频输出 HUD 视觉语气（区分常规、中性提示与确定降级告警）。 */
enum class AudioOutputHudTone {
    NORMAL,
    INFO,
    WARNING,
}

/** 音频输出运行态快照（供播放信息 HUD 展示实际生效路径与降级原因）。 */
@Immutable
data class AudioOutputRuntimeState(
    val configuredMode: AudioOutputMode,
    val activePath: ActiveAudioOutputPath,
    val carrierLabel: String? = null,
    val fallbackReason: String? = null,
) {
    /** 判定当前音频输出在 HUD 中的视觉语气：仅物理确定降级或配置模式回退时标 WARNING；ARC 播无损提示 INFO。 */
    fun resolveHudTone(
        speedForcedPcm: Boolean = false,
        recoveryForcedPcm: Boolean = false,
        trackEncoding: Int = Format.NO_VALUE,
        routeType: AudioOutputRouteType = AudioOutputRouteType.UNKNOWN,
    ): AudioOutputHudTone {
        if (speedForcedPcm || recoveryForcedPcm) return AudioOutputHudTone.WARNING
        val hasReason = !fallbackReason.isNullOrBlank()
        return when (activePath) {
            ActiveAudioOutputPath.IEC61937_ACTIVE -> AudioOutputHudTone.NORMAL
            ActiveAudioOutputPath.SYSTEM_PASSTHROUGH -> when {
                isNonPassthroughRoute(routeType) -> AudioOutputHudTone.WARNING
                routeType == AudioOutputRouteType.SPDIF && isSpdifUnsupportedEncoding(trackEncoding) ->
                    AudioOutputHudTone.WARNING
                configuredMode == AudioOutputMode.IEC61937 && hasReason -> AudioOutputHudTone.WARNING
                routeType == AudioOutputRouteType.HDMI_ARC && isLosslessHbrEncoding(trackEncoding) ->
                    AudioOutputHudTone.INFO
                else -> AudioOutputHudTone.NORMAL
            }
            ActiveAudioOutputPath.SYSTEM_PCM,
            ActiveAudioOutputPath.FFMPEG_PCM -> {
                if (configuredMode != AudioOutputMode.PCM && hasReason) {
                    AudioOutputHudTone.WARNING
                } else {
                    AudioOutputHudTone.NORMAL
                }
            }
        }
    }

    /** 当前音频输出是否处于倍速临时切 PCM 或确定降级状态。 */
    fun isDegraded(
        speedForcedPcm: Boolean = false,
        recoveryForcedPcm: Boolean = false,
        trackEncoding: Int = Format.NO_VALUE,
        routeType: AudioOutputRouteType = AudioOutputRouteType.UNKNOWN,
    ): Boolean = resolveHudTone(
        speedForcedPcm = speedForcedPcm,
        recoveryForcedPcm = recoveryForcedPcm,
        trackEncoding = trackEncoding,
        routeType = routeType,
    ) == AudioOutputHudTone.WARNING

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

    /**
     * 格式化播放信息 HUD「输出」行的详细硬件输出链路（含封装/位深/采样率/实际输出声道数、真实路由口与降级原因）。
     * - 仅真 IEC 61937 裸流直发才称「源码直通」；
     * - 走系统 AudioTrack 输出压缩流时按实际路由口诚实区分「交给系统」「系统解码」「系统转码」，杜绝误导。
     */
    fun formatDetailedHudOutput(
        speedForcedPcm: Boolean = false,
        recoveryForcedPcm: Boolean = false,
        trackEncoding: Int = Format.NO_VALUE,
        trackSampleRate: Int = 0,
        trackChannels: Int = 0,
        routeType: AudioOutputRouteType = AudioOutputRouteType.UNKNOWN,
    ): String {
        val sampleRateLabel = formatOutputSampleRate(trackSampleRate)
        val channelLabel = formatChannelLayout(trackChannels)
        val pcmBitDepthLabel = formatPcmBitDepth(trackEncoding)

        if (speedForcedPcm) {
            val spec = listOfNotNull(pcmBitDepthLabel, sampleRateLabel).joinToString(" ").ifBlank { null }
            return buildString {
                append(listOfNotNull("软解 PCM", spec, channelLabel).joinToString(" · "))
                append("（倍速临时切换）")
            }
        }
        if (recoveryForcedPcm) {
            val spec = listOfNotNull(pcmBitDepthLabel, sampleRateLabel).joinToString(" ").ifBlank { null }
            return buildString {
                append(listOfNotNull("软解 PCM", spec, channelLabel).joinToString(" · "))
                append("（异常自动降级）")
            }
        }

        return when (activePath) {
            ActiveAudioOutputPath.IEC61937_ACTIVE -> {
                val normalizedCarrier = normalizeIecCarrierLabel(carrierLabel)
                if (normalizedCarrier != null) {
                    val carrierHasChannel = Regex("""\b\d+ch\b""", RegexOption.IGNORE_CASE).containsMatchIn(normalizedCarrier)
                    val fallbackCh = if (carrierHasChannel) null else trackChannels.takeIf { it > 0 }?.let { "${it}ch" }
                    listOfNotNull("IEC 源码直通", normalizedCarrier, fallbackCh).joinToString(" · ")
                } else {
                    val ch = trackChannels.takeIf { it > 0 }?.let { "${it}ch" }
                    listOfNotNull("IEC 源码直通", sampleRateLabel, ch).joinToString(" · ")
                }
            }
            ActiveAudioOutputPath.SYSTEM_PASSTHROUGH -> {
                val reason = fallbackReason?.takeIf { it.isNotBlank() }
                val explicitIecReason = if (configuredMode == AudioOutputMode.IEC61937) reason else null
                when {
                    isNonPassthroughRoute(routeType) -> {
                        val prefix = nonPassthroughDecodePrefix(routeType)
                        listOfNotNull(prefix, sampleRateLabel, channelLabel).joinToString(" · ")
                    }
                    routeType == AudioOutputRouteType.SPDIF && isSpdifUnsupportedEncoding(trackEncoding) -> {
                        val limitNote = if (isLosslessHbrEncoding(trackEncoding)) {
                            "不支持无损"
                        } else {
                            "不支持 DD+"
                        }
                        val base = listOfNotNull("光纤输出", sampleRateLabel, channelLabel).joinToString(" · ")
                        "$base（$limitNote）"
                    }
                    routeType == AudioOutputRouteType.HDMI_ARC && isLosslessHbrEncoding(trackEncoding) -> {
                        val base = listOfNotNull("HDMI ARC 输出", sampleRateLabel, channelLabel).joinToString(" · ")
                        val note = explicitIecReason ?: "可能转码"
                        "$base（$note）"
                    }
                    else -> {
                        val prefix = digitalOutputPrefix(routeType)
                        val base = listOfNotNull(prefix, sampleRateLabel, channelLabel).joinToString(" · ")
                        if (explicitIecReason != null) "$base（$explicitIecReason）" else base
                    }
                }
            }
            ActiveAudioOutputPath.SYSTEM_PCM -> {
                val spec = listOfNotNull(pcmBitDepthLabel, sampleRateLabel).joinToString(" ").ifBlank { null }
                val base = listOfNotNull("系统 PCM", spec, channelLabel).joinToString(" · ")
                val reason = fallbackReason?.takeIf { it.isNotBlank() }
                if (configuredMode != AudioOutputMode.PCM && reason != null) "$base（$reason）" else base
            }
            ActiveAudioOutputPath.FFMPEG_PCM -> {
                val spec = listOfNotNull(pcmBitDepthLabel, sampleRateLabel).joinToString(" ").ifBlank { null }
                val base = listOfNotNull("软解 PCM", spec, channelLabel).joinToString(" · ")
                val reason = fallbackReason?.takeIf { it.isNotBlank() }
                if (configuredMode != AudioOutputMode.PCM && reason != null) "$base（$reason）" else base
            }
        }
    }

    private companion object {
        private const val ENCODING_DTS_UHD_P2 = 30

        private fun isLosslessHbrEncoding(encoding: Int): Boolean =
            encoding == C.ENCODING_DOLBY_TRUEHD ||
                encoding == C.ENCODING_DTS_HD ||
                encoding == ENCODING_DTS_UHD_P2

        private fun isSpdifUnsupportedEncoding(encoding: Int): Boolean =
            isLosslessHbrEncoding(encoding) ||
                encoding == C.ENCODING_E_AC3 ||
                encoding == C.ENCODING_E_AC3_JOC ||
                encoding == C.ENCODING_AC4

        private fun isNonPassthroughRoute(routeType: AudioOutputRouteType): Boolean =
            routeType == AudioOutputRouteType.SPEAKER ||
                routeType == AudioOutputRouteType.BLUETOOTH ||
                routeType == AudioOutputRouteType.WIRED_HEADSET ||
                routeType == AudioOutputRouteType.USB

        private fun nonPassthroughDecodePrefix(routeType: AudioOutputRouteType): String = when (routeType) {
            AudioOutputRouteType.SPEAKER -> "扬声器解码"
            AudioOutputRouteType.BLUETOOTH -> "蓝牙解码"
            AudioOutputRouteType.WIRED_HEADSET -> "耳机解码"
            AudioOutputRouteType.USB -> "USB 解码"
            else -> "系统解码"
        }

        private fun digitalOutputPrefix(routeType: AudioOutputRouteType): String = when (routeType) {
            AudioOutputRouteType.HDMI_EARC -> "HDMI eARC 输出"
            AudioOutputRouteType.HDMI_ARC -> "HDMI ARC 输出"
            AudioOutputRouteType.HDMI -> "HDMI 输出"
            AudioOutputRouteType.SPDIF -> "光纤输出"
            else -> "系统输出"
        }
        private fun formatOutputSampleRate(hz: Int): String? {
            if (hz <= 0) return null
            return if (hz % 1000 == 0) {
                "${hz / 1000} kHz"
            } else {
                String.format(Locale.ROOT, "%.1f kHz", hz / 1000.0)
            }
        }

        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        private fun formatPcmBitDepth(encoding: Int): String? = when (encoding) {
            C.ENCODING_PCM_8BIT -> "8-bit"
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> "16-bit"
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "24-bit"
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "32-bit"
            C.ENCODING_PCM_FLOAT -> "Float"
            else -> null
        }

        /** 将 "HBR 192kHz 8ch" / "48kHz 2ch" 规整为 "HBR 192 kHz · 8ch" / "48 kHz · 2ch"。 */
        private fun normalizeIecCarrierLabel(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val spacedKhz = trimmed.replace(Regex("""(\d+(?:\.\d+)?)kHz""", RegexOption.IGNORE_CASE), "$1 kHz")
            val match = Regex("""^(.*?)\s+(\d+ch)$""", RegexOption.IGNORE_CASE).matchEntire(spacedKhz)
            return if (match != null) {
                "${match.groupValues[1].trim()} · ${match.groupValues[2].lowercase(Locale.ROOT)}"
            } else {
                spacedKhz
            }
        }
    }
}
