package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.server.PlaySource
import io.github.peerless2012.ass.media.AssHandler
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal data class PlayerBufferTelemetry(
    val bufferedPosMs: Long,
    val bufferedAheadMs: Long,
    val activeReadAheadMb: Int,
    val downloadBytesPerSec: Long,
)

internal class PlayerSessionResources {
    var pendingPrefetchedHead: PrefetchedHeadChunk? = null
    var lastSource: PlaySource? = null
    @Volatile var lastBufferConfig: PlaybackBufferConfig? = null
    var activeBandwidthMeter: RealtimeBandwidthMeter? = null
    var activeBufferSlot: SessionDirectBufferSlot? = null
    var activeCallRegistry: SessionCallRegistry? = null
    var activePipelineConfig: PlayerPipelineConfig? = null
        private set
    val sessionSlowFailoverCount = AtomicInteger(0)
    @Volatile var detectedBitrateBps: Long? = null
    val sessionRedirectCache = ConcurrentHashMap<String, Uri>()
    var lastTelemetryAtMs = 0L
    var retriedWithDvP81Fallback = false
    var retriedWithDvFallback = false
    var dvFallbackReason: String? = null
    var retriedWithFfmpegFallback = false
    var retriedTimeoutSameConfig = false
    val excludedVideoDecoders = linkedSetOf<String>()
    var currentAssFontScale: Float = 0.96f

    fun resolveEffectiveBufferConfig(context: Context, source: PlaySource): PlaybackBufferConfig =
        lastBufferConfig ?: resolvePlaybackBufferConfig(
            settings = AppSettingsStore.Settings(),
            streamBitrateBps = null,
            largeMemoryClassMb = queryLargeMemoryClassMb(context),
            totalRamMb = queryTotalRamMb(context),
            isHls = isHlsPlaySource(source),
        )

    fun resetForPrepareStart(source: PlaySource, bufferConfig: PlaybackBufferConfig?, prefetchedHead: PrefetchedHeadChunk?) {
        lastSource = source
        lastBufferConfig = bufferConfig
        retriedWithDvP81Fallback = false
        retriedWithDvFallback = false
        dvFallbackReason = null
        retriedWithFfmpegFallback = false
        retriedTimeoutSameConfig = false
        excludedVideoDecoders.clear()
        pendingPrefetchedHead = prefetchedHead
    }

    fun recordBuiltPipelineConfig(config: PlayerPipelineConfig) {
        activePipelineConfig = config
    }

    fun resetTransportForBuild() {
        sessionRedirectCache.clear()
        sessionSlowFailoverCount.set(0)
        activeCallRegistry?.cancelAll()
        activeCallRegistry = null
        activePipelineConfig = null
        detectedBitrateBps = null
        activeBufferSlot?.dispose()
        lastTelemetryAtMs = 0L
    }

    fun resetForNextEpisode(nextSrc: PlaySource) {
        pendingPrefetchedHead = null
        lastSource = nextSrc
        detectedBitrateBps = null
        lastBufferConfig = lastBufferConfig?.copy(streamBitrateBps = null)
        sessionSlowFailoverCount.set(0)
        retriedWithDvP81Fallback = false
        retriedWithDvFallback = false
        dvFallbackReason = null
        retriedWithFfmpegFallback = false
        retriedTimeoutSameConfig = false
        excludedVideoDecoders.clear()
    }

    fun applyBuiltPipeline(pipeline: BuiltPlayerPipeline) {
        activeCallRegistry = pipeline.callRegistry
        activeBandwidthMeter = pipeline.bandwidthMeter
        activeBufferSlot = pipeline.bufferSlot
        activePipelineConfig = pipeline.config
    }

    fun disposeActiveSession() {
        activeCallRegistry?.cancelAll()
        activeCallRegistry = null
        activePipelineConfig = null
        activeBufferSlot?.dispose()
        activeBufferSlot = null
        activeBandwidthMeter = null
        detectedBitrateBps = null
    }

    fun releaseAll() {
        pendingPrefetchedHead = null
        disposeActiveSession()
        sessionSlowFailoverCount.set(0)
        sessionRedirectCache.clear()
    }

    fun consumePrefetchedHead(): PrefetchedHeadChunk? {
        val head = pendingPrefetchedHead
        pendingPrefetchedHead = null
        return head
    }

    fun effectiveBitrateBps(): Long? = lastBufferConfig?.streamBitrateBps ?: detectedBitrateBps

