package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.datasource.DataSource
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.feature.player.ass.CineArkAssMatroskaExtractor
import app.cineark.tv.feature.player.ass.CineArkAssSubtitleParserFactory
import app.cineark.tv.feature.player.ass.ExtractionBitmapSkipSubtitleParserFactory
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.player.dv.LibDoviRpuConverter
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.PlaySource
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.factory.AssRenderersFactory

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkCodecSelector(
    forceDvFallback: Boolean,
    excludedVideoDecoders: Set<String>,
    baseSelector: MediaCodecSelector = MediaCodecSelector.DEFAULT,
): MediaCodecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
    val rawCandidates = baseSelector.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
    if (excludedVideoDecoders.isNotEmpty() && MimeTypes.isVideo(mimeType)) {
        rawCandidates.filterNot { it.name in excludedVideoDecoders }.ifEmpty { rawCandidates }
    } else {
        rawCandidates
    }
}

internal data class DvMediaItemTag(
    val mediaItemGen: Long,
    val sourceDvProfile: String? = null,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SubtitleOffsetRendererWrapper(
    private val delegate: Renderer,
    private val subtitleOffsetMsProvider: () -> Long,
) : Renderer by delegate {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val shiftedPosUs = computeSubtitleEffectiveRendererPositionUs(positionUs, subtitleOffsetMsProvider())
        delegate.render(shiftedPosUs, elapsedRealtimeUs)
    }

    override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long): Long {
        val shiftedPosUs = computeSubtitleEffectiveRendererPositionUs(positionUs, subtitleOffsetMsProvider())
        return delegate.getDurationToProgressUs(shiftedPosUs, elapsedRealtimeUs)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SubtitleOffsetMediaSourceFactory(
    private val delegate: MediaSource.Factory,
    private val subtitleOffsetMsProvider: () -> Long,
    private val externalSubtitleDataSourceFactory: DataSource.Factory? = null,
    private val subtitleParserFactory: SubtitleParser.Factory? = null,
    private var loadErrorHandlingPolicy: LoadErrorHandlingPolicy = DefaultLoadErrorHandlingPolicy(),
) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(
        drmSessionManagerProvider: DrmSessionManagerProvider,
    ): MediaSource.Factory {
        delegate.setDrmSessionManagerProvider(drmSessionManagerProvider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(
        loadErrorHandlingPolicy: LoadErrorHandlingPolicy,
    ): MediaSource.Factory {
        this.loadErrorHandlingPolicy = loadErrorHandlingPolicy
        delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        return this
    }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val extDs = externalSubtitleDataSourceFactory
        val parserFactory = subtitleParserFactory
        val externalSubs = mediaItem.localConfiguration?.subtitleConfigurations.orEmpty()
        val nonAssExternalSubs = if (extDs != null && parserFactory != null) {
            externalSubs.filterNot { it.mimeType == MimeTypes.TEXT_SSA }
        } else {
            emptyList()
        }
        if (nonAssExternalSubs.isEmpty()) {
            return SubtitleOffsetMediaSource(delegate.createMediaSource(mediaItem), subtitleOffsetMsProvider)
        }
        val assExternalSubs = externalSubs.filter { it.mimeType == MimeTypes.TEXT_SSA }
        val baseItem = mediaItem.buildUpon().setSubtitleConfigurations(assExternalSubs).build()
        val mainSource = SubtitleOffsetMediaSource(delegate.createMediaSource(baseItem), subtitleOffsetMsProvider)
        val sources = ArrayList<MediaSource>(1 + nonAssExternalSubs.size)
        sources += mainSource
        for (subConfig in nonAssExternalSubs) {
            sources += buildExternalSubtitleOffsetMediaSource(
                subConfig = subConfig,
                dataSourceFactory = extDs!!,
                subtitleParserFactory = parserFactory!!,
                loadErrorHandlingPolicy = loadErrorHandlingPolicy,
                subtitleOffsetMsProvider = subtitleOffsetMsProvider,
            )
        }
        return MergingMediaSource(*sources.toTypedArray())
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildExternalSubtitleOffsetMediaSource(
    subConfig: MediaItem.SubtitleConfiguration,
    dataSourceFactory: DataSource.Factory,
    subtitleParserFactory: SubtitleParser.Factory,
    loadErrorHandlingPolicy: LoadErrorHandlingPolicy,
    subtitleOffsetMsProvider: () -> Long,
): MediaSource {
    val rawFormat = Format.Builder()
        .setSampleMimeType(subConfig.mimeType)
        .setLanguage(subConfig.language)
        .setSelectionFlags(subConfig.selectionFlags)
        .setRoleFlags(subConfig.roleFlags)
        .setLabel(subConfig.label)
        .setId(subConfig.id)
        .build()
    val supportsTranscoding = subtitleParserFactory.supportsFormat(rawFormat)
    val exposedFormat = if (supportsTranscoding) {
        rawFormat.buildUpon()
            .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
            .setCodecs(rawFormat.sampleMimeType)
            .setCueReplacementBehavior(subtitleParserFactory.getCueReplacementBehavior(rawFormat))
            .build()
    } else {
        rawFormat
    }
    @Suppress("DEPRECATION")
    val innerSource: MediaSource = if (supportsTranscoding) {
        val subExtractorsFactory = ExtractorsFactory {
            arrayOf(SubtitleExtractor(subtitleParserFactory.create(rawFormat), rawFormat))
        }
        ProgressiveMediaSource.Factory(dataSourceFactory, subExtractorsFactory)
            .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
            .setLoadOnlySelectedTracks(true)
            .createMediaSource(MediaItem.fromUri(subConfig.uri))
    } else {
        SingleSampleMediaSource.Factory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
            .createMediaSource(subConfig, C.TIME_UNSET)
    }
    return ExternalSubtitleOffsetMediaSource(
        mediaSource = innerSource,
        trackFormat = exposedFormat,
        subtitleOffsetMsProvider = subtitleOffsetMsProvider,
    )
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class ExternalSubtitleOffsetMediaSource(
    mediaSource: MediaSource,
    private val trackFormat: Format,
    private val subtitleOffsetMsProvider: () -> Long,
) : WrappingMediaSource(mediaSource) {
    override fun createPeriod(
        id: MediaSource.MediaPeriodId,
        allocator: Allocator,
        startPositionUs: Long,
    ): MediaPeriod = LazyExternalSubtitleOffsetMediaPeriod(
        innerSource = mediaSource,
        periodId = id,
        allocator = allocator,
        trackFormat = trackFormat,
        subtitleOffsetMsProvider = subtitleOffsetMsProvider,
    )

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        val lazyPeriod = mediaPeriod as? LazyExternalSubtitleOffsetMediaPeriod
        val inner = lazyPeriod?.detachInnerPeriod()
        if (inner != null) {
            super.releasePeriod(inner)
        }
    }
}

/**
 * 外挂非 ASS 字幕专用懒加载偏移周期：
 * - 未选中前不触发网络请求，避免损坏的未选外挂字幕阻塞或打断主视频起播；
 * - 选中与 seek 时仅对字幕子周期按 (positionUs - offsetUs) 定位，并向 MergingMediaPeriod 返回原始 positionUs 维持契约；
 * - 读取样本时通过 SubtitleOffsetSampleStream 施加 +offsetUs，实现正负偏移与任意 Seek 全区间零丢词。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class LazyExternalSubtitleOffsetMediaPeriod(
    private val innerSource: MediaSource,
    private val periodId: MediaSource.MediaPeriodId,
    private val allocator: Allocator,
    private val trackFormat: Format,
    private val subtitleOffsetMsProvider: () -> Long,
) : MediaPeriod {
    private val trackGroupArray = TrackGroupArray(TrackGroup(trackFormat.id ?: "", trackFormat))
    private var parentCallback: MediaPeriod.Callback? = null
    private var innerPeriod: MediaPeriod? = null
    private var innerPrepared = false
    private var trackSelected = false
    private var lastPositionUs = 0L
    private var activeLazyStream: LazyOffsetSampleStream? = null

    fun detachInnerPeriod(): MediaPeriod? {
        activeLazyStream?.clearDelegate()
        activeLazyStream = null
        trackSelected = false
        innerPrepared = false
        val p = innerPeriod
        innerPeriod = null
        return p
    }

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        parentCallback = callback
        lastPositionUs = positionUs
        callback.onPrepared(this)
    }

    override fun maybeThrowPrepareError() {
        if (trackSelected) {
            innerPeriod?.maybeThrowPrepareError()
        }
    }

    override fun getTrackGroups(): TrackGroupArray = trackGroupArray

    override fun selectTracks(
        selections: Array<out ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long {
        lastPositionUs = positionUs
        var selectedSlot = -1
        for (i in selections.indices) {
            if (selections[i] != null) {
                selectedSlot = i
                break
            }
        }
        if (selectedSlot < 0) {
            trackSelected = false
            activeLazyStream?.clearDelegate()
            activeLazyStream = null
            for (i in streams.indices) streams[i] = null
            val inner = innerPeriod
            if (inner != null && innerPrepared) {
                inner.selectTracks(
                    arrayOfNulls(1),
                    BooleanArray(1),
                    arrayOfNulls(1),
                    BooleanArray(1),
                    computeSubtitleSeekPositionUs(positionUs, subtitleOffsetMsProvider()),
                )
            }
            return positionUs
        }

        val retainExisting = mayRetainStreamFlags[selectedSlot] && streams[selectedSlot] === activeLazyStream && activeLazyStream != null
        val lazyStream = if (retainExisting) {
            activeLazyStream!!
        } else {
            LazyOffsetSampleStream(subtitleOffsetMsProvider).also {
                activeLazyStream = it
                streamResetFlags[selectedSlot] = true
            }
        }
        for (i in streams.indices) {
            streams[i] = if (i == selectedSlot) lazyStream else null
        }
        trackSelected = true
        val shiftedPosUs = computeSubtitleSeekPositionUs(positionUs, subtitleOffsetMsProvider())
        val existingInner = innerPeriod
        if (existingInner == null) {
            val created = innerSource.createPeriod(periodId, allocator, shiftedPosUs)
            innerPeriod = created
            created.prepare(
                object : MediaPeriod.Callback {
                    override fun onPrepared(mediaPeriod: MediaPeriod) {
                        if (innerPeriod !== mediaPeriod) return
                        innerPrepared = true
                        if (trackSelected) {
                            bindInnerTrack(mediaPeriod, computeSubtitleSeekPositionUs(lastPositionUs, subtitleOffsetMsProvider()))
                            parentCallback?.onContinueLoadingRequested(this@LazyExternalSubtitleOffsetMediaPeriod)
                        }
                    }

                    override fun onContinueLoadingRequested(source: MediaPeriod) {
                        if (innerPeriod !== source || !trackSelected) return
                        parentCallback?.onContinueLoadingRequested(this@LazyExternalSubtitleOffsetMediaPeriod)
                    }
                },
                shiftedPosUs,
            )
        } else if (innerPrepared) {
            bindInnerTrack(existingInner, shiftedPosUs, retainStream = retainExisting)
        }
        return positionUs
    }

    private fun bindInnerTrack(
        inner: MediaPeriod,
        shiftedPosUs: Long,
        retainStream: Boolean = false,
    ) {
        val groups = inner.trackGroups
        if (groups.length == 0) {
            activeLazyStream?.clearDelegate()
            return
        }
        val group = groups[0]
        if (group.length == 0) {
            activeLazyStream?.clearDelegate()
            return
        }
        val existingDelegate = if (retainStream) activeLazyStream?.currentRawDelegate() else null
        val innerStreams = arrayOf<SampleStream?>(existingDelegate)
        val innerReset = BooleanArray(1)
        val innerRetain = booleanArrayOf(existingDelegate != null)
        inner.selectTracks(
            arrayOf(FixedTrackSelection(group, 0)),
            innerRetain,
            innerStreams,
            innerReset,
            shiftedPosUs,
        )
        val raw = innerStreams[0]
        if (raw != null) {
            activeLazyStream?.bindDelegate(raw)
        } else {
            activeLazyStream?.clearDelegate()
        }
    }

    override fun discardBuffer(positionUs: Long, toKeyframe: Boolean) {
        val inner = innerPeriod ?: return
        if (innerPrepared && trackSelected) {
            inner.discardBuffer(computeSubtitleSeekPositionUs(positionUs, subtitleOffsetMsProvider()), toKeyframe)
        }
    }

    override fun readDiscontinuity(): Long {
        val inner = innerPeriod ?: return C.TIME_UNSET
        if (!innerPrepared || !trackSelected) return C.TIME_UNSET
        val raw = inner.readDiscontinuity()
        return if (raw == C.TIME_UNSET) C.TIME_UNSET else computeShiftedSubtitleSampleTimeUs(raw, subtitleOffsetMsProvider()).coerceAtLeast(0L)
    }

    override fun seekToUs(positionUs: Long): Long {
        lastPositionUs = positionUs
        val inner = innerPeriod
        if (inner != null && innerPrepared && trackSelected) {
            val shifted = computeSubtitleSeekPositionUs(positionUs, subtitleOffsetMsProvider())
            inner.seekToUs(shifted)
        }
        return positionUs
    }

    override fun getAdjustedSeekPositionUs(positionUs: Long, seekParameters: SeekParameters): Long = positionUs

    override fun getBufferedPositionUs(): Long {
        val inner = innerPeriod ?: return C.TIME_END_OF_SOURCE
        if (!innerPrepared || !trackSelected) return C.TIME_END_OF_SOURCE
        val raw = inner.bufferedPositionUs
        return if (raw == C.TIME_END_OF_SOURCE || raw == C.TIME_UNSET) raw
        else computeShiftedSubtitleSampleTimeUs(raw, subtitleOffsetMsProvider()).coerceAtLeast(0L)
    }

    override fun getNextLoadPositionUs(): Long {
        val inner = innerPeriod ?: return C.TIME_END_OF_SOURCE
        if (!innerPrepared || !trackSelected) return C.TIME_END_OF_SOURCE
        val raw = inner.nextLoadPositionUs
        return if (raw == C.TIME_END_OF_SOURCE || raw == C.TIME_UNSET) raw
        else computeShiftedSubtitleSampleTimeUs(raw, subtitleOffsetMsProvider()).coerceAtLeast(0L)
    }

    override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
        val inner = innerPeriod ?: return false
        if (!innerPrepared || !trackSelected) return false
        val shiftedInfo = loadingInfo.buildUpon()
            .setPlaybackPositionUs(computeSubtitleSeekPositionUs(loadingInfo.playbackPositionUs, subtitleOffsetMsProvider()))
            .build()
        return inner.continueLoading(shiftedInfo)
    }

    override fun isLoading(): Boolean {
        val inner = innerPeriod ?: return false
        return innerPrepared && trackSelected && inner.isLoading
    }

    override fun reevaluateBuffer(positionUs: Long) {
        val inner = innerPeriod ?: return
        if (innerPrepared && trackSelected) {
            inner.reevaluateBuffer(computeSubtitleSeekPositionUs(positionUs, subtitleOffsetMsProvider()))
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class LazyOffsetSampleStream(
    private val subtitleOffsetMsProvider: () -> Long,
) : SampleStream {
    private var rawDelegate: SampleStream? = null
    private var wrappedDelegate: SubtitleOffsetSampleStream? = null

    fun currentRawDelegate(): SampleStream? = rawDelegate

    fun bindDelegate(raw: SampleStream) {
        if (rawDelegate === raw && wrappedDelegate != null) return
        rawDelegate = raw
        wrappedDelegate = SubtitleOffsetSampleStream(
            delegate = raw,
            subtitleOffsetMsProvider = subtitleOffsetMsProvider,
            enableReplayBuffer = false,
        )
    }

    fun clearDelegate() {
        rawDelegate = null
        wrappedDelegate = null
    }

    override fun isReady(): Boolean = wrappedDelegate?.isReady ?: false

    override fun maybeThrowError() {
        wrappedDelegate?.maybeThrowError()
    }

    override fun readData(
        formatHolder: FormatHolder,
        buffer: DecoderInputBuffer,
        readFlags: Int,
    ): Int = wrappedDelegate?.readData(formatHolder, buffer, readFlags) ?: C.RESULT_NOTHING_READ

    override fun skipData(positionUs: Long): Int = wrappedDelegate?.skipData(positionUs) ?: 0
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SubtitleOffsetMediaSource(
    mediaSource: MediaSource,
    private val subtitleOffsetMsProvider: () -> Long,
) : WrappingMediaSource(mediaSource) {
    override fun createPeriod(
        id: MediaSource.MediaPeriodId,
        allocator: Allocator,
        startPositionUs: Long,
    ): MediaPeriod = SubtitleOffsetMediaPeriod(
        delegate = mediaSource.createPeriod(id, allocator, startPositionUs),
        subtitleOffsetMsProvider = subtitleOffsetMsProvider,
    )

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        val wrapped = mediaPeriod as? SubtitleOffsetMediaPeriod
        wrapped?.clearActiveStreams()
        super.releasePeriod(wrapped?.delegate ?: mediaPeriod)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SubtitleOffsetMediaPeriod(
    val delegate: MediaPeriod,
    private val subtitleOffsetMsProvider: () -> Long,
) : MediaPeriod by delegate {
    private val activeOffsetStreams = mutableListOf<SubtitleOffsetSampleStream>()

    fun clearActiveStreams() {
        activeOffsetStreams.forEach { it.clearCache() }
        activeOffsetStreams.clear()
    }

    override fun prepare(callback: MediaPeriod.Callback, positionUs: Long) {
        delegate.prepare(
            object : MediaPeriod.Callback {
                override fun onPrepared(mediaPeriod: MediaPeriod) {
                    callback.onPrepared(this@SubtitleOffsetMediaPeriod)
                }

                override fun onContinueLoadingRequested(source: MediaPeriod) {
                    callback.onContinueLoadingRequested(this@SubtitleOffsetMediaPeriod)
                }
            },
            positionUs,
        )
    }

    override fun selectTracks(
        selections: Array<out ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long {
        val existingWrappers = arrayOfNulls<SubtitleOffsetSampleStream>(streams.size)
        val rawStreams = arrayOfNulls<SampleStream>(streams.size)
        for (i in streams.indices) {
            val existing = streams[i] as? SubtitleOffsetSampleStream
            existingWrappers[i] = existing
            rawStreams[i] = existing?.delegate ?: streams[i]
        }
        val resultPosUs = delegate.selectTracks(
            selections,
            mayRetainStreamFlags,
            rawStreams,
            streamResetFlags,
            positionUs,
        )
        val retainedSet = HashSet<SubtitleOffsetSampleStream>()
        activeOffsetStreams.clear()
        for (i in streams.indices) {
            val raw = rawStreams[i]
            val selection = selections.getOrNull(i)
            val shouldWrap = raw != null &&
                selection?.trackGroup?.type == C.TRACK_TYPE_TEXT &&
                !isAssSubtitleSelection(selection)
            val next = when {
                !shouldWrap -> raw
                existingWrappers[i]?.delegate === raw -> existingWrappers[i]!!.also { retainedSet += it }
                else -> SubtitleOffsetSampleStream(raw!!, subtitleOffsetMsProvider, enableReplayBuffer = true)
            }
            streams[i] = next
            if (next is SubtitleOffsetSampleStream) {
                activeOffsetStreams += next
            }
        }
        for (old in existingWrappers) {
            if (old != null && old !in retainedSet) {
                old.clearCache()
            }
        }
        return resultPosUs
    }

    override fun seekToUs(positionUs: Long): Long {
        val actualPosUs = delegate.seekToUs(positionUs)
        for (stream in activeOffsetStreams) {
            stream.onSeekToUs(actualPosUs)
        }
        return actualPosUs
    }

    private fun isAssSubtitleSelection(selection: ExoTrackSelection): Boolean {
        val fmt = runCatching { selection.selectedFormat }.getOrNull() ?: return false
        return fmt.sampleMimeType == MimeTypes.TEXT_SSA || fmt.codecs == MimeTypes.TEXT_SSA
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class SubtitleOffsetSampleStream(
    val delegate: SampleStream,
    private val subtitleOffsetMsProvider: () -> Long,
    private val enableReplayBuffer: Boolean = true,
) : SampleStream by delegate {
    constructor(
        delegate: SampleStream,
        subtitleOffsetMsProvider: () -> Long,
    ) : this(delegate, subtitleOffsetMsProvider, enableReplayBuffer = true)
    private data class CachedSubtitleSample(
        val rawTimeUs: Long,
        val flags: Int,
        val payload: ByteArray,
    )

    private val history = ArrayDeque<CachedSubtitleSample>()
    private var historyBytes = 0
    private val replayQueue = ArrayDeque<CachedSubtitleSample>()
    private var replayCutoffRawTimeUs = Long.MIN_VALUE

    fun clearCache() {
        history.clear()
        historyBytes = 0
        replayQueue.clear()
        replayCutoffRawTimeUs = Long.MIN_VALUE
    }

    fun onSeekToUs(seekPosUs: Long) {
        replayQueue.clear()
        replayCutoffRawTimeUs = Long.MIN_VALUE
        if (!enableReplayBuffer) return
        val offsetMs = clampSubtitleOffsetMs(subtitleOffsetMsProvider())
        if (offsetMs <= 0L || history.isEmpty()) return
        val offsetUs = offsetMs * 1_000L
        val windowStartRawUs = (seekPosUs - offsetUs - REPLAY_ACTIVE_CUE_MARGIN_US).coerceAtLeast(0L)
        val candidates = history
            .filter { it.rawTimeUs in windowStartRawUs until seekPosUs }
            .sortedBy { it.rawTimeUs }
        if (candidates.isEmpty()) return
        for (sample in candidates) {
            replayQueue.addLast(sample)
        }
        replayCutoffRawTimeUs = candidates.last().rawTimeUs
    }

    override fun isReady(): Boolean = replayQueue.isNotEmpty() || delegate.isReady

    override fun readData(
        formatHolder: FormatHolder,
        buffer: DecoderInputBuffer,
        readFlags: Int,
    ): Int {
        if (replayQueue.isNotEmpty() && (readFlags and SampleStream.FLAG_REQUIRE_FORMAT) == 0) {
            val sample = if ((readFlags and SampleStream.FLAG_PEEK) != 0) replayQueue.first() else replayQueue.removeFirst()
            buffer.clear()
            buffer.setFlags(sample.flags)
            buffer.timeUs = computeShiftedSubtitleSampleTimeUs(sample.rawTimeUs, subtitleOffsetMsProvider())
            if ((readFlags and SampleStream.FLAG_OMIT_SAMPLE_DATA) == 0) {
                buffer.ensureSpaceForWrite(sample.payload.size)
                buffer.data?.put(sample.payload)
            }
            return C.RESULT_BUFFER_READ
        }
        while (true) {
            val result = delegate.readData(formatHolder, buffer, readFlags)
            if (result != C.RESULT_BUFFER_READ || buffer.isEndOfStream || buffer.timeUs == C.TIME_UNSET) {
                return result
            }
            val rawTimeUs = buffer.timeUs
            val isPeek = (readFlags and SampleStream.FLAG_PEEK) != 0
            if (!isPeek && replayCutoffRawTimeUs != Long.MIN_VALUE && rawTimeUs <= replayCutoffRawTimeUs) {
                buffer.clear()
                continue
            }
            if (!isPeek && rawTimeUs > replayCutoffRawTimeUs) {
                replayCutoffRawTimeUs = Long.MIN_VALUE
            }
            if (enableReplayBuffer && !isPeek && (readFlags and SampleStream.FLAG_OMIT_SAMPLE_DATA) == 0) {
                recordRawSample(rawTimeUs, buffer)
            }
            buffer.timeUs = computeShiftedSubtitleSampleTimeUs(rawTimeUs, subtitleOffsetMsProvider())
            return result
        }
    }

    override fun skipData(positionUs: Long): Int {
        var skipped = 0
        val offsetMs = subtitleOffsetMsProvider()
        while (replayQueue.isNotEmpty()) {
            val shifted = computeShiftedSubtitleSampleTimeUs(replayQueue.first().rawTimeUs, offsetMs)
            if (shifted < positionUs) {
                replayQueue.removeFirst()
                skipped++
            } else {
                break
            }
        }
        if (replayQueue.isNotEmpty()) return skipped
        return skipped + delegate.skipData(computeSubtitleSeekPositionUs(positionUs, offsetMs))
    }

    private fun recordRawSample(rawTimeUs: Long, buffer: DecoderInputBuffer) {
        val data = buffer.data ?: return
        val size = data.position()
        if (size <= 0 || size > MAX_SINGLE_CACHED_SAMPLE_BYTES) return
        val bytes = ByteArray(size)
        val dup = data.duplicate()
        dup.flip()
        dup.get(bytes)
        val flags = resolvePreservedSampleFlags(buffer)
        val existingLast = history.lastOrNull()
        if (existingLast != null && existingLast.rawTimeUs == rawTimeUs && existingLast.payload.contentEquals(bytes)) {
            return
        }
        history.addLast(CachedSubtitleSample(rawTimeUs, flags, bytes))
        historyBytes += bytes.size
        val minKeepRawUs = rawTimeUs - MAX_CACHED_WINDOW_US
        while (
            history.size > MAX_CACHED_SAMPLES ||
            historyBytes > MAX_CACHED_BYTES ||
            (history.size > 1 && history.first().rawTimeUs < minKeepRawUs)
        ) {
            historyBytes -= history.removeFirst().payload.size
        }
    }

    private fun resolvePreservedSampleFlags(buffer: DecoderInputBuffer): Int {
        var flags = 0
        if (buffer.isKeyFrame) flags = flags or C.BUFFER_FLAG_KEY_FRAME
        if (buffer.hasSupplementalData()) flags = flags or C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA
        return flags
    }

    companion object {
        private const val REPLAY_ACTIVE_CUE_MARGIN_US = 5_000_000L
        private const val MAX_CACHED_WINDOW_US = 65_000_000L
        private const val MAX_CACHED_SAMPLES = 512
        private const val MAX_CACHED_BYTES = 2 * 1024 * 1024
        private const val MAX_SINGLE_CACHED_SAMPLE_BYTES = 512 * 1024
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkRenderersFactory(
    context: Context,
    audioOutputMode: AudioOutputMode,
    codecSelector: MediaCodecSelector,
    assHandler: AssHandler,
    dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    forceDvP81Fallback: Boolean = false,
    forceDvFallback: Boolean = false,
    sourceDvProfileProvider: () -> String? = { null },
    onDvRuntimeStateChanged: (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit = { _, _ -> },
    onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
    onAudioOutputRuntimeEvent: ((outputToken: Long, sourceEncoding: Int, state: AudioOutputRuntimeState) -> Unit)? = null,
    dvFallbackReason: String? = null,
    activeAudioDecoderNameProvider: () -> String? = { null },
    onAudioOutputRouteChanged: (AudioOutputRouteType) -> Unit = {},
    subtitleOffsetMsProvider: () -> Long = { 0L },
): RenderersFactory {
    val effectiveAudioOutputMode = AudioOutputMode.effectiveForPlatform(audioOutputMode, clientPlatform.isTv)
    val rpuConverter = LibDoviRpuConverter()
    val extMode = if (effectiveAudioOutputMode == AudioOutputMode.PCM) {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
    } else {
        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    }
    val baseRenderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildVideoRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: Handler,
            eventListener: VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long,
            out: ArrayList<Renderer>,
        ) {
            val startSize = out.size
            super.buildVideoRenderers(
                context,
                extensionRendererMode,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                allowedVideoJoiningTimeMs,
                out,
            )
            val customRenderer = DvFallbackMediaCodecVideoRenderer(
                builder = MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(getCodecAdapterFactory())
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
                dvCompatMode = dvCompatMode,
                forceDvP81Fallback = forceDvP81Fallback,
                forceDvFallback = forceDvFallback,
                sourceDvProfileProvider = sourceDvProfileProvider,
                rpuConverter = rpuConverter,
                onDvRuntimeStateChanged = onDvRuntimeStateChanged,
                dvFallbackReason = dvFallbackReason,
                codecSelector = mediaCodecSelector,
                releaseHardwareDecoderOnSurfaceLoss = clientPlatform.isTv,
            )
            val replaceIndex = (startSize until out.size).firstOrNull { idx ->
                out[idx]::class.java == MediaCodecVideoRenderer::class.java
            }
            if (replaceIndex != null) {
                out[replaceIndex] = customRenderer
            } else {
                out.add(startSize, customRenderer)
            }
        }

        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink? {
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "buildAudioSink mode=$effectiveAudioOutputMode extMode=$extMode floatOutput=$enableFloatOutput playbackParams=$enableAudioTrackPlaybackParams",
            )
            return clientPlatform.buildAudioSink(
                context, effectiveAudioOutputMode, enableFloatOutput, enableAudioTrackPlaybackParams,
                onAudioOutputRuntimeStateChanged, onAudioOutputRuntimeEvent, activeAudioDecoderNameProvider,
                onAudioOutputRouteChanged,
            ) { super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams) }
        }
    }
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(extMode)
        .setMediaCodecSelector(codecSelector)
    val assFactory = AssRenderersFactory(assHandler, baseRenderersFactory)
    return object : RenderersFactory {
        override fun createRenderers(
            eventHandler: Handler,
            videoRendererEventListener: VideoRendererEventListener,
            audioRendererEventListener: AudioRendererEventListener,
            textRendererOutput: TextOutput,
            metadataRendererOutput: MetadataOutput,
        ): Array<Renderer> {
            val raw = assFactory.createRenderers(
                eventHandler,
                videoRendererEventListener,
                audioRendererEventListener,
                textRendererOutput,
                metadataRendererOutput,
            )
            return Array(raw.size) { idx ->
                val r = raw[idx]
                // 开启 TextRenderer 按需解码，仅对用户选中的内封图形字幕（PGS/VobSub/DVBSub）解码；
                // 仅包装 AssRenderer（NoSampleRenderer），保留原始 TextRenderer 实例以维持 Media3 内部 instanceof TextRenderer 契约。
                if (r is TextRenderer) {
                    @Suppress("DEPRECATION")
                    r.experimentalSetLegacyDecodingEnabled(true)
                }
                if (r.name == "AssRenderer") {
                    SubtitleOffsetRendererWrapper(r, subtitleOffsetMsProvider)
                } else {
                    r
                }
            }
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun createSecondaryRenderer(
            renderer: Renderer,
            eventHandler: Handler,
            videoRendererEventListener: VideoRendererEventListener,
            audioRendererEventListener: AudioRendererEventListener,
            textRendererOutput: TextOutput,
            metadataRendererOutput: MetadataOutput,
        ): Renderer? {
            val secondary = assFactory.createSecondaryRenderer(
                renderer,
                eventHandler,
                videoRendererEventListener,
                audioRendererEventListener,
                textRendererOutput,
                metadataRendererOutput,
            ) ?: return null
            if (secondary is TextRenderer) {
                secondary.experimentalSetLegacyDecodingEnabled(true)
            }
            return if (secondary.name == "AssRenderer") {
                SubtitleOffsetRendererWrapper(secondary, subtitleOffsetMsProvider)
            } else {
                secondary
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkExtractorsFactory(
    assHandler: AssHandler,
    onAssIntroHints: (List<IntroSegment>) -> Unit,
): Pair<CineArkAssSubtitleParserFactory, ExtractorsFactory> {
    val assParserFactory = CineArkAssSubtitleParserFactory(assHandler, onAssIntroHints)
    var extractionParserFactory: SubtitleParser.Factory =
        ExtractionBitmapSkipSubtitleParserFactory(assParserFactory)
    val baseExtractorsFactory = DefaultExtractorsFactory()
        .setSubtitleParserFactory(extractionParserFactory)
    val extractorsFactory = object : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> =
            wrapMatroska(baseExtractorsFactory.createExtractors())

        override fun createExtractors(
            uri: Uri,
            responseHeaders: Map<String, List<String>>,
        ): Array<Extractor> =
            wrapMatroska(baseExtractorsFactory.createExtractors(uri, responseHeaders))

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
            val wrapped = if (subtitleParserFactory is ExtractionBitmapSkipSubtitleParserFactory) {
                subtitleParserFactory
            } else {
                ExtractionBitmapSkipSubtitleParserFactory(subtitleParserFactory)
            }
            extractionParserFactory = wrapped
            baseExtractorsFactory.setSubtitleParserFactory(wrapped)
            return this
        }

        @Deprecated("Deprecated in Media3")
        @Suppress("DEPRECATION")
        override fun experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled: Boolean): ExtractorsFactory {
            baseExtractorsFactory.experimentalSetTextTrackTranscodingEnabled(textTrackTranscodingEnabled)
            return this
        }

        private fun wrapMatroska(arr: Array<Extractor>): Array<Extractor> {
            for (i in arr.indices) {
                if (arr[i] is MatroskaExtractor) {
                    arr[i] = CineArkAssMatroskaExtractor(extractionParserFactory, assHandler)
                }
            }
            return arr
        }
    }
    return assParserFactory to extractorsFactory
}

internal fun buildCineArkMediaItem(
    source: PlaySource,
    dvMediaItemTag: DvMediaItemTag? = null,
): MediaItem {
    val builder = MediaItem.Builder().setUri(source.streamUrl)
    if (dvMediaItemTag != null) builder.setTag(dvMediaItemTag)
    if (isHlsPlaySource(source)) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    val realSubtitles = source.externalSubtitles.filterNot(::isExternalDanmakuTrack)
    if (realSubtitles.isNotEmpty()) {
        builder.setSubtitleConfigurations(
            realSubtitles.map { sub ->
                MediaItem.SubtitleConfiguration.Builder(sub.url.toUri())
                    .setId("ext:${sub.index}")
                    .setMimeType(resolveSubtitleMimeType(sub.codec))
                    .setLanguage(sub.language)
                    .setLabel(sub.title)
                    .setSelectionFlags(0)
                    .build()
            },
        )
    }
    return builder.build()
}
