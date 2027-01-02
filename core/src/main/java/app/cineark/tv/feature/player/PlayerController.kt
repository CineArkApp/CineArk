package app.cineark.tv.feature.player

import android.content.Context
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
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.danmaku.DanmakuCandidateEpisode
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.danmaku.ak.DanmakuContext
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.player.ass.loadLocalFontsIntoAss
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.player.dv.DolbyVisionRuntimeState
import app.cineark.tv.feature.player.dv.LibDoviRpuConverter
import app.cineark.tv.feature.server.IntroLookupRequest
import app.cineark.tv.feature.server.IntroSegment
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
import java.util.concurrent.atomic.AtomicLong

internal const val LONG_BACKGROUND_REBUILD_THRESHOLD_MS = 15L * 60L * 1000L

/**
 * 判定 TV 端播放页从长时间退后台/屏保切回前台时是否应自动重建整套播放管线：
 * - 短暂停（< 15 分钟）保留既有 ExoPlayer + 内存 backBuffer，由 Surface 重建后的 `seekTo` 秒恢复画面；
 * - 超长退后台（>= 15 分钟）自动干净重建 ExoPlayer、AudioTrack 直通句柄与上游 HTTP 连接，
 *   避免过夜级长暂停后出现音频直通时钟陈旧或网络长连接过期断流；
 * - 移动端保持 `false`，直播流、已结束、报错或刷新率同步中跳过重建。
 */
internal fun shouldRebuildPipelineAfterBackground(
    isTv: Boolean,
    backgroundDurationMs: Long,
    hasActiveSource: Boolean,
    playbackEnded: Boolean,
    hasError: Boolean,
    isWaitingForDisplaySync: Boolean,
    isLive: Boolean,
    thresholdMs: Long = LONG_BACKGROUND_REBUILD_THRESHOLD_MS,
): Boolean = isTv &&
    thresholdMs > 0L &&
    backgroundDurationMs >= thresholdMs &&
    hasActiveSource &&
    !playbackEnded &&
    !hasError &&
    !isWaitingForDisplaySync &&
    !isLive

/**
 * 判定 TV 端视频 Surface 销毁后重建时是否应执行当前位置关键帧重同步：
 * - 配合 TV 端 Surface 丢失即释放硬解策略，避免回到暂停态黑屏或恢复播放时因停在 GOP 中段黑屏等待下个 IDR；
 * - 仅限 TV 端、当前存活播放器、处于就绪/缓冲中、非直播且可 seek，且未处于结束/报错/刷新率黑屏等待状态。
 */
internal fun shouldResyncAfterVideoSurfaceRecreated(
    isTv: Boolean,
    isCurrentPlayer: Boolean,
    playbackState: Int,
    playbackEnded: Boolean,
    hasError: Boolean,
    isWaitingForDisplaySync: Boolean,
    isSeekable: Boolean,
    isLive: Boolean,
): Boolean = isTv &&
    isCurrentPlayer &&
    (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) &&
    !playbackEnded &&
    !hasError &&
    !isWaitingForDisplaySync &&
    isSeekable &&
    !isLive

/**
 * 播放控制器门面：管理 ExoPlayer 生命周期、起播/重试/容灾降级与进度上报，
 * 具体职责委托给 [PlayerOutputModeController]、[PlayerPipelineLifecycle]、[PlayerSessionResources]、
 * [PlayerProgressReporter]、[PlayerTrackManager]、[PlayerIntroDanmakuController] 与 [PlayerPreloadSlot]。
 */