    fun shouldRebuildPcmForSpeed(
        speed: Float,
        outputMode: PlayerOutputModeController,
        audioCodec: String?,
    ): Pair<Boolean, Boolean> {
        val isNonNormalSpeed = kotlin.math.abs(speed - 1f) > 0.01f
        val needEnter = isNonNormalSpeed && !outputMode.forcePcmAudioForSpeed &&
            outputMode.audioOutputMode != AudioOutputMode.PCM && audioCodecLikelyPassthrough(audioCodec)
        val needExit = !isNonNormalSpeed && outputMode.forcePcmAudioForSpeed &&
            outputMode.audioOutputMode != AudioOutputMode.PCM
        return needEnter to needExit
    }

    fun computeTelemetry(exoPlayer: ExoPlayer, posMs: Long, nowElapsedMs: Long): PlayerBufferTelemetry {
        val bufferedPos = exoPlayer.bufferedPosition.coerceAtLeast(posMs)
        val exoAheadMs = (bufferedPos - posMs).coerceAtLeast(0L)
        val slot = activeBufferSlot
        val ownerKey = lastSource?.streamUrl
        val offHeapBytes = slot?.bufferedBytesForOwner(ownerKey) ?: 0
        val bufferedAheadMs = exoAheadMs + estimateReadAheadBufferedMs(offHeapBytes, effectiveBitrateBps())
        val activeReadAheadMb = if (slot != null && (slot.isInUseByOwner(ownerKey) || offHeapBytes > 0)) {
            if (offHeapBytes > 0) ((offHeapBytes + 512 * 1024) / (1024 * 1024)).coerceAtLeast(1)
            else slot.capacityBytes / (1024 * 1024)
        } else 0
        val downloadBytesPerSec = activeBandwidthMeter?.currentBytesPerSec(nowElapsedMs) ?: 0L
        return PlayerBufferTelemetry(bufferedPos, bufferedAheadMs, activeReadAheadMb, downloadBytesPerSec)
    }
}

internal fun shouldForcePcmForSpeedOnBuild(
    speed: Float,
    configuredAudioMode: AudioOutputMode,
    audioCodec: String? = null,
    assumePassthroughWhenCodecUnknown: Boolean = false,
): Boolean {
    if (configuredAudioMode == AudioOutputMode.PCM) return false
    if (kotlin.math.abs(speed - 1f) <= 0.01f) return false
    return if (audioCodec.isNullOrBlank()) {
        assumePassthroughWhenCodecUnknown
    } else {
        audioCodecLikelyPassthrough(audioCodec)
    }
}

internal fun resolveAssFontScale(sizeLabel: String): Float = when (sizeLabel) {
    "小" -> 0.85f
    "大" -> 1.15f
    "特大" -> 1.35f
    else -> 0.96f
}

internal data class DecoderRecoveryRebuildTarget(
    val source: PlaySource,
    val resumePosMs: Long,
)

