package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.player.ass.createCineArkAssHandler
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.PlaySource
import io.github.peerless2012.ass.media.AssHandler
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class PlayerPipelineConfig(
    val dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    val forceDvP81Fallback: Boolean = false,
    val forceDvFallback: Boolean = false,
    val excludedVideoDecoders: Set<String> = emptySet(),
    val configuredAudioOutputMode: AudioOutputMode = AudioOutputMode.defaultForPlatform(clientPlatform.isTv),
    val effectiveAudioOutputMode: AudioOutputMode = configuredAudioOutputMode,
    val forceFfmpegFallback: Boolean = false,
    val forcePcmAudioForSpeed: Boolean = false,
    val sourceDvProfile: String? = null,
) {
    val hasFaultDegradation: Boolean
        get() = forceDvP81Fallback ||
            forceDvFallback ||
            excludedVideoDecoders.isNotEmpty() ||
            (forceFfmpegFallback && configuredAudioOutputMode != AudioOutputMode.PCM)

    fun isCompatibleForPreloadedNextEpisode(
        targetAudioOutputMode: AudioOutputMode,
        targetDvCompatMode: DolbyVisionCompatMode,
        currentForcePcmAudioForSpeed: Boolean = forcePcmAudioForSpeed,
        currentPlaybackSpeed: Float = 1f,
        nextSourceDvProfile: String? = sourceDvProfile,
    ): Boolean {
        if (hasFaultDegradation) return false
        if (dvCompatMode != targetDvCompatMode) return false
        if (configuredAudioOutputMode != targetAudioOutputMode) return false
        if (normalizeDvProfile(sourceDvProfile) != normalizeDvProfile(nextSourceDvProfile)) return false
        if (kotlin.math.abs(currentPlaybackSpeed - 1f) > 0.01f &&
            targetAudioOutputMode != AudioOutputMode.PCM &&
            !currentForcePcmAudioForSpeed
        ) {
            return false
        }
        val expectedEffectiveAudio = if (
            targetAudioOutputMode == AudioOutputMode.PCM || currentForcePcmAudioForSpeed
        ) {
            AudioOutputMode.PCM
        } else {
            targetAudioOutputMode
        }
        return effectiveAudioOutputMode == expectedEffectiveAudio
    }
}

internal class BuiltPlayerPipeline(
    val exoPlayer: ExoPlayer,
    val assHandler: AssHandler,
    val callRegistry: SessionCallRegistry,
    val bandwidthMeter: RealtimeBandwidthMeter,
    val bufferSlot: SessionDirectBufferSlot?,
    val config: PlayerPipelineConfig,
)

