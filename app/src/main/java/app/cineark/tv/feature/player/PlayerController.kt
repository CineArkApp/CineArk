package app.cineark.tv.feature.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.danmaku.DanmakuCandidateEpisode
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.danmaku.ak.DanmakuContext
import app.cineark.tv.feature.server.IntroLookupRequest
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.player.ass.loadLocalFontsIntoAss
import app.cineark.tv.feature.player.audio.ActiveAudioOutputPath
import app.cineark.tv.feature.player.audio.AudioOutputMode
import app.cineark.tv.feature.player.audio.AudioOutputRuntimeState
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.server.PlaySource
import io.github.peerless2012.ass.media.AssHandler
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 播放控制器门面：管理 ExoPlayer 生命周期、起播/重试/容灾降级与进度上报，
 * 具体职责委托给 [SerializedProgressPersister]、[PlayerTrackManager]、[PlayerIntroDanmakuController]、
 * [PlayerPreloadSlot]、[PlayerRendererFactory] 与 [PlayerStatsTracker]。
 */
class PlayerController(
    private val context: Context,
    private val danmakuRepo: DanmakuRepository,
    private val introRepo: IntroRepository,
    private val positionDao: PlaybackPositionDao? = null,
    private val baseHttpClient: OkHttpClient? = null,
) {
    var player by mutableStateOf<ExoPlayer?>(null)
        private set
    var isBuffering by mutableStateOf(true)
        private set
    var playerError by mutableStateOf<String?>(null)
        private set
    internal var lastFailureInfo by mutableStateOf<PlaybackFailureInfo?>(null)
        private set
    internal var sameSourceRetryCount: Int = 0
        private set
    var tracksRevision by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var playWhenReady by mutableStateOf(true)
        private set
    var isWaitingForDisplaySync by mutableStateOf(false)
        private set
    private var resumeAfterDisplaySync = false
    private var disableExoFrameRateSwitching = false

    private var playbackSpeedState by mutableFloatStateOf(1f)
    val playbackSpeed: Float get() = playbackSpeedState
    var playbackEnded by mutableStateOf(false)
        private set
    var mediaStats by mutableStateOf(PlayerMediaStats())
        private set
    var bufferedAheadMs by mutableLongStateOf(0L)
        private set
    var downloadBytesPerSec by mutableLongStateOf(0L)
        private set
    var activeReadAheadMb by mutableIntStateOf(0)
        private set
    var assHandler by mutableStateOf<AssHandler?>(null)
        private set
    var isAssActive by mutableStateOf(false)
        private set
    private var currentAssFontScale: Float = 0.96f
    private var audioOutputModeState by mutableStateOf(AudioOutputMode.defaultForPlatform(BuildConfig.IS_TV_FLAVOR))
    val audioOutputMode: AudioOutputMode get() = audioOutputModeState
    private var audioRuntimeState by mutableStateOf(
        AudioOutputRuntimeState(
            configuredMode = audioOutputModeState,
            activePath = if (audioOutputModeState == AudioOutputMode.PCM) {
                ActiveAudioOutputPath.FFMPEG_PCM
            } else {
                ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
            },
        ),
    )
    private val audioRuntimeGeneration = AtomicInteger(0)
    private var forcePcmAudioForSpeed = false
    private var dvCompatModeState by mutableStateOf(DolbyVisionCompatMode.DEFAULT)
    val dvCompatMode: DolbyVisionCompatMode get() = dvCompatModeState
    var dvRuntimeState by mutableStateOf(DolbyVisionRuntimeState())
        private set
    private val dvRuntimeGeneration = AtomicInteger(0)
    private var currentSourceDvProfile: String? = null

    private val coroutineErrorHandler = CoroutineExceptionHandler { _, t ->
        android.util.Log.e("CineArkPlayer", "Uncaught player coroutine error", t)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineErrorHandler)
    private val progressPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineErrorHandler)
    private val handler = Handler(Looper.getMainLooper())
    private val progressReporter = PlayerProgressReporter(
        persistScope = progressPersistScope,
        positionDao = positionDao,
        handler = handler,
        playerProvider = { player },
        isWaitingForDisplaySyncProvider = { isWaitingForDisplaySync },
    )
    private val preloadSlot = PlayerPreloadSlot()
    private val trackManager = PlayerTrackManager(
        playerProvider = { player },
        playbackReadySeenProvider = { progressReporter.playbackReadySeen },
        onTracksChanged = { tracksRevision += 1 },
    )
    private val introDanmaku = PlayerIntroDanmakuController(
        context = context,
        scope = scope,
        danmakuRepo = danmakuRepo,
        introRepo = introRepo,
        playerProvider = { player },
        lastSourceProvider = { lastSource },
        resumeItemIdProvider = { progressReporter.resumeItemId },
        onStartTicker = ::startTicker,
    )

    // Compose 状态委托（保持对外 API 与重组行为完全兼容）
    val isNextEpisodePreloaded: Boolean get() = preloadSlot.isNextEpisodePreloaded
    val danmakuState: DanmakuLoadState get() = introDanmaku.danmakuState
    val danmakuOffsetMs: Long get() = introDanmaku.danmakuOffsetMsState
    val danmakuSearchLoading: Boolean get() = introDanmaku.danmakuSearchLoading
    val danmakuSearchQuery: String get() = introDanmaku.danmakuSearchQuery
    val danmakuSearchError: String? get() = introDanmaku.danmakuSearchError
    val danmakuCandidates: List<DanmakuCandidateAnime> get() = introDanmaku.danmakuCandidates
    val drawOps: List<DanmakuContext.DrawOp> get() = introDanmaku.drawOps
    val opacity: Float get() = introDanmaku.opacity
    val introSegments: List<IntroSegment> get() = introDanmaku.introSegments
    val activeIntroSegment: IntroSegment? get() = introDanmaku.activeIntroSegment

    private var onVideoFrameRateDetected: ((Float) -> Unit)? = null
    private var onPreloadCheckTick: ((posMs: Long, durMs: Long, bufferedPosMs: Long) -> Unit)? = null
    private var pendingPrefetchedHead: PrefetchedHeadChunk? = null
    private var lastSource: PlaySource? = null
    @Volatile
    private var lastBufferConfig: PlaybackBufferConfig? = null
    private var activeBandwidthMeter: RealtimeBandwidthMeter? = null
    private var activeBufferSlot: SessionDirectBufferSlot? = null
    private var activeCallRegistry: SessionCallRegistry? = null
    private val sessionSlowFailoverCount = AtomicInteger(0)
    @Volatile
    private var detectedBitrateBps: Long? = null
    private val sessionRedirectCache = ConcurrentHashMap<String, Uri>()
    private var lastTelemetryAtMs = 0L
    private var retriedWithDvFallback = false
    private var retriedWithFfmpegFallback = false
    private val excludedVideoDecoders = linkedSetOf<String>()

    internal val readyForProgress: Boolean get() = progressReporter.playbackReadySeen
    private var onPlaybackEnded: (() -> Unit)? = null
    private var endedNotified = false

    fun setProgressReporter(
        cb: (positionMs: Long, durationMs: Long, isPaused: Boolean, stopped: Boolean, completed: Boolean) -> Unit,
    ) = progressReporter.setProgressReporter(cb)

    fun setOnPlaybackEnded(cb: () -> Unit) { onPlaybackEnded = cb }
    fun setOnVideoFrameRateDetected(cb: ((Float) -> Unit)?) { onVideoFrameRateDetected = cb }
    fun setOnPreloadCheckTick(cb: ((posMs: Long, durMs: Long, bufferedPosMs: Long) -> Unit)?) { onPreloadCheckTick = cb }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun setDisableExoFrameRateSwitching(disabled: Boolean) {
        disableExoFrameRateSwitching = disabled
        player?.setVideoChangeFrameRateStrategy(
            if (disabled) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
        )
    }

    fun beginDisplaySyncHold(): Boolean {
        val p = player ?: return false
        if (playbackEnded || playerError != null) return false
        if (!p.playWhenReady && !isWaitingForDisplaySync) return false
        isWaitingForDisplaySync = true
        resumeAfterDisplaySync = true
        if (p.playWhenReady) p.playWhenReady = false
        return true
    }

    fun endDisplaySyncHold(userInitiated: Boolean = false) {
        if (!isWaitingForDisplaySync) return
        val shouldResume = resumeAfterDisplaySync || userInitiated
        isWaitingForDisplaySync = false
        resumeAfterDisplaySync = false
        if (shouldResume && !playbackEnded && playerError == null) {
            player?.playWhenReady = true
        }
    }

    fun isCurrentAssLikely(): Boolean = isSourceAssLikely(
        externalSubtitles = lastSource?.externalSubtitles.orEmpty(),
        isAssActive = isAssActive,
        hasAssTrack = (assHandler?.track != null) || trackManager.hasAnyAssTrack(),
    )

    fun hasPreloadedNextEpisode(itemId: String): Boolean =
        preloadSlot.hasPreloadedNextEpisode(player, itemId)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun preloadNextEpisode(itemId: String, source: PlaySource): Boolean =
        preloadSlot.preloadNextEpisode(
            player = player,
            currentSource = lastSource,
            itemId = itemId,
            nextSource = source,
            currentAssLikely = isCurrentAssLikely(),
            buildMediaItem = ::buildMediaItem,
        )

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun cancelNextEpisodePreload() = preloadSlot.cancelNextEpisodePreload(player)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun transitionToPreloadedNextEpisode(
        itemId: String,
        serverId: String,
        knownDurationMs: Long,
        resumeFromMs: Long = 0L,
        sourceDvProfile: String? = null,
    ): Boolean {
        val p = player ?: return false
        val nextSrc = preloadSlot.consumeForTransition(p, itemId) ?: return false
        progressReporter.flushStoppedReport(completed = playbackEnded)

        isWaitingForDisplaySync = false
        resumeAfterDisplaySync = false
        endedNotified = false
        playbackEnded = false
        playerError = null
        lastFailureInfo = null
        sameSourceRetryCount = 0
        pendingPrefetchedHead = null
        isBuffering = false
        lastSource = nextSrc
        detectedBitrateBps = null
        lastBufferConfig = lastBufferConfig?.copy(streamBitrateBps = null)
        sessionSlowFailoverCount.set(0)
        retriedWithDvFallback = false
        retriedWithFfmpegFallback = false
        excludedVideoDecoders.clear()
        currentSourceDvProfile = sourceDvProfile
        dvRuntimeGeneration.incrementAndGet()
        dvRuntimeState = DolbyVisionRuntimeState(
            configuredMode = dvCompatModeState,
            activePath = ActiveDvOutputPath.NATIVE,
            sourceProfile = sourceDvProfile,
        )
        introDanmaku.resetForNextEpisode()
        trackManager.clearPendingPolicies()
        onPlaybackEnded = null
        onPreloadCheckTick = null
        progressReporter.resetForNextEpisode(itemId, serverId, knownDurationMs, resumeFromMs)
        val startMs = resumeFromMs.coerceAtLeast(0L)

        p.pauseAtEndOfMediaItems = false
        p.seekTo(1, startMs)
        p.removeMediaItem(0)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.playWhenReady = true
        playWhenReady = true
        mediaStats = PlayerMediaStats(
            streamContainer = nextSrc.container,
            directPlay = nextSrc.directPlay,
            audioOutputSummary = formatCurrentAudioOutputSummary(),
            dvRuntimeState = dvRuntimeState,
        )
        tracksRevision += 1
        refreshMediaStats()
        startTicker()
        return true
    }

    internal fun prepare(
        source: PlaySource,
        resumeFromMs: Long = 0L,
        audioOutputMode: AudioOutputMode = this.audioOutputMode,
        dvCompatMode: DolbyVisionCompatMode = this.dvCompatMode,
        sourceDvProfile: String? = null,
        bufferConfig: PlaybackBufferConfig? = null,
        disableExoFrameRateSwitching: Boolean = this.disableExoFrameRateSwitching,
        initialPlaybackSpeed: Float = 1f,
        prefetchedHead: PrefetchedHeadChunk? = null,
    ) {
        lastSource = source
        lastBufferConfig = bufferConfig
        this.audioOutputModeState = audioOutputMode
        this.dvCompatModeState = dvCompatMode
        this.currentSourceDvProfile = sourceDvProfile
        this.disableExoFrameRateSwitching = disableExoFrameRateSwitching
        forcePcmAudioForSpeed = false
        retriedWithDvFallback = false
        retriedWithFfmpegFallback = false
        excludedVideoDecoders.clear()
        sameSourceRetryCount = 0
        lastFailureInfo = null
        introDanmaku.advanceGeneration()
        pendingPrefetchedHead = prefetchedHead
        trackManager.clearPendingPolicies()
        progressReporter.resetSession()
        prepareInternal(
            source = source,
            resumeFromMs = resumeFromMs,
            forceDvFallback = false,
            forceFfmpegFallback = false,
            targetPlaybackSpeed = initialPlaybackSpeed,
        )
    }

    internal fun captureRestoreSnapshot(): PlaybackRestoreSnapshot {
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        val (subDisabled, subTrack, audioTrack) = trackManager.captureCurrentTrackSelection()
        return PlaybackRestoreSnapshot(
            positionMs = pos,
            subtitleTrackIndex = subTrack,
            subtitlesDisabled = subDisabled,
            audioTrackIndex = audioTrack,
            playbackSpeed = playbackSpeedState,
        )
    }

    internal fun setPendingTrackRestore(snapshot: PlaybackRestoreSnapshot) =
        trackManager.setPendingTrackRestore(snapshot)

    fun setAudioOutputMode(mode: AudioOutputMode) {
        if (audioOutputModeState == mode) return
        val prevMode = audioOutputModeState
        audioOutputModeState = mode
        if (mode == AudioOutputMode.PCM) {
            forcePcmAudioForSpeed = false
        }
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_AUDIO,
            "setAudioOutputMode $prevMode -> $mode posMs=$curPos",
        )
        val curSrc = lastSource ?: return
        val wasPlaying = player?.playWhenReady ?: true
        val (prevSubDisabled, prevSubTrack, prevAudioTrack) = trackManager.captureCurrentTrackSelection()
        player?.release()
        player = null
        sessionRedirectCache.clear()
        retriedWithFfmpegFallback = false
        trackManager.stageTrackRestore(prevSubDisabled, prevSubTrack, prevAudioTrack)
        prepareInternal(
            source = curSrc,
            resumeFromMs = curPos,
            forceDvFallback = retriedWithDvFallback,
            forceFfmpegFallback = false,
            autoPlay = wasPlaying,
            targetPlaybackSpeed = playbackSpeedState,
        )
        trackManager.applyPendingTrackRestores()
    }

    fun setDvCompatMode(mode: DolbyVisionCompatMode) {
        if (dvCompatModeState == mode) return
        dvCompatModeState = mode
        val curSrc = lastSource ?: return
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        val wasPlaying = player?.playWhenReady ?: true
        val (prevSubDisabled, prevSubTrack, prevAudioTrack) = trackManager.captureCurrentTrackSelection()
        player?.release()
        player = null
        sessionRedirectCache.clear()
        retriedWithDvFallback = false
        excludedVideoDecoders.clear()
        trackManager.stageTrackRestore(prevSubDisabled, prevSubTrack, prevAudioTrack)
        prepareInternal(
            source = curSrc,
            resumeFromMs = curPos,
            forceDvFallback = false,
            forceFfmpegFallback = retriedWithFfmpegFallback,
            autoPlay = wasPlaying,
            targetPlaybackSpeed = playbackSpeedState,
        )
        trackManager.applyPendingTrackRestores()
    }

    fun setAssFontScaleForLabel(sizeLabel: String) {
        val scale = when (sizeLabel) {
            "小" -> 0.85f
            "大" -> 1.15f
            "特大" -> 1.35f
            else -> 0.96f
        }
        currentAssFontScale = scale
        assHandler?.render?.setFontScale(scale)
        assHandler?.let { h -> if (h.videoTime >= 0L) h.videoTimeCallback?.invoke(h.videoTime) }
    }

    private fun buildMediaItem(source: PlaySource): MediaItem = buildCineArkMediaItem(source)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun prepareInternal(
        source: PlaySource,
        resumeFromMs: Long,
        forceDvFallback: Boolean,
        forceFfmpegFallback: Boolean,
        autoPlay: Boolean = true,
        targetPlaybackSpeed: Float = 1f,
    ) {
        try {
            require(source.directPlay) { "播放器只接受原始直播放源" }
            progressReporter.resetForPrepare(resumeFromMs)
            preloadSlot.clear()
            isWaitingForDisplaySync = false
            resumeAfterDisplaySync = false
            endedNotified = false
            isBuffering = true
            playerError = null
            lastFailureInfo = null
            playbackEnded = false
            isPlaying = false
            playWhenReady = autoPlay
            playbackSpeedState = targetPlaybackSpeed
            introDanmaku.resetActiveIntro()
            tracksRevision += 1

            val item = buildMediaItem(source)
            val isHls = isHlsPlaySource(source)
            sessionRedirectCache.clear()
            sessionSlowFailoverCount.set(0)
            activeCallRegistry?.cancelAll()
            activeCallRegistry = null
            detectedBitrateBps = null
            activeBufferSlot?.dispose()
            val effectiveBufferConfig = lastBufferConfig ?: resolvePlaybackBufferConfig(
                settings = AppSettingsStore.Settings(),
                streamBitrateBps = null,
                largeMemoryClassMb = queryLargeMemoryClassMb(context),
                totalRamMb = queryTotalRamMb(context),
                isHls = isHls,
            )
            val usePreferFfmpeg = audioOutputModeState == AudioOutputMode.PCM || forceFfmpegFallback
            val effectiveAudioMode = if (usePreferFfmpeg || forcePcmAudioForSpeed) {
                AudioOutputMode.PCM
            } else {
                audioOutputModeState
            }
            val runtimeGen = audioRuntimeGeneration.incrementAndGet()
            audioRuntimeState = AudioOutputRuntimeState(
                configuredMode = audioOutputModeState,
                activePath = if (effectiveAudioMode == AudioOutputMode.PCM) {
                    ActiveAudioOutputPath.FFMPEG_PCM
                } else {
                    ActiveAudioOutputPath.SYSTEM_PASSTHROUGH
                },
            )
            val dvGen = dvRuntimeGeneration.incrementAndGet()
            dvRuntimeState = DolbyVisionRuntimeState(
                configuredMode = dvCompatModeState,
                activePath = if (forceDvFallback) ActiveDvOutputPath.FALLBACK_HDR10 else ActiveDvOutputPath.NATIVE,
                sourceProfile = currentSourceDvProfile,
                fallbackReason = if (forceDvFallback) "异常自动降级" else null,
            )
            mediaStats = PlayerMediaStats(
                streamContainer = source.container,
                directPlay = source.directPlay,
                audioOutputSummary = formatCurrentAudioOutputSummary(forceFfmpegFallback),
                dvRuntimeState = dvRuntimeState,
            )
            assHandler?.release()
            isAssActive = false
            activeReadAheadMb = effectiveBufferConfig.readAheadBytes / (1024 * 1024)
            bufferedAheadMs = 0L
            downloadBytesPerSec = 0L
            lastTelemetryAtMs = 0L
            PlayerDiagnosticLogger.init(context)
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_PLAYER,
                "prepare container=${source.container} directPlay=${source.directPlay} configuredMode=$audioOutputModeState effectiveMode=$effectiveAudioMode resumeMs=$resumeFromMs speed=$targetPlaybackSpeed forceDv=$forceDvFallback forceFfmpeg=$forceFfmpegFallback forcePcmForSpeed=$forcePcmAudioForSpeed readAheadMb=$activeReadAheadMb",
            )
            val headToReuse = pendingPrefetchedHead
            pendingPrefetchedHead = null
            val pipeline = buildCineArkPlayerPipeline(
                context = context,
                baseHttpClient = baseHttpClient,
                source = source,
                item = item,
                effectiveBufferConfig = effectiveBufferConfig,
                redirectCache = sessionRedirectCache,
                sessionFailoverCount = sessionSlowFailoverCount,
                expectedBitrateBpsProvider = { lastBufferConfig?.streamBitrateBps ?: detectedBitrateBps },
                prefetchedHead = headToReuse,
                forceDvFallback = forceDvFallback,
                excludedVideoDecoders = excludedVideoDecoders.toSet(),
                audioOutputMode = effectiveAudioMode,
                assFontScale = currentAssFontScale,
                disableExoFrameRateSwitching = disableExoFrameRateSwitching,
                resumeFromMs = resumeFromMs,
                targetPlaybackSpeed = targetPlaybackSpeed,
                autoPlay = autoPlay,
                onAssIntroHints = { hints -> handler.post { introDanmaku.mergeAssStyleIntroSegments(hints) } },
                onVideoFrameRateDetected = { fps -> onVideoFrameRateDetected?.invoke(fps) },
                onFormatChanged = ::refreshMediaStats,
                dvCompatMode = dvCompatModeState,
                sourceDvProfileProvider = { currentSourceDvProfile },
                onDvRuntimeStateChanged = { st ->
                    handler.post {
                        if (dvRuntimeGeneration.get() == dvGen) {
                            dvRuntimeState = st
                            refreshMediaStats()
                        }
                    }
                },
                onAudioOutputRuntimeStateChanged = { st ->
                    handler.post {
                        if (audioRuntimeGeneration.get() == runtimeGen) {
                            audioRuntimeState = st
                            refreshMediaStats()
                        }
                    }
                },
                listenerFactory = { exoPlayer, newAssHandler ->
                    createPlayerListener(exoPlayer, newAssHandler, source, resumeFromMs, forceDvFallback, forceFfmpegFallback, usePreferFfmpeg)
                },
            )
            activeCallRegistry = pipeline.callRegistry
            activeBandwidthMeter = pipeline.bandwidthMeter
            activeBufferSlot = pipeline.bufferSlot
            assHandler = pipeline.assHandler
            player = pipeline.exoPlayer
            val fontsDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "fonts")
            scope.launch(Dispatchers.IO) { loadLocalFontsIntoAss(pipeline.assHandler, fontsDir) }
            tracksRevision += 1
            startTicker()
        } catch (t: Throwable) {
            PlayerDiagnosticLogger.e(PlayerDiagnosticLogger.TAG_PLAYER, "prepareInternal failed", t)
            isBuffering = false
            playerError = "${t.javaClass.simpleName}: ${t.localizedMessage ?: t.message ?: "播放器初始化失败"}"
            runCatching { player?.release() }
            player = null
            activeCallRegistry?.cancelAll()
            activeCallRegistry = null
            activeBufferSlot?.dispose()
            activeBufferSlot = null
            activeBandwidthMeter = null
            detectedBitrateBps = null
            runCatching { assHandler?.release() }
            assHandler = null
            isAssActive = false
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun createPlayerListener(
        exoPlayer: ExoPlayer,
        newAssHandler: AssHandler,
        source: PlaySource,
        resumeFromMs: Long,
        forceDvFallback: Boolean,
        forceFfmpegFallback: Boolean,
        usePreferFfmpeg: Boolean,
    ): Player.Listener = buildCineArkPlayerListener(
        exoPlayer = exoPlayer,
        assHandler = newAssHandler,
        isCurrentPlayer = { this@PlayerController.player === exoPlayer },
        onTryFallback = { error ->
            tryHandleDecoderFallback(exoPlayer, error, source, resumeFromMs, forceDvFallback, forceFfmpegFallback, usePreferFfmpeg)
        },
        onError = { error ->
            isBuffering = false
            val resolved = formatPlaybackError(error)
            lastFailureInfo = resolved.failureInfo
            playerError = resolved.displayMessage
        },
        onRenderedFirstFrame = {
            isBuffering = false
            playerError = null
            lastFailureInfo = null
            sameSourceRetryCount = 0
            progressReporter.markPlaybackReady()
            refreshMediaStats()
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_PLAYER,
                "first_frame video=${mediaStats.videoCodec} ${mediaStats.videoWidth}x${mediaStats.videoHeight} audio=${mediaStats.audioCodec} ${mediaStats.audioChannels}ch/${mediaStats.audioSampleRate}Hz out=${mediaStats.audioOutputSummary}",
            )
        },
        onIsPlayingChanged = { playing ->
            isPlaying = playing
            if (playing) startTicker()
            progressReporter.onIsPlayingChanged(exoPlayer, playing)
        },
        onSeekDiscontinuity = { posMs, reason -> progressReporter.onPositionDiscontinuity(posMs, reason) },
        onPlayWhenReadyChanged = { pwr, reason ->
            this@PlayerController.playWhenReady = pwr
            if (!pwr && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && exoPlayer.mediaItemCount > 1) {
                isBuffering = false
                playbackEnded = true
                if (!endedNotified) {
                    endedNotified = true
                    progressReporter.flushStoppedReport(completed = true)
                    onPlaybackEnded?.invoke()
                }
            } else {
                progressReporter.onPlayWhenReadyChanged(exoPlayer, pwr)
            }
        },
        onSpeedChanged = { speed -> playbackSpeedState = speed },
        onTracksChanged = { hasAss ->
            trackManager.applyPendingPolicies()
            isAssActive = hasAss || trackManager.hasSelectedAssTrack()
            tracksRevision += 1
            refreshMediaStats()
        },
        onPlaybackStateChanged = { playbackState ->
            playbackEnded = (playbackState == Player.STATE_ENDED)
            when (playbackState) {
                Player.STATE_BUFFERING, Player.STATE_IDLE -> if (playerError == null) isBuffering = true
                Player.STATE_READY -> {
                    isBuffering = false
                    progressReporter.markPlaybackReady()
                }
                Player.STATE_ENDED -> {
                    isBuffering = false
                    if (!endedNotified) {
                        endedNotified = true
                        progressReporter.flushStoppedReport(completed = true)
                        onPlaybackEnded?.invoke()
                    }
                }
            }
        },
        onStatsChanged = ::refreshMediaStats,
    )

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun tryHandleDecoderFallback(
        exoPlayer: ExoPlayer,
        error: PlaybackException,
        curSrc: PlaySource,
        resumeFromMs: Long,
        forceDvFallback: Boolean,
        forceFfmpegFallback: Boolean,
        usePreferFfmpeg: Boolean,
    ): Boolean {
        val alreadyAtDvBaseLayer = retriedWithDvFallback ||
            dvRuntimeState.activePath == ActiveDvOutputPath.CONVERTED_HDR10 ||
            dvRuntimeState.activePath == ActiveDvOutputPath.FALLBACK_HDR10
        val decision = resolvePlayerDecoderRecovery(
            error = error,
            currentVideoCodecLabel = mediaStats.videoCodec,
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
        fun rebuild(nextForceDv: Boolean, nextForceFfmpeg: Boolean) {
            val wasPlaying = exoPlayer.playWhenReady
            val hadReady = progressReporter.playbackReadySeen
            val pos = if (hadReady) exoPlayer.currentPosition.coerceAtLeast(0L) else resumeFromMs.coerceAtLeast(0L)
            if (hadReady) {
                val (prevSubDisabled, prevSubTrack, prevAudioTrack) = trackManager.captureCurrentTrackSelection()
                trackManager.stageTrackRestore(prevSubDisabled, prevSubTrack, prevAudioTrack)
            }
            player?.release()
            player = null
            prepareInternal(curSrc, pos, nextForceDv, nextForceFfmpeg, autoPlay = wasPlaying, targetPlaybackSpeed = playbackSpeedState)
            if (hadReady) trackManager.applyPendingTrackRestores()
        }
        return when (decision.action) {
            PlayerRecoveryAction.FALLBACK_DOLBY_VISION_TO_BASE -> {
                retriedWithDvFallback = true
                decision.failedCodecName?.takeIf { it.isNotBlank() }?.let { excludedVideoDecoders.add(it) }
                rebuild(nextForceDv = true, nextForceFfmpeg = forceFfmpegFallback)
                true
            }
            PlayerRecoveryAction.EXCLUDE_VIDEO_DECODER -> {
                val failedName = decision.failedCodecName ?: return false
                excludedVideoDecoders.add(failedName)
                rebuild(nextForceDv = forceDvFallback, nextForceFfmpeg = forceFfmpegFallback)
                true
            }
            PlayerRecoveryAction.FALLBACK_AUDIO_FFMPEG -> {
                retriedWithFfmpegFallback = true
                rebuild(nextForceDv = forceDvFallback, nextForceFfmpeg = true)
                true
            }
            PlayerRecoveryAction.NONE -> false
        }
    }

    fun retryLast(forceFfmpeg: Boolean = false) {
        val curSrc = lastSource ?: return
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        sameSourceRetryCount += 1
        pendingPrefetchedHead = null
        if (forceFfmpeg) {
            audioOutputModeState = AudioOutputMode.PCM
            forcePcmAudioForSpeed = false
        } else {
            excludedVideoDecoders.clear()
        }
        val effectiveFfmpegFallback = forceFfmpeg || retriedWithFfmpegFallback
        retriedWithFfmpegFallback = effectiveFfmpegFallback
        sessionRedirectCache.clear()
        player?.release()
        player = null
        prepareInternal(curSrc, curPos, retriedWithDvFallback, effectiveFfmpegFallback, autoPlay = true, targetPlaybackSpeed = playbackSpeedState)
    }

    private fun formatCurrentAudioOutputSummary(
        forceFfmpegFallback: Boolean = retriedWithFfmpegFallback,
    ): String = audioRuntimeState.formatHudSummary(
        speedForcedPcm = forcePcmAudioForSpeed,
        recoveryForcedPcm = forceFfmpegFallback && audioOutputModeState != AudioOutputMode.PCM,
    )

    private fun refreshMediaStats() {
        val p = player ?: return
        val (stats, combinedBitrate) = extractSelectedPlayerMediaStats(
            player = p,
            source = lastSource,
            dvFallbackActive = retriedWithDvFallback,
            audioOutputSummary = formatCurrentAudioOutputSummary(),
            dvRuntimeState = dvRuntimeState,
        )
        if (combinedBitrate != null) detectedBitrateBps = combinedBitrate
        mediaStats = stats
    }

    fun loadIntro(itemId: String, durationMs: Long, preferredSource: String? = null) =
        introDanmaku.loadIntro(IntroLookupRequest(itemId = itemId, durationMs = durationMs, preferredSource = preferredSource))

    fun loadIntro(request: IntroLookupRequest) = introDanmaku.loadIntro(request)
    fun mergeAssStyleIntroSegments(segments: List<IntroSegment>) = introDanmaku.mergeAssStyleIntroSegments(segments)
    fun applyManualIntroMark(mark: IntroManualMark?, durationMs: Long) = introDanmaku.applyManualIntroMark(mark, durationMs)
    internal fun subtitleMimeType(codec: String): String = resolveSubtitleMimeType(codec)
    private fun effectiveDurationMs(): Long = progressReporter.effectiveDurationMs()

    fun setResumeIdentity(itemId: String, serverId: String, knownDurationMs: Long = 0L) =
        progressReporter.setResumeIdentity(itemId, serverId, knownDurationMs)

    fun saveProgress(overridePosMs: Long? = null, overrideDurMs: Long? = null, forceWatched: Boolean = false) =
        progressReporter.saveProgress(overridePosMs, overrideDurMs, forceWatched)

    fun flushPausedProgress() = progressReporter.flushPausedProgress()

    fun setCanvasSize(w: Int, h: Int) = introDanmaku.setCanvasSize(w, h)
    fun applyUserPrefs(skipIntro: Boolean, skipOutro: Boolean, danmakuOpacity: Float) =
        introDanmaku.applyUserPrefs(skipIntro, skipOutro, danmakuOpacity)
    fun applyDanmakuStyle(opacity: Float, fontSizeLabel: String, speedLabel: String, areaLabel: String = "全屏") =
        introDanmaku.applyDanmakuStyle(opacity, fontSizeLabel, speedLabel, areaLabel)
    fun isSkipIntroEnabled(): Boolean = introDanmaku.isSkipIntroEnabled()
    fun isSkipOutroEnabled(): Boolean = introDanmaku.isSkipOutroEnabled()
    fun selectedSubtitleTrackIndex(): Int? = trackManager.selectedSubtitleTrackIndex()
    fun selectedAudioTrackIndex(): Int? = trackManager.selectedAudioTrackIndex()
    fun currentPlaybackSpeed(): Float = playbackSpeed
    fun setSubtitleEnabled(enabled: Boolean) = trackManager.setSubtitleEnabled(enabled)
    fun setSubtitlePolicy(enabled: Boolean, preferredVersion: String) = trackManager.setSubtitlePolicy(enabled, preferredVersion)
    fun subtitleTracks(): List<Pair<Int, String>> = trackManager.subtitleTracks()
    fun selectSubtitleTrack(index: Int) = trackManager.selectSubtitleTrack(index)
    fun disableSubtitles() = trackManager.disableSubtitles()
    fun audioTracks(): List<Pair<Int, String>> = trackManager.audioTracks()
    internal fun setPreferredAudio(spec: PreferredAudioSpec?) = trackManager.setPreferredAudio(spec)
    fun selectAudioTrack(index: Int) = trackManager.selectAudioTrack(index)

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4f)
        playbackSpeedState = clamped
        val isNonNormalSpeed = kotlin.math.abs(clamped - 1f) > 0.01f
        val needEnterPcmForSpeed = isNonNormalSpeed &&
            !forcePcmAudioForSpeed &&
            audioOutputModeState != AudioOutputMode.PCM &&
            audioCodecLikelyPassthrough(mediaStats.audioCodec)
        val needExitPcmForSpeed = !isNonNormalSpeed &&
            forcePcmAudioForSpeed &&
            audioOutputModeState != AudioOutputMode.PCM
        val curSrc = lastSource
        if ((needEnterPcmForSpeed || needExitPcmForSpeed) && curSrc != null && player != null) {
            forcePcmAudioForSpeed = needEnterPcmForSpeed
            val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "speed_pcm_rebuild speed=$clamped enterPcm=$needEnterPcmForSpeed exitPcm=$needExitPcmForSpeed posMs=$curPos",
            )
            val wasPlaying = player?.playWhenReady ?: true
            val (prevSubDisabled, prevSubTrack, prevAudioTrack) = trackManager.captureCurrentTrackSelection()
            player?.release()
            player = null
            trackManager.stageTrackRestore(prevSubDisabled, prevSubTrack, prevAudioTrack)
            prepareInternal(curSrc, curPos, retriedWithDvFallback, retriedWithFfmpegFallback, autoPlay = wasPlaying, targetPlaybackSpeed = clamped)
            trackManager.applyPendingTrackRestores()
            return
        }
        player?.setPlaybackParameters(PlaybackParameters(clamped, 1f))
    }

    private fun startTicker() {
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            val p = player
            val playing = p?.isPlaying == true
            val activeDanmaku = introDanmaku.hasActiveDanmaku
            if (p != null) {
                val pos = p.currentPosition
                val delta = (pos - progressReporter.lastPosMs).coerceAtLeast(0)
                progressReporter.lastPosMs = pos
                if (playing || activeDanmaku || introDanmaku.hasIntroSegments) {
                    introDanmaku.tickFrame(pos, delta)
                }
                trackManager.applyPendingPolicies()
                val now = SystemClock.elapsedRealtime()
                if (now - lastTelemetryAtMs >= 500L) {
                    lastTelemetryAtMs = now
                    val bufferedPos = p.bufferedPosition.coerceAtLeast(pos)
                    val exoAheadMs = (bufferedPos - pos).coerceAtLeast(0L)
                    val slot = activeBufferSlot
                    val currentOwnerKey = lastSource?.streamUrl
                    val offHeapBytes = slot?.bufferedBytesForOwner(currentOwnerKey) ?: 0
                    val effectiveBitrateBps = lastBufferConfig?.streamBitrateBps ?: detectedBitrateBps
                    bufferedAheadMs = exoAheadMs + estimateReadAheadBufferedMs(offHeapBytes, effectiveBitrateBps)
                    activeReadAheadMb = if (slot != null && (slot.isInUseByOwner(currentOwnerKey) || offHeapBytes > 0)) {
                        if (offHeapBytes > 0) ((offHeapBytes + 512 * 1024) / (1024 * 1024)).coerceAtLeast(1)
                        else slot.capacityBytes / (1024 * 1024)
                    } else 0
                    downloadBytesPerSec = activeBandwidthMeter?.currentBytesPerSec(now) ?: 0L
                    if (playing && !playbackEnded && preloadSlot.preloadedNextItemId == null) {
                        onPreloadCheckTick?.invoke(pos, effectiveDurationMs(), bufferedPos)
                    }
                }
                progressReporter.onTickProgress(p, now, playing, pos)
            }
            val nextDelay = computePlayerTickIntervalMs(playing, activeDanmaku, introDanmaku.hasIntroSegments, trackManager.hasPendingPolicies())
            handler.postDelayed(this, nextDelay)
        }
    }

    fun onFrame(positionMs: Long, deltaMs: Long, width: Int, height: Int) = introDanmaku.onFrame(positionMs, deltaMs, width, height)

    fun loadDanmaku(
        animeName: String,
        episode: Int,
        durationMs: Long,
        sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "",
        localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = lastSource?.streamUrl,
        itemId: String? = progressReporter.resumeItemId,
        seasonNumber: Int? = null,
        forceRefresh: Boolean = false,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ) = introDanmaku.loadDanmaku(
        animeName, episode, durationMs, sourceSetting, customBaseUrl, localDanmakuUrls,
        streamUrl, itemId, seasonNumber, forceRefresh, releaseYear, isMovie, originalTitle, seasonName,
    )

    fun setDanmakuOffsetMs(offsetMs: Long) = introDanmaku.setDanmakuOffsetMs(offsetMs)
    fun adjustDanmakuOffsetMs(deltaMs: Long) = introDanmaku.adjustDanmakuOffsetMs(deltaMs)
    fun searchDanmakuCandidates(
        keyword: String,
        sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "",
        episodeHint: Int = 1,
    ) = introDanmaku.searchDanmakuCandidates(keyword, sourceSetting, customBaseUrl, episodeHint)

    fun selectDanmakuCandidateEpisode(candidate: DanmakuCandidateAnime, episode: DanmakuCandidateEpisode, durationMs: Long) =
        introDanmaku.selectDanmakuCandidateEpisode(candidate, episode, durationMs)

    internal fun configureInitialDanmaku(enabled: Boolean, load: () -> Unit) = introDanmaku.configureInitialDanmaku(enabled, load)
    fun setDanmakuEnabled(enabled: Boolean) = introDanmaku.setDanmakuEnabled(enabled)
    fun isDanmakuEnabled(): Boolean = introDanmaku.isDanmakuEnabled()

    fun release() {
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_PLAYER,
            "release lastPosMs=${progressReporter.lastPosMs} ended=$playbackEnded",
        )
        lastFailureInfo = null
        sameSourceRetryCount = 0
        pendingPrefetchedHead = null
        introDanmaku.release()
        scope.cancel()
        trackManager.clearPendingPolicies()
        progressReporter.cancelPendingReports()
        handler.removeCallbacksAndMessages(null)
        progressReporter.flushStoppedReport(completed = playbackEnded)
        progressReporter.clearCallbacks()
        onPlaybackEnded = null
        onVideoFrameRateDetected = null
        onPreloadCheckTick = null
        preloadSlot.clear()
        isWaitingForDisplaySync = false
        resumeAfterDisplaySync = false
        audioRuntimeGeneration.incrementAndGet()
        runCatching { player?.release() }
        player = null
        activeCallRegistry?.cancelAll()
        activeCallRegistry = null
        sessionSlowFailoverCount.set(0)
        detectedBitrateBps = null
        activeBufferSlot?.dispose()
        activeBufferSlot = null
        activeBandwidthMeter = null
        sessionRedirectCache.clear()
        bufferedAheadMs = 0L
        downloadBytesPerSec = 0L
        activeReadAheadMb = 0
        runCatching { assHandler?.release() }
        assHandler = null
        isAssActive = false
        handler.removeCallbacksAndMessages(null)
    }
}
