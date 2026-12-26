package app.cineark.tv.feature.player

import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.feature.server.PlaySource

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
    val usingFfmpegAudio: Boolean = false,
)


/** 将视频 MIME / codecs 转换为简洁可读编码名（含杜比视界基础层降级标记）。 */
internal fun formatVideoCodecLabel(
    mimeType: String?,
    codecs: String?,
    dvFallbackActive: Boolean = false,
): String? {
    val raw = listOfNotNull(mimeType, codecs).joinToString(" ").lowercase()
    return when {
        "dolby-vision" in raw || "dvhe" in raw || "dvh1" in raw || "dvav" in raw || "dva1" in raw -> {
            if (dvFallbackActive) {
                if ("dvav" in raw || "dva1" in raw) "DV→AVC" else "DV→HEVC"
            } else {
                "DV"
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

/** 从 ExoPlayer 当前已选轨道提取实时媒体统计与合并码率。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun extractSelectedPlayerMediaStats(
    player: ExoPlayer,
    source: PlaySource?,
    dvFallbackActive: Boolean,
    usingFfmpegAudio: Boolean,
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
    val vCodec = formatVideoCodecLabel(
        mimeType = vFmt?.sampleMimeType,
        codecs = vFmt?.codecs,
        dvFallbackActive = dvFallbackActive,
    )
    val aCodec = formatAudioCodecLabel(aFmt?.sampleMimeType, aFmt?.codecs)
    val hasVideoTrack = vFmt != null || vs.width > 0 || vs.height > 0
    val combinedBitrate = resolveDetectedCombinedBitrateBps(
        hasVideoTrack = hasVideoTrack,
        videoBitrate = vFmt?.bitrate ?: Format.NO_VALUE,
        audioBitrate = aFmt?.bitrate ?: Format.NO_VALUE,
    )
    val stats = PlayerMediaStats(
        videoWidth = if (vs.width > 0) vs.width else (vFmt?.width?.coerceAtLeast(0) ?: 0),
        videoHeight = if (vs.height > 0) vs.height else (vFmt?.height?.coerceAtLeast(0) ?: 0),
        videoCodec = vCodec,
        videoFps = vFmt?.frameRate?.takeIf { it > 0f } ?: 0f,
        audioCodec = aCodec,
        audioChannels = aFmt?.channelCount?.takeIf { it > 0 } ?: 0,
        audioSampleRate = aFmt?.sampleRate?.takeIf { it > 0 } ?: 0,
        audioLanguage = formatTrackLanguageName(aFmt?.language),
        streamContainer = source?.container.orEmpty(),
        directPlay = source?.directPlay ?: true,
        usingFfmpegAudio = usingFfmpegAudio,
    )
    return stats to combinedBitrate
}
