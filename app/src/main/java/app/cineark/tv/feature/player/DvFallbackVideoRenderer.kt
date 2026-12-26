package app.cineark.tv.feature.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.BitstreamRewriteAction
import app.cineark.tv.feature.player.dv.DetectedDvElType
import app.cineark.tv.feature.player.dv.DolbyVisionBitstreamRewriter
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRpuConverter
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.player.dv.LibDoviRpuConverter
import app.cineark.tv.feature.player.dv.isDolbyVisionFormat
import app.cineark.tv.feature.player.dv.resolveDvBaseLayerMimeType
import app.cineark.tv.feature.player.dv.rewriteFormatForDvCompat
import app.cineark.tv.feature.player.dv.stripFormatToDvBaseLayer
import app.cineark.tv.core.model.extractDvProfileFromCodecs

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

/** 仅对 HEVC 基础层杜比视界执行 Annex-B NAL 62/63 改写；AV1/AVC 等非 HEVC 杜比视界保持原帧透传。 */
internal fun resolveDvInputBufferRewriteAction(
    streamIsOriginalDv: Boolean,
    streamIsHevcDv: Boolean,
    codecMime: String?,
    activePath: ActiveDvOutputPath,
): BitstreamRewriteAction {
    if (!streamIsOriginalDv || !streamIsHevcDv) return BitstreamRewriteAction.PASS_THROUGH
    return when {
        codecMime != null && !codecMime.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) ->
            BitstreamRewriteAction.STRIP_TO_HDR10
        activePath == ActiveDvOutputPath.CONVERTED_P81 ->
            BitstreamRewriteAction.CONVERT_P7_TO_P81
        else -> BitstreamRewriteAction.PASS_THROUGH
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class DvFallbackMediaCodecVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    private val forceDvFallback: Boolean = false,
    private val sourceDvProfileProvider: () -> String? = { null },
    private val rpuConverter: DolbyVisionRpuConverter = LibDoviRpuConverter(),
    private val onDvRuntimeStateChanged: (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit = { _, _ -> },
) : MediaCodecVideoRenderer(builder) {

    private var streamIsOriginalDv = false
    private var streamIsHevcDv = false
    private var streamActivePath = ActiveDvOutputPath.NATIVE
    private var streamSourceProfile: String? = null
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
            ),
        )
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
        streamIsOriginalDv = false
        streamIsHevcDv = false
        streamActivePath = ActiveDvOutputPath.NATIVE
        streamSourceProfile = null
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
        streamStateTracker.onInputFormatReset {
            resolveDvMediaItemTag(getTimeline(), getMediaPeriodId(), timelinePeriod, timelineWindow)
        }
        if (raw != null) {
            val hint = streamStateTracker.streamMediaItemTag?.sourceDvProfile ?: sourceDvProfileProvider()
            streamIsOriginalDv = isDolbyVisionFormat(raw)
            streamIsHevcDv = streamIsOriginalDv &&
                resolveDvBaseLayerMimeType(raw.codecs) == MimeTypes.VIDEO_H265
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
            streamIsHevcDv = false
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
            if (codecMime != null && !codecMime.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) &&
                (streamActivePath == ActiveDvOutputPath.CONVERTED_P81 || streamActivePath == ActiveDvOutputPath.NATIVE)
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
            val action = resolveDvInputBufferRewriteAction(
                streamIsOriginalDv = streamIsOriginalDv,
                streamIsHevcDv = streamIsHevcDv,
                codecMime = codecMime,
                activePath = streamActivePath,
            )
            if (action != BitstreamRewriteAction.PASS_THROUGH) {
                buffer.data?.let { bitstreamRewriter.rewriteFlippedAnnexBBuffer(it, action) }
            }
        }
        super.onQueueInputBuffer(buffer)
    }
}
