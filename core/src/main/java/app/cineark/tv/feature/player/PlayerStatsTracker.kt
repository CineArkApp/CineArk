package app.cineark.tv.feature.player

import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.formatVideoResolutionBadge
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.server.formatTrackLanguageName

/** 视频解码方式（HUD 展示硬件解码 / 软件解码，不暴露底层解码器名）。 */
enum class VideoDecodeMode {
    UNKNOWN,
    HARDWARE,
    SOFTWARE,
}

/** 播放中实时媒体信息（供左上角播放信息 HUD 与 OSD 技术徽章展示）。 */
@androidx.compose.runtime.Immutable
data class PlayerMediaStats(
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoCodec: String? = null,
    val videoFps: Float = 0f,
    val audioCodec: String? = null,
    val audioChannels: Int = 0,
    val audioSampleRate: Int = 0,
    val audioLanguage: String? = null,
    val streamContainer: String = "",
    val directPlay: Boolean = true,
    val audioOutputSummary: String = "系统直通",
    val dvProfile: String? = null,
    val dvFallbackActive: Boolean = false,
    val videoBaseCodec: String? = null,
    val dvRuntimeState: DolbyVisionRuntimeState = DolbyVisionRuntimeState(),
    val videoBitrateBps: Long = 0L,
    val audioBitrateBps: Long = 0L,
    val audioIsAtmos: Boolean = false,
    val videoBitDepth: Int = 0,
    val videoColorSpace: Int = Format.NO_VALUE,
    val videoColorTransfer: Int = Format.NO_VALUE,
    val videoColorRange: Int = Format.NO_VALUE,
    val videoDecodeMode: VideoDecodeMode = VideoDecodeMode.UNKNOWN,
    val audioOutputState: AudioOutputRuntimeState? = null,
    val audioSpeedForcedPcm: Boolean = false,
    val audioRecoveryForcedPcm: Boolean = false,
    val audioTrackEncoding: Int = Format.NO_VALUE,
    val audioTrackSampleRate: Int = 0,
    val audioTrackChannels: Int = 0,
    val audioOutputRoute: AudioOutputRouteType = AudioOutputRouteType.UNKNOWN,
    val transcodeReasons: List<String> = emptyList(),
)

internal fun resolveDvBaseCodec(codecs: String?): String {
    val lowered = codecs?.lowercase().orEmpty()
    return when {
        "dvav" in lowered || "dva1" in lowered -> "AVC"
        "dav1" in lowered -> "AV1"
        else -> "HEVC"
    }
}

private fun isDolbyVisionStreamRaw(mimeType: String?, codecs: String?): Boolean {
    val raw = listOfNotNull(mimeType, codecs).joinToString(" ").lowercase()
    return "dolby-vision" in raw ||
        "dvhe" in raw ||
        "dvh1" in raw ||
        "dvav" in raw ||
        "dva1" in raw ||
        "dav1" in raw
}

/** 将视频 MIME / codecs 转换为简洁可读编码名（含杜比视界 Profile 与基础层降级标记）。 */
internal fun formatVideoCodecLabel(
    mimeType: String?,
    codecs: String?,
    dvFallbackActive: Boolean = false,
): String? {
    val raw = listOfNotNull(mimeType, codecs).joinToString(" ").lowercase()
    return when {
        isDolbyVisionStreamRaw(mimeType, codecs) -> {
            val runtimeProfile = extractDvProfileFromCodecs(codecs)
            val base = resolveDvBaseCodec(codecs)
            if (dvFallbackActive) {
                if (runtimeProfile != null) "DV P$runtimeProfile→$base" else "DV→$base"
            } else {
                if (runtimeProfile != null) "DV P$runtimeProfile" else "DV"
            }
        }
        "hevc" in raw || "h265" in raw || "hvc1" in raw || "hev1" in raw -> "HEVC"
        "avc" in raw || "h264" in raw -> "H.264"
        "av01" in raw || "av1" in raw -> "AV1"
        "vp9" in raw || "vp09" in raw -> "VP9"
        "mpeg2" in raw -> "MPEG2"
        !mimeType.isNullOrBlank() -> mimeType.substringAfterLast('/').uppercase()
        else -> null
    }
}

