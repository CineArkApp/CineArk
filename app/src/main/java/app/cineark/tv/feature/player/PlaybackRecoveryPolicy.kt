package app.cineark.tv.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import app.cineark.tv.core.data.net.RequestBackoffException

/** 解码器失败后的自动回退动作。 */
internal enum class DecoderFallbackAction {
    NONE,
    FALLBACK_DOLBY_VISION_TO_BASE,
    EXCLUDE_VIDEO_DECODER,
    FALLBACK_AUDIO_FFMPEG,
}

/** 单次解码失败的结构化上下文（纯 Kotlin 数据结构，便于 JVM 单元测试）。 */
internal data class DecoderFailureContext(
    val errorCode: Int,
    val errorCodeName: String,
    val rendererName: String? = null,
    val rendererMimeType: String? = null,
    val rendererCodecs: String? = null,
    val failedCodecName: String? = null,
    val failedCodecMimeType: String? = null,
    val isVideoDecoderException: Boolean = false,
    val currentVideoCodecLabel: String? = null,
)

private val AUDIO_TRACK_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
)

private val DECODER_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
)

@OptIn(UnstableApi::class)
private val VIDEO_PROCESSING_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED,
    PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
)

private fun isDolbyVisionToken(raw: String?): Boolean {
    val lowered = raw?.lowercase().orEmpty()
    if (lowered.isEmpty()) return false
    return "dolby-vision" in lowered ||
        "dolbyvision" in lowered ||
        "dvhe" in lowered ||
        "dvh1" in lowered ||
        "dvav" in lowered ||
        "dva1" in lowered
}

internal fun isDolbyVisionCodecLabel(label: String?): Boolean {
    val trimmed = label?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    if ("→" in trimmed || "->" in trimmed) return false
    val upper = trimmed.uppercase()
    if (upper == "DV" || upper.startsWith("DV ") || upper.startsWith("DV+")) return true
    return isDolbyVisionToken(trimmed)
}

/**
 * 决策解码失败后的自动回退路径：
 * - 显式音频错误仅走 FFmpeg 音频软解（避免播放杜比视界影片时音轨报错误触发视频 DV 降级）；
 * - 显式视频错误优先执行 DV→基础层（HEVC/AVC）降级，其次排除故障视频硬解，不浪费一次音频 FFmpeg 重试；
 * - 无法明确区分音/视频的解码器错误，保持先 FFmpeg 再 DV 的保守顺序。
 */
@OptIn(UnstableApi::class)
internal fun decideDecoderFallback(
    failure: DecoderFailureContext,
    usePreferFfmpeg: Boolean,
    retriedWithFfmpegFallback: Boolean,
    retriedWithDvFallback: Boolean,
    excludedVideoDecoders: Set<String> = emptySet(),
    maxExcludedVideoDecoders: Int = 2,
): DecoderFallbackAction {
    val isExplicitAudioError = failure.errorCode in AUDIO_TRACK_ERROR_CODES ||
        failure.errorCodeName.contains("AUDIO", ignoreCase = true) ||
        failure.rendererMimeType?.startsWith("audio/", ignoreCase = true) == true ||
        failure.failedCodecMimeType?.startsWith("audio/", ignoreCase = true) == true ||
        failure.rendererName?.contains("Audio", ignoreCase = true) == true
    val isDecoderError = failure.errorCode in DECODER_ERROR_CODES ||
        failure.errorCode in VIDEO_PROCESSING_ERROR_CODES ||
        failure.errorCodeName.contains("DECODER", ignoreCase = true) ||
        failure.errorCodeName.contains("DECODING", ignoreCase = true) ||
        failure.errorCodeName.contains("VIDEO", ignoreCase = true)
    if (!isExplicitAudioError && !isDecoderError) {
        return DecoderFallbackAction.NONE
    }
    val isExplicitVideoError = failure.isVideoDecoderException ||
        failure.rendererMimeType?.startsWith("video/", ignoreCase = true) == true ||
        failure.failedCodecMimeType?.startsWith("video/", ignoreCase = true) == true ||
        failure.rendererName?.contains("Video", ignoreCase = true) == true ||
        failure.errorCode in VIDEO_PROCESSING_ERROR_CODES ||
        failure.errorCodeName.contains("VIDEO", ignoreCase = true)
    val isDolbyVision = !isExplicitAudioError && (
        failure.rendererMimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) ||
            failure.failedCodecMimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) ||
            isDolbyVisionToken(failure.failedCodecName) ||
            isDolbyVisionToken(failure.rendererCodecs) ||
            isDolbyVisionCodecLabel(failure.currentVideoCodecLabel)
        )
    val isVideoError = isExplicitVideoError || isDolbyVision

    if (isExplicitAudioError && !isVideoError) {
        return if (!usePreferFfmpeg && !retriedWithFfmpegFallback) {
            DecoderFallbackAction.FALLBACK_AUDIO_FFMPEG
        } else {
            DecoderFallbackAction.NONE
        }
    }
    if (isVideoError) {
        if (isDolbyVision && !retriedWithDvFallback) {
            return DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE
        }
        val failedName = failure.failedCodecName
        if (!failedName.isNullOrBlank() &&
            failedName !in excludedVideoDecoders &&
            excludedVideoDecoders.size < maxExcludedVideoDecoders &&
            failure.errorCode != PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED
        ) {
            return DecoderFallbackAction.EXCLUDE_VIDEO_DECODER
        }
        return DecoderFallbackAction.NONE
    }
    if (!usePreferFfmpeg && !retriedWithFfmpegFallback) {
        return DecoderFallbackAction.FALLBACK_AUDIO_FFMPEG
    }
    if (!retriedWithDvFallback && isDolbyVision) {
        return DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE
    }
    return DecoderFallbackAction.NONE
}