/** 将预取首段时已跟随 302 拿到的边缘直链预填进会话重定向缓存，避免跳文件尾 ID_CUES 时再回主站多走一次 302。 */
internal fun seedRedirectCacheFromPrefetchedHead(
    redirectCache: ConcurrentHashMap<String, Uri>,
    streamUrl: String,
    prefetchedHead: PrefetchedHeadChunk?,
    uriParser: (String) -> Uri? = Uri::parse,
): Boolean {
    val head = prefetchedHead ?: return false
    val resolved = head.resolvedUrl?.trim().takeIf { !it.isNullOrEmpty() } ?: return false
    if (head.url != streamUrl || resolved == streamUrl) return false
    if (!resolved.startsWith("http://", ignoreCase = true) && !resolved.startsWith("https://", ignoreCase = true)) {
        return false
    }
    val parsed = runCatching { uriParser(resolved) }.getOrNull() ?: return false
    return redirectCache.putIfAbsent(streamUrl, parsed) == null
}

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
    forceDvP81Fallback: Boolean = false,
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
    onVideoDecoderSelected: (decoderName: String) -> Unit = {},
    onFormatChanged: () -> Unit,
    dvCompatMode: DolbyVisionCompatMode = DolbyVisionCompatMode.DEFAULT,
    configuredAudioOutputMode: AudioOutputMode = audioOutputMode,
    forceFfmpegFallback: Boolean = false,
    forcePcmAudioForSpeed: Boolean = false,
    sourceDvProfile: String? = null,
    sourceDvProfileProvider: () -> String? = { sourceDvProfile },
    onDvRuntimeStateChanged: (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit = { _, _ -> },
    onAudioOutputRuntimeStateChanged: (AudioOutputRuntimeState) -> Unit = {},
    onAudioOutputRuntimeEvent: ((outputToken: Long, sourceEncoding: Int, state: AudioOutputRuntimeState) -> Unit)? = null,
    dvFallbackReason: String? = null,
    activeAudioDecoderNameProvider: () -> String? = { null },
    onAudioOutputRouteChanged: (AudioOutputRouteType) -> Unit = {},
    onAudioDecoderSelected: (mediaItemGen: Long?, decoderName: String) -> Unit = { _, _ -> },
    onAudioTrackStarted: (mediaItemGen: Long?, encoding: Int, sampleRate: Int, channels: Int) -> Unit = { _, _, _, _ -> },
    subtitleOffsetMsProvider: () -> Long = { 0L },
    listenerFactory: (ExoPlayer, AssHandler) -> Player.Listener,
): BuiltPlayerPipeline {
    PlayerDiagnosticLogger.init(context)
    // 媒体流与跨协议 302 跳转（如 HTTPS 公益服 -> HTTP 反代/网盘直链）独立于控制面 server.allowInsecureHttp 放行，
    // 跨源鉴权头/令牌剥离与固定公网域名强制 HTTPS 由 createStreamingHttpClient + MediaNetworkPolicy 保障。
    val streamingClient = createStreamingHttpClient(
        activePlayback = true,
        baseClient = baseHttpClient ?: OkHttpClient(),
        primaryUrl = source.streamUrl,
        primaryHostHeaders = source.requestHeaders,
        requiredHttpHeaders = source.requiredHttpHeaders,
        serverOriginUrl = source.serverOriginUrl,
        serverAuthHeaders = source.serverAuthHeaders,
        allowInsecureHttp = true,
    )
    val callRegistry = SessionCallRegistry()
    val bandwidthMeter = RealtimeBandwidthMeter()
    val bufferSlot = if (effectiveBufferConfig.readAheadBytes > 0) {
        SessionDirectBufferSlot(effectiveBufferConfig.readAheadBytes)
    } else null
    seedRedirectCacheFromPrefetchedHead(redirectCache, source.streamUrl, prefetchedHead)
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
    val pipelineConfig = PlayerPipelineConfig(
        dvCompatMode = dvCompatMode,
        forceDvP81Fallback = forceDvP81Fallback,
        forceDvFallback = forceDvFallback,
        excludedVideoDecoders = excludedVideoDecoders.toSet(),
        configuredAudioOutputMode = configuredAudioOutputMode,
        effectiveAudioOutputMode = audioOutputMode,
        forceFfmpegFallback = forceFfmpegFallback,
        forcePcmAudioForSpeed = forcePcmAudioForSpeed,
        sourceDvProfile = sourceDvProfile,
    )
    val codecSelector = buildCineArkCodecSelector(pipelineConfig.forceDvFallback, pipelineConfig.excludedVideoDecoders)
    val newAssHandler = createCineArkAssHandler().also { h ->
        h.renderCallback = { r -> r?.setFontScale(assFontScale) }
    }
    val renderersFactory = buildCineArkRenderersFactory(
        context = context,
        audioOutputMode = pipelineConfig.effectiveAudioOutputMode,
        codecSelector = codecSelector,
        assHandler = newAssHandler,
        dvCompatMode = pipelineConfig.dvCompatMode,
        forceDvP81Fallback = pipelineConfig.forceDvP81Fallback,
        forceDvFallback = pipelineConfig.forceDvFallback,
        sourceDvProfileProvider = sourceDvProfileProvider,
        onDvRuntimeStateChanged = onDvRuntimeStateChanged,
        onAudioOutputRuntimeStateChanged = onAudioOutputRuntimeStateChanged,
        onAudioOutputRuntimeEvent = onAudioOutputRuntimeEvent,
        dvFallbackReason = dvFallbackReason,
        activeAudioDecoderNameProvider = activeAudioDecoderNameProvider,
        onAudioOutputRouteChanged = onAudioOutputRouteChanged,
        subtitleOffsetMsProvider = subtitleOffsetMsProvider,
    )
    val (assParserFactory, extractorsFactory) = buildCineArkExtractorsFactory(newAssHandler, onAssIntroHints)
    val loadErrorHandlingPolicy = ResilientLoadErrorHandlingPolicy()
    val baseMediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
        .setSubtitleParserFactory(assParserFactory)
        .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
    val mediaSourceFactory = SubtitleOffsetMediaSourceFactory(
        delegate = baseMediaSourceFactory,
        subtitleOffsetMsProvider = subtitleOffsetMsProvider,
        externalSubtitleDataSourceFactory = dataSourceFactory,
        subtitleParserFactory = assParserFactory,
        loadErrorHandlingPolicy = loadErrorHandlingPolicy,
    )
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
            setPreloadConfiguration(ExoPlayer.PreloadConfiguration(NEXT_EPISODE_PRELOAD_TARGET_US))
            pauseAtEndOfMediaItems = false
            newAssHandler.init(this)
            addAnalyticsListener(
                buildPlayerDiagnosticAnalyticsListener(
                    onVideoFrameRateDetected = onVideoFrameRateDetected,
                    onVideoDecoderSelected = onVideoDecoderSelected,
                    onFormatChanged = onFormatChanged,
                    onAudioDecoderSelected = onAudioDecoderSelected,
                    onAudioTrackStarted = onAudioTrackStarted,
                ),
            )
            addListener(listenerFactory(this, newAssHandler))
            if (resumeFromMs > 0L) setMediaItem(item, resumeFromMs) else setMediaItem(item)
            if (kotlin.math.abs(targetPlaybackSpeed - 1f) > 0.01f) {
                setPlaybackParameters(PlaybackParameters(targetPlaybackSpeed, 1f))
            }
            prepare()
            playWhenReady = autoPlay
        }
    return BuiltPlayerPipeline(exoPlayer, newAssHandler, callRegistry, bandwidthMeter, bufferSlot, pipelineConfig)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun buildPlayerDiagnosticAnalyticsListener(
    onVideoFrameRateDetected: (Float) -> Unit,
    onVideoDecoderSelected: (decoderName: String) -> Unit = {},
    onFormatChanged: () -> Unit,
    onAudioDecoderSelected: (mediaItemGen: Long?, decoderName: String) -> Unit = { _, _ -> },
    onAudioTrackStarted: (mediaItemGen: Long?, encoding: Int, sampleRate: Int, channels: Int) -> Unit = { _, _, _, _ -> },
): AnalyticsListener = object : AnalyticsListener {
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
        onVideoDecoderSelected(decoderName)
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
        val mediaItemGen = resolveDvMediaItemTag(eventTime.timeline, eventTime.mediaPeriodId)?.mediaItemGen
        onAudioDecoderSelected(mediaItemGen, decoderName)
    }

    override fun onAudioTrackInitialized(
        eventTime: AnalyticsListener.EventTime,
        audioTrackConfig: AudioSink.AudioTrackConfig,
    ) {
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "audio_track_init enc=${PlayerDiagnosticLogger.formatAudioEncodingName(audioTrackConfig.encoding)} sr=${audioTrackConfig.sampleRate} chMask=0x${audioTrackConfig.channelConfig.toString(16)} buf=${audioTrackConfig.bufferSize} offload=${audioTrackConfig.offload} tunnel=${audioTrackConfig.tunneling}",
        )
        val mediaItemGen = resolveDvMediaItemTag(eventTime.timeline, eventTime.mediaPeriodId)?.mediaItemGen
        val outChannels = app.cineark.tv.feature.player.audio.resolveAudioTrackChannelCount(audioTrackConfig.channelConfig)
        onAudioTrackStarted(mediaItemGen, audioTrackConfig.encoding, audioTrackConfig.sampleRate, outChannels)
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
            "audio_sink_error",
            audioSinkError,
        )
    }

    override fun onAudioCodecError(
        eventTime: AnalyticsListener.EventTime,
        audioCodecError: Exception,
    ) {
        PlayerDiagnosticLogger.e(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "audio_codec_error",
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
            "Playback error: ${error.errorCodeName}",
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