/** 供播放信息 HUD 展示的视频编码标签：优先服务端精确 Profile（如 7.6），其次运行时主 Profile（如 7）。 */
fun formatHudVideoCodec(
    stats: PlayerMediaStats,
    serverDvProfile: String?,
): String? {
    val effectiveProfile = normalizeDvProfile(serverDvProfile) ?: normalizeDvProfile(stats.dvProfile)
    val base = stats.videoBaseCodec
        ?: stats.videoCodec?.takeIf { it in setOf("HEVC", "H.264", "AVC", "AV1") }
        ?: "HEVC"
    val dvPath = stats.dvRuntimeState.activePath
    val isDvStream = stats.dvFallbackActive ||
        dvPath != ActiveDvOutputPath.NATIVE ||
        isDolbyVisionCodecLabel(stats.videoCodec) ||
        effectiveProfile != null
    return when {
        dvPath == ActiveDvOutputPath.CONVERTED_P81 && isDvStream -> {
            if (effectiveProfile != null) "DV P$effectiveProfile→P8.1 ($base)" else "DV→P8.1 ($base)"
        }
        dvPath == ActiveDvOutputPath.CONVERTED_HDR10 && isDvStream -> {
            if (effectiveProfile != null) "DV P$effectiveProfile→HDR10 ($base)" else "DV→HDR10 ($base)"
        }
        (stats.dvFallbackActive || dvPath == ActiveDvOutputPath.FALLBACK_HDR10) && isDvStream -> {
            if (effectiveProfile != null) "DV P$effectiveProfile→$base" else "DV→$base"
        }
        effectiveProfile != null -> "DV P$effectiveProfile ($base)"
        else -> stats.videoCodec
    }
}

/**
 * 供播放器 OSD 展示的分辨率徽章：优先根据实时解码宽高判定（兼容 2.39:1 切黑边宽银幕、4:3 与竖屏），
 * 尺寸尚未就绪或低于 720p 时再回退当前版本/条目元数据标签。
 */
fun resolvePlayerResolutionBadge(
    videoWidth: Int,
    videoHeight: Int,
    activeVersionResolution: String?,
    itemResolution: String?,
    hasVersions: Boolean,
): String? =
    formatVideoResolutionBadge(videoWidth, videoHeight, fallbackToRawHeight = false)
        ?: activeVersionResolution?.trim()?.takeIf { it.isNotEmpty() }
        ?: if (!hasVersions) itemResolution?.trim()?.takeIf { it.isNotEmpty() } else null

