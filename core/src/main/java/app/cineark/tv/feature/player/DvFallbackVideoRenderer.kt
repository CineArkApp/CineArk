package app.cineark.tv.feature.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.BitstreamRewriteAction
import app.cineark.tv.feature.player.dv.BitstreamRewriteOutcome
import app.cineark.tv.feature.player.dv.DetectedDvElType
import app.cineark.tv.feature.player.dv.DolbyVisionBitstreamRewriter
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRpuConverter
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.player.dv.DvP7ConversionFailureTracker
import app.cineark.tv.feature.player.dv.LibDoviRpuConverter
import app.cineark.tv.feature.player.dv.isDolbyVisionFormat
import app.cineark.tv.feature.player.dv.isDolbyVisionProfile5
import app.cineark.tv.feature.player.dv.isDolbyVisionProfile7
import app.cineark.tv.feature.player.dv.resolveDvBaseLayerMimeType
import app.cineark.tv.feature.player.dv.rewriteFormatForDvCompat
import app.cineark.tv.feature.player.dv.stripFormatToDvBaseLayer
import app.cineark.tv.core.model.extractDvProfileFromCodecs
import java.util.Locale

/** 当 P7 转 P8.1 在首帧或中途达到失败上限时触发，通知上层重建真正的 HDR10 基础层解码路径。 */
internal class DvP7ConversionFallbackException(
    val fallbackReason: String,
) : IllegalStateException(fallbackReason)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun resolveDvMediaItemTag(
    timeline: Timeline?,
    mediaPeriodId: MediaSource.MediaPeriodId?,
    period: Timeline.Period = Timeline.Period(),
    window: Timeline.Window = Timeline.Window(),
): DvMediaItemTag? {
    if (timeline == null || timeline.isEmpty || mediaPeriodId == null) return null
    val periodIndex = timeline.getIndexOfPeriod(mediaPeriodId.periodUid)
    if (periodIndex == C.INDEX_UNSET) return null
    timeline.getPeriod(periodIndex, period)
    if (period.windowIndex !in 0 until timeline.windowCount) return null
    timeline.getWindow(period.windowIndex, window)
    return window.mediaItem.localConfiguration?.tag as? DvMediaItemTag
}

/** 渲染器流级 DV 状态与去重跟踪器：跨流切换或重置时清零去重缓存并保留当前流绑定的媒体项身份。 */
internal class DvStreamStateTracker {
    var streamMediaItemTag: DvMediaItemTag? = null
        private set
    var lastReportedState: DolbyVisionRuntimeState? = null
        private set
    var pendingUnboundState: DolbyVisionRuntimeState? = null
        private set
    private var lastReportedMediaItemGen: Long? = null

    val latestKnownState: DolbyVisionRuntimeState?
        get() = pendingUnboundState ?: lastReportedState

    fun onStreamBound(tag: DvMediaItemTag?) {
        lastReportedState = null
        lastReportedMediaItemGen = null
        pendingUnboundState = null
        streamMediaItemTag = tag
    }

    fun bindTagIfMissing(tagProvider: () -> DvMediaItemTag?): Boolean {
        if (streamMediaItemTag != null) return false
        val resolved = tagProvider() ?: return false
        streamMediaItemTag = resolved
        return true
    }