/** 降级到 HEVC/AVC 解码器时剥离 Dolby Vision 源 MIME，避免 Media3 向基础层写入 DV KEY_PROFILE。 */
internal fun shouldStripDolbyVisionMimeForCodec(
    sampleMimeType: String?,
    codecMimeType: String,
): Boolean = MimeTypes.VIDEO_DOLBY_VISION.equals(sampleMimeType, ignoreCase = true) &&
    !MimeTypes.VIDEO_DOLBY_VISION.equals(codecMimeType, ignoreCase = true)

/** 判断异常简单类名是否疑似 R8 混淆后的短名/纯小写名（如 "h"、"a0"）。 */
internal fun isLikelyObfuscatedClassName(simpleName: String?): Boolean {
    val trimmed = simpleName?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    if (trimmed.length <= 3) return true
    return trimmed.all { it.isLowerCase() || it.isDigit() || it == '_' }
}

/** 生成面向用户的错误详情：去除混淆类名与冗余前缀，保留有意义的异常类名。 */
internal fun formatReadableCauseDetail(
    causeSimpleName: String?,
    causeMessage: String?,
    fallbackMessage: String?,
): String {
    val cleanCauseMsg = causeMessage?.trim()?.takeIf { it.isNotEmpty() }
    val cleanFallback = fallbackMessage?.trim()?.takeIf { it.isNotEmpty() }
    val cleanClass = causeSimpleName?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanCauseMsg != null) {
        return if (
            cleanClass == null ||
            isLikelyObfuscatedClassName(cleanClass) ||
            cleanCauseMsg.startsWith("Decoder ", ignoreCase = true)
        ) {
            cleanCauseMsg
        } else {
            "$cleanClass: $cleanCauseMsg"
        }
    }
    if (cleanFallback != null) return cleanFallback
    if (cleanClass != null && !isLikelyObfuscatedClassName(cleanClass)) {
        return "$cleanClass: 无法播放该视频"
    }
    return "无法播放该视频"
}

/** 播放错误归类（用于分级恢复策略）。 */
internal enum class PlaybackErrorKind {
    NETWORK_TRANSIENT,
    HTTP_AUTH_EXPIRED,
    HTTP_SOURCE_EXPIRED,
    DECODER_ERROR,
    OTHER,
}

/** 播放失败后的推荐恢复动作。 */
internal enum class PlaybackRecoveryAction {
    RETRY_SAME_SOURCE,
    RE_RESOLVE_PLAYBACK_INFO,
    REQUIRE_REAUTH,
}

