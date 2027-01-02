package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRouteType
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.PlaySource
import io.github.peerless2012.ass.media.AssHandler
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 播放器管线构建与解码容灾恢复协作者：
 * 承载 `Player.Listener` 事件装配、解码器降级决策与重建辅助逻辑。
 */
internal object PlayerPipelineLifecycle {

    internal fun createDvRuntimeStateDispatcher(
        outputMode: PlayerOutputModeController,
        dvGen: Int,
        post: (() -> Unit) -> Unit,
        onFormatChanged: () -> Unit,
    ): (mediaItemGen: Long?, state: DolbyVisionRuntimeState) -> Unit = dispatch@{ explicitMediaItemGen, st ->
        val capturedMediaItemGen = explicitMediaItemGen ?: return@dispatch
        post {
            if (outputMode.applyDvRuntimeIfCurrent(dvGen, capturedMediaItemGen, st)) {
                onFormatChanged()
            }
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun buildPipeline(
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
        effectiveAudioMode: AudioOutputMode,
        forceFfmpegFallback: Boolean = false,
        assFontScale: Float,
        disableExoFrameRateSwitching: Boolean,
        resumeFromMs: Long,
        targetPlaybackSpeed: Float,
        autoPlay: Boolean,
        handler: Handler,
        outputMode: PlayerOutputModeController,
        audioGen: Int,
        dvGen: Int,
        dvFallbackReason: String? = null,
        onAssIntroHints: (List<IntroSegment>) -> Unit,
        onVideoFrameRateDetected: (Float) -> Unit,
        onVideoDecoderSelected: (decoderName: String) -> Unit = {},
        onFormatChanged: () -> Unit,
        subtitleOffsetMsProvider: () -> Long = { 0L },
        listenerFactory: (ExoPlayer, AssHandler) -> Player.Listener,
    ): BuiltPlayerPipeline = buildCineArkPlayerPipeline(
        context = context,
        baseHttpClient = baseHttpClient,
        source = source,
        item = item,
        effectiveBufferConfig = effectiveBufferConfig,
        redirectCache = redirectCache,
        sessionFailoverCount = sessionFailoverCount,
        expectedBitrateBpsProvider = expectedBitrateBpsProvider,
        prefetchedHead = prefetchedHead,
        forceDvP81Fallback = forceDvP81Fallback,
        forceDvFallback = forceDvFallback,
        excludedVideoDecoders = excludedVideoDecoders,
        audioOutputMode = effectiveAudioMode,
        assFontScale = assFontScale,
        disableExoFrameRateSwitching = disableExoFrameRateSwitching,
        resumeFromMs = resumeFromMs,
        targetPlaybackSpeed = targetPlaybackSpeed,
        autoPlay = autoPlay,
        onAssIntroHints = { hints -> handler.post { onAssIntroHints(hints) } },
        onVideoFrameRateDetected = onVideoFrameRateDetected,
        onVideoDecoderSelected = { decoderName -> handler.post { onVideoDecoderSelected(decoderName) } },
        onFormatChanged = onFormatChanged,
        dvCompatMode = outputMode.dvCompatMode,
        configuredAudioOutputMode = outputMode.audioOutputMode,
        forceFfmpegFallback = forceFfmpegFallback,
        forcePcmAudioForSpeed = outputMode.forcePcmAudioForSpeed,
        sourceDvProfile = outputMode.currentSourceDvProfile,
        sourceDvProfileProvider = { outputMode.currentSourceDvProfile },
        onDvRuntimeStateChanged = createDvRuntimeStateDispatcher(
            outputMode = outputMode,
            dvGen = dvGen,
            post = { block -> handler.post(block) },
            onFormatChanged = onFormatChanged,
        ),
        onAudioOutputRuntimeStateChanged = {},
        onAudioOutputRuntimeEvent = { outputToken, sourceEncoding, st ->
            handler.post {
                if (outputMode.applyAudioRuntimeIfCurrent(audioGen, st, outputToken = outputToken, sourceEncoding = sourceEncoding)) {
                    onFormatChanged()
                }
            }
        },
        dvFallbackReason = dvFallbackReason,
        activeAudioDecoderNameProvider = { outputMode.activeAudioDecoderName },
        onAudioOutputRouteChanged = { route ->
            handler.post {
                if (outputMode.onAudioOutputRouteChanged(audioGen, route)) onFormatChanged()
            }
        },
        onAudioDecoderSelected = { mediaItemGen, decoderName ->
            handler.post {
                if (outputMode.onAudioDecoderInitialized(audioGen, mediaItemGen, decoderName)) onFormatChanged()
            }
        },
        onAudioTrackStarted = { mediaItemGen, encoding, sampleRate, channels ->
            handler.post {
                if (outputMode.onAudioTrackInitialized(audioGen, mediaItemGen, encoding, sampleRate, channels)) onFormatChanged()
            }
        },
        subtitleOffsetMsProvider = subtitleOffsetMsProvider,
        listenerFactory = listenerFactory,
    )

    fun handleDecoderFallback(
        error: PlaybackException,
        currentVideoCodecLabel: String?,
        usePreferFfmpeg: Boolean,
        retriedWithFfmpegFallback: Boolean,
        alreadyAtDvBaseLayer: Boolean,
        forceDvP81Fallback: Boolean = false,
        forceDvFallback: Boolean,
        excludedVideoDecoders: MutableSet<String>,
        sourceDvProfileHint: String? = null,
        canTryDvP81Fallback: Boolean = false,
        retriedTimeoutSameConfig: Boolean = false,
        onMarkTimeoutSameConfigRetry: () -> Unit = {},
        onMarkDvP81Fallback: () -> Unit = {},
        onMarkDvFallback: (reason: String?) -> Unit,
        onMarkFfmpegFallback: () -> Unit,
        onRebuild: (nextForceDvP81: Boolean, nextForceDv: Boolean, nextForceFfmpeg: Boolean, nextDvFallbackReason: String?) -> Unit,
    ): Boolean {
        val decision = resolvePlayerDecoderRecovery(
            error = error,
            currentVideoCodecLabel = currentVideoCodecLabel,
            usePreferFfmpeg = usePreferFfmpeg,
            retriedWithFfmpegFallback = retriedWithFfmpegFallback,
            retriedWithDvFallback = alreadyAtDvBaseLayer,
            forceDvFallback = forceDvFallback,
            excludedVideoDecoders = excludedVideoDecoders,
            sourceDvProfileHint = sourceDvProfileHint,
            canTryDvP81Fallback = canTryDvP81Fallback,
            retriedTimeoutSameConfig = retriedTimeoutSameConfig,
        )
        PlayerDiagnosticLogger.w(
            PlayerDiagnosticLogger.TAG_PLAYER,
            "decoder_recovery action=${decision.action} failedCodec=${decision.failedCodecName} error=${error.errorCodeName}",
        )
        return when (decision.action) {
            PlayerRecoveryAction.RETRY_SAME_CONFIG -> {
                onMarkTimeoutSameConfigRetry()
                onRebuild(forceDvP81Fallback, forceDvFallback, forceFfmpegFallback(retriedWithFfmpegFallback, usePreferFfmpeg, false), null)
                true
            }
            PlayerRecoveryAction.FALLBACK_DOLBY_VISION_TO_P81 -> {
                onMarkDvP81Fallback()
                onRebuild(true, false, forceFfmpegFallback(retriedWithFfmpegFallback, usePreferFfmpeg, false), null)
                true
            }
            PlayerRecoveryAction.FALLBACK_DOLBY_VISION_TO_BASE -> {
                onMarkDvFallback(decision.dvFallbackReason)
                onRebuild(false, true, forceFfmpegFallback(retriedWithFfmpegFallback, usePreferFfmpeg, false), decision.dvFallbackReason)
                true
            }
            PlayerRecoveryAction.EXCLUDE_VIDEO_DECODER -> {
                val failedName = decision.failedCodecName ?: return false
                excludedVideoDecoders.add(failedName)
                onRebuild(forceDvP81Fallback, forceDvFallback, forceFfmpegFallback(retriedWithFfmpegFallback, usePreferFfmpeg, false), null)
                true
            }
            PlayerRecoveryAction.FALLBACK_AUDIO_FFMPEG -> {
                onMarkFfmpegFallback()
                onRebuild(forceDvP81Fallback, forceDvFallback, true, null)
                true
            }
            PlayerRecoveryAction.NONE -> false
        }
    }

    private fun forceFfmpegFallback(
        retriedWithFfmpegFallback: Boolean,
        usePreferFfmpeg: Boolean,
        explicit: Boolean,
    ): Boolean = explicit || retriedWithFfmpegFallback
}
