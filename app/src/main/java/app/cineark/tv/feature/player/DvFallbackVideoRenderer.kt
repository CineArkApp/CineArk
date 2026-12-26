package app.cineark.tv.feature.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.BitstreamRewriteAction
import app.cineark.tv.feature.player.dv.DetectedDvElType
import app.cineark.tv.feature.player.dv.DolbyVisionBitstreamRewriter
import app.cineark.tv.feature.player.dv.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRpuConverter
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.player.dv.LibDoviRpuConverter
import app.cineark.tv.feature.player.dv.isDolbyVisionFormat
import app.cineark.tv.feature.player.dv.rewriteFormatForDvCompat
import app.cineark.tv.feature.player.dv.stripFormatToDvBaseLayer
import app.cineark.tv.feature.server.extractDvProfileFromCodecs

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class DvFallbackMediaCodecVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    private val forceDvFallback: Boolean = false,
    private val sourceDvProfileProvider: () -> String? = { null },
    private val rpuConverter: DolbyVisionRpuConverter = LibDoviRpuConverter(),
    private val onDvRuntimeStateChanged: (DolbyVisionRuntimeState) -> Unit = {},
) : MediaCodecVideoRenderer(builder) {

    private var streamIsOriginalDv = false
    private var streamActivePath = ActiveDvOutputPath.NATIVE
    private var streamSourceProfile: String? = null
    private var lastReportedState: DolbyVisionRuntimeState? = null

    private val bitstreamRewriter = DolbyVisionBitstreamRewriter(rpuConverter) { info ->
        val nextPath = if (info.profile != 7 && info.profile != 0) {
            ActiveDvOutputPath.NATIVE
        } else {
            streamActivePath
        }
        streamActivePath = nextPath
        emitState(
            DolbyVisionRuntimeState(
                configuredMode = dvCompatMode,
                activePath = nextPath,
                sourceProfile = if (info.profile > 0) info.profile.toString() else streamSourceProfile,
                elType = info.elType,
                fallbackReason = if (nextPath == ActiveDvOutputPath.FALLBACK_HDR10) {
                    lastReportedState?.fallbackReason
                } else {
                    null
                },
            ),
        )
    }

    private fun emitState(state: DolbyVisionRuntimeState) {
        if (lastReportedState != state) {
            lastReportedState = state
            onDvRuntimeStateChanged(state)
        }
    }

    override fun supportsFormat(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
    ): Int {
        val (effectiveFormat, _) = rewriteFormatForDvCompat(
            format = format,
            compatMode = dvCompatMode,
            forceDvFallback = forceDvFallback,
            libDoviAvailable = rpuConverter.isAvailable,
            sourceDvProfileHint = sourceDvProfileProvider(),
        )
        return super.supportsFormat(mediaCodecSelector, effectiveFormat)
    }

    override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val (effectiveFormat, _) = rewriteFormatForDvCompat(
            format = format,
            compatMode = dvCompatMode,
            forceDvFallback = forceDvFallback,
            libDoviAvailable = rpuConverter.isAvailable,
            sourceDvProfileHint = sourceDvProfileProvider(),
        )
        return super.getDecoderInfos(mediaCodecSelector, effectiveFormat, requiresSecureDecoder)
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        val raw = formatHolder.format
        bitstreamRewriter.resetStreamState()
        if (raw != null) {
            val hint = sourceDvProfileProvider()
            streamIsOriginalDv = isDolbyVisionFormat(raw)
            streamSourceProfile = extractDvProfileFromCodecs(raw.codecs) ?: hint
            val (effectiveFormat, path) = rewriteFormatForDvCompat(
                format = raw,
                compatMode = dvCompatMode,
                forceDvFallback = forceDvFallback,
                libDoviAvailable = rpuConverter.isAvailable,
                sourceDvProfileHint = hint,
            )
            streamActivePath = path
            formatHolder.format = effectiveFormat
            val reason = when {
                path == ActiveDvOutputPath.FALLBACK_HDR10 && forceDvFallback -> "异常自动降级"
                path == ActiveDvOutputPath.FALLBACK_HDR10 &&
                    dvCompatMode == DolbyVisionCompatMode.CONVERT_P81 &&
                    !rpuConverter.isAvailable -> "libdovi 不可用"
                else -> null
            }
            emitState(
                DolbyVisionRuntimeState(
                    configuredMode = dvCompatMode,
                    activePath = path,
                    sourceProfile = streamSourceProfile,
                    elType = DetectedDvElType.UNKNOWN,
                    fallbackReason = reason,
                ),
            )
        } else {
            streamIsOriginalDv = false
            streamActivePath = ActiveDvOutputPath.NATIVE
            streamSourceProfile = null
        }
        return super.onInputFormatChanged(formatHolder)
    }

    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): android.media.MediaFormat {
        val effectiveFormat = if (shouldStripDolbyVisionMimeForCodec(format.sampleMimeType, codecMimeType)) {
            stripFormatToDvBaseLayer(format, codecMimeType)
        } else {
            format
        }
        return super.getMediaFormat(
            effectiveFormat,
            codecMimeType,
            codecMaxValues,
            codecOperatingRate,
            deviceNeedsNoPostProcessWorkaround,
            tunnelingAudioSessionId,
        )
    }

    override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
        if (streamIsOriginalDv && !buffer.isEndOfStream) {
            val codecMime = codecInfo?.mimeType
            val action = when {
                codecMime != null && !codecMime.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) -> {
                    if (streamActivePath == ActiveDvOutputPath.CONVERTED_P81 ||
                        streamActivePath == ActiveDvOutputPath.NATIVE
                    ) {
                        streamActivePath = ActiveDvOutputPath.FALLBACK_HDR10
                        emitState(
                            DolbyVisionRuntimeState(
                                configuredMode = dvCompatMode,
                                activePath = ActiveDvOutputPath.FALLBACK_HDR10,
                                sourceProfile = streamSourceProfile,
                                elType = bitstreamRewriter.detectedInfo?.elType ?: DetectedDvElType.UNKNOWN,
                                fallbackReason = if (forceDvFallback) "异常自动降级" else "屏幕/解码器不支持 DV",
                            ),
                        )
                    }
                    BitstreamRewriteAction.STRIP_TO_HDR10
                }
                streamActivePath == ActiveDvOutputPath.CONVERTED_P81 -> BitstreamRewriteAction.CONVERT_P7_TO_P81
                else -> BitstreamRewriteAction.PASS_THROUGH
            }
            if (action != BitstreamRewriteAction.PASS_THROUGH) {
                buffer.data?.let { bitstreamRewriter.rewriteFlippedAnnexBBuffer(it, action) }
            }
        }
        super.onQueueInputBuffer(buffer)
    }
}