/** 从 ExoPlayer 当前已选轨道提取实时媒体统计与合并码率。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun extractSelectedPlayerMediaStats(
    player: ExoPlayer,
    source: PlaySource?,
    dvFallbackActive: Boolean,
    audioOutputSummary: String,
    dvRuntimeState: DolbyVisionRuntimeState = DolbyVisionRuntimeState(),
    videoDecodeMode: VideoDecodeMode = VideoDecodeMode.UNKNOWN,
    audioOutputState: AudioOutputRuntimeState? = null,
    audioSpeedForcedPcm: Boolean = false,
    audioRecoveryForcedPcm: Boolean = false,
    audioTrackEncoding: Int = Format.NO_VALUE,
    audioTrackSampleRate: Int = 0,
    audioTrackChannels: Int = 0,
    audioOutputRoute: AudioOutputRouteType = AudioOutputRouteType.UNKNOWN,
): Pair<PlayerMediaStats, Long?> {
    val vs = player.videoSize
    var vFmt: Format? = null
    var aFmt: Format? = null
    for (group in player.currentTracks.groups) {
        if (group.type == C.TRACK_TYPE_VIDEO && vFmt == null) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    vFmt = group.getTrackFormat(i)
                    break
                }
            }
        } else if (group.type == C.TRACK_TYPE_AUDIO && aFmt == null) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    aFmt = group.getTrackFormat(i)
                    break
                }
            }
        }
    }
    val runtimeVideoFmt = player.videoFormat
    val runtimeAudioFmt = player.audioFormat
    val effVideoFmt = vFmt ?: runtimeVideoFmt
    val effAudioFmt = aFmt ?: runtimeAudioFmt
    val isDv = isDolbyVisionStreamRaw(effVideoFmt?.sampleMimeType, effVideoFmt?.codecs)
    val vCodec = formatVideoCodecLabel(
        mimeType = effVideoFmt?.sampleMimeType,
        codecs = effVideoFmt?.codecs,
        dvFallbackActive = dvFallbackActive,
    )
    val dvProfile = extractDvProfileFromCodecs(effVideoFmt?.codecs)
    val vBaseCodec = if (isDv || dvFallbackActive) resolveDvBaseCodec(effVideoFmt?.codecs) else null
    val aCodec = formatAudioCodecLabel(effAudioFmt?.sampleMimeType, effAudioFmt?.codecs)
    val audioIsAtmos = effAudioFmt?.sampleMimeType == MimeTypes.AUDIO_E_AC3_JOC ||
        runtimeAudioFmt?.sampleMimeType == MimeTypes.AUDIO_E_AC3_JOC ||
        effAudioFmt?.codecs?.contains("ec+3", ignoreCase = true) == true ||
        runtimeAudioFmt?.codecs?.contains("ec+3", ignoreCase = true) == true ||
        effAudioFmt?.label?.contains("atmos", ignoreCase = true) == true ||
        runtimeAudioFmt?.label?.contains("atmos", ignoreCase = true) == true
    val videoBitrate = vFmt?.bitrate?.takeIf { it > 0 }
        ?: runtimeVideoFmt?.bitrate?.takeIf { it > 0 }
        ?: Format.NO_VALUE
    val audioBitrate = aFmt?.bitrate?.takeIf { it > 0 }
        ?: runtimeAudioFmt?.bitrate?.takeIf { it > 0 }
        ?: Format.NO_VALUE
    val hasVideoTrack = effVideoFmt != null || vs.width > 0 || vs.height > 0
    val combinedBitrate = resolveDetectedCombinedBitrateBps(
        hasVideoTrack = hasVideoTrack,
        videoBitrate = videoBitrate,
        audioBitrate = audioBitrate,
    )
    val trackColor = vFmt?.colorInfo
    val runtimeColor = runtimeVideoFmt?.colorInfo
    val videoFps = vFmt?.frameRate?.takeIf { it.isFinite() && it > 0f }
        ?: runtimeVideoFmt?.frameRate?.takeIf { it.isFinite() && it > 0f }
        ?: 0f
    val stats = PlayerMediaStats(
        videoWidth = if (vs.width > 0) vs.width else (effVideoFmt?.width?.coerceAtLeast(0) ?: 0),
        videoHeight = if (vs.height > 0) vs.height else (effVideoFmt?.height?.coerceAtLeast(0) ?: 0),
        videoCodec = vCodec,
        videoFps = videoFps,
        audioCodec = aCodec,
        audioChannels = aFmt?.channelCount?.takeIf { it > 0 }
            ?: runtimeAudioFmt?.channelCount?.takeIf { it > 0 }
            ?: 0,
        audioSampleRate = aFmt?.sampleRate?.takeIf { it > 0 }
            ?: runtimeAudioFmt?.sampleRate?.takeIf { it > 0 }
            ?: 0,
        audioLanguage = formatTrackLanguageName(aFmt?.language ?: runtimeAudioFmt?.language),
        streamContainer = source?.container.orEmpty(),
        directPlay = source?.directPlay ?: true,
        audioOutputSummary = audioOutputSummary,
        dvProfile = dvProfile,
        dvFallbackActive = dvFallbackActive,
        videoBaseCodec = vBaseCodec,
        dvRuntimeState = dvRuntimeState,
        videoBitrateBps = videoBitrate.takeIf { it > 0 }?.toLong() ?: 0L,
        audioBitrateBps = audioBitrate.takeIf { it > 0 }?.toLong() ?: 0L,
        audioIsAtmos = audioIsAtmos,
        videoBitDepth = trackColor?.lumaBitdepth?.takeIf { it > 0 }
            ?: runtimeColor?.lumaBitdepth?.takeIf { it > 0 }
            ?: 0,
        videoColorSpace = trackColor?.colorSpace?.takeIf { it != Format.NO_VALUE }
            ?: runtimeColor?.colorSpace
            ?: Format.NO_VALUE,
        videoColorTransfer = trackColor?.colorTransfer?.takeIf { it != Format.NO_VALUE }
            ?: runtimeColor?.colorTransfer
            ?: Format.NO_VALUE,
        videoColorRange = trackColor?.colorRange?.takeIf { it != Format.NO_VALUE }
            ?: runtimeColor?.colorRange
            ?: Format.NO_VALUE,
        videoDecodeMode = videoDecodeMode,
        audioOutputState = audioOutputState,
        audioSpeedForcedPcm = audioSpeedForcedPcm,
        audioRecoveryForcedPcm = audioRecoveryForcedPcm,
        audioTrackEncoding = audioTrackEncoding,
        audioTrackSampleRate = audioTrackSampleRate,
        audioTrackChannels = audioTrackChannels,
        audioOutputRoute = audioOutputRoute,
        transcodeReasons = source?.transcodeReasons.orEmpty(),
    )
    return stats to combinedBitrate
}