class PlayerController(
    private val context: Context,
    private val danmakuRepo: DanmakuRepository,
    private val introRepo: IntroRepository,
    private val positionDao: PlaybackPositionDao? = null,
    private val baseHttpClient: OkHttpClient? = null,
) {
    var player by mutableStateOf<ExoPlayer?>(null); private set
    var isBuffering by mutableStateOf(true); private set
    var playerError by mutableStateOf<String?>(null); private set
    var lastFailureInfo by mutableStateOf<PlaybackFailureInfo?>(null); private set
    var sameSourceRetryCount: Int = 0; private set
    var tracksRevision by mutableIntStateOf(0); private set
    var isPlaying by mutableStateOf(false); private set
    var playWhenReady by mutableStateOf(true); private set
    var isWaitingForDisplaySync by mutableStateOf(false); private set
    private var resumeAfterDisplaySync = false
    private var disableExoFrameRateSwitching = false

    private var playbackSpeedState by mutableFloatStateOf(1f)
    val playbackSpeed: Float get() = playbackSpeedState
    private var aspectModeState by mutableStateOf(PlayerAspectMode.FIT)
    val aspectMode: PlayerAspectMode get() = aspectModeState
    @Volatile
    private var subtitleOffsetMsVolatile: Long = 0L
    private var subtitleOffsetMsState by mutableLongStateOf(0L)
    val subtitleOffsetMs: Long get() = subtitleOffsetMsState
    var playbackEnded by mutableStateOf(false); private set
    var mediaStats by mutableStateOf(PlayerMediaStats()); private set
    var bufferedAheadMs by mutableLongStateOf(0L); private set
    var downloadBytesPerSec by mutableLongStateOf(0L); private set
    var activeReadAheadMb by mutableIntStateOf(0); private set
    var droppedVideoFrames by mutableIntStateOf(0); private set
    var resolvedStreamUrl by mutableStateOf<String?>(null); private set
    private var droppedVideoFramesBaseline: Int = 0
    private var activeVideoDecodeMode: VideoDecodeMode = VideoDecodeMode.UNKNOWN
    var assHandler by mutableStateOf<AssHandler?>(null); private set
    var isAssActive by mutableStateOf(false); private set
    /** 当前激活播放媒体项的不可复用代次令牌（与 DV 输出模式解耦，Compose 可观察）。 */
    var playbackMediaToken by mutableLongStateOf(0L); private set

    private val res = PlayerSessionResources()
    private val outputMode = PlayerOutputModeController()
    val effectiveStreamBitrateBps: Long? get() = res.effectiveBitrateBps()
    val audioOutputMode: AudioOutputMode get() = outputMode.audioOutputMode
    val dvCompatMode: DolbyVisionCompatMode get() = outputMode.dvCompatMode
    val dvRuntimeState: DolbyVisionRuntimeState get() = outputMode.dvRuntimeState
    val activePipelineConfig: PlayerPipelineConfig? get() = res.activePipelineConfig
    val isSpeedForcedPcm: Boolean get() = outputMode.forcePcmAudioForSpeed

    fun canReusePipelineForPreloadedNextEpisode(
        targetAudioOutputMode: AudioOutputMode = outputMode.audioOutputMode,
        targetDvCompatMode: DolbyVisionCompatMode = outputMode.dvCompatMode,
        nextSourceDvProfile: String? = outputMode.currentSourceDvProfile,
    ): Boolean = res.activePipelineConfig?.isCompatibleForPreloadedNextEpisode(
        targetAudioOutputMode = targetAudioOutputMode,
        targetDvCompatMode = targetDvCompatMode,
        currentForcePcmAudioForSpeed = outputMode.forcePcmAudioForSpeed,
        currentPlaybackSpeed = playbackSpeedState,
        nextSourceDvProfile = nextSourceDvProfile,
    ) == true

    private val coroutineErrorHandler = CoroutineExceptionHandler { _, t ->
        PlayerDiagnosticLogger.e(PlayerDiagnosticLogger.TAG_PLAYER, "Uncaught player coroutine error", t)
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
        lastSourceProvider = { res.lastSource },
        resumeItemIdProvider = { progressReporter.resumeItemId },
        onStartTicker = ::startTicker,
    )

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
    private var onUserAudioPreferenceChanged: ((PreferredAudioSpec) -> Unit)? = null
    private var onUserSubtitlePreferenceChanged: ((PreferredSubtitleSpec) -> Unit)? = null
    private var onUserSpeedPreferenceChanged: ((Float) -> Unit)? = null
    private var onUserAspectPreferenceChanged: ((PlayerAspectMode) -> Unit)? = null
    val readyForProgress: Boolean get() = progressReporter.playbackReadySeen
    private var onPlaybackEnded: (() -> Unit)? = null
    private var endedNotified = false

    fun setProgressReporter(
        cb: (positionMs: Long, durationMs: Long, isPaused: Boolean, stopped: Boolean, completed: Boolean) -> Unit,
    ) = progressReporter.setProgressReporter(cb)

    fun setOnPlaybackEnded(cb: () -> Unit) { onPlaybackEnded = cb }
    fun setOnVideoFrameRateDetected(cb: ((Float) -> Unit)?) { onVideoFrameRateDetected = cb }
    fun setOnPreloadCheckTick(cb: ((posMs: Long, durMs: Long, bufferedPosMs: Long) -> Unit)?) { onPreloadCheckTick = cb }

    fun setSeriesPreferenceCallbacks(
        onAudioChanged: ((PreferredAudioSpec) -> Unit)? = null,
        onSubtitleChanged: ((PreferredSubtitleSpec) -> Unit)? = null,
        onSpeedChanged: ((Float) -> Unit)? = null,
        onAspectChanged: ((PlayerAspectMode) -> Unit)? = null,
    ) {
        onUserAudioPreferenceChanged = onAudioChanged
        onUserSubtitlePreferenceChanged = onSubtitleChanged
        onUserSpeedPreferenceChanged = onSpeedChanged
        onUserAspectPreferenceChanged = onAspectChanged
    }

    fun setAspectMode(mode: PlayerAspectMode, persistPreference: Boolean = true) {
        aspectModeState = mode
        if (persistPreference) {
            onUserAspectPreferenceChanged?.invoke(mode)
        }
    }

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
        if (playbackEnded || playerError != null || (!p.playWhenReady && !isWaitingForDisplaySync)) return false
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
        if (shouldResume && !playbackEnded && playerError == null) player?.playWhenReady = true
    }

    fun isCurrentAssLikely(): Boolean = isSourceAssLikely(
        externalSubtitles = res.lastSource?.externalSubtitles.orEmpty(),
        isAssActive = isAssActive,
        hasAssTrack = (assHandler?.track != null) || trackManager.hasAnyAssTrack(),
    )

    fun hasPreloadedNextEpisode(itemId: String): Boolean = preloadSlot.hasPreloadedNextEpisode(
        player = player,
        itemId = itemId,
        currentPipelineGen = outputMode.currentDvPipelineGeneration(),
    )

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun preloadNextEpisode(
        itemId: String,
        source: PlaySource,
        sourceDvProfile: String? = null,
        expectedAudioOutputMode: AudioOutputMode = outputMode.audioOutputMode,
        expectedDvCompatMode: DolbyVisionCompatMode = outputMode.dvCompatMode,
    ): Boolean = preloadSlot.preloadNextEpisode(
        player = player, currentSource = res.lastSource, itemId = itemId, nextSource = source,
        currentAssLikely = isCurrentAssLikely(),
        pipelineConfig = res.activePipelineConfig,
        currentPipelineGen = outputMode.currentDvPipelineGeneration(),
        targetAudioOutputMode = expectedAudioOutputMode,
        targetDvCompatMode = expectedDvCompatMode,
        currentForcePcmAudioForSpeed = outputMode.forcePcmAudioForSpeed,
        currentPlaybackSpeed = playbackSpeedState,
        nextSourceDvProfile = sourceDvProfile,
        allocateMediaItemGen = outputMode::allocateDvMediaItemGeneration,
        buildMediaItem = { nextSrc, mediaItemGen ->
            buildMediaItem(nextSrc, DvMediaItemTag(mediaItemGen, sourceDvProfile))
        },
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
        expectedAudioOutputMode: AudioOutputMode = outputMode.audioOutputMode,
        expectedDvCompatMode: DolbyVisionCompatMode = outputMode.dvCompatMode,
        onBeforePlaylistSwitch: (() -> Unit)? = null,
    ): Boolean {
        val p = player ?: return false
        val currentPipelineGen = outputMode.currentDvPipelineGeneration()
        val activeConfig = res.activePipelineConfig
        val currentSrc = res.lastSource
        val candidateNextSrc = preloadSlot.peekPreloadedSource(p, itemId, currentPipelineGen)
        if (activeConfig == null || currentSrc == null || candidateNextSrc == null ||
            !canReusePlayerForPreloadedNextEpisode(
                currentSource = currentSrc,
                nextSource = candidateNextSrc,
                currentAssLikely = isCurrentAssLikely(),
                nextAssLikely = isSourceAssLikely(candidateNextSrc.externalSubtitles),
                pipelineConfig = activeConfig,
                targetAudioOutputMode = expectedAudioOutputMode,
                targetDvCompatMode = expectedDvCompatMode,
                currentForcePcmAudioForSpeed = outputMode.forcePcmAudioForSpeed,
                currentPlaybackSpeed = playbackSpeedState,
                nextSourceDvProfile = sourceDvProfile,
            )
        ) {
            preloadSlot.cancelNextEpisodePreload(p)
            return false
        }
        val preloaded = preloadSlot.consumeForTransition(p, itemId, currentPipelineGen) ?: return false
        val nextSrc = preloaded.source
        progressReporter.flushStoppedReport(completed = playbackEnded)
        isWaitingForDisplaySync = false; resumeAfterDisplaySync = false
        endedNotified = false; playbackEnded = false
        playerError = null; lastFailureInfo = null; sameSourceRetryCount = 0; isBuffering = false
        playbackMediaToken = allocatePlaybackMediaToken()
        res.resetForNextEpisode(nextSrc)
        outputMode.resetDvForNextEpisode(sourceDvProfile, preloaded.mediaItemGen)
        introDanmaku.resetForNextEpisode()
        subtitleOffsetMsVolatile = 0L; subtitleOffsetMsState = 0L
        trackManager.clearPendingPolicies()
        onPlaybackEnded = null; onPreloadCheckTick = null
        progressReporter.resetForNextEpisode(itemId, serverId, knownDurationMs, resumeFromMs)
        onBeforePlaylistSwitch?.invoke()
        p.pauseAtEndOfMediaItems = false
        p.seekTo(1, resumeFromMs.coerceAtLeast(0L))
        p.removeMediaItem(0)
        if (p.playbackState == Player.STATE_IDLE) p.prepare()
        p.playWhenReady = true; playWhenReady = true
        droppedVideoFramesBaseline = p.videoDecoderCounters?.droppedBufferCount ?: 0
        droppedVideoFrames = 0
        resolvedStreamUrl = res.sessionRedirectCache[nextSrc.streamUrl]?.toString()
        val recoveryForcedPcm = res.retriedWithFfmpegFallback && outputMode.audioOutputMode != AudioOutputMode.PCM
        val trackSpec = outputMode.activeAudioTrackSpec
        mediaStats = PlayerMediaStats(
            streamContainer = nextSrc.container, directPlay = nextSrc.directPlay,
            audioOutputSummary = outputMode.formatCurrentAudioOutputSummary(res.retriedWithFfmpegFallback),
            dvRuntimeState = outputMode.dvRuntimeState,
            videoDecodeMode = activeVideoDecodeMode,
            audioOutputState = outputMode.audioRuntimeState,
            audioSpeedForcedPcm = outputMode.forcePcmAudioForSpeed,
            audioRecoveryForcedPcm = recoveryForcedPcm,
            audioTrackEncoding = trackSpec?.encoding ?: androidx.media3.common.Format.NO_VALUE,
            audioTrackSampleRate = trackSpec?.sampleRate ?: 0,
            audioTrackChannels = trackSpec?.channels ?: 0,
            audioOutputRoute = outputMode.activeAudioOutputRoute,
            transcodeReasons = nextSrc.transcodeReasons,
        )
        tracksRevision += 1
        refreshMediaStats()
        startTicker()
        return true
    }

    fun prepare(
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
        val effectiveAudioMode = AudioOutputMode.effectiveForPlatform(audioOutputMode, clientPlatform.isTv)
        res.resetForPrepareStart(source, bufferConfig, prefetchedHead)
        outputMode.resetForPrepare(effectiveAudioMode, dvCompatMode, sourceDvProfile)
        outputMode.forcePcmAudioForSpeed = shouldForcePcmForSpeedOnBuild(
            speed = initialPlaybackSpeed,
            configuredAudioMode = effectiveAudioMode,
            audioCodec = null,
            assumePassthroughWhenCodecUnknown = true,
        )
        this.disableExoFrameRateSwitching = disableExoFrameRateSwitching
        sameSourceRetryCount = 0; lastFailureInfo = null
        subtitleOffsetMsVolatile = 0L; subtitleOffsetMsState = 0L
        introDanmaku.advanceGeneration()
        trackManager.clearPendingPolicies()
        progressReporter.resetSession()
        prepareInternal(
            source = source,
            resumeFromMs = resumeFromMs,
            forceDvP81Fallback = false,
            forceDvFallback = false,
            forceFfmpegFallback = false,
            targetPlaybackSpeed = initialPlaybackSpeed,
        )
    }

    fun captureRestoreSnapshot(): PlaybackRestoreSnapshot {
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        val (subDisabled, subTrack, audioTrack) = trackManager.captureCurrentTrackSelection()
        return PlaybackRestoreSnapshot(pos, subTrack, subDisabled, audioTrack, playbackSpeedState)
    }

    fun setPendingTrackRestore(snapshot: PlaybackRestoreSnapshot) = trackManager.setPendingTrackRestore(snapshot)

    fun setAudioOutputMode(mode: AudioOutputMode) {
        val effectiveMode = AudioOutputMode.effectiveForPlatform(mode, clientPlatform.isTv)
        if (outputMode.audioOutputMode == effectiveMode) return
        val prevMode = outputMode.audioOutputMode
        outputMode.audioOutputMode = effectiveMode
        outputMode.forcePcmAudioForSpeed = shouldForcePcmForSpeedOnBuild(
            speed = playbackSpeedState,
            configuredAudioMode = effectiveMode,
            audioCodec = mediaStats.audioCodec,
            assumePassthroughWhenCodecUnknown = true,
        )
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        PlayerDiagnosticLogger.i(PlayerDiagnosticLogger.TAG_AUDIO, "setAudioOutputMode $prevMode -> $effectiveMode posMs=$curPos")
        rebuildKeepingSelection(curPos, res.retriedWithDvP81Fallback, res.retriedWithDvFallback, false, resetFfmpeg = true, resetDv = false, speed = playbackSpeedState)
    }

    fun setDvCompatMode(mode: DolbyVisionCompatMode) {
        if (outputMode.dvCompatMode == mode) return
        outputMode.dvCompatMode = mode
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        rebuildKeepingSelection(curPos, false, false, res.retriedWithFfmpegFallback, resetFfmpeg = false, resetDv = true, speed = playbackSpeedState)
    }

    private fun releaseCurrentPlayer() {
        val previous = player ?: return
        // release() 可能同步回调 onPlayerError，先让 isCurrentPlayer 失效。
        player = null
        previous.release()
    }

    private fun rebuildKeepingSelection(
        curPos: Long,
        forceDvP81: Boolean,
        forceDv: Boolean,
        forceFfmpeg: Boolean,
        resetFfmpeg: Boolean,
        resetDv: Boolean,
        speed: Float,
        overrideAudioTrackIndex: Int? = null,
    ) {
        val curSrc = res.lastSource ?: return
        val wasPlaying = player?.playWhenReady ?: true
        val (prevSubDisabled, prevSubTrack, prevAudioTrack) = trackManager.captureCurrentTrackSelection()
        outputMode.invalidateDvRuntime()
        releaseCurrentPlayer()
        res.sessionRedirectCache.clear()
        if (resetFfmpeg) res.retriedWithFfmpegFallback = false
        res.retriedTimeoutSameConfig = false
        if (resetDv) {
            res.retriedWithDvP81Fallback = false
            res.retriedWithDvFallback = false
            res.dvFallbackReason = null
            res.excludedVideoDecoders.clear()
        }
        trackManager.stageTrackRestore(prevSubDisabled, prevSubTrack, overrideAudioTrackIndex ?: prevAudioTrack)
        prepareInternal(curSrc, curPos, forceDvP81, forceDv, forceFfmpeg, autoPlay = wasPlaying, targetPlaybackSpeed = speed)
        trackManager.applyPendingTrackRestores()
    }

    fun setAssFontScaleForLabel(sizeLabel: String) {
        val scale = resolveAssFontScale(sizeLabel)
        res.currentAssFontScale = scale
        assHandler?.render?.setFontScale(scale)
        assHandler?.let { h -> if (h.videoTime >= 0L) h.videoTimeCallback?.invoke(h.videoTime) }
    }

    private fun buildMediaItem(
        source: PlaySource,
        dvMediaItemTag: DvMediaItemTag? = null,
    ): MediaItem = buildCineArkMediaItem(source, dvMediaItemTag)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun prepareInternal(
        source: PlaySource,
        resumeFromMs: Long,
        forceDvP81Fallback: Boolean,
        forceDvFallback: Boolean,
        forceFfmpegFallback: Boolean,
        autoPlay: Boolean = true,
        targetPlaybackSpeed: Float = 1f,
    ) {
        try {
            require(source.directPlay) { "播放器只接受原始直播放源" }
            playbackMediaToken = allocatePlaybackMediaToken()
            progressReporter.resetForPrepare(resumeFromMs)
            preloadSlot.clear()
            isWaitingForDisplaySync = false; resumeAfterDisplaySync = false; endedNotified = false
            isBuffering = true; playerError = null; lastFailureInfo = null; playbackEnded = false
            isPlaying = false; playWhenReady = autoPlay; playbackSpeedState = targetPlaybackSpeed
            introDanmaku.resetActiveIntro()
            tracksRevision += 1
            res.resetTransportForBuild()

            val effectiveBufferConfig = res.resolveEffectiveBufferConfig(context, source)
            val usePreferFfmpeg = outputMode.audioOutputMode == AudioOutputMode.PCM || forceFfmpegFallback
            val (effectiveAudioMode, audioGen) = outputMode.stageAudioRuntimeForBuild(forceFfmpegFallback)
            val dvGen = outputMode.stageDvRuntimeForBuild(forceDvFallback, res.dvFallbackReason, forceDvP81Fallback)
            val mediaItemGen = outputMode.currentDvMediaItemGeneration()
            activeVideoDecodeMode = VideoDecodeMode.UNKNOWN
            droppedVideoFramesBaseline = 0
            droppedVideoFrames = 0
            resolvedStreamUrl = res.sessionRedirectCache[source.streamUrl]?.toString()
            val recoveryForcedPcm = forceFfmpegFallback && outputMode.audioOutputMode != AudioOutputMode.PCM
            mediaStats = PlayerMediaStats(
                streamContainer = source.container, directPlay = source.directPlay,
                audioOutputSummary = outputMode.formatCurrentAudioOutputSummary(forceFfmpegFallback),
                dvRuntimeState = outputMode.dvRuntimeState,
                videoDecodeMode = VideoDecodeMode.UNKNOWN,
                audioOutputState = outputMode.audioRuntimeState,
                audioSpeedForcedPcm = outputMode.forcePcmAudioForSpeed,
                audioRecoveryForcedPcm = recoveryForcedPcm,
                transcodeReasons = source.transcodeReasons,
            )
            assHandler?.release(); isAssActive = false
            activeReadAheadMb = effectiveBufferConfig.readAheadBytes / (1024 * 1024)
            bufferedAheadMs = 0L; downloadBytesPerSec = 0L
            PlayerDiagnosticLogger.init(context)
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_PLAYER,
                "prepare container=${source.container} directPlay=${source.directPlay} configuredMode=${outputMode.audioOutputMode} effectiveMode=$effectiveAudioMode resumeMs=$resumeFromMs speed=$targetPlaybackSpeed forceDvP81=$forceDvP81Fallback forceDv=$forceDvFallback forceFfmpeg=$forceFfmpegFallback forcePcmForSpeed=${outputMode.forcePcmAudioForSpeed} readAheadMb=$activeReadAheadMb",
            )
            val pipeline = PlayerPipelineLifecycle.buildPipeline(
                context = context, baseHttpClient = baseHttpClient, source = source,
                item = buildMediaItem(
                    source,
                    DvMediaItemTag(mediaItemGen, outputMode.currentSourceDvProfile),
                ),
                effectiveBufferConfig = effectiveBufferConfig, redirectCache = res.sessionRedirectCache,
                sessionFailoverCount = res.sessionSlowFailoverCount,
                expectedBitrateBpsProvider = res::effectiveBitrateBps,
                prefetchedHead = res.consumePrefetchedHead(),
                forceDvP81Fallback = forceDvP81Fallback,
                forceDvFallback = forceDvFallback, excludedVideoDecoders = res.excludedVideoDecoders.toSet(),
                effectiveAudioMode = effectiveAudioMode, forceFfmpegFallback = forceFfmpegFallback,
                assFontScale = res.currentAssFontScale,
                disableExoFrameRateSwitching = disableExoFrameRateSwitching,
                resumeFromMs = resumeFromMs, targetPlaybackSpeed = targetPlaybackSpeed, autoPlay = autoPlay,
                handler = handler, outputMode = outputMode, audioGen = audioGen, dvGen = dvGen,
                dvFallbackReason = res.dvFallbackReason,
                onAssIntroHints = { hints -> introDanmaku.mergeAssStyleIntroSegments(hints) },
                onVideoFrameRateDetected = { fps -> onVideoFrameRateDetected?.invoke(fps) },
                onVideoDecoderSelected = { decoderName ->
                    val nextMode = if (isSoftwareVideoDecoderName(decoderName)) {
                        VideoDecodeMode.SOFTWARE
                    } else {
                        VideoDecodeMode.HARDWARE
                    }
                    if (activeVideoDecodeMode != nextMode) {
                        activeVideoDecodeMode = nextMode
                        refreshMediaStats()
                    }
                },
                onFormatChanged = ::refreshMediaStats,
                subtitleOffsetMsProvider = { subtitleOffsetMsVolatile },
                listenerFactory = { exoPlayer, newAssHandler ->
                    createPlayerListener(exoPlayer, newAssHandler, forceDvP81Fallback, forceDvFallback, usePreferFfmpeg)
                },
            )
            res.applyBuiltPipeline(pipeline)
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
            outputMode.invalidateAudioRuntime()
            outputMode.invalidateDvRuntime()
            playbackMediaToken = 0L
            runCatching { releaseCurrentPlayer() }
            res.disposeActiveSession()
            runCatching { assHandler?.release() }; assHandler = null; isAssActive = false
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun createPlayerListener(
        exoPlayer: ExoPlayer,
        newAssHandler: AssHandler,
        forceDvP81Fallback: Boolean,
        forceDvFallback: Boolean,
        usePreferFfmpeg: Boolean,
    ): Player.Listener = createControllerPlayerListener(
        exoPlayer = exoPlayer, newAssHandler = newAssHandler,
        forceDvP81Fallback = forceDvP81Fallback,
        forceDvFallback = forceDvFallback, usePreferFfmpeg = usePreferFfmpeg,
        isCurrentPlayer = { this@PlayerController.player === exoPlayer },
        currentSource = { res.lastSource },
        currentVideoCodecLabel = { mediaStats.videoCodec },
        sourceDvProfileHint = { outputMode.currentSourceDvProfile },
        canTryDvP81Fallback = {
            outputMode.dvCompatMode == DolbyVisionCompatMode.NATIVE &&
                !res.retriedWithDvP81Fallback &&
                !res.retriedWithDvFallback &&
                outputMode.dvRuntimeState.activePath != ActiveDvOutputPath.CONVERTED_P81 &&
                LibDoviRpuConverter.isNativeAvailable
        },
        retriedTimeoutSameConfig = { res.retriedTimeoutSameConfig },
        retriedWithFfmpegFallback = { res.retriedWithFfmpegFallback },
        alreadyAtDvBaseLayer = { outputMode.isAlreadyAtDvBaseLayer(res.retriedWithDvFallback) },
        excludedVideoDecoders = res.excludedVideoDecoders,
        onMarkTimeoutSameConfigRetry = { res.retriedTimeoutSameConfig = true },
        onMarkDvP81Fallback = {
            res.retriedWithDvP81Fallback = true
        },
        onMarkDvFallback = { reason ->
            res.retriedWithDvFallback = true
            res.dvFallbackReason = reason
        },
        onMarkFfmpegFallback = { res.retriedWithFfmpegFallback = true },
        progressReporter = progressReporter, trackManager = trackManager,
        onReleaseAndRebuild = { targetSource, nextForceDvP81, nextForceDv, nextForceFfmpeg, nextDvFallbackReason, pos, wasPlaying ->
            res.dvFallbackReason = if (nextForceDv) nextDvFallbackReason ?: res.dvFallbackReason else null
            outputMode.invalidateDvRuntime()
            releaseCurrentPlayer()
            prepareInternal(
                source = targetSource,
                resumeFromMs = pos,
                forceDvP81Fallback = nextForceDvP81,
                forceDvFallback = nextForceDv,
                forceFfmpegFallback = nextForceFfmpeg,
                autoPlay = wasPlaying,
                targetPlaybackSpeed = playbackSpeedState,
            )
        },
        onUnsupportedDvP5 = { msg ->
            exoPlayer.stop()
            isBuffering = false
            lastFailureInfo = PlaybackFailureInfo(
                errorCodeName = "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED",
                httpStatusCode = null,
                message = msg,
                kind = PlaybackErrorKind.DECODER_ERROR,
            )
            playerError = msg
        },
        onError = { info, msg -> lastFailureInfo = info; playerError = msg },
        onRenderedFirstFrame = {
            isBuffering = false; playerError = null; lastFailureInfo = null; sameSourceRetryCount = 0
            progressReporter.markPlaybackReady()
            refreshMediaStats()
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_PLAYER,
                "first_frame video=${mediaStats.videoCodec} ${mediaStats.videoWidth}x${mediaStats.videoHeight} audio=${mediaStats.audioCodec} ${mediaStats.audioChannels}ch/${mediaStats.audioSampleRate}Hz out=${mediaStats.audioOutputSummary}",
            )
        },
        onIsPlayingChanged = { playing -> isPlaying = playing; if (playing) startTicker() },
        onPlayWhenReadyChanged = { pwr -> this@PlayerController.playWhenReady = pwr },
        onEndedFromPlayer = ::notifyPlaybackEndedIfNeeded,
        onSpeedChanged = { speed -> playbackSpeedState = speed },
        onTracksUpdated = { assActive -> isAssActive = assActive; tracksRevision += 1 },
        onBufferingChanged = { isBuffering = it },
        onPlaybackEndedChanged = { playbackEnded = it },
        hasPlayerError = { playerError != null },
        onStatsChanged = ::refreshMediaStats,
    )

    private fun notifyPlaybackEndedIfNeeded() {
        if (!endedNotified) {
            endedNotified = true
            progressReporter.flushStoppedReport(completed = true)
            onPlaybackEnded?.invoke()
        }
    }

    fun retryLast(forceFfmpeg: Boolean = false) {
        val curSrc = res.lastSource ?: return
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
        res.retriedTimeoutSameConfig = false
        sameSourceRetryCount += 1; res.pendingPrefetchedHead = null
        if (forceFfmpeg) {
            outputMode.audioOutputMode = AudioOutputMode.PCM
            outputMode.forcePcmAudioForSpeed = false
            res.retriedWithFfmpegFallback = false
        } else {
            res.excludedVideoDecoders.clear()
        }
        val effectiveFfmpegFallback = res.retriedWithFfmpegFallback
        res.sessionRedirectCache.clear()
        outputMode.invalidateDvRuntime()
        releaseCurrentPlayer()
        prepareInternal(curSrc, curPos, res.retriedWithDvP81Fallback, res.retriedWithDvFallback, effectiveFfmpegFallback, autoPlay = true, targetPlaybackSpeed = playbackSpeedState)
    }

    private fun refreshMediaStats() {
        val p = player ?: return
        val recoveryForcedPcm = res.retriedWithFfmpegFallback && outputMode.audioOutputMode != AudioOutputMode.PCM
        val trackSpec = outputMode.activeAudioTrackSpec
        val (stats, combinedBitrate) = extractSelectedPlayerMediaStats(
            player = p, source = res.lastSource, dvFallbackActive = res.retriedWithDvFallback,
            audioOutputSummary = outputMode.formatCurrentAudioOutputSummary(res.retriedWithFfmpegFallback),
            dvRuntimeState = outputMode.dvRuntimeState,
            videoDecodeMode = activeVideoDecodeMode,
            audioOutputState = outputMode.audioRuntimeState,
            audioSpeedForcedPcm = outputMode.forcePcmAudioForSpeed,
            audioRecoveryForcedPcm = recoveryForcedPcm,
            audioTrackEncoding = trackSpec?.encoding ?: androidx.media3.common.Format.NO_VALUE,
            audioTrackSampleRate = trackSpec?.sampleRate ?: 0,
            audioTrackChannels = trackSpec?.channels ?: 0,
            audioOutputRoute = outputMode.activeAudioOutputRoute,
        )
        if (combinedBitrate != null) res.detectedBitrateBps = combinedBitrate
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
    fun applyDanmakuStyle(
        opacity: Float,
        fontSizeLabel: String,
        speedLabel: String,
        areaLabel: String = "全屏",
        blockTop: Boolean? = null,
        blockBottom: Boolean? = null,
        blockColor: Boolean? = null,
        densityLabel: String? = null,
    ) {
        introDanmaku.applyDanmakuStyle(
            opacity = opacity,
            fontSizeLabel = fontSizeLabel,
            speedLabel = speedLabel,
            areaLabel = areaLabel,
            blockTop = blockTop,
            blockBottom = blockBottom,
            blockColor = blockColor,
            densityLabel = densityLabel,
        )
    }
    fun isSkipIntroEnabled(): Boolean = introDanmaku.isSkipIntroEnabled()
    fun isSkipOutroEnabled(): Boolean = introDanmaku.isSkipOutroEnabled()
    fun selectedSubtitleTrackIndex(): Int? = trackManager.selectedSubtitleTrackIndex()
    fun selectedAudioTrackIndex(): Int? = trackManager.selectedAudioTrackIndex()
    fun currentPlaybackSpeed(): Float = playbackSpeed
    fun setSubtitleEnabled(enabled: Boolean) = trackManager.setSubtitleEnabled(enabled)
    fun setSubtitlePolicy(enabled: Boolean, preferredVersion: String) = trackManager.setSubtitlePolicy(enabled, preferredVersion)
    fun setPreferredSubtitle(
        spec: PreferredSubtitleSpec?,
        fallbackEnabled: Boolean = true,
        fallbackPreferredVersion: String = "自动",
    ) = trackManager.setPreferredSubtitle(spec, fallbackEnabled, fallbackPreferredVersion)
    fun subtitleTracks(): List<Pair<Int, String>> = trackManager.subtitleTracks()
    fun selectSubtitleTrack(index: Int) {
        trackManager.selectSubtitleTrack(index)
        trackManager.describeSubtitlePreferenceAt(index)?.let { onUserSubtitlePreferenceChanged?.invoke(it) }
    }
    fun disableSubtitles() {
        trackManager.disableSubtitles()
        onUserSubtitlePreferenceChanged?.invoke(PreferredSubtitleSpec(disabled = true))
    }
    fun audioTracks(): List<Pair<Int, String>> = trackManager.audioTracks()
    fun setPreferredAudio(
        spec: PreferredAudioSpec?,
        fallbackPolicy: AudioTrackPreferencePolicy? = null,
    ) = trackManager.setPreferredAudio(spec, fallbackPolicy)
    fun setAudioTrackPolicy(policy: AudioTrackPreferencePolicy?) = trackManager.setAudioTrackPolicy(policy)
    fun selectAudioTrack(index: Int) {
        trackManager.selectAudioTrack(index)
        trackManager.describeAudioPreferenceAt(index)?.let { onUserAudioPreferenceChanged?.invoke(it) }
        val fmt = trackManager.flattenedAudioTracks().getOrNull(index)?.format
        val selectedCodec = formatAudioCodecLabel(fmt?.sampleMimeType, fmt?.codecs)
        if (!outputMode.forcePcmAudioForSpeed &&
            shouldForcePcmForSpeedOnBuild(
                speed = playbackSpeedState,
                configuredAudioMode = outputMode.audioOutputMode,
                audioCodec = selectedCodec,
                assumePassthroughWhenCodecUnknown = false,
            ) &&
            res.lastSource != null &&
            player != null
        ) {
            outputMode.forcePcmAudioForSpeed = true
            val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "track_speed_pcm_rebuild codec=$selectedCodec speed=$playbackSpeedState posMs=$curPos",
            )
            rebuildKeepingSelection(
                curPos,
                res.retriedWithDvP81Fallback,
                res.retriedWithDvFallback,
                res.retriedWithFfmpegFallback,
                resetFfmpeg = false,
                resetDv = false,
                speed = playbackSpeedState,
                overrideAudioTrackIndex = index,
            )
        }
    }

    fun setPlaybackSpeed(speed: Float, persistPreference: Boolean = true) {
        val clamped = speed.coerceIn(0.25f, 4f)
        playbackSpeedState = clamped
        if (persistPreference) {
            onUserSpeedPreferenceChanged?.invoke(clamped)
        }
        val (enterPcm, exitPcm) = res.shouldRebuildPcmForSpeed(clamped, outputMode, mediaStats.audioCodec)
        if ((enterPcm || exitPcm) && res.lastSource != null && player != null) {
            outputMode.forcePcmAudioForSpeed = enterPcm
            val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: progressReporter.lastPosMs
            PlayerDiagnosticLogger.i(
                PlayerDiagnosticLogger.TAG_AUDIO,
                "speed_pcm_rebuild speed=$clamped enterPcm=$enterPcm exitPcm=$exitPcm posMs=$curPos",
            )
            rebuildKeepingSelection(curPos, res.retriedWithDvP81Fallback, res.retriedWithDvFallback, res.retriedWithFfmpegFallback, resetFfmpeg = false, resetDv = false, speed = clamped)
            return
        }
        player?.setPlaybackParameters(PlaybackParameters(clamped, 1f))
    }

    private fun startTicker() {
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    private val tickRunnable = object : Runnable {
        @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
        override fun run() {
            val p = player
            val playing = p?.isPlaying == true
            val activeDanmaku = introDanmaku.hasActiveDanmaku
            if (p != null) {
                val pos = p.currentPosition
                val delta = (pos - progressReporter.lastPosMs).coerceAtLeast(0)
                progressReporter.lastPosMs = pos
                if (playing || activeDanmaku || introDanmaku.hasIntroSegments) introDanmaku.tickFrame(pos, delta)
                trackManager.applyPendingPolicies()
                val now = SystemClock.elapsedRealtime()
                if (now - res.lastTelemetryAtMs >= 500L) {
                    res.lastTelemetryAtMs = now
                    val tel = res.computeTelemetry(p, pos, now)
                    bufferedAheadMs = tel.bufferedAheadMs
                    activeReadAheadMb = tel.activeReadAheadMb
                    downloadBytesPerSec = tel.downloadBytesPerSec
                    val totalDropped = p.videoDecoderCounters?.droppedBufferCount ?: 0
                    val currentDropped = (totalDropped - droppedVideoFramesBaseline).coerceAtLeast(0)
                    if (currentDropped != droppedVideoFrames) droppedVideoFrames = currentDropped
                    val redirectTarget = res.lastSource?.streamUrl?.let { res.sessionRedirectCache[it]?.toString() }
                    if (redirectTarget != resolvedStreamUrl) resolvedStreamUrl = redirectTarget
                    if (playing && !playbackEnded && preloadSlot.preloadedNextItemId == null) {
                        onPreloadCheckTick?.invoke(pos, effectiveDurationMs(), tel.bufferedPosMs)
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
        animeName: String, episode: Int, durationMs: Long,
        sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "", localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = res.lastSource?.streamUrl, itemId: String? = progressReporter.resumeItemId,
        seasonNumber: Int? = null, forceRefresh: Boolean = false,
        releaseYear: Int? = null, isMovie: Boolean? = null,
        originalTitle: String? = null, seasonName: String? = null,
    ) = introDanmaku.loadDanmaku(
        animeName, episode, durationMs, sourceSetting, customBaseUrl, localDanmakuUrls,
        streamUrl, itemId, seasonNumber, forceRefresh, releaseYear, isMovie, originalTitle, seasonName,
    )

    fun setDanmakuOffsetMs(offsetMs: Long) = introDanmaku.setDanmakuOffsetMs(offsetMs)
    fun adjustDanmakuOffsetMs(deltaMs: Long) = introDanmaku.adjustDanmakuOffsetMs(deltaMs)

    private val subtitleOffsetResyncRunnable = Runnable {
        val curPlayer = player ?: return@Runnable
        if (!isAssActive && trackManager.selectedSubtitleTrackIndex() != null && !playbackEnded && playerError == null) {
            curPlayer.seekTo(curPlayer.currentPosition.coerceAtLeast(0L))
        }
    }

    fun setSubtitleOffsetMs(offsetMs: Long) {
        val clamped = clampSubtitleOffsetMs(offsetMs)
        val prevOffset = subtitleOffsetMsState
        if (clamped == prevOffset && clamped == subtitleOffsetMsVolatile) return
        subtitleOffsetMsVolatile = clamped
        subtitleOffsetMsState = clamped
        val p = player
        if (p != null) {
            val shiftedUs = computeSubtitleEffectivePositionMs(p.currentPosition.coerceAtLeast(0L), clamped) * 1_000L
            assHandler?.let { h ->
                h.videoTime = shiftedUs
                h.videoTimeCallback?.invoke(shiftedUs)
            }
            if (!isAssActive && trackManager.selectedSubtitleTrackIndex() != null) {
                handler.removeCallbacks(subtitleOffsetResyncRunnable)
                handler.postDelayed(subtitleOffsetResyncRunnable, if (!p.isPlaying) 80L else 220L)
            }
        }
    }

    fun adjustSubtitleOffsetMs(deltaMs: Long) {
        setSubtitleOffsetMs(subtitleOffsetMsState + deltaMs)
    }
    fun searchDanmakuCandidates(
        keyword: String, sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "", episodeHint: Int = 1,
    ) = introDanmaku.searchDanmakuCandidates(keyword, sourceSetting, customBaseUrl, episodeHint)

    fun selectDanmakuCandidateEpisode(candidate: DanmakuCandidateAnime, episode: DanmakuCandidateEpisode, durationMs: Long) =
        introDanmaku.selectDanmakuCandidateEpisode(candidate, episode, durationMs)

    fun configureInitialDanmaku(enabled: Boolean, load: () -> Unit) = introDanmaku.configureInitialDanmaku(enabled, load)
    fun setDanmakuEnabled(enabled: Boolean) = introDanmaku.setDanmakuEnabled(enabled)
    fun isDanmakuEnabled(): Boolean = introDanmaku.isDanmakuEnabled()

    fun onForegroundAfterBackground(backgroundDurationMs: Long): Boolean {
        val current = player
        val isLive = current?.isCurrentMediaItemLive == true
        if (!shouldRebuildPipelineAfterBackground(
                isTv = clientPlatform.isTv,
                backgroundDurationMs = backgroundDurationMs,
                hasActiveSource = res.lastSource != null,
                playbackEnded = playbackEnded,
                hasError = playerError != null,
                isWaitingForDisplaySync = isWaitingForDisplaySync,
                isLive = isLive,
            )
        ) {
            return false
        }
        val posMs = (current?.currentPosition?.takeIf { it != C.TIME_UNSET } ?: progressReporter.lastPosMs)
            .coerceAtLeast(0L)
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_PLAYER,
            "long_background_rebuild bgMs=$backgroundDurationMs posMs=$posMs playWhenReady=${current?.playWhenReady}",
        )
        rebuildKeepingSelection(
            curPos = posMs,
            forceDvP81 = res.retriedWithDvP81Fallback,
            forceDv = res.retriedWithDvFallback,
            forceFfmpeg = res.retriedWithFfmpegFallback,
            resetFfmpeg = false,
            resetDv = false,
            speed = playbackSpeedState,
        )
        return true
    }

    fun onVideoSurfaceRecreatedAfterDestroy(expectedPlayer: ExoPlayer) {
        if (!shouldResyncAfterVideoSurfaceRecreated(
                isTv = clientPlatform.isTv,
                isCurrentPlayer = player === expectedPlayer,
                playbackState = expectedPlayer.playbackState,
                playbackEnded = playbackEnded,
                hasError = playerError != null,
                isWaitingForDisplaySync = isWaitingForDisplaySync,
                isSeekable = expectedPlayer.isCurrentMediaItemSeekable,
                isLive = expectedPlayer.isCurrentMediaItemLive,
            )
        ) {
            return
        }
        val posMs = expectedPlayer.currentPosition.coerceAtLeast(0L)
        PlayerDiagnosticLogger.i(
            PlayerDiagnosticLogger.TAG_PLAYER,
            "surface_recreated_resync posMs=$posMs playWhenReady=${expectedPlayer.playWhenReady} state=${expectedPlayer.playbackState}",
        )
        expectedPlayer.seekTo(posMs)
    }

    fun release() {
        PlayerDiagnosticLogger.i(PlayerDiagnosticLogger.TAG_PLAYER, "release lastPosMs=${progressReporter.lastPosMs} ended=$playbackEnded")
        lastFailureInfo = null; sameSourceRetryCount = 0
        introDanmaku.release()
        scope.cancel()
        trackManager.clearPendingPolicies()
        progressReporter.cancelPendingReports()
        handler.removeCallbacksAndMessages(null)
        progressReporter.flushStoppedReport(completed = playbackEnded)
        progressReporter.clearCallbacks()
        onPlaybackEnded = null; onVideoFrameRateDetected = null; onPreloadCheckTick = null
        onUserAudioPreferenceChanged = null; onUserSubtitlePreferenceChanged = null
        onUserSpeedPreferenceChanged = null; onUserAspectPreferenceChanged = null
        subtitleOffsetMsVolatile = 0L; subtitleOffsetMsState = 0L
        preloadSlot.clear()
        isWaitingForDisplaySync = false; resumeAfterDisplaySync = false
        outputMode.invalidateAudioRuntime()
        outputMode.invalidateDvRuntime()
        playbackMediaToken = 0L
        runCatching { releaseCurrentPlayer() }
        res.releaseAll()
        bufferedAheadMs = 0L; downloadBytesPerSec = 0L; activeReadAheadMb = 0
        runCatching { assHandler?.release() }; assHandler = null; isAssActive = false
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        private val playbackMediaTokenAllocator = AtomicLong(0L)
        fun allocatePlaybackMediaToken(): Long = playbackMediaTokenAllocator.incrementAndGet()
    }
}
