package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.feature.player.audio.AudioOutputMode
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
        forceDvFallback: Boolean,
        excludedVideoDecoders: Set<String>,
        effectiveAudioMode: AudioOutputMode,
        assFontScale: Float,
        disableExoFrameRateSwitching: Boolean,
        resumeFromMs: Long,
        targetPlaybackSpeed: Float,
        autoPlay: Boolean,
        handler: Handler,
        outputMode: PlayerOutputModeController,
        audioGen: Int,
        dvGen: Int,
        onAssIntroHints: (List<IntroSegment>) -> Unit,
        onVideoFrameRateDetected: (Float) -> Unit,
        onFormatChanged: () -> Unit,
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
        onFormatChanged = onFormatChanged,
        dvCompatMode = outputMode.dvCompatMode,
        sourceDvProfileProvider = { outputMode.currentSourceDvProfile },
        onDvRuntimeStateChanged = { st: DolbyVisionRuntimeState ->
            handler.post {
                if (outputMode.applyDvRuntimeIfCurrent(dvGen, st)) onFormatChanged()
            }
        },
        onAudioOutputRuntimeStateChanged = { st: AudioOutputRuntimeState ->
            handler.post {
                if (outputMode.applyAudioRuntimeIfCurrent(audioGen, st)) onFormatChanged()
            }
        },
        listenerFactory = listenerFactory,
    )

    fun handleDecoderFallback(
        error: PlaybackException,
        currentVideoCodecLabel: String?,
        usePreferFfmpeg: Boolean,
        retriedWithFfmpegFallback: Boolean,
        alreadyAtDvBaseLayer: Boolean,
        forceDvFallback: Boolean,
        excludedVideoDecoders: MutableSet<String>,
        onMarkDvFallback: () -> Unit,
        onMarkFfmpegFallback: () -> Unit,
        onRebuild: (nextForceDv: Boolean, nextForceFfmpeg: Boolean) -> Unit,
    ): Boolean {
        val decision = resolvePlayerDecoderRecovery(
            error = error,
            currentVideoCodecLabel = currentVideoCodecLabel,
            usePreferFfmpeg = usePreferFfmpeg,
            retriedWithFfmpegFallback = retriedWithFfmpegFallback,
            retriedWithDvFallback = alreadyAtDvBaseLayer,
            forceDvFallback = forceDvFallback,
            excludedVideoDecoders = excludedVideoDecoders,
        )
        PlayerDiagnosticLogger.w(
            PlayerDiagnosticLogger.TAG_PLAYER,
            "decoder_recovery action=${decision.action} failedCodec=${decision.failedCodecName} error=${error.errorCodeName}",
        )
        return when (decision.action) {
            PlayerRecoveryAction.FALLBACK_DOLBY_VISION_TO_BASE -> {
                onMarkDvFallback()
                decision.failedCodecName?.takeIf { it.isNotBlank() }?.let { excludedVideoDecoders.add(it) }
                onRebuild(true, forceFfmpegFallback(retriedWithFfmpegFallback, usePreferFfmpeg, false))
                true
            }
            PlayerRecoveryAction.EXCLUDE_VIDEO_DECODER -> {
                val failedName = decision.failedCodecName ?: return false
                excludedVideoDecoders.add(failedName)
                onRebuild(forceDvFallback, forceFfmpegFallback(retriedWithFfmpegFallback, usePreferFfmpeg, false))
                true
            }
            PlayerRecoveryAction.FALLBACK_AUDIO_FFMPEG -> {
                onMarkFfmpegFallback()
                onRebuild(forceDvFallback, true)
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
