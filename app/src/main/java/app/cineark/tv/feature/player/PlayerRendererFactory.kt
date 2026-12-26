package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import app.cineark.tv.feature.player.audio.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.audio.Iec61937AudioOutputProvider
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
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.player.ass.CineArkAssMatroskaExtractor
import app.cineark.tv.feature.player.ass.CineArkAssSubtitleParserFactory
import app.cineark.tv.feature.player.ass.createCineArkAssHandler
import app.cineark.tv.feature.server.PlaySource
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.factory.AssRenderersFactory
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkCodecSelector(
    forceDvFallback: Boolean,
    excludedVideoDecoders: Set<String>,
): MediaCodecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
    val rawCandidates = if (forceDvFallback && mimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true)) {
        val hevc = MediaCodecSelector.DEFAULT.getDecoderInfos(MimeTypes.VIDEO_H265, requiresSecureDecoder, requiresTunnelingDecoder)
        if (hevc.isNotEmpty()) hevc else MediaCodecSelector.DEFAULT.getDecoderInfos(MimeTypes.VIDEO_H264, requiresSecureDecoder, requiresTunnelingDecoder)
    } else {
        val primary = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        if (primary.isNotEmpty() || !mimeType.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true)) {
            primary
        } else {
            MediaCodecSelector.DEFAULT.getDecoderInfos(MimeTypes.VIDEO_H265, requiresSecureDecoder, requiresTunnelingDecoder)
        }
    }
    if (excludedVideoDecoders.isNotEmpty() && MimeTypes.isVideo(mimeType)) {
        rawCandidates.filterNot { it.name in excludedVideoDecoders }.ifEmpty { rawCandidates }
    } else {
        rawCandidates
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkRenderersFactory(
    context: Context,
    audioOutputMode: AudioOutputMode,
    codecSelector: MediaCodecSelector,
    assHandler: AssHandler,
    dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    forceDvFallback: Boolean = false,
    sourceDvProfileProvider: () -> String? = { null },
    onDvRuntimeStateChanged: (DolbyVisionRuntimeState) -> Unit = {},
    onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
): AssRenderersFactory {
    val rpuConverter = LibDoviRpuConverter()
    val extMode = if (audioOutputMode == AudioOutputMode.PCM) {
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
                forceDvFallback = forceDvFallback,
                sourceDvProfileProvider = sourceDvProfileProvider,
                rpuConverter = rpuConverter,
                onDvRuntimeStateChanged = onDvRuntimeStateChanged,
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
                "buildAudioSink mode=$audioOutputMode extMode=$extMode floatOutput=$enableFloatOutput playbackParams=$enableAudioTrackPlaybackParams",
            )
            return when (audioOutputMode) {
                AudioOutputMode.PCM -> DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(false)
                    .build()
                AudioOutputMode.SYSTEM -> super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                AudioOutputMode.IEC61937 -> {
                    val provider = Iec61937AudioOutputProvider(
                        context = context,
                        onRuntimeStateChanged = onAudioOutputRuntimeStateChanged,
                    )
                    DefaultAudioSink.Builder(context)
                        .setAudioOutputProvider(provider)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
                        .build()
                }
            }
        }
    }
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(extMode)
        .setMediaCodecSelector(codecSelector)
    return AssRenderersFactory(assHandler, baseRenderersFactory)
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