/** 单次播放失败的结构化诊断信息。 */
internal data class PlaybackFailureInfo(
    val errorCodeName: String,
    val httpStatusCode: Int?,
    val message: String,
    val kind: PlaybackErrorKind,
)

/** 重新解析 PlaybackInfo 时用于无感还原的播放状态快照。 */
internal data class PlaybackRestoreSnapshot(
    val positionMs: Long,
    val subtitleTrackIndex: Int?,
    val subtitlesDisabled: Boolean,
    val audioTrackIndex: Int?,
    val playbackSpeed: Float,
)

/** 沿异常链最多回溯 8 层提取 HTTP 状态码。 */
@OptIn(UnstableApi::class)
internal fun extractHttpStatusCode(error: Throwable?): Int? {
    var cur: Throwable? = error
    var depth = 0
    while (cur != null && depth++ < 8) {
        if (cur is HttpDataSource.InvalidResponseCodeException) {
            return cur.responseCode
        }
        cur = cur.cause
    }
    return null
}

/** 根据 Media3 错误码与 HTTP 状态码归类播放失败原因。 */
internal fun classifyPlaybackFailure(
    errorCodeName: String,
    httpStatusCode: Int?,
    message: String?,
): PlaybackFailureInfo {
    val kind = when {
        httpStatusCode == 401 -> PlaybackErrorKind.HTTP_AUTH_EXPIRED
        httpStatusCode in setOf(403, 404, 410) -> PlaybackErrorKind.HTTP_SOURCE_EXPIRED
        errorCodeName.contains("DECODER", ignoreCase = true) ||
            errorCodeName.contains("DECODING", ignoreCase = true) ||
            errorCodeName.contains("AUDIO", ignoreCase = true) ||
            errorCodeName.contains("VIDEO", ignoreCase = true) -> PlaybackErrorKind.DECODER_ERROR
        errorCodeName.contains("IO_", ignoreCase = true) ||
            httpStatusCode in setOf(408, 429, 500, 502, 503, 504) -> PlaybackErrorKind.NETWORK_TRANSIENT
        else -> PlaybackErrorKind.OTHER
    }
    return PlaybackFailureInfo(
        errorCodeName = errorCodeName,
        httpStatusCode = httpStatusCode,
        message = message.orEmpty(),
        kind = kind,
    )
}

/** 决定用户点击重试后的恢复路径：401 引导重登、403/404/410 刷新 PlaybackInfo、一次同源重试后自动升级重解析。 */
internal fun decideRecoveryAction(
    failure: PlaybackFailureInfo?,
    sameSourceRetryCount: Int,
    forceFfmpeg: Boolean,
): PlaybackRecoveryAction = when {
    failure?.kind == PlaybackErrorKind.HTTP_AUTH_EXPIRED -> PlaybackRecoveryAction.REQUIRE_REAUTH
    failure?.kind == PlaybackErrorKind.HTTP_SOURCE_EXPIRED -> PlaybackRecoveryAction.RE_RESOLVE_PLAYBACK_INFO
    forceFfmpeg -> PlaybackRecoveryAction.RETRY_SAME_SOURCE
    sameSourceRetryCount >= 1 -> PlaybackRecoveryAction.RE_RESOLVE_PLAYBACK_INFO
    else -> PlaybackRecoveryAction.RETRY_SAME_SOURCE
}

/** 判定异常是否表示服务端凭据已失效（HTTP 401）。 */
@OptIn(UnstableApi::class)
internal fun isAuthExpiredHttpError(t: Throwable?): Boolean {
    var cur: Throwable? = t
    var depth = 0
    while (cur != null && depth++ < 8) {
        if (cur is HttpDataSource.InvalidResponseCodeException && cur.responseCode == 401) {
            return true
        }
        val msg = cur.message.orEmpty()
        if (cur is RequestBackoffException && msg.contains("401")) {
            return true
        }
        if (msg.contains("HTTP 401", ignoreCase = true) ||
            msg.contains("失败 401") ||
            msg.contains("(401)")
        ) {
            return true
        }
        cur = cur.cause
    }
    return false
}
