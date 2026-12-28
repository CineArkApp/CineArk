package app.cineark.tv.feature.player

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.util.StuckPlayerException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoDecoderException
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.player.dv.canFallbackDolbyVisionToHdr10
import app.cineark.tv.feature.player.dv.isDolbyVisionFormat
import app.cineark.tv.feature.player.dv.isDolbyVisionProfile5
import app.cineark.tv.feature.player.dv.resolveDvBaseLayerMimeType

internal const val UNSUPPORTED_DV_P5_MESSAGE =
    "当前设备不支持杜比视界 Profile 5 解码（无 HDR10 兼容基础层，无法降级为普通 HEVC 播放），请切换其他兼容版本"

internal data class ResolvedPlaybackError(
    val failureInfo: PlaybackFailureInfo,
    val displayMessage: String,
)

internal enum class PlayerRecoveryAction {
    NONE,
    RETRY_SAME_CONFIG,
    FALLBACK_DOLBY_VISION_TO_P81,
    FALLBACK_DOLBY_VISION_TO_BASE,
    EXCLUDE_VIDEO_DECODER,
    FALLBACK_AUDIO_FFMPEG,
}

internal data class PlayerDecoderRecoveryDecision(
    val action: PlayerRecoveryAction,
    val failedCodecName: String? = null,
    val dvFallbackReason: String? = null,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun extractDecoderFailureContext(
    error: PlaybackException,
    currentVideoCodecLabel: String?,
    sourceDvProfileHint: String? = null,
): DecoderFailureContext {
    val exoError = error as? ExoPlaybackException
    val causeChain = generateSequence<Throwable>(error.cause) { it.cause }.take(8).toList()
    val p7FallbackEx = causeChain.firstOrNull { it is DvP7ConversionFallbackException } as? DvP7ConversionFallbackException
    val videoDecoderEx = causeChain.firstOrNull { it is MediaCodecVideoDecoderException } as? MediaCodecVideoDecoderException
    val codecDecoderEx = videoDecoderEx ?: causeChain.firstOrNull { it is MediaCodecDecoderException } as? MediaCodecDecoderException
    val initEx = causeChain.firstOrNull { it is MediaCodecRenderer.DecoderInitializationException } as? MediaCodecRenderer.DecoderInitializationException
    val failedCodecInfo = codecDecoderEx?.codecInfo ?: initEx?.codecInfo
    return DecoderFailureContext(
        errorCode = error.errorCode,
        errorCodeName = error.errorCodeName,
        rendererName = exoError?.rendererName,
        rendererMimeType = exoError?.rendererFormat?.sampleMimeType,
        rendererCodecs = exoError?.rendererFormat?.codecs,
        failedCodecName = failedCodecInfo?.name,
        failedCodecMimeType = failedCodecInfo?.mimeType ?: initEx?.mimeType,
        isVideoDecoderException = videoDecoderEx != null || p7FallbackEx != null,
        currentVideoCodecLabel = currentVideoCodecLabel,
        sourceDvProfileHint = sourceDvProfileHint,
        dvFallbackReasonOverride = p7FallbackEx?.fallbackReason,
        // Media3 1.9.3 的内部缓冲卡死也可能以 FAILED_RUNTIME_CHECK 上报。
        isPlaybackStuck = causeChain.any { it is StuckPlayerException && it.stuckType != StuckPlayerException.STUCK_SUPPRESSED },
    )
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun hasAlternativeVideoDecoder(
    failureCtx: DecoderFailureContext,
    forceDvFallback: Boolean,
    excludedVideoDecoders: Set<String>,
): Boolean {
    val failedName = failureCtx.failedCodecName ?: return false
    if (failedName.isBlank()) return false
    val rawMime = failureCtx.failedCodecMimeType ?: failureCtx.rendererMimeType ?: return false
    val candidateMime = if (
        forceDvFallback &&
        isDolbyVisionMimeType(rawMime) &&
        canFallbackDolbyVisionToHdr10(
            codecs = failureCtx.rendererCodecs,
            sourceDvProfileHint = failureCtx.sourceDvProfileHint,
            videoCodecLabel = failureCtx.currentVideoCodecLabel,
        )
    ) {
        resolveDvBaseLayerMimeType(failureCtx.rendererCodecs)
    } else {
        rawMime
    }
    return runCatching {
        MediaCodecSelector.DEFAULT.getDecoderInfos(candidateMime, false, false)
            .any { it.name !in (excludedVideoDecoders + failedName) }
    }.getOrDefault(false)
}

internal fun resolvePlayerDecoderRecovery(
    error: PlaybackException,
    currentVideoCodecLabel: String?,
    usePreferFfmpeg: Boolean,
    retriedWithFfmpegFallback: Boolean,
    retriedWithDvFallback: Boolean,
    forceDvFallback: Boolean,
    excludedVideoDecoders: Set<String>,
    sourceDvProfileHint: String? = null,
    canTryDvP81Fallback: Boolean = false,
    retriedTimeoutSameConfig: Boolean = false,
): PlayerDecoderRecoveryDecision {
    val failureCtx = extractDecoderFailureContext(error, currentVideoCodecLabel, sourceDvProfileHint)
    return when (
        decideDecoderFallback(
            failure = failureCtx,
            usePreferFfmpeg = usePreferFfmpeg,
            retriedWithFfmpegFallback = retriedWithFfmpegFallback,
            retriedWithDvFallback = retriedWithDvFallback,
            excludedVideoDecoders = excludedVideoDecoders,
            canTryDvP81Fallback = canTryDvP81Fallback,
            retriedTimeoutSameConfig = retriedTimeoutSameConfig,
        )
    ) {
        DecoderFallbackAction.RETRY_SAME_CONFIG ->
            PlayerDecoderRecoveryDecision(action = PlayerRecoveryAction.RETRY_SAME_CONFIG)
        DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_P81 ->
            PlayerDecoderRecoveryDecision(
                action = PlayerRecoveryAction.FALLBACK_DOLBY_VISION_TO_P81,
                failedCodecName = failureCtx.failedCodecName,
            )
        DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE ->
            PlayerDecoderRecoveryDecision(
                action = PlayerRecoveryAction.FALLBACK_DOLBY_VISION_TO_BASE,
                failedCodecName = failureCtx.failedCodecName,
                dvFallbackReason = failureCtx.dvFallbackReasonOverride,
            )
        DecoderFallbackAction.EXCLUDE_VIDEO_DECODER -> {
            if (hasAlternativeVideoDecoder(failureCtx, forceDvFallback, excludedVideoDecoders)) {
                PlayerDecoderRecoveryDecision(PlayerRecoveryAction.EXCLUDE_VIDEO_DECODER, failureCtx.failedCodecName)
            } else {
                PlayerDecoderRecoveryDecision(PlayerRecoveryAction.NONE)
            }
        }
        DecoderFallbackAction.FALLBACK_AUDIO_FFMPEG ->
            PlayerDecoderRecoveryDecision(PlayerRecoveryAction.FALLBACK_AUDIO_FFMPEG)
        DecoderFallbackAction.NONE ->
            PlayerDecoderRecoveryDecision(PlayerRecoveryAction.NONE)
    }
}

internal fun isUnsupportedDvP5Failure(failure: DecoderFailureContext): Boolean {
    if (isExplicitAudioFailure(failure)) return false
    if (!isExplicitVideoFailure(failure)) return false
    val isDvContext = isDolbyVisionMimeType(failure.rendererMimeType) ||
        isDolbyVisionMimeType(failure.failedCodecMimeType) ||
        extractDvProfileFromCodecs(failure.rendererCodecs) != null ||
        isDolbyVisionCodecLabel(failure.currentVideoCodecLabel) ||
        normalizeDvProfile(failure.sourceDvProfileHint) != null
    if (!isDvContext) return false
    if (!isDolbyVisionProfile5(failure.rendererCodecs, failure.sourceDvProfileHint, failure.currentVideoCodecLabel)) {
        return false
    }
    return failure.errorCode in setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    ) || failure.errorCodeName.contains("DECOD", ignoreCase = true)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun detectUnsupportedDvP5VideoTrack(
    tracks: Tracks,
    sourceDvProfileHint: String?,
): Boolean {
    var hasVideoGroup = false
    var hasSupportedVideoTrack = false
    var matchedP5 = false
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_VIDEO) continue
        hasVideoGroup = true
        for (i in 0 until group.length) {
            if (group.isTrackSupported(i) || group.isTrackSelected(i)) {
                hasSupportedVideoTrack = true
            } else {
                val fmt = group.getTrackFormat(i)
                if (isDolbyVisionFormat(fmt) && isDolbyVisionProfile5(fmt.codecs, sourceDvProfileHint)) {
                    matchedP5 = true
                }
            }
        }
    }
    return hasVideoGroup && !hasSupportedVideoTrack && matchedP5
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun formatPlaybackError(
    error: PlaybackException,
    sourceDvProfileHint: String? = null,
    currentVideoCodecLabel: String? = null,
): ResolvedPlaybackError {
    val failureCtx = extractDecoderFailureContext(error, currentVideoCodecLabel, sourceDvProfileHint)
    if (isUnsupportedDvP5Failure(failureCtx)) {
        val failureInfo = classifyPlaybackFailure(error.errorCodeName, null, UNSUPPORTED_DV_P5_MESSAGE)
        return ResolvedPlaybackError(failureInfo, UNSUPPORTED_DV_P5_MESSAGE)
    }
    val rootCause = error.cause
    val httpCode = extractHttpStatusCode(error)
    val detail = when {
        httpCode != null -> {
            val httpCause = generateSequence(rootCause) { it.cause }
                .take(8)
                .firstOrNull { it is HttpDataSource.InvalidResponseCodeException }
                as? HttpDataSource.InvalidResponseCodeException
            "HTTP $httpCode ${httpCause?.responseMessage.orEmpty()}".trim()
        }
        else -> formatReadableCauseDetail(
            causeSimpleName = rootCause?.javaClass?.simpleName,
            causeMessage = rootCause?.localizedMessage,
            fallbackMessage = error.message,
        )
    }
    val failureInfo = classifyPlaybackFailure(error.errorCodeName, httpCode, detail)
    val message = when (httpCode) {
        401 -> "账号登录凭据已失效 (HTTP 401)，请返回重新登录该账号"
        403, 410 -> "播放地址已失效 (HTTP $httpCode)，点击重试将重新获取播放源"
        else -> "${error.errorCodeName}: $detail"
    }
    return ResolvedPlaybackError(failureInfo, message)
}