internal fun buildCineArkMediaItem(source: PlaySource): MediaItem {
    val builder = MediaItem.Builder().setUri(source.streamUrl)
    if (isHlsPlaySource(source)) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    val realSubtitles = source.externalSubtitles.filterNot(::isExternalDanmakuTrack)
    if (realSubtitles.isNotEmpty()) {
        builder.setSubtitleConfigurations(
            realSubtitles.map { sub ->
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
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

internal class BuiltPlayerPipeline(
    val exoPlayer: ExoPlayer,
    val assHandler: AssHandler,
    val callRegistry: SessionCallRegistry,
    val bandwidthMeter: RealtimeBandwidthMeter,
    val bufferSlot: SessionDirectBufferSlot?,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkPlayerPipeline(
    context: Context,
    baseHttpClient: OkHttpClient?,
    source: PlaySource,
    item: MediaItem,
    effectiveBufferConfig: PlaybackBufferConfig,
    redirectCache: ConcurrentHashMap<String, Uri>,
    sessionFailoverCount: AtomicInteger,
    expectedBitrateBpsProvider: () -> Long?,
    prefetchedHead: PrefetchedHeadChunk?,
    forceDvFallback: Boolean,
    excludedVideoDecoders: Set<String>,
    audioOutputMode: AudioOutputMode,
    assFontScale: Float,
    disableExoFrameRateSwitching: Boolean,
    resumeFromMs: Long,
    targetPlaybackSpeed: Float,
    autoPlay: Boolean,
    onAssIntroHints: (List<IntroSegment>) -> Unit,
    onVideoFrameRateDetected: (Float) -> Unit,
    onFormatChanged: () -> Unit,
    dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    sourceDvProfileProvider: () -> String? = { null },
    onDvRuntimeStateChanged: (DolbyVisionRuntimeState) -> Unit = {},
    onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
    listenerFactory: (ExoPlayer, AssHandler) -> Player.Listener,
): BuiltPlayerPipeline {
    PlayerDiagnosticLogger.init(context)
    val streamingClient = createStreamingHttpClient(
        activePlayback = true,
        baseClient = baseHttpClient ?: OkHttpClient(),
        primaryUrl = source.streamUrl,
        primaryHostHeaders = source.requestHeaders,
        requiredHttpHeaders = source.requiredHttpHeaders,
    )
    val callRegistry = SessionCallRegistry()
    val bandwidthMeter = RealtimeBandwidthMeter()
    val bufferSlot = if (effectiveBufferConfig.readAheadBytes > 0) {
        SessionDirectBufferSlot(effectiveBufferConfig.readAheadBytes)
    } else null
    val dataSourceFactory = buildBufferingDataSourceFactory(
        streamingClient = streamingClient,
        bandwidthMeter = bandwidthMeter,
        redirectCache = redirectCache,
        bufferSlot = bufferSlot,
        requiredHttpHeaders = source.requiredHttpHeaders,
        sessionCallRegistry = callRegistry,
        sessionFailoverCount = sessionFailoverCount,
        expectedBitrateBpsProvider = expectedBitrateBpsProvider,
        prefetchedHead = prefetchedHead,
    )
    val loadControl = buildAdaptiveLoadControl(effectiveBufferConfig)
    val codecSelector = buildCineArkCodecSelector(forceDvFallback, excludedVideoDecoders)
    val newAssHandler = createCineArkAssHandler().also { h ->
        h.renderCallback = { r -> r?.setFontScale(assFontScale) }
    }
    val renderersFactory = buildCineArkRenderersFactory(
        context = context,
        audioOutputMode = audioOutputMode,
        codecSelector = codecSelector,
        assHandler = newAssHandler,
        dvCompatMode = dvCompatMode,
        forceDvFallback = forceDvFallback,
        sourceDvProfileProvider = sourceDvProfileProvider,
        onDvRuntimeStateChanged = onDvRuntimeStateChanged,
        onAudioOutputRuntimeStateChanged = onAudioOutputRuntimeStateChanged,
    )
    val (assParserFactory, extractorsFactory) = buildCineArkExtractorsFactory(newAssHandler, onAssIntroHints)
    val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        .setSubtitleParserFactory(assParserFactory)
        .setLoadErrorHandlingPolicy(ResilientLoadErrorHandlingPolicy())
    val isolatedBandwidthMeter = DefaultBandwidthMeter.Builder(context)
        .setResetOnNetworkTypeChange(true)
        .build()
    val exoPlayer = ExoPlayer.Builder(context, renderersFactory)
        .setLoadControl(loadControl)
        .setBandwidthMeter(isolatedBandwidthMeter)
        .setMediaSourceFactory(mediaSourceFactory)
        .setVideoChangeFrameRateStrategy(
            if (disableExoFrameRateSwitching) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            true,
        )
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .setHandleAudioBecomingNoisy(true)
        .build().apply {
            val player = this
            setPreloadConfiguration(ExoPlayer.PreloadConfiguration(NEXT_EPISODE_PRELOAD_TARGET_US))
            pauseAtEndOfMediaItems = false
            newAssHandler.init(player)
            addAnalyticsListener(object : AnalyticsListener {
                private var lastVideoFormatKey: String? = null
                private var lastAudioFormatKey: String? = null
                private var lastUnderrunLogMs: Long = 0L

                override fun onVideoInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    val fps = format.frameRate
                    val key = "${format.sampleMimeType}|${format.codecs}|${format.width}x${format.height}|$fps"
                    if (key != lastVideoFormatKey) {
                        lastVideoFormatKey = key
                        PlayerDiagnosticLogger.i(
                            PlayerDiagnosticLogger.TAG_PLAYER,
                            "video_input mime=${format.sampleMimeType} codecs=${format.codecs} size=${format.width}x${format.height} fps=$fps",
                        )
                    }
                    if (fps.isFinite() && fps > 0f) onVideoFrameRateDetected(fps)
                    onFormatChanged()
                }

                override fun onVideoDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_PLAYER,
                        "video_decoder_init name=$decoderName initMs=$initializationDurationMs",
                    )
                }

                override fun onAudioInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    val key = "${format.sampleMimeType}|${format.codecs}|${format.sampleRate}|${format.channelCount}|${format.pcmEncoding}|${format.bitrate}"
                    if (key != lastAudioFormatKey) {
                        lastAudioFormatKey = key
                        PlayerDiagnosticLogger.i(
                            PlayerDiagnosticLogger.TAG_AUDIO,
                            "audio_input mime=${format.sampleMimeType} codecs=${format.codecs} sr=${format.sampleRate} ch=${format.channelCount} pcmEnc=${PlayerDiagnosticLogger.formatAudioEncodingName(format.pcmEncoding)} bitrate=${format.bitrate}",
                        )
                    }
                    onFormatChanged()
                }

                override fun onAudioDecoderInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    decoderName: String,
                    initializedTimestampMs: Long,
                    initializationDurationMs: Long,
                ) {
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "audio_decoder_init name=$decoderName initMs=$initializationDurationMs",
                    )
                }

                override fun onAudioTrackInitialized(
                    eventTime: AnalyticsListener.EventTime,
                    audioTrackConfig: AudioSink.AudioTrackConfig,
                ) {
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "audio_track_init enc=${PlayerDiagnosticLogger.formatAudioEncodingName(audioTrackConfig.encoding)} sr=${audioTrackConfig.sampleRate} chMask=0x${audioTrackConfig.channelConfig.toString(16)} buf=${audioTrackConfig.bufferSize} offload=${audioTrackConfig.offload} tunnel=${audioTrackConfig.tunneling}",
                    )
                }

                override fun onAudioTrackReleased(
                    eventTime: AnalyticsListener.EventTime,
                    audioTrackConfig: AudioSink.AudioTrackConfig,
                ) {
                    PlayerDiagnosticLogger.i(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "audio_track_release enc=${PlayerDiagnosticLogger.formatAudioEncodingName(audioTrackConfig.encoding)} sr=${audioTrackConfig.sampleRate} buf=${audioTrackConfig.bufferSize}",
                    )
                }

                override fun onAudioSinkError(
                    eventTime: AnalyticsListener.EventTime,
                    audioSinkError: Exception,
                ) {
                    PlayerDiagnosticLogger.e(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "audio_sink_error: ${audioSinkError.javaClass.simpleName}: ${audioSinkError.message}",
                        audioSinkError,
                    )
                }

                override fun onAudioCodecError(
                    eventTime: AnalyticsListener.EventTime,
                    audioCodecError: Exception,
                ) {
                    PlayerDiagnosticLogger.e(
                        PlayerDiagnosticLogger.TAG_AUDIO,
                        "audio_codec_error: ${audioCodecError.javaClass.simpleName}: ${audioCodecError.message}",
                        audioCodecError,
                    )
                }

                override fun onAudioUnderrun(
                    eventTime: AnalyticsListener.EventTime,
                    bufferSize: Int,
                    bufferSizeMs: Long,
                    elapsedSinceLastFeedMs: Long,
                ) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastUnderrunLogMs >= 5_000L) {
                        lastUnderrunLogMs = now
                        PlayerDiagnosticLogger.w(
                            PlayerDiagnosticLogger.TAG_AUDIO,
                            "audio_underrun buf=$bufferSize bufMs=$bufferSizeMs sinceLastFeedMs=$elapsedSinceLastFeedMs",
                        )
                    }
                }
            })
            addListener(listenerFactory(player, newAssHandler))
            if (resumeFromMs > 0L) setMediaItem(item, resumeFromMs) else setMediaItem(item)
            if (kotlin.math.abs(targetPlaybackSpeed - 1f) > 0.01f) {
                setPlaybackParameters(PlaybackParameters(targetPlaybackSpeed, 1f))
            }
            prepare()
            playWhenReady = autoPlay
        }
    return BuiltPlayerPipeline(exoPlayer, newAssHandler, callRegistry, bandwidthMeter, bufferSlot)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun buildCineArkPlayerListener(
    exoPlayer: ExoPlayer,
    assHandler: AssHandler,
    isCurrentPlayer: () -> Boolean,
    onTryFallback: (PlaybackException) -> Boolean,
    onError: (PlaybackException) -> Unit,
    onRenderedFirstFrame: () -> Unit,
    onIsPlayingChanged: (Boolean) -> Unit,
    onSeekDiscontinuity: (Long, Int) -> Unit,
    onPlayWhenReadyChanged: (Boolean, Int) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    onTracksChanged: (hasAssTrack: Boolean) -> Unit,
    onPlaybackStateChanged: (Int) -> Unit,
    onStatsChanged: () -> Unit,
): Player.Listener = object : Player.Listener {
    override fun onPlayerError(error: PlaybackException) {
        if (!isCurrentPlayer()) return
        PlayerDiagnosticLogger.e(
            PlayerDiagnosticLogger.TAG_PLAYER,
            "Playback error: ${error.errorCodeName} ${error.message}",
            error,
        )
        if (onTryFallback(error)) return
        onError(error)
    }

    override fun onRenderedFirstFrame() = onRenderedFirstFrame()
    override fun onIsPlayingChanged(playing: Boolean) = onIsPlayingChanged(playing)

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) = onSeekDiscontinuity(newPosition.positionMs, reason)

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) =
        onPlayWhenReadyChanged(playWhenReady, reason)

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
        onSpeedChanged(playbackParameters.speed)

    override fun onVideoSizeChanged(videoSize: VideoSize) = onStatsChanged()

    override fun onTracksChanged(tracks: Tracks) = onTracksChanged(assHandler.track != null)

    override fun onPlaybackStateChanged(playbackState: Int) = onPlaybackStateChanged(playbackState)
}