internal fun resolveDecoderRecoveryRebuildTarget(
    currentSource: PlaySource?,
    playbackReadySeen: Boolean,
    currentPositionMs: Long,
    currentInitialResumeMs: Long,
): DecoderRecoveryRebuildTarget? {
    val src = currentSource ?: return null
    val pos = if (playbackReadySeen) currentPositionMs.coerceAtLeast(0L) else currentInitialResumeMs.coerceAtLeast(0L)
    return DecoderRecoveryRebuildTarget(src, pos)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun createControllerPlayerListener(
    exoPlayer: ExoPlayer,
    newAssHandler: AssHandler,
    forceDvP81Fallback: Boolean = false,
    forceDvFallback: Boolean,
    usePreferFfmpeg: Boolean,
    isCurrentPlayer: () -> Boolean,
    currentSource: () -> PlaySource?,
    currentVideoCodecLabel: () -> String?,
    sourceDvProfileHint: () -> String? = { null },
    canTryDvP81Fallback: () -> Boolean = { false },
    retriedTimeoutSameConfig: () -> Boolean = { false },
    retriedWithFfmpegFallback: () -> Boolean,
    alreadyAtDvBaseLayer: () -> Boolean,
    excludedVideoDecoders: MutableSet<String>,
    onMarkTimeoutSameConfigRetry: () -> Unit = {},
    onMarkDvP81Fallback: () -> Unit = {},
    onMarkDvFallback: (reason: String?) -> Unit,
    onMarkFfmpegFallback: () -> Unit,
    progressReporter: PlayerProgressReporter,
    trackManager: PlayerTrackManager,
    onReleaseAndRebuild: (targetSource: PlaySource, nextForceDvP81: Boolean, nextForceDv: Boolean, nextForceFfmpeg: Boolean, nextDvFallbackReason: String?, resumePosMs: Long, autoPlay: Boolean) -> Unit,
    onUnsupportedDvP5: (message: String) -> Unit = {},
    onError: (PlaybackFailureInfo, String) -> Unit,
    onRenderedFirstFrame: () -> Unit,
    onIsPlayingChanged: (Boolean) -> Unit,
    onPlayWhenReadyChanged: (Boolean) -> Unit,
    onEndedFromPlayer: () -> Unit,
    onSpeedChanged: (Float) -> Unit,
    onTracksUpdated: (Boolean) -> Unit,
    onBufferingChanged: (Boolean) -> Unit,
    onPlaybackEndedChanged: (Boolean) -> Unit,
    hasPlayerError: () -> Boolean,
    onStatsChanged: () -> Unit,
): Player.Listener = buildCineArkPlayerListener(
    exoPlayer = exoPlayer,
    assHandler = newAssHandler,
    isCurrentPlayer = isCurrentPlayer,
    onTryFallback = { error ->
        PlayerPipelineLifecycle.handleDecoderFallback(
            error = error,
            currentVideoCodecLabel = currentVideoCodecLabel(),
            usePreferFfmpeg = usePreferFfmpeg,
            retriedWithFfmpegFallback = retriedWithFfmpegFallback(),
            alreadyAtDvBaseLayer = alreadyAtDvBaseLayer(),
            forceDvP81Fallback = forceDvP81Fallback,
            forceDvFallback = forceDvFallback,
            excludedVideoDecoders = excludedVideoDecoders,
            sourceDvProfileHint = sourceDvProfileHint(),
            canTryDvP81Fallback = canTryDvP81Fallback(),
            retriedTimeoutSameConfig = retriedTimeoutSameConfig(),
            onMarkTimeoutSameConfigRetry = onMarkTimeoutSameConfigRetry,
            onMarkDvP81Fallback = onMarkDvP81Fallback,
            onMarkDvFallback = onMarkDvFallback,
            onMarkFfmpegFallback = onMarkFfmpegFallback,
            onRebuild = { nextForceDvP81, nextForceDv, nextForceFfmpeg, nextDvFallbackReason ->
                val wasPlaying = exoPlayer.playWhenReady
                val hadReady = progressReporter.playbackReadySeen
                val target = resolveDecoderRecoveryRebuildTarget(
                    currentSource = currentSource(),
                    playbackReadySeen = hadReady,
                    currentPositionMs = exoPlayer.currentPosition,
                    currentInitialResumeMs = progressReporter.initialResumeMs,
                ) ?: return@handleDecoderFallback
                trackManager.captureSelectionForDecoderRebuild(hadReady)
                onReleaseAndRebuild(target.source, nextForceDvP81, nextForceDv, nextForceFfmpeg, nextDvFallbackReason, target.resumePosMs, wasPlaying)
                trackManager.applyPendingTrackRestores()
            },
        )
    },
    onError = { error ->
        onBufferingChanged(false)
        val resolved = formatPlaybackError(error, sourceDvProfileHint(), currentVideoCodecLabel())
        onError(resolved.failureInfo, resolved.displayMessage)
    },
    onRenderedFirstFrame = onRenderedFirstFrame,
    onIsPlayingChanged = { playing ->
        onIsPlayingChanged(playing)
        progressReporter.onIsPlayingChanged(exoPlayer, playing)
    },
    onSeekDiscontinuity = { posMs, reason -> progressReporter.onPositionDiscontinuity(posMs, reason) },
    onPlayWhenReadyChanged = { pwr, reason ->
        onPlayWhenReadyChanged(pwr)
        if (!pwr && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && exoPlayer.mediaItemCount > 1) {
            onBufferingChanged(false)
            onPlaybackEndedChanged(true)
            onEndedFromPlayer()
        } else {
            progressReporter.onPlayWhenReadyChanged(exoPlayer, pwr)
        }
    },
    onSpeedChanged = onSpeedChanged,
    onTracksChanged = { hasAss ->
        trackManager.applyPendingPolicies()
        onTracksUpdated(hasAss || trackManager.hasSelectedAssTrack())
        onStatsChanged()
        if (!hasPlayerError() && detectUnsupportedDvP5VideoTrack(exoPlayer.currentTracks, sourceDvProfileHint())) {
            onUnsupportedDvP5(UNSUPPORTED_DV_P5_MESSAGE)
        }
    },
    onPlaybackStateChanged = { playbackState ->
        onPlaybackEndedChanged(playbackState == Player.STATE_ENDED)
        when (playbackState) {
            Player.STATE_BUFFERING, Player.STATE_IDLE -> if (!hasPlayerError()) onBufferingChanged(true)
            Player.STATE_READY -> {
                onBufferingChanged(false)
                progressReporter.markPlaybackReady()
            }
            Player.STATE_ENDED -> {
                onBufferingChanged(false)
                onEndedFromPlayer()
            }
        }
    },
    onStatsChanged = onStatsChanged,
)
