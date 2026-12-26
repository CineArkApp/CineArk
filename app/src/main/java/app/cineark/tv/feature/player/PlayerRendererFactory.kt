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
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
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
import app.cineark.tv.feature.intro.IntroSegment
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
) : MediaCodecVideoRenderer(builder) {
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): android.media.MediaFormat {
        val effectiveFormat = if (shouldStripDolbyVisionMimeForCodec(format.sampleMimeType, codecMimeType)) {
            format.buildUpon().setSampleMimeType(codecMimeType).build()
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
    usePcmDecode: Boolean,
    codecSelector: MediaCodecSelector,
    assHandler: AssHandler,
): AssRenderersFactory {
    val extMode = if (usePcmDecode) {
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
                MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(getCodecAdapterFactory())
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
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
            return if (usePcmDecode) {
                DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(false)
                    .build()
            } else {
                super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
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
    usePcmDecode: Boolean,
    assFontScale: Float,
    disableExoFrameRateSwitching: Boolean,
    resumeFromMs: Long,
    targetPlaybackSpeed: Float,
    autoPlay: Boolean,
    onAssIntroHints: (List<IntroSegment>) -> Unit,
    onVideoFrameRateDetected: (Float) -> Unit,
    onFormatChanged: () -> Unit,
    listenerFactory: (ExoPlayer, AssHandler) -> Player.Listener,
): BuiltPlayerPipeline {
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
    val renderersFactory = buildCineArkRenderersFactory(context, usePcmDecode, codecSelector, newAssHandler)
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
                override fun onVideoInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    val fps = format.frameRate
                    if (fps.isFinite() && fps > 0f) onVideoFrameRateDetected(fps)
                    onFormatChanged()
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
        android.util.Log.e("CineArkPlayer", "Playback error: ${error.errorCodeName} ${error.message}", error)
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
