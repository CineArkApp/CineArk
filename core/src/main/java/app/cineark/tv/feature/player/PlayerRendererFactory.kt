package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.feature.player.ass.CineArkAssMatroskaExtractor
import app.cineark.tv.feature.player.ass.CineArkAssSubtitleParserFactory
import app.cineark.tv.core.settings.AudioOutputMode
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
        delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        return this
    }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource =
        SubtitleOffsetMediaSource(delegate.createMediaSource(mediaItem), subtitleOffsetMsProvider)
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
        val unwrapped = (mediaPeriod as? SubtitleOffsetMediaPeriod)?.delegate ?: mediaPeriod
        super.releasePeriod(unwrapped)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SubtitleOffsetMediaPeriod(
    val delegate: MediaPeriod,
    private val subtitleOffsetMsProvider: () -> Long,
) : MediaPeriod by delegate {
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
        for (i in streams.indices) {
            val raw = rawStreams[i]
            val selection = selections.getOrNull(i)
            val shouldWrap = raw != null &&
                selection?.trackGroup?.type == C.TRACK_TYPE_TEXT &&
                !isAssSubtitleSelection(selection)
            streams[i] = when {
                !shouldWrap -> raw
                existingWrappers[i]?.delegate === raw -> existingWrappers[i]
                else -> SubtitleOffsetSampleStream(raw!!, subtitleOffsetMsProvider)
            }
        }
        return resultPosUs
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
) : SampleStream by delegate {
    override fun readData(
        formatHolder: FormatHolder,
        buffer: DecoderInputBuffer,
        readFlags: Int,
    ): Int {
        val result = delegate.readData(formatHolder, buffer, readFlags)
        if (result == C.RESULT_BUFFER_READ && !buffer.isEndOfStream && buffer.timeUs != C.TIME_UNSET) {
            buffer.timeUs = computeShiftedSubtitleSampleTimeUs(buffer.timeUs, subtitleOffsetMsProvider())
        }
        return result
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
                // 仅包装 AssRenderer（NoSampleRenderer）；保留原始 TextRenderer 实例，避免破坏 Media3 内部 instanceof TextRenderer 完播/预加载契约。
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
    val baseExtractorsFactory = DefaultExtractorsFactory()
        .setSubtitleParserFactory(assParserFactory)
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
            baseExtractorsFactory.setSubtitleParserFactory(subtitleParserFactory)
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
                    arr[i] = CineArkAssMatroskaExtractor(assParserFactory, assHandler)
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