    fun onTimelineUpdated(
        tagProvider: () -> DvMediaItemTag?,
        onEmit: (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit,
    ): Boolean {
        if (streamMediaItemTag != null) return false
        val resolved = tagProvider() ?: return false
        streamMediaItemTag = resolved
        val pending = pendingUnboundState ?: return false
        pendingUnboundState = null
        return emitIfChanged(pending, onEmit)
    }

    fun onInputFormatReset(tagProvider: () -> DvMediaItemTag?) {
        lastReportedState = null
        lastReportedMediaItemGen = null
        pendingUnboundState = null
        if (streamMediaItemTag == null) {
            streamMediaItemTag = tagProvider()
        }
    }

    fun clear() {
        streamMediaItemTag = null
        lastReportedState = null
        lastReportedMediaItemGen = null
        pendingUnboundState = null
    }

    fun emitIfChanged(
        state: DolbyVisionRuntimeState,
        onEmit: (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit,
    ): Boolean {
        val eventMediaItemGen = streamMediaItemTag?.mediaItemGen
        if (eventMediaItemGen == null) {
            pendingUnboundState = state
            return false
        }
        pendingUnboundState = null
        if (lastReportedState == state && lastReportedMediaItemGen == eventMediaItemGen) {
            return false
        }
        lastReportedState = state
        lastReportedMediaItemGen = eventMediaItemGen
        onEmit(eventMediaItemGen, state)
        return true
    }
}

/** 仅对 HEVC 基础层杜比视界执行 Annex-B NAL 62/63 改写；AV1/AVC 等非 HEVC 杜比视界保持原帧透传；兼容厂商 DV MIME 别名。 */
internal fun resolveDvInputBufferRewriteAction(
    streamIsOriginalDv: Boolean,
    streamIsHevcDv: Boolean,
    codecMime: String?,
    activePath: ActiveDvOutputPath,
): BitstreamRewriteAction {
    if (!streamIsOriginalDv || !streamIsHevcDv) return BitstreamRewriteAction.PASS_THROUGH
    return when {
        codecMime != null && !isDolbyVisionMimeType(codecMime) ->
            BitstreamRewriteAction.STRIP_TO_HDR10
        activePath == ActiveDvOutputPath.CONVERTED_P81 ->
            BitstreamRewriteAction.CONVERT_P7_TO_P81
        else -> BitstreamRewriteAction.PASS_THROUGH
    }
}

/** P7 转 P8.1 帧改写与阈值决策结果：仅返回待抛出的降级原因，绝不在重建前伪造已完成基础层状态。 */
internal data class P7RewriteStepResult(
    val outcome: BitstreamRewriteOutcome,
    val fallbackReasonToThrow: String? = null,
)

internal fun processP7ConversionRewriteBuffer(
    buffer: java.nio.ByteBuffer,
    bitstreamRewriter: DolbyVisionBitstreamRewriter,
    failureTracker: DvP7ConversionFailureTracker,
): P7RewriteStepResult {
    val outcome = bitstreamRewriter.rewriteFlippedAnnexBBuffer(buffer, BitstreamRewriteAction.CONVERT_P7_TO_P81)
    return when (outcome) {
        BitstreamRewriteOutcome.MODIFIED -> {
            failureTracker.recordSuccess()
            P7RewriteStepResult(outcome)
        }
        BitstreamRewriteOutcome.CONVERSION_FAILED,
        BitstreamRewriteOutcome.INSUFFICIENT_CAPACITY,
        -> {
            // Ensure this frame never sends unconverted P7 RPU or EL under a P8.1 decoder config.
            bitstreamRewriter.rewriteFlippedAnnexBBuffer(buffer, BitstreamRewriteAction.STRIP_TO_HDR10)
            val reason = if (failureTracker.recordFailure(outcome)) {
                if (outcome == BitstreamRewriteOutcome.INSUFFICIENT_CAPACITY) {
                    "P7 转 P8.1 缓冲不足"
                } else {
                    "P7 转 P8.1 转换失败"
                }
            } else {
                null
            }
            P7RewriteStepResult(outcome, reason)
        }
        BitstreamRewriteOutcome.NO_MODIFICATION_NEEDED,
        BitstreamRewriteOutcome.DETECTED_NON_P7,
        -> P7RewriteStepResult(outcome)
    }
}

/**
 * 在「原生直出」模式下，依据设备 DV 解码器实际声明的 Profile 集合判断是否应直接免试错转 P8.1：
 * 仅当设备存在明确声明了 Profile 8（`DolbyVisionProfileDvheSt`）且未声明 Profile 7（`DolbyVisionProfileDvheDtb`）
 * 的 DV 解码器，且 `libdovi` 可用时返回 `true`，避免每次起播都先经历一次必败的 P7 硬件解码报错与重建。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun shouldProactivelyPromoteP7ToP81(
    dvCompatMode: DolbyVisionCompatMode,
    forceDvP81Fallback: Boolean,
    forceDvFallback: Boolean,
    libDoviAvailable: Boolean,
    format: Format,
    sourceDvProfileHint: String?,
    declaredDvProfiles: Collection<Int>,
): Boolean {
    if (dvCompatMode != DolbyVisionCompatMode.NATIVE || forceDvP81Fallback || forceDvFallback || !libDoviAvailable) {
        return false
    }
    if (!isDolbyVisionProfile7(format, sourceDvProfileHint)) return false
    if (resolveDvBaseLayerMimeType(format.codecs) != MimeTypes.VIDEO_H265) return false
    if (declaredDvProfiles.isEmpty()) return false
    val hasP7 = android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheDtb in declaredDvProfiles
    // API 27 才公开常量。旧电视的厂商解码器也可能上报同一 Profile 8 位值。
    val p8Profile = if (android.os.Build.VERSION.SDK_INT >= 27) {
        android.media.MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt
    } else {
        0x100
    }
    val hasP8 = p8Profile in declaredDvProfiles
    return !hasP7 && hasP8
}

private val SOFTWARE_VIDEO_DECODER_PREFIXES = listOf(
    "omx.google.",
    "c2.android.",
    "omx.ffmpeg.",
    "c2.ffmpeg.",
)

/** 根据解码器名称判断是否为软件视频解码器（供 Surface 释放策略与播放信息 HUD 复用）。 */
fun isSoftwareVideoDecoderName(codecName: String): Boolean {
    val lower = codecName.trim().lowercase(Locale.US)
    if (lower.isEmpty()) return false
    return SOFTWARE_VIDEO_DECODER_PREFIXES.any { lower.startsWith(it) } ||
        lower.contains(".sw.") ||
        lower.startsWith("ffmpeg")
}

/**
 * TV 端硬件解码器在屏保/退后台销毁 Surface 后执行 `MediaCodec.setOutputSurface()` 热切极易导致
 * 底层 V4L2/OMX 驱动（尤其是 Amlogic）缓冲队列错乱并死锁。
 * 在 TV 端对所有非软件硬解返回 `true`，促使 Media3 在 Surface 丢失时直接释放 codec 并在新建 Surface 上干净重建；
 * 移动端保持 `false`，避免影响画中画与横竖屏无缝切窗。
 */
internal fun shouldForceReleaseHardwareDecoderOnSurfaceLoss(
    codecName: String,
    isTv: Boolean,
): Boolean {
    if (!isTv || codecName.isBlank()) return false
    return !isSoftwareVideoDecoderName(codecName)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class DvFallbackMediaCodecVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    private val forceDvP81Fallback: Boolean = false,
    private val forceDvFallback: Boolean = false,
    private val sourceDvProfileProvider: () -> String? = { null },
    private val rpuConverter: DolbyVisionRpuConverter = LibDoviRpuConverter(),
    private val onDvRuntimeStateChanged: (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit = { _, _ -> },
    private val dvFallbackReason: String? = null,
    private val codecSelector: MediaCodecSelector = MediaCodecSelector.DEFAULT,
    private val releaseHardwareDecoderOnSurfaceLoss: Boolean = false,
) : MediaCodecVideoRenderer(builder) {

    private val effectiveDvCompatMode: DolbyVisionCompatMode
        get() = if (forceDvP81Fallback && dvCompatMode == DolbyVisionCompatMode.NATIVE) {
            DolbyVisionCompatMode.CONVERT_P81
        } else {
            dvCompatMode
        }

    private var streamIsOriginalDv = false
    private var streamIsHevcDv = false
    private var streamActivePath = ActiveDvOutputPath.NATIVE
    private var streamSourceProfile: String? = null
    private var streamIsProfile5 = false
    private var streamRawFormat: Format? = null
    private var configuringLogicalCodecMimeType: String? = null
    private val p7FailureTracker = DvP7ConversionFailureTracker()
    private val streamStateTracker = DvStreamStateTracker()
    private val timelinePeriod = Timeline.Period()
    private val timelineWindow = Timeline.Window()

    private val bitstreamRewriter = DolbyVisionBitstreamRewriter(rpuConverter) { info ->
        val nextPath = if (info.profile != 7 && info.profile != 0) {
            ActiveDvOutputPath.NATIVE
        } else {
            streamActivePath
        }
        streamActivePath = nextPath
        val baseLayerActive = nextPath == ActiveDvOutputPath.CONVERTED_HDR10 ||
            (nextPath == ActiveDvOutputPath.FALLBACK_HDR10 && streamStateTracker.latestKnownState?.isBaseLayerActive == true)
        emitState(
            DolbyVisionRuntimeState(
                configuredMode = dvCompatMode,
                activePath = nextPath,
                sourceProfile = if (info.profile > 0) info.profile.toString() else streamSourceProfile,
                elType = info.elType,
                fallbackReason = if (nextPath == ActiveDvOutputPath.FALLBACK_HDR10) {
                    streamStateTracker.latestKnownState?.fallbackReason
                } else {
                    null
                },
                isBaseLayerActive = baseLayerActive,
            ),
        )
    }

    private fun queryDolbyVisionOnlyDecoders(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val mime = format.sampleMimeType?.takeIf { isDolbyVisionMimeType(it) } ?: MimeTypes.VIDEO_DOLBY_VISION
        return runCatching {
            mediaCodecSelector.getDecoderInfos(mime, requiresSecureDecoder, false)
                .filter { isDolbyVisionMimeType(it.mimeType) || isDolbyVisionMimeType(it.codecMimeType) }
        }.getOrDefault(emptyList())
    }

    private fun emitState(state: DolbyVisionRuntimeState) {
        if (streamStateTracker.streamMediaItemTag == null) {
            streamStateTracker.bindTagIfMissing {
                resolveDvMediaItemTag(getTimeline(), getMediaPeriodId(), timelinePeriod, timelineWindow)
            }
        }
        streamStateTracker.emitIfChanged(state, onDvRuntimeStateChanged)
    }

    private fun resetStreamState(clearMediaItemTag: Boolean) {
        bitstreamRewriter.resetStreamState()
        p7FailureTracker.reset()
        streamIsOriginalDv = false
        streamIsHevcDv = false
        streamActivePath = ActiveDvOutputPath.NATIVE
        streamSourceProfile = null
        streamIsProfile5 = false
        streamRawFormat = null
        configuringLogicalCodecMimeType = null
        if (clearMediaItemTag) {
            streamStateTracker.clear()
        }
    }

    override fun onStreamChanged(
        formats: Array<Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        resetStreamState(clearMediaItemTag = false)
        streamStateTracker.onStreamBound(
            resolveDvMediaItemTag(getTimeline(), mediaPeriodId, timelinePeriod, timelineWindow),
        )
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
    }

    override fun onTimelineChanged(timeline: Timeline) {
        super.onTimelineChanged(timeline)
        if (state != STATE_DISABLED) {
            streamStateTracker.onTimelineUpdated(
                tagProvider = {
                    resolveDvMediaItemTag(timeline, getMediaPeriodId(), timelinePeriod, timelineWindow)
                },
                onEmit = onDvRuntimeStateChanged,
            )
        }
    }

    override fun onDisabled() {
        resetStreamState(clearMediaItemTag = true)
        super.onDisabled()
    }

    override fun onReset() {
        resetStreamState(clearMediaItemTag = true)
        super.onReset()
    }

    private fun resolveCompatModeForFormat(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        sourceDvProfileHint: String?,
    ): Pair<DolbyVisionCompatMode, Boolean> {
        val baseMode = effectiveDvCompatMode
        if (baseMode != DolbyVisionCompatMode.NATIVE || forceDvP81Fallback || forceDvFallback || !rpuConverter.isAvailable) {
            return baseMode to false
        }
        if (!isDolbyVisionProfile7(format, sourceDvProfileHint) ||
            resolveDvBaseLayerMimeType(format.codecs) != MimeTypes.VIDEO_H265
        ) {
            return baseMode to false
        }
        val declaredProfiles = queryDolbyVisionOnlyDecoders(mediaCodecSelector, format, requiresSecureDecoder = false)
            .flatMap { info -> info.profileLevels.map { it.profile } }
        val proactiveP81 = shouldProactivelyPromoteP7ToP81(
            dvCompatMode = dvCompatMode,
            forceDvP81Fallback = forceDvP81Fallback,
            forceDvFallback = forceDvFallback,
            libDoviAvailable = rpuConverter.isAvailable,
            format = format,
            sourceDvProfileHint = sourceDvProfileHint,
            declaredDvProfiles = declaredProfiles,
        )
        return if (proactiveP81) {
            DolbyVisionCompatMode.CONVERT_P81 to true
        } else {
            baseMode to false
        }
    }

    override fun supportsFormat(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
    ): Int {
        val hint = streamStateTracker.streamMediaItemTag?.sourceDvProfile ?: sourceDvProfileProvider()
        val isP5 = isDolbyVisionProfile5(format.codecs, hint)
        val (resolvedCompatMode, _) = resolveCompatModeForFormat(mediaCodecSelector, format, hint)
        val (effectiveFormat, _) = rewriteFormatForDvCompat(
            format = format,
            compatMode = resolvedCompatMode,
            forceDvFallback = forceDvFallback,
            libDoviAvailable = rpuConverter.isAvailable,
            sourceDvProfileHint = hint,
        )
        if (isDolbyVisionFormat(effectiveFormat)) {
            if (isP5) {
                if (queryDolbyVisionOnlyDecoders(mediaCodecSelector, effectiveFormat, false).isEmpty()) {
                    return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
                }
            } else {
                val primaryDecoders = super.getDecoderInfos(mediaCodecSelector, effectiveFormat, false)
                if (primaryDecoders.isEmpty()) {
                    return super.supportsFormat(mediaCodecSelector, stripFormatToDvBaseLayer(effectiveFormat))
                }
            }
        }
        return super.supportsFormat(mediaCodecSelector, effectiveFormat)
    }

    override fun getDecoderInfos(
        mediaCodecSelector: MediaCodecSelector,
        format: Format,
        requiresSecureDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val hint = streamStateTracker.streamMediaItemTag?.sourceDvProfile ?: sourceDvProfileProvider()
        val isP5 = isDolbyVisionProfile5(format.codecs, hint)
        val (resolvedCompatMode, _) = resolveCompatModeForFormat(mediaCodecSelector, format, hint)
        val (effectiveFormat, _) = rewriteFormatForDvCompat(
            format = format,
            compatMode = resolvedCompatMode,
            forceDvFallback = forceDvFallback,
            libDoviAvailable = rpuConverter.isAvailable,
            sourceDvProfileHint = hint,
        )
        if (isDolbyVisionFormat(effectiveFormat)) {
            if (isP5) {
                return queryDolbyVisionOnlyDecoders(mediaCodecSelector, effectiveFormat, requiresSecureDecoder)
            }
            val primary = super.getDecoderInfos(mediaCodecSelector, effectiveFormat, requiresSecureDecoder)
            if (primary.isNotEmpty()) return primary
            return super.getDecoderInfos(mediaCodecSelector, stripFormatToDvBaseLayer(effectiveFormat), requiresSecureDecoder)
        }
        return super.getDecoderInfos(mediaCodecSelector, effectiveFormat, requiresSecureDecoder)
    }

    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        val raw = formatHolder.format
        bitstreamRewriter.resetStreamState()
        p7FailureTracker.reset()
        streamStateTracker.onInputFormatReset {
            resolveDvMediaItemTag(getTimeline(), getMediaPeriodId(), timelinePeriod, timelineWindow)
        }
        if (raw != null) {
            val hint = streamStateTracker.streamMediaItemTag?.sourceDvProfile ?: sourceDvProfileProvider()
            streamRawFormat = raw
            streamIsOriginalDv = isDolbyVisionFormat(raw)
            streamIsHevcDv = streamIsOriginalDv &&
                resolveDvBaseLayerMimeType(raw.codecs) == MimeTypes.VIDEO_H265
            streamSourceProfile = extractDvProfileFromCodecs(raw.codecs) ?: hint
            streamIsProfile5 = isDolbyVisionProfile5(raw.codecs, hint)
            val (resolvedCompatMode, proactiveP81) = resolveCompatModeForFormat(codecSelector, raw, hint)
            val (effectiveFormat, path) = rewriteFormatForDvCompat(
                format = raw,
                compatMode = resolvedCompatMode,
                forceDvFallback = forceDvFallback,
                libDoviAvailable = rpuConverter.isAvailable,
                sourceDvProfileHint = hint,
            )
            streamActivePath = path
            formatHolder.format = effectiveFormat
            val colorBackfilled = raw.colorInfo != effectiveFormat.colorInfo
            if (streamIsOriginalDv) {
                PlayerDiagnosticLogger.i(
                    PlayerDiagnosticLogger.TAG_PLAYER,
                    "dv_input configured=$dvCompatMode resolved=$resolvedCompatMode proactiveP81=$proactiveP81 path=$path raw=${raw.sampleMimeType}/${raw.codecs} eff=${effectiveFormat.sampleMimeType}/${effectiveFormat.codecs} colorBackfilled=$colorBackfilled",
                )
            }
            val reason = when {
                path == ActiveDvOutputPath.FALLBACK_HDR10 && forceDvFallback -> dvFallbackReason ?: "异常自动降级"
                path == ActiveDvOutputPath.FALLBACK_HDR10 &&
                    resolvedCompatMode == DolbyVisionCompatMode.CONVERT_P81 &&
                    !rpuConverter.isAvailable -> "libdovi 不可用"
                path == ActiveDvOutputPath.CONVERTED_P81 && proactiveP81 -> "解码器不支持 P7，已直转 P8.1"
                path == ActiveDvOutputPath.CONVERTED_P81 && forceDvP81Fallback -> "P7 原生解码失败，已自动转 P8.1"
                else -> null
            }
            emitState(
                DolbyVisionRuntimeState(
                    configuredMode = dvCompatMode,
                    activePath = path,
                    sourceProfile = streamSourceProfile,
                    elType = DetectedDvElType.UNKNOWN,
                    fallbackReason = reason,
                    isBaseLayerActive = path == ActiveDvOutputPath.CONVERTED_HDR10 || path == ActiveDvOutputPath.FALLBACK_HDR10,
                ),
            )
        } else {
            streamRawFormat = null
            streamIsOriginalDv = false
            streamIsHevcDv = false
            streamActivePath = ActiveDvOutputPath.NATIVE
            streamSourceProfile = null
            streamIsProfile5 = false
        }
        return super.onInputFormatChanged(formatHolder)
    }

    override fun getMediaCodecConfiguration(
        codecInfo: MediaCodecInfo,
        format: Format,
        crypto: android.media.MediaCrypto?,
        codecOperatingRate: Float,
    ): MediaCodecAdapter.Configuration {
        configuringLogicalCodecMimeType = codecInfo.mimeType
        return try {
            super.getMediaCodecConfiguration(codecInfo, format, crypto, codecOperatingRate)
        } finally {
            configuringLogicalCodecMimeType = null
        }
    }

    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): android.media.MediaFormat {
        val effectiveFormat = if (
            shouldStripDolbyVisionMimeForCodec(
                sampleMimeType = format.sampleMimeType,
                codecMimeType = codecMimeType,
                logicalCodecMimeType = configuringLogicalCodecMimeType,
            )
        ) {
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

    private fun maybeEmitBaseLayerFallbackForActiveCodec(): String? {
        val logicalCodecMime = codecInfo?.mimeType ?: codecInfo?.codecMimeType
        if (logicalCodecMime != null && !isDolbyVisionMimeType(logicalCodecMime) &&
            streamIsOriginalDv &&
            !streamIsProfile5 &&
            (streamActivePath == ActiveDvOutputPath.CONVERTED_P81 || streamActivePath == ActiveDvOutputPath.NATIVE)
        ) {
            streamActivePath = ActiveDvOutputPath.FALLBACK_HDR10
            emitState(
                DolbyVisionRuntimeState(
                    configuredMode = dvCompatMode,
                    activePath = ActiveDvOutputPath.FALLBACK_HDR10,
                    sourceProfile = streamSourceProfile,
                    elType = bitstreamRewriter.detectedInfo?.elType ?: DetectedDvElType.UNKNOWN,
                    fallbackReason = if (forceDvFallback) (dvFallbackReason ?: "异常自动降级") else "屏幕/解码器不支持 DV",
                    isBaseLayerActive = true,
                ),
            )
        }
        return logicalCodecMime
    }

    override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean {
        if (shouldForceReleaseHardwareDecoderOnSurfaceLoss(name, releaseHardwareDecoderOnSurfaceLoss)) {
            return true
        }
        return super.codecNeedsSetOutputSurfaceWorkaround(name)
    }

    override fun onCodecReleased(name: String) {
        super.onCodecReleased(name)
        bitstreamRewriter.resetStreamState()
        p7FailureTracker.reset()
        if (surface == null && state != STATE_DISABLED) {
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_PLAYER,
                "video_codec_released_on_surface_loss name=$name",
            )
        }
    }

    override fun onCodecInitialized(
        name: String,
        configuration: MediaCodecAdapter.Configuration,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        super.onCodecInitialized(name, configuration, initializedTimestampMs, initializationDurationMs)
        if (streamIsOriginalDv) {
            maybeEmitBaseLayerFallbackForActiveCodec()
        }
    }

    override fun onQueueInputBuffer(buffer: DecoderInputBuffer) {
        if (streamIsOriginalDv && !buffer.isEndOfStream) {
            val logicalCodecMime = maybeEmitBaseLayerFallbackForActiveCodec()
            val rawAction = resolveDvInputBufferRewriteAction(
                streamIsOriginalDv = streamIsOriginalDv,
                streamIsHevcDv = streamIsHevcDv,
                codecMime = logicalCodecMime,
                activePath = streamActivePath,
            )
            val action = if (streamIsProfile5 && rawAction == BitstreamRewriteAction.STRIP_TO_HDR10) {
                BitstreamRewriteAction.PASS_THROUGH
            } else {
                rawAction
            }
            if (action != BitstreamRewriteAction.PASS_THROUGH) {
                buffer.data?.let { data ->
                    if (action == BitstreamRewriteAction.CONVERT_P7_TO_P81) {
                        val step = processP7ConversionRewriteBuffer(data, bitstreamRewriter, p7FailureTracker)
                        val reason = step.fallbackReasonToThrow
                        if (reason != null) {
                            // 仅通过异常触发上层 HDR10 重建；待新管线真正启用基础层后才发布 FALLBACK_HDR10 完成态。
                            throw createRendererException(
                                DvP7ConversionFallbackException(reason),
                                streamRawFormat,
                                false,
                                PlaybackException.ERROR_CODE_DECODING_FAILED,
                            )
                        }
                    } else {
                        bitstreamRewriter.rewriteFlippedAnnexBBuffer(data, action)
                    }
                }
            }
        }
        super.onQueueInputBuffer(buffer)
    }
}
