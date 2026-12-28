package app.cineark.tv.feature.player

import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.formatVideoResolutionBadge
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.server.formatTrackLanguageName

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
    val isDv = isDolbyVisionStreamRaw(vFmt?.sampleMimeType, vFmt?.codecs)
    val vCodec = formatVideoCodecLabel(
        mimeType = vFmt?.sampleMimeType,
        codecs = vFmt?.codecs,
        dvFallbackActive = dvFallbackActive,
    )
    val dvProfile = extractDvProfileFromCodecs(vFmt?.codecs)
    val vBaseCodec = if (isDv || dvFallbackActive) resolveDvBaseCodec(vFmt?.codecs) else null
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
        audioOutputSummary = audioOutputSummary,
        dvProfile = dvProfile,
        dvFallbackActive = dvFallbackActive,
        videoBaseCodec = vBaseCodec,
        dvRuntimeState = dvRuntimeState,
    )
    return stats to combinedBitrate
}
