package app.cineark.tv.feature.player

import app.cineark.tv.BuildConfig

import android.content.Context
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.VideoSize
import app.cineark.tv.feature.danmaku.ak.DanmakuTimeline
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.danmaku.ak.DanmakuConfig
import app.cineark.tv.feature.danmaku.ak.DanmakuContext
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroLookupRequest
import app.cineark.tv.feature.intro.IntroMap
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.player.ass.CineArkAssMatroskaExtractor
import app.cineark.tv.feature.player.ass.CineArkAssSubtitleParserFactory
import app.cineark.tv.feature.player.ass.createCineArkAssHandler
import app.cineark.tv.feature.player.ass.loadLocalFontsIntoAss
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.factory.AssRenderersFactory
import app.cineark.tv.feature.server.ExternalSubtitle
import app.cineark.tv.feature.server.PlaySource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 播放进度定期上报心跳间隔（ms）。 */
internal const val PROGRESS_HEARTBEAT_INTERVAL_MS: Long = 20_000L

/** 播放中瞬时缓冲卡顿上报防抖时间（ms），短于此值的卡顿不向服务端发送 Pause/Unpause 抖动请求。 */
internal const val BUFFER_STALL_REPORT_DEBOUNCE_MS: Long = 1_500L

/** 连续快进/拖动进度上报防抖时间（ms），稳定后再合并上报一次。 */
internal const val SEEK_REPORT_DEBOUNCE_MS: Long = 1_500L

/** 播放态变更上报决策。 */
internal enum class PlaybackStateReportAction {
    /** 忽略本次抖动上报，并取消待执行的缓冲卡顿防抖任务。 */
    IGNORE_AND_CANCEL_BUFFER_DEBOUNCE,
    /** 真实暂停/恢复或长卡顿后恢复播放，取消待执行防抖并立即上报。 */
    REPORT_IMMEDIATELY,
    /** playWhenReady 为 true 的瞬时缓冲停顿，进入防抖延迟确认窗口。 */
    DEBOUNCE_BUFFER_STALL,
}

/** 纯函数：区分用户真实暂停/恢复与瞬时缓冲卡顿，避免弱网缓冲抖动刷爆服务端进度接口。 */
internal fun classifyIsPlayingChange(
    playing: Boolean,
    playWhenReady: Boolean,
    lastReportedPlaying: Boolean?,
    lastReportedPlayWhenReady: Boolean?,
): PlaybackStateReportAction {
    if (playing) {
        return if (lastReportedPlaying != true) {
            PlaybackStateReportAction.REPORT_IMMEDIATELY
        } else {
            PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE
        }
    }
    if (!playWhenReady) {
        return if (lastReportedPlaying != false || lastReportedPlayWhenReady != false) {
            PlaybackStateReportAction.REPORT_IMMEDIATELY
        } else {
            PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE
        }
    }
    return if (lastReportedPlaying == false) {
        PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE
    } else {
        PlaybackStateReportAction.DEBOUNCE_BUFFER_STALL
    }
}

/** 纯函数：判断是否应触发周期性进度心跳上报（防抖窗口内不抢发心跳）。 */
internal fun shouldSendPeriodicProgressReport(
    nowMs: Long,
    lastReportAtMs: Long,
    positionMs: Long,
    hasPendingDebouncedReport: Boolean,
    heartbeatIntervalMs: Long = PROGRESS_HEARTBEAT_INTERVAL_MS,
    playing: Boolean = true,
): Boolean = playing && !hasPendingDebouncedReport &&
    positionMs > 0L &&
    (nowMs - lastReportAtMs) >= heartbeatIntervalMs

/** 合并暂停事件、窗口失焦与退后台补报。恢复播放或暂停时拖动仍可上报新位置。 */
internal class PauseReportFilter {
    private var pausedAt: Long? = null

    fun reset() { pausedAt = null }

    fun accept(positionMs: Long, paused: Boolean): Boolean {
        val previous = pausedAt
        if (paused && previous != null && kotlin.math.abs(positionMs - previous) < 500L) return false
        pausedAt = if (paused) positionMs else null
        return true
    }
}

/** 播放器重建后待恢复轨道的决策结果。 */
internal enum class TrackRestoreDecision {
    NONE,
    WAIT_FOR_TRACKS,
    APPLY,
    DROP_OUT_OF_RANGE,
}

/** 纯函数：根据当前轨道数量与首帧就绪状态决定是否立即恢复重建前的选轨。 */
internal fun resolvePendingTrackRestore(
    pendingIndex: Int?,
    trackCount: Int,
    playbackReadySeen: Boolean,
): TrackRestoreDecision = when {
    pendingIndex == null -> TrackRestoreDecision.NONE
    trackCount <= 0 -> TrackRestoreDecision.WAIT_FOR_TRACKS
    pendingIndex in 0 until trackCount -> TrackRestoreDecision.APPLY
    playbackReadySeen -> TrackRestoreDecision.DROP_OUT_OF_RANGE
    else -> TrackRestoreDecision.WAIT_FOR_TRACKS
}

/**
 * 串行化本地播放进度持久化器：
 * - 通过无界 [Channel] + 单消费者按需排空协程在独立持久化作用域内严格按入队 FIFO 顺序落盘，
 *   保证 `release()` 后最终写入不中断、跨会话不乱序覆盖且空闲时不残留常驻协程。
 * - 按会话维护 [SessionState]：仅在终态完播锁定（`lockTerminalWatched = true`，如完播/停播确认已看）时锁定终态，
 *   并在落盘失败时回滚待定锁，避免中途误拖过 90% 再回拖时丢失续播进度，同时保证旧未完播写入绝不覆盖终态 `watched = true`。
 */
internal class SerializedProgressPersister(
    private val scope: CoroutineScope,
    private val write: suspend (app.cineark.tv.core.player.db.PlaybackPosition) -> Unit,
) {
    private class SessionState {
        var terminalWatchedPendingCount: Int = 0

        @Volatile
        var terminalWatchedSaved: Boolean = false
    }

    private data class PersistItem(
        val entity: app.cineark.tv.core.player.db.PlaybackPosition,
        val session: SessionState,
        val isTerminalLock: Boolean,
        val done: CompletableDeferred<Unit>,
    )

    private val stateLock = Any()
    private val queue = Channel<PersistItem>(Channel.UNLIMITED)
    private var currentSession = SessionState()
    private var drainerActive = false

    val terminalWatchedSaved: Boolean
        get() = synchronized(stateLock) { currentSession.terminalWatchedSaved }

    fun resetSession() {
        synchronized(stateLock) {
            currentSession = SessionState()
        }
    }

    fun enqueue(
        entity: app.cineark.tv.core.player.db.PlaybackPosition,
        lockTerminalWatched: Boolean = false,
    ): Job? {
        val item: PersistItem
        val shouldStartDrainer: Boolean
        synchronized(stateLock) {
            val session = currentSession
            val terminal = lockTerminalWatched && entity.watched
            if (!terminal && (session.terminalWatchedSaved || session.terminalWatchedPendingCount > 0)) {
                return null
            }
            if (terminal) {
                session.terminalWatchedPendingCount += 1
            }
            item = PersistItem(
                entity = entity,
                session = session,
                isTerminalLock = terminal,
                done = CompletableDeferred(),
            )
            queue.trySend(item)
            shouldStartDrainer = !drainerActive
            if (shouldStartDrainer) {
                drainerActive = true
            }
        }
        if (shouldStartDrainer) {
            startDrainer()
        }
        return item.done
    }

    private fun startDrainer() {
        val job = scope.launch {
            while (true) {
                val next = synchronized(stateLock) {
                    val polled = queue.tryReceive().getOrNull()
                    if (polled == null) {
                        drainerActive = false
                    }
                    polled
                } ?: break
                processItem(next)
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) {
                val ce = cause as? CancellationException ?: CancellationException("Persister stopped", cause)
                synchronized(stateLock) {
                    drainerActive = false
                    while (true) {
                        val pending = queue.tryReceive().getOrNull() ?: break
                        if (pending.isTerminalLock) {
                            pending.session.terminalWatchedPendingCount =
                                (pending.session.terminalWatchedPendingCount - 1).coerceAtLeast(0)
                        }
                        pending.done.cancel(ce)
                    }
                }
            }
        }
    }

    private suspend fun processItem(item: PersistItem) {
        var cancelCause: CancellationException? = null
        var succeeded = false
        try {
            val shouldWrite = synchronized(stateLock) {
                item.isTerminalLock ||
                    (!item.session.terminalWatchedSaved && item.session.terminalWatchedPendingCount == 0)
            }
            if (!shouldWrite) return
            succeeded = try {
                write(item.entity)
                true
            } catch (ce: CancellationException) {
                cancelCause = ce
                throw ce
            } catch (_: Exception) {
                false
            }
        } finally {
            if (item.isTerminalLock) {
                synchronized(stateLock) {
                    item.session.terminalWatchedPendingCount =
                        (item.session.terminalWatchedPendingCount - 1).coerceAtLeast(0)
                    if (succeeded) {
                        item.session.terminalWatchedSaved = true
                    }
                }
            }
            if (cancelCause != null) {
                item.done.cancel(cancelCause)
            } else {
                item.done.complete(Unit)
            }
        }
    }
}

/** 纯函数：根据播放状态、弹幕命中与待生效策略动态调整播放器主线程轮询间隔（空闲时降频 >90%）。 */
internal fun computePlayerTickIntervalMs(
    isPlaying: Boolean,
    hasActiveDanmaku: Boolean,
    hasIntroSegments: Boolean,
    hasPendingPolicy: Boolean,
): Long = when {
    !isPlaying -> if (hasPendingPolicy) 250L else 1_000L
    hasActiveDanmaku -> 40L
    hasPendingPolicy -> 150L
    hasIntroSegments -> 500L
    else -> 1_000L
}

/** 播放中实时媒体信息（供左上角播放信息 HUD 与 OSD 技术徽章展示）。 */
@androidx.compose.runtime.Immutable
data class PlayerMediaStats(
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoCodec: String? = null,
    val videoFps: Float = 0f,
    val audioCodec: String? = null,
    val audioChannels: Int = 0,
    val audioSampleRate: Int = 0,
    val audioLanguage: String? = null,
    val streamContainer: String = "",
    val directPlay: Boolean = true,
    val usingFfmpegAudio: Boolean = false,
)

/** 弹幕拉取状态与命中条数。 */
@androidx.compose.runtime.Immutable
data class DanmakuLoadState(
    val loading: Boolean = false,
    val count: Int = 0,
    val query: String = "",
    val message: String? = null,
    val matchedTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    val sourceLabel: String? = null,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class DvFallbackMediaCodecVideoRenderer(
    builder: androidx.media3.exoplayer.video.MediaCodecVideoRenderer.Builder,
) : androidx.media3.exoplayer.video.MediaCodecVideoRenderer(builder) {
    override fun getMediaFormat(
        format: androidx.media3.common.Format,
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

/**
 * 播放控制器：Media3 ExoPlayer + FFmpeg 音频软解 + libass ASS 字幕 + 弹幕叠加 + 片头片尾自动跳过。
 * 整合 server（流地址）/ danmaku（弹幕）/ intro（跳过区间）三大特性。
 */
class PlayerController(
    private val context: Context,
    private val danmakuRepo: DanmakuRepository,
    private val introRepo: IntroRepository,
    private val positionDao: app.cineark.tv.core.player.db.PlaybackPositionDao? = null,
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
    /** 轨道变化或用户切轨后递增，驱动 OSD 字幕/音轨面板实时刷新选中态。 */
    var tracksRevision by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var playWhenReady by mutableStateOf(true)
        private set
    /** 正在等待 HDMI 刷新率切换黑屏同步：期间不弹暂停图标、不误报暂停进度。 */
    var isWaitingForDisplaySync by mutableStateOf(false)
        private set
    private var resumeAfterDisplaySync = false
    private var disableExoFrameRateSwitching = false
    var isNextEpisodePreloaded by mutableStateOf(false)
        private set
    private var preloadedNextItemId: String? = null
    private var preloadedNextSource: PlaySource? = null
    private var onVideoFrameRateDetected: ((Float) -> Unit)? = null
    private var onPreloadCheckTick: ((posMs: Long, durMs: Long, bufferedPosMs: Long) -> Unit)? = null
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
    var danmakuState by mutableStateOf(DanmakuLoadState())
        private set
    private var danmakuOffsetMsState by mutableLongStateOf(0L)
    val danmakuOffsetMs: Long get() = danmakuOffsetMsState
    var danmakuSearchLoading by mutableStateOf(false)
        private set
    var danmakuSearchQuery by mutableStateOf("")
        private set
    var danmakuSearchError by mutableStateOf<String?>(null)
        private set
    var danmakuCandidates by mutableStateOf<List<app.cineark.tv.feature.danmaku.DanmakuCandidateAnime>>(emptyList())
        private set
    var assHandler by mutableStateOf<AssHandler?>(null)
        private set
    var isAssActive by mutableStateOf(false)
        private set
    private var currentAssFontScale: Float = 0.96f
    private var preferFfmpegAudioState by mutableStateOf(false)
    val preferFfmpegAudio: Boolean get() = preferFfmpegAudioState
    private var forcePcmAudioForSpeed = false

    private val coroutineErrorHandler = kotlinx.coroutines.CoroutineExceptionHandler { _, t ->
        android.util.Log.e("CineArkPlayer", "Uncaught player coroutine error", t)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineErrorHandler)
    /** 独立于播放器生命周期的进度落盘作用域，保证 release() 后最终进度与已看状态严格按序写完。 */
    private val progressPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineErrorHandler)
    private val progressPersister = SerializedProgressPersister(progressPersistScope) { entity ->
        positionDao?.upsert(entity)
    }
    private var danmakuJob: Job? = null
    private var danmakuSearchJob: Job? = null
    private var introJob: Job? = null
    @Volatile
    private var episodeGeneration: Long = 0L
    private var pendingPrefetchedHead: PrefetchedHeadChunk? = null
    private val danmakuContext = DanmakuContext(
        DanmakuConfig(fontSize = 42f, scrollSpeed = 226f, speedMultiplier = 1.0f),
    )
    var drawOps by mutableStateOf(emptyList<DanmakuContext.DrawOp>())
        private set
    var opacity by mutableStateOf(0.85f)
        private set
    private var lastSource: PlaySource? = null
    @Volatile
    private var lastBufferConfig: PlaybackBufferConfig? = null
    private var activeBandwidthMeter: RealtimeBandwidthMeter? = null
    private var activeBufferSlot: SessionDirectBufferSlot? = null
    private var activeCallRegistry: SessionCallRegistry? = null
    private val sessionSlowFailoverCount = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile
    private var detectedBitrateBps: Long? = null
    private val sessionRedirectCache = ConcurrentHashMap<String, android.net.Uri>()
    private var lastTelemetryAtMs = 0L
    private var retriedWithDvFallback = false
    private var retriedWithFfmpegFallback = false
    private val excludedVideoDecoders = linkedSetOf<String>()
    private var introMap: IntroMap? = null
    private var lastIntroRequest: IntroLookupRequest? = null
    private var lastAssStyleHints: List<IntroSegment> = emptyList()
    private val autoSkippedKeys = mutableSetOf<String>()
    var introSegments by mutableStateOf<List<IntroSegment>>(emptyList())
        private set
    var activeIntroSegment by mutableStateOf<IntroSegment?>(null)
        private set
    private var danmakuEnabledState by mutableStateOf(true)
    private var initialDanmakuLoad: (() -> Unit)? = null
    private var skipIntroEnabled = true
    private var skipOutroEnabled = false
    private var pendingSubtitlePolicy: Boolean? = null
    private var preferredSubtitleVersion: String = "自动"
    private var pendingPreferredAudio: PreferredAudioSpec? = null
    private var pendingRestoreSubtitleTrackIndex: Int? = null
    private var pendingRestoreSubtitlesDisabled: Boolean = false
    private var pendingRestoreAudioTrackIndex: Int? = null
    private var resumeItemId: String? = null
    private var resumeServerId: String? = null
    private var knownDurationMs = 0L
    private var initialResumeMs = 0L
    private var playbackReadySeen = false
    private var stoppedReported = false
    private var canvasWidth = 1920
    private var canvasHeight = 1080
    private var lastPosMs = 0L
    private var danmakuPositionMs = 0L
    private var lastReportAtMs = 0L
    private var lastReportedPlaying: Boolean? = null
    private var lastReportedPlayWhenReady: Boolean? = null
    private var seekReportPending = false
    private var bufferStallReportPending = false
    internal val readyForProgress: Boolean get() = playbackReadySeen
    private var onProgressReport: ((positionMs: Long, durationMs: Long, isPaused: Boolean, stopped: Boolean, completed: Boolean) -> Unit)? = null
    private var onPlaybackEnded: (() -> Unit)? = null
    private var endedNotified = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val pauseReports = PauseReportFilter()

    private fun reportProgress(pos: Long, dur: Long, paused: Boolean) {
        if (pauseReports.accept(pos, paused)) onProgressReport?.invoke(pos, dur, paused, false, false)
    }

    private val bufferStallReportRunnable = Runnable {
        bufferStallReportPending = false
        val p = player ?: return@Runnable
        if (!playbackReadySeen || stoppedReported) return@Runnable
        if (p.isPlaying || p.playbackState == androidx.media3.common.Player.STATE_ENDED) return@Runnable
        if (lastReportedPlaying == false) return@Runnable
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = effectiveDurationMs()
        lastPosMs = pos
        lastReportedPlaying = false
        lastReportedPlayWhenReady = p.playWhenReady
        lastReportAtMs = android.os.SystemClock.elapsedRealtime()
        saveProgress(overridePosMs = pos, overrideDurMs = dur)
        reportProgress(pos, dur, true)
    }

    private val seekReportRunnable = Runnable {
        seekReportPending = false
        val p = player ?: return@Runnable
        if (!playbackReadySeen || stoppedReported) return@Runnable
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = effectiveDurationMs()
        lastPosMs = pos
        lastReportAtMs = android.os.SystemClock.elapsedRealtime()
        val reportedPaused = if (bufferStallReportPending) {
            !(lastReportedPlaying ?: false)
        } else {
            !p.isPlaying
        }
        saveProgress(overridePosMs = pos, overrideDurMs = dur)
        reportProgress(pos, dur, reportedPaused)
    }

    private fun cancelPendingProgressReports() {
        handler.removeCallbacks(bufferStallReportRunnable)
        handler.removeCallbacks(seekReportRunnable)
        bufferStallReportPending = false
        seekReportPending = false
    }

    private fun reportPlaybackStateNow(p: androidx.media3.common.Player, playing: Boolean) {
        cancelPendingProgressReports()
        lastReportedPlaying = playing
        lastReportedPlayWhenReady = p.playWhenReady
        lastReportAtMs = android.os.SystemClock.elapsedRealtime()
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = effectiveDurationMs()
        lastPosMs = pos
        saveProgress(overridePosMs = pos, overrideDurMs = dur)
        reportProgress(pos, dur, !playing)
    }

    private fun scheduleBufferStallReport() {
        if (bufferStallReportPending) return
        bufferStallReportPending = true
        handler.postDelayed(bufferStallReportRunnable, BUFFER_STALL_REPORT_DEBOUNCE_MS)
    }

    private fun scheduleSeekReport() {
        handler.removeCallbacks(seekReportRunnable)
        seekReportPending = true
        handler.postDelayed(seekReportRunnable, SEEK_REPORT_DEBOUNCE_MS)
    }

    /** 注册服务端进度上报回调（由 MainViewModel 接线至 Sessions/Playing 接口）。 */
    fun setProgressReporter(
        cb: (positionMs: Long, durationMs: Long, isPaused: Boolean, stopped: Boolean, completed: Boolean) -> Unit,
    ) {
        onProgressReport = cb
    }

    /** 注册播放结束回调（供剧集自动连播下一集）。 */
    fun setOnPlaybackEnded(cb: () -> Unit) {
        onPlaybackEnded = cb
    }

    /** 注册解码器实际视频帧率回调（供观影会话级刷新率控制器校验/纠偏）。 */
    fun setOnVideoFrameRateDetected(cb: ((Float) -> Unit)?) {
        onVideoFrameRateDetected = cb
    }

    /** 注册下一集预加载进度检测回调（复用播放器 500ms 遥测节拍，零额外定时任务）。 */
    fun setOnPreloadCheckTick(cb: ((posMs: Long, durMs: Long, bufferedPosMs: Long) -> Unit)?) {
        onPreloadCheckTick = cb
    }

    /** 运行时同步是否关闭 ExoPlayer 内置切帧策略（交由 App 主动调用 Surface.setFrameRate）。 */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun setDisableExoFrameRateSwitching(disabled: Boolean) {
        disableExoFrameRateSwitching = disabled
        player?.setVideoChangeFrameRateStrategy(
            if (disabled) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
        )
    }

    /** 刷新率发生切换时暂缓起播，等待电视 HDMI 握手亮屏，不触发暂停 UI 或暂停上报。 */
    fun beginDisplaySyncHold(): Boolean {
        val p = player ?: return false
        if (playbackEnded || playerError != null) return false
        if (!p.playWhenReady && !isWaitingForDisplaySync) return false
        isWaitingForDisplaySync = true
        resumeAfterDisplaySync = true
        if (p.playWhenReady) {
            p.playWhenReady = false
        }
        return true
    }

    /** 结束刷新率切换同步等待并恢复起播。 */
    fun endDisplaySyncHold(userInitiated: Boolean = false) {
        if (!isWaitingForDisplaySync) return
        val shouldResume = resumeAfterDisplaySync || userInitiated
        isWaitingForDisplaySync = false
        resumeAfterDisplaySync = false
        if (shouldResume && !playbackEnded && playerError == null) {
            player?.playWhenReady = true
        }
    }

    /** 检测当前剧集是否使用或包含 ASS/SSA 特效字幕（用于保守回退标准重载）。 */
    fun isCurrentAssLikely(): Boolean = isSourceAssLikely(
        externalSubtitles = lastSource?.externalSubtitles.orEmpty(),
        isAssActive = isAssActive,
        hasAssTrack = (assHandler?.track != null) || flattenedTextTracks().any {
            it.format.sampleMimeType == MimeTypes.TEXT_SSA || it.format.codecs == MimeTypes.TEXT_SSA
        },
    )

    /** 判断指定剧集是否已成功挂载到当前 ExoPlayer Playlist 预加载槽位。 */
    fun hasPreloadedNextEpisode(itemId: String): Boolean =
        preloadedNextItemId == itemId && preloadedNextSource != null && (player?.mediaItemCount ?: 0) > 1

    /** 将下一集挂入 ExoPlayer Playlist，由 Media3 PreloadConfiguration 在共享堆预算内预缓冲。 */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun preloadNextEpisode(itemId: String, source: PlaySource): Boolean {
        val p = player ?: return false
        val cur = lastSource ?: return false
        if (preloadedNextItemId == itemId && p.mediaItemCount > 1) return true
        val compatible = canReusePlayerForPreloadedNextEpisode(
            currentSource = cur,
            nextSource = source,
            currentAssLikely = isCurrentAssLikely(),
            nextAssLikely = isSourceAssLikely(source.externalSubtitles),
        )
        if (!compatible) return false
        if (p.mediaItemCount > 1) {
            p.removeMediaItems(1, p.mediaItemCount)
        }
        p.addMediaItem(buildMediaItem(source))
        p.pauseAtEndOfMediaItems = true
        preloadedNextItemId = itemId
        preloadedNextSource = source
        isNextEpisodePreloaded = true
        return true
    }

    /** 取消并移除已挂载的下一集预加载项，恢复常规末集结束行为。 */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun cancelNextEpisodePreload() {
        val p = player
        if (p != null && p.mediaItemCount > 1) {
            p.removeMediaItems(1, p.mediaItemCount)
        }
        p?.pauseAtEndOfMediaItems = false
        preloadedNextItemId = null
        preloadedNextSource = null
        isNextEpisodePreloaded = false
    }

    /**
     * 原地切换至已预加载的下一集（复用当前 ExoPlayer 与 Surface，零重建、零二次 HDMI 握手）：
     * - 先按当前集身份补齐 Stopped 进度上报，再清空单集状态并推进到 Playlist 第 2 项；
     * - 切完后移除旧第 0 项，确保当前播放集始终位于 index 0。
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun transitionToPreloadedNextEpisode(
        itemId: String,
        serverId: String,
        knownDurationMs: Long,
        resumeFromMs: Long = 0L,
    ): Boolean {
        val p = player ?: return false
        val nextSrc = preloadedNextSource?.takeIf { preloadedNextItemId == itemId && p.mediaItemCount > 1 }
            ?: return false
        // 若用户提前点下一集（未到自然集尾），先用旧集回调上报旧集停播进度。
        flushStoppedReport(completed = playbackEnded)

        cancelPendingProgressReports()
        pauseReports.reset()
        preloadedNextItemId = null
        preloadedNextSource = null
        isNextEpisodePreloaded = false
        isWaitingForDisplaySync = false
        resumeAfterDisplaySync = false
        endedNotified = false
        playbackEnded = false
        playerError = null
        lastFailureInfo = null
        sameSourceRetryCount = 0
        episodeGeneration += 1L
        introJob?.cancel()
        introJob = null
        pendingPrefetchedHead = null
        isBuffering = false
        playbackReadySeen = false
        stoppedReported = false
        lastSource = nextSrc
        // 切集后重置码率缓存与慢节点换边计数，避免沿用上一集码率导致 HUD 预读时长失真。
        detectedBitrateBps = null
        lastBufferConfig = lastBufferConfig?.copy(streamBitrateBps = null)
        sessionSlowFailoverCount.set(0)
        retriedWithDvFallback = false
        retriedWithFfmpegFallback = false
        excludedVideoDecoders.clear()
        activeIntroSegment = null
        introMap = null
        introSegments = emptyList()
        lastIntroRequest = null
        lastAssStyleHints = emptyList()
        autoSkippedKeys.clear()
        initialDanmakuLoad = null
        danmakuJob?.cancel()
        danmakuSearchJob?.cancel()
        danmakuContext.clear()
        drawOps = emptyList()
        danmakuState = DanmakuLoadState()
        danmakuOffsetMsState = 0L
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingRestoreAudioTrackIndex = null
        pendingSubtitlePolicy = null
        pendingPreferredAudio = null
        onProgressReport = null
        onPlaybackEnded = null
        onPreloadCheckTick = null
        setResumeIdentity(itemId, serverId, knownDurationMs)
        val startMs = resumeFromMs.coerceAtLeast(0L)
        lastPosMs = startMs
        initialResumeMs = startMs
        lastReportAtMs = android.os.SystemClock.elapsedRealtime()
        lastReportedPlaying = null
        lastReportedPlayWhenReady = null

        p.pauseAtEndOfMediaItems = false
        p.seekTo(1, startMs)
        p.removeMediaItem(0)
        if (p.playbackState == androidx.media3.common.Player.STATE_IDLE) {
            p.prepare()
        }
        p.playWhenReady = true
        playWhenReady = true
        mediaStats = PlayerMediaStats(
            streamContainer = nextSrc.container,
            directPlay = nextSrc.directPlay,
            usingFfmpegAudio = preferFfmpegAudioState || forcePcmAudioForSpeed,
        )
        tracksRevision += 1
        refreshMediaStats()
        startTicker()
        return true
    }

    internal fun prepare(
        source: PlaySource,
        resumeFromMs: Long = 0L,
        preferFfmpegAudio: Boolean = this.preferFfmpegAudio,
        bufferConfig: PlaybackBufferConfig? = null,
        disableExoFrameRateSwitching: Boolean = this.disableExoFrameRateSwitching,
        initialPlaybackSpeed: Float = 1f,
        prefetchedHead: PrefetchedHeadChunk? = null,
    ) {
        lastSource = source
        lastBufferConfig = bufferConfig
        this.preferFfmpegAudioState = preferFfmpegAudio
        this.disableExoFrameRateSwitching = disableExoFrameRateSwitching
        forcePcmAudioForSpeed = false
        retriedWithDvFallback = false
        retriedWithFfmpegFallback = false
        excludedVideoDecoders.clear()
        sameSourceRetryCount = 0
        lastFailureInfo = null
        episodeGeneration += 1L
        introJob?.cancel()
        introJob = null
        pendingPrefetchedHead = prefetchedHead
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingRestoreAudioTrackIndex = null
        progressPersister.resetSession()
        prepareInternal(
            source = source,
            resumeFromMs = resumeFromMs,
            forceDvFallback = false,
            forceFfmpegFallback = false,
            targetPlaybackSpeed = initialPlaybackSpeed,
        )
    }

    /** 采集当前播放位置、音轨/字幕轨及倍速，供重新解析 PlaybackInfo 后无感恢复。 */
    internal fun captureRestoreSnapshot(): PlaybackRestoreSnapshot {
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
        val subDisabled = player?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true
        val subTrack = if (subDisabled) null else selectedSubtitleTrackIndex()
        val audioTrack = selectedAudioTrackIndex()
        return PlaybackRestoreSnapshot(
            positionMs = pos,
            subtitleTrackIndex = subTrack,
            subtitlesDisabled = subDisabled,
            audioTrackIndex = audioTrack,
            playbackSpeed = playbackSpeedState,
        )
    }

    /** 在重新解析 PlaybackInfo 后挂起待恢复的音轨与字幕轨选择。 */
    internal fun setPendingTrackRestore(snapshot: PlaybackRestoreSnapshot) {
        pendingSubtitlePolicy = null
        pendingPreferredAudio = null
        pendingRestoreSubtitlesDisabled = snapshot.subtitlesDisabled
        pendingRestoreSubtitleTrackIndex = if (snapshot.subtitlesDisabled) null else snapshot.subtitleTrackIndex
        pendingRestoreAudioTrackIndex = snapshot.audioTrackIndex
        applyPendingTrackRestores()
    }

    /** 运行时切换「优先 FFmpeg 音频解码」开关，保留当前播放位置重建播放器。 */
    fun setPreferFfmpegAudio(enabled: Boolean) {
        if (preferFfmpegAudioState == enabled) return
        preferFfmpegAudioState = enabled
        val curSrc = lastSource ?: return
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
        val wasPlaying = player?.playWhenReady ?: true
        val prevSubDisabled = player?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true
        val prevSubTrack = if (prevSubDisabled) null else selectedSubtitleTrackIndex()
        val prevAudioTrack = selectedAudioTrackIndex()
        player?.release()
        player = null
        sessionRedirectCache.clear()
        retriedWithFfmpegFallback = false
        pendingRestoreSubtitlesDisabled = prevSubDisabled
        pendingRestoreSubtitleTrackIndex = prevSubTrack
        pendingRestoreAudioTrackIndex = prevAudioTrack
        prepareInternal(
            source = curSrc,
            resumeFromMs = curPos,
            forceDvFallback = retriedWithDvFallback,
            forceFfmpegFallback = false,
            autoPlay = wasPlaying,
            targetPlaybackSpeed = playbackSpeedState,
        )
        applyPendingTrackRestores()
    }

    /** 同步 ASS 字幕字号缩放（适配 4K 电视：小/标准/大/特大）。 */
    fun setAssFontScaleForLabel(sizeLabel: String) {
        val scale = when (sizeLabel) {
            "小" -> 0.85f
            "大" -> 1.15f
            "特大" -> 1.35f
            else -> 0.96f
        }
        currentAssFontScale = scale
        assHandler?.render?.setFontScale(scale)
        assHandler?.let { h ->
            if (h.videoTime >= 0L) h.videoTimeCallback?.invoke(h.videoTime)
        }
    }

    private fun buildMediaItem(source: PlaySource): MediaItem {
        val builder = MediaItem.Builder().setUri(source.streamUrl)
        if (isHlsPlaySource(source)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        // 注入服务端外挂字幕（SRT / VTT / ASS），过滤掉外挂 XML 弹幕流并标记 ext: 前缀以便区分外挂/内封。
        val realSubtitles = source.externalSubtitles.filterNot(::isExternalDanmakuTrack)
        if (realSubtitles.isNotEmpty()) {
            val subConfigs = realSubtitles.map { sub ->
                MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(sub.url))
                    .setId("ext:${sub.index}")
                    .setMimeType(subtitleMimeType(sub.codec))
                    .setLanguage(sub.language)
                    .setLabel(sub.title)
                    .setSelectionFlags(0)
                    .build()
            }
            builder.setSubtitleConfigurations(subConfigs)
        }
        return builder.build()
    }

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
        cancelPendingProgressReports()
        pauseReports.reset()
        preloadedNextItemId = null
        preloadedNextSource = null
        isNextEpisodePreloaded = false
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
        activeIntroSegment = null
        tracksRevision += 1
        lastPosMs = resumeFromMs.coerceAtLeast(0L)
        initialResumeMs = resumeFromMs.coerceAtLeast(0L)
        playbackReadySeen = false
        stoppedReported = false
        lastReportAtMs = android.os.SystemClock.elapsedRealtime()
        lastReportedPlaying = null
        lastReportedPlayWhenReady = null
        val item = buildMediaItem(source)
        val isHls = isHlsPlaySource(source)
        // 每次重建/重试清空 302 节点缓存、重置慢节点换边计数，并仅精准取消本会话的旧请求（绝不波及共享流媒体池）。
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
        } else {
            null
        }
        activeCallRegistry = callRegistry
        activeBandwidthMeter = bandwidthMeter
        activeBufferSlot = bufferSlot
        activeReadAheadMb = effectiveBufferConfig.readAheadBytes / (1024 * 1024)
        bufferedAheadMs = 0L
        downloadBytesPerSec = 0L
        lastTelemetryAtMs = 0L
        val headToReuse = pendingPrefetchedHead
        pendingPrefetchedHead = null
        val dataSourceFactory = buildBufferingDataSourceFactory(
            streamingClient = streamingClient,
            bandwidthMeter = bandwidthMeter,
            redirectCache = sessionRedirectCache,
            bufferSlot = bufferSlot,
            requiredHttpHeaders = source.requiredHttpHeaders,
            sessionCallRegistry = callRegistry,
            sessionFailoverCount = sessionSlowFailoverCount,
            expectedBitrateBpsProvider = { lastBufferConfig?.streamBitrateBps ?: detectedBitrateBps },
            prefetchedHead = headToReuse,
        )
        val loadControl = buildAdaptiveLoadControl(effectiveBufferConfig)
        val excludedVideoSnapshot = excludedVideoDecoders.toSet()
        val codecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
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
            if (excludedVideoSnapshot.isNotEmpty() && MimeTypes.isVideo(mimeType)) {
                rawCandidates.filterNot { it.name in excludedVideoSnapshot }.ifEmpty { rawCandidates }
            } else {
                rawCandidates
            }
        }
        val usePreferFfmpeg = preferFfmpegAudio || forceFfmpegFallback
        val usePcmDecode = usePreferFfmpeg || forcePcmAudioForSpeed
        mediaStats = PlayerMediaStats(
            streamContainer = source.container,
            directPlay = source.directPlay,
            usingFfmpegAudio = usePcmDecode,
        )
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
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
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
                    androidx.media3.exoplayer.video.MediaCodecVideoRenderer.Builder(context)
                        .setCodecAdapterFactory(getCodecAdapterFactory())
                        .setMediaCodecSelector(mediaCodecSelector)
                        .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                        .setEnableDecoderFallback(enableDecoderFallback)
                        .setEventHandler(eventHandler)
                        .setEventListener(eventListener)
                        .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
                )
                val replaceIndex = (startSize until out.size).firstOrNull { idx ->
                    out[idx]::class.java == androidx.media3.exoplayer.video.MediaCodecVideoRenderer::class.java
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
            ): androidx.media3.exoplayer.audio.AudioSink? {
                return if (usePcmDecode) {
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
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

        assHandler?.release()
        val newAssHandler = createCineArkAssHandler().also { h ->
            h.renderCallback = { r -> r?.setFontScale(currentAssFontScale) }
        }
        assHandler = newAssHandler
        isAssActive = false
        val renderersFactory = AssRenderersFactory(newAssHandler, baseRenderersFactory)

        val assParserFactory = CineArkAssSubtitleParserFactory(newAssHandler) { hints ->
            handler.post { mergeAssStyleIntroSegments(hints) }
        }
        val baseExtractorsFactory = DefaultExtractorsFactory()
            .setSubtitleParserFactory(assParserFactory)
        val extractorsFactory = object : ExtractorsFactory {
            override fun createExtractors(): Array<Extractor> =
                wrapMatroska(baseExtractorsFactory.createExtractors())

            override fun createExtractors(
                uri: android.net.Uri,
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
                        arr[i] = CineArkAssMatroskaExtractor(assParserFactory, newAssHandler)
                    }
                }
                return arr
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            .setSubtitleParserFactory(assParserFactory)
            .setLoadErrorHandlingPolicy(ResilientLoadErrorHandlingPolicy())

        val fontsDir = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "fonts")
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            loadLocalFontsIntoAss(newAssHandler, fontsDir)
        }
        // 为每次播放实例分配独立的 DefaultBandwidthMeter，避免长连接直连流的暂停/背压窗口污染全局单例带宽估计、拖垮后续 HLS 起播码率。
        val isolatedBandwidthMeter = DefaultBandwidthMeter.Builder(context)
            .setResetOnNetworkTypeChange(true)
            .build()
        val p = ExoPlayer.Builder(context, renderersFactory)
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
                val exoPlayer = this
                setPreloadConfiguration(ExoPlayer.PreloadConfiguration(NEXT_EPISODE_PRELOAD_TARGET_US))
                pauseAtEndOfMediaItems = false
                newAssHandler.init(exoPlayer)
                addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                    override fun onVideoInputFormatChanged(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        format: androidx.media3.common.Format,
                        decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
                    ) {
                        val fps = format.frameRate
                        if (fps.isFinite() && fps > 0f) {
                            onVideoFrameRateDetected?.invoke(fps)
                        }
                        refreshMediaStats()
                    }
                })
                addListener(object : androidx.media3.common.Player.Listener {
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        if (this@PlayerController.player !== exoPlayer) return
                        android.util.Log.e("CineArkPlayer", "Playback error: ${error.errorCodeName} ${error.message}", error)
                        val curSrc = lastSource
                        val exoError = error as? androidx.media3.exoplayer.ExoPlaybackException
                        val causeChain = generateSequence<Throwable>(error.cause) { it.cause }.take(8).toList()
                        val videoDecoderEx = causeChain
                            .firstOrNull { it is androidx.media3.exoplayer.video.MediaCodecVideoDecoderException }
                            as? androidx.media3.exoplayer.video.MediaCodecVideoDecoderException
                        val codecDecoderEx = videoDecoderEx ?: causeChain
                            .firstOrNull { it is androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException }
                            as? androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
                        val initEx = causeChain
                            .firstOrNull { it is androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException }
                            as? androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
                        val failedCodecInfo = codecDecoderEx?.codecInfo ?: initEx?.codecInfo
                        val failureCtx = DecoderFailureContext(
                            errorCode = error.errorCode,
                            errorCodeName = error.errorCodeName,
                            rendererName = exoError?.rendererName,
                            rendererMimeType = exoError?.rendererFormat?.sampleMimeType,
                            rendererCodecs = exoError?.rendererFormat?.codecs,
                            failedCodecName = failedCodecInfo?.name,
                            failedCodecMimeType = failedCodecInfo?.mimeType ?: initEx?.mimeType,
                            isVideoDecoderException = videoDecoderEx != null,
                            currentVideoCodecLabel = mediaStats.videoCodec,
                        )
                        val fallbackAction = decideDecoderFallback(
                            failure = failureCtx,
                            usePreferFfmpeg = usePreferFfmpeg,
                            retriedWithFfmpegFallback = retriedWithFfmpegFallback,
                            retriedWithDvFallback = retriedWithDvFallback,
                            excludedVideoDecoders = excludedVideoDecoders,
                        )
                        if (curSrc != null) {
                            fun rebuildForFallback(nextForceDv: Boolean, nextForceFfmpeg: Boolean) {
                                val wasPlaying = exoPlayer.playWhenReady
                                val hadReady = playbackReadySeen
                                val pos = if (hadReady) {
                                    exoPlayer.currentPosition.coerceAtLeast(0L)
                                } else {
                                    resumeFromMs.coerceAtLeast(0L)
                                }
                                if (hadReady) {
                                    val prevSubDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes
                                        .contains(C.TRACK_TYPE_TEXT)
                                    val prevSubTrack = if (prevSubDisabled) null else selectedSubtitleTrackIndex()
                                    val prevAudioTrack = selectedAudioTrackIndex()
                                    pendingRestoreSubtitlesDisabled = prevSubDisabled
                                    pendingRestoreSubtitleTrackIndex = prevSubTrack
                                    pendingRestoreAudioTrackIndex = prevAudioTrack
                                }
                                this@PlayerController.player?.release()
                                this@PlayerController.player = null
                                prepareInternal(
                                    source = curSrc,
                                    resumeFromMs = pos,
                                    forceDvFallback = nextForceDv,
                                    forceFfmpegFallback = nextForceFfmpeg,
                                    autoPlay = wasPlaying,
                                    targetPlaybackSpeed = playbackSpeedState,
                                )
                                if (hadReady) {
                                    applyPendingTrackRestores()
                                }
                            }
                            when (fallbackAction) {
                                DecoderFallbackAction.FALLBACK_DOLBY_VISION_TO_BASE -> {
                                    android.util.Log.w(
                                        "CineArkPlayer",
                                        "Dolby Vision decoder ${failureCtx.failedCodecName ?: failureCtx.rendererName} failed (${error.errorCodeName}), falling back to base layer",
                                    )
                                    retriedWithDvFallback = true
                                    failureCtx.failedCodecName?.takeIf { it.isNotBlank() }?.let {
                                        excludedVideoDecoders.add(it)
                                    }
                                    rebuildForFallback(nextForceDv = true, nextForceFfmpeg = forceFfmpegFallback)
                                    return
                                }
                                DecoderFallbackAction.EXCLUDE_VIDEO_DECODER -> {
                                    val failedName = failureCtx.failedCodecName
                                    val rawMime = failureCtx.failedCodecMimeType ?: failureCtx.rendererMimeType
                                    val candidateMime = if (forceDvFallback && MimeTypes.VIDEO_DOLBY_VISION.equals(rawMime, ignoreCase = true)) {
                                        MimeTypes.VIDEO_H265
                                    } else {
                                        rawMime
                                    }
                                    val hasAlternative = !failedName.isNullOrBlank() &&
                                        !candidateMime.isNullOrBlank() &&
                                        runCatching {
                                            MediaCodecSelector.DEFAULT
                                                .getDecoderInfos(candidateMime, false, false)
                                                .any { it.name !in (excludedVideoDecoders + failedName) }
                                        }.getOrDefault(false)
                                    if (hasAlternative) {
                                        android.util.Log.w(
                                            "CineArkPlayer",
                                            "Video decoder $failedName failed (${error.errorCodeName}), excluding and retrying $candidateMime",
                                        )
                                        excludedVideoDecoders.add(failedName)
                                        rebuildForFallback(nextForceDv = forceDvFallback, nextForceFfmpeg = forceFfmpegFallback)
                                        return
                                    }
                                }
                                DecoderFallbackAction.FALLBACK_AUDIO_FFMPEG -> {
                                    android.util.Log.w(
                                        "CineArkPlayer",
                                        "Audio/ambiguous decoder failed (${error.errorCodeName}), falling back to FFmpeg audio",
                                    )
                                    retriedWithFfmpegFallback = true
                                    rebuildForFallback(nextForceDv = forceDvFallback, nextForceFfmpeg = true)
                                    return
                                }
                                DecoderFallbackAction.NONE -> Unit
                            }
                        }
                        this@PlayerController.isBuffering = false
                        val rootCause = error.cause
                        val httpCode = extractHttpStatusCode(error)
                        val detail = when {
                            httpCode != null -> {
                                val httpCause = generateSequence(rootCause) { it.cause }
                                    .take(8)
                                    .firstOrNull { it is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException }
                                    as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
                                "HTTP $httpCode ${httpCause?.responseMessage.orEmpty()}".trim()
                            }
                            else -> formatReadableCauseDetail(
                                causeSimpleName = rootCause?.javaClass?.simpleName,
                                causeMessage = rootCause?.localizedMessage,
                                fallbackMessage = error.message,
                            )
                        }
                        this@PlayerController.lastFailureInfo = classifyPlaybackFailure(
                            errorCodeName = error.errorCodeName,
                            httpStatusCode = httpCode,
                            message = detail,
                        )
                        this@PlayerController.playerError = when (httpCode) {
                            401 -> "账号登录凭据已失效 (HTTP 401)，请返回重新登录该账号"
                            403, 410 -> "播放地址已失效 (HTTP $httpCode)，点击重试将重新获取播放源"
                            else -> "${error.errorCodeName}: $detail"
                        }
                    }
                    override fun onRenderedFirstFrame() {
                        this@PlayerController.isBuffering = false
                        this@PlayerController.playerError = null
                        this@PlayerController.lastFailureInfo = null
                        this@PlayerController.sameSourceRetryCount = 0
                        this@PlayerController.playbackReadySeen = true
                        refreshMediaStats()
                    }
                    override fun onIsPlayingChanged(playing: Boolean) {
                        this@PlayerController.isPlaying = playing
                        if (playing) startTicker()
                        if (this@PlayerController.isWaitingForDisplaySync) return
                        if (!playbackReadySeen || stoppedReported ||
                            exoPlayer.playbackState == androidx.media3.common.Player.STATE_ENDED
                        ) {
                            return
                        }
                        when (
                            classifyIsPlayingChange(
                                playing = playing,
                                playWhenReady = exoPlayer.playWhenReady,
                                lastReportedPlaying = lastReportedPlaying,
                                lastReportedPlayWhenReady = lastReportedPlayWhenReady,
                            )
                        ) {
                            PlaybackStateReportAction.REPORT_IMMEDIATELY ->
                                reportPlaybackStateNow(exoPlayer, playing)
                            PlaybackStateReportAction.DEBOUNCE_BUFFER_STALL ->
                                scheduleBufferStallReport()
                            PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE -> {
                                handler.removeCallbacks(bufferStallReportRunnable)
                                bufferStallReportPending = false
                            }
                        }
                    }
                    override fun onPositionDiscontinuity(
                        oldPosition: androidx.media3.common.Player.PositionInfo,
                        newPosition: androidx.media3.common.Player.PositionInfo,
                        reason: Int,
                    ) {
                        if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_SEEK &&
                            playbackReadySeen && !stoppedReported
                        ) {
                            lastPosMs = newPosition.positionMs.coerceAtLeast(0L)
                            scheduleSeekReport()
                        }
                    }
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        this@PlayerController.playWhenReady = playWhenReady
                        if (!playWhenReady &&
                            reason == androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                            exoPlayer.mediaItemCount > 1
                        ) {
                            this@PlayerController.isBuffering = false
                            this@PlayerController.playbackEnded = true
                            if (!endedNotified) {
                                endedNotified = true
                                flushStoppedReport(completed = true)
                                onPlaybackEnded?.invoke()
                            }
                            return
                        }
                        if (this@PlayerController.isWaitingForDisplaySync) return
                        if (!playWhenReady && playbackReadySeen && !stoppedReported &&
                            exoPlayer.playbackState != androidx.media3.common.Player.STATE_ENDED
                        ) {
                            if (classifyIsPlayingChange(
                                    playing = false,
                                    playWhenReady = false,
                                    lastReportedPlaying = lastReportedPlaying,
                                    lastReportedPlayWhenReady = lastReportedPlayWhenReady,
                                ) == PlaybackStateReportAction.REPORT_IMMEDIATELY
                            ) {
                                reportPlaybackStateNow(exoPlayer, playing = false)
                            }
                        }
                    }
                    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                        this@PlayerController.playbackSpeedState = playbackParameters.speed
                    }
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        refreshMediaStats()
                    }
                    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                        applyPendingTrackRestores()
                        if (pendingSubtitlePolicy != null) applySubtitlePolicy()
                        if (pendingPreferredAudio != null) applyPreferredAudioPolicy()
                        isAssActive = (newAssHandler.track != null) ||
                            flattenedTextTracks().any {
                                it.isSelected && (it.format.sampleMimeType == MimeTypes.TEXT_SSA || it.format.codecs == MimeTypes.TEXT_SSA)
                            }
                        tracksRevision += 1
                        refreshMediaStats()
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        this@PlayerController.playbackEnded = (playbackState == androidx.media3.common.Player.STATE_ENDED)
                        when (playbackState) {
                            androidx.media3.common.Player.STATE_BUFFERING,
                            androidx.media3.common.Player.STATE_IDLE -> if (this@PlayerController.playerError == null) this@PlayerController.isBuffering = true
                            androidx.media3.common.Player.STATE_READY -> {
                                this@PlayerController.isBuffering = false
                                this@PlayerController.playbackReadySeen = true
                            }
                            androidx.media3.common.Player.STATE_ENDED -> {
                                this@PlayerController.isBuffering = false
                                if (!endedNotified) {
                                    endedNotified = true
                                    flushStoppedReport(completed = true)
                                    onPlaybackEnded?.invoke()
                                }
                            }
                        }
                    }
                })
                if (resumeFromMs > 0L) setMediaItem(item, resumeFromMs) else setMediaItem(item)
                if (kotlin.math.abs(targetPlaybackSpeed - 1f) > 0.01f) {
                    setPlaybackParameters(PlaybackParameters(targetPlaybackSpeed, 1f))
                }
                prepare()
                playWhenReady = autoPlay
            }
        player = p
        tracksRevision += 1
        startTicker()
        } catch (t: Throwable) {
            android.util.Log.e("CineArkPlayer", "prepareInternal failed", t)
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

    /** 使用当前播放源手动重试（支持一键切换 FFmpeg 音频软解重试，保留已触发的 DV 基础层降级）。 */
    fun retryLast(forceFfmpeg: Boolean = false) {
        val curSrc = lastSource ?: return
        val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
        sameSourceRetryCount += 1
        pendingPrefetchedHead = null
        if (forceFfmpeg) {
            preferFfmpegAudioState = true
        } else {
            excludedVideoDecoders.clear()
        }
        val effectiveFfmpegFallback = forceFfmpeg || retriedWithFfmpegFallback
        retriedWithFfmpegFallback = effectiveFfmpegFallback
        sessionRedirectCache.clear()
        player?.release()
        player = null
        prepareInternal(
            source = curSrc,
            resumeFromMs = curPos,
            forceDvFallback = retriedWithDvFallback,
            forceFfmpegFallback = effectiveFfmpegFallback,
            autoPlay = true,
            targetPlaybackSpeed = playbackSpeedState,
        )
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun refreshMediaStats() {
        val p = player ?: return
        val vs = p.videoSize
        var vFmt: androidx.media3.common.Format? = null
        var aFmt: androidx.media3.common.Format? = null
        for (group in p.currentTracks.groups) {
            if (group.type == C.TRACK_TYPE_VIDEO && vFmt == null) {
                for (i in 0 until group.length) {
                    if (group.isTrackSelected(i)) {
                        vFmt = group.getTrackFormat(i)
                        break
                    }
                }
            } else if (group.type == C.TRACK_TYPE_AUDIO && aFmt == null) {
                for (i in 0 until group.length) {
                    if (group.isTrackSelected(i)) {
                        aFmt = group.getTrackFormat(i)
                        break
                    }
                }
            }
        }
        val vCodec = formatVideoCodecLabel(
            mimeType = vFmt?.sampleMimeType,
            codecs = vFmt?.codecs,
            dvFallbackActive = retriedWithDvFallback,
        )
        val aCodec = formatAudioCodecLabel(aFmt?.sampleMimeType, aFmt?.codecs)
        val hasVideoTrack = vFmt != null || vs.width > 0 || vs.height > 0
        val combinedBitrate = resolveDetectedCombinedBitrateBps(
            hasVideoTrack = hasVideoTrack,
            videoBitrate = vFmt?.bitrate ?: androidx.media3.common.Format.NO_VALUE,
            audioBitrate = aFmt?.bitrate ?: androidx.media3.common.Format.NO_VALUE,
        )
        if (combinedBitrate != null) {
            detectedBitrateBps = combinedBitrate
        }
        mediaStats = PlayerMediaStats(
            videoWidth = if (vs.width > 0) vs.width else (vFmt?.width?.coerceAtLeast(0) ?: 0),
            videoHeight = if (vs.height > 0) vs.height else (vFmt?.height?.coerceAtLeast(0) ?: 0),
            videoCodec = vCodec,
            videoFps = vFmt?.frameRate?.takeIf { it > 0f } ?: 0f,
            audioCodec = aCodec,
            audioChannels = aFmt?.channelCount?.takeIf { it > 0 } ?: 0,
            audioSampleRate = aFmt?.sampleRate?.takeIf { it > 0 } ?: 0,
            audioLanguage = formatTrackLanguageName(aFmt?.language),
            streamContainer = lastSource?.container.orEmpty(),
            directPlay = lastSource?.directPlay ?: true,
            usingFfmpegAudio = preferFfmpegAudioState || retriedWithFfmpegFallback,
        )
    }

    private fun formatVideoCodecLabel(
        mimeType: String?,
        codecs: String?,
        dvFallbackActive: Boolean = false,
    ): String? {
        val raw = listOfNotNull(mimeType, codecs).joinToString(" ").lowercase()
        return when {
            "dolby-vision" in raw || "dvhe" in raw || "dvh1" in raw || "dvav" in raw || "dva1" in raw -> {
                if (dvFallbackActive) {
                    if ("dvav" in raw || "dva1" in raw) "DV→AVC" else "DV→HEVC"
                } else {
                    "DV"
                }
            }
            "hevc" in raw || "h265" in raw || "hvc1" in raw || "hev1" in raw -> "HEVC"
            "avc" in raw || "h264" in raw -> "H.264"
            "av01" in raw || "av1" in raw -> "AV1"
            "vp9" in raw || "vp09" in raw -> "VP9"
            "mpeg2" in raw -> "MPEG2"
            !mimeType.isNullOrBlank() -> mimeType.substringAfterLast('/').uppercase()
            else -> null
        }
    }

    /** 不阻塞首帧缓冲。退出或换集时，旧控制器的请求随 scope 一起取消。 */
    fun loadIntro(itemId: String, durationMs: Long, preferredSource: String? = null) {
        loadIntro(IntroLookupRequest(itemId = itemId, durationMs = durationMs, preferredSource = preferredSource))
    }

    /** 统一片头片尾加载入口：聚合本地手动、服务器标记、章节/ASS 样式及公网免登录源。 */
    fun loadIntro(request: IntroLookupRequest) {
        introJob?.cancel()
        lastIntroRequest = request
        autoSkippedKeys.clear()
        val gen = episodeGeneration
        val withAss = if (request.assSegments.isEmpty() && lastAssStyleHints.isNotEmpty()) {
            request.copy(assSegments = lastAssStyleHints)
        } else request
        introJob = scope.launch {
            val map = try {
                introRepo.build(withAss)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (gen != episodeGeneration || lastIntroRequest?.itemId != request.itemId) return@launch
            if (map != null) {
                val merged = if (lastAssStyleHints.isNotEmpty()) {
                    IntroRepository.mergeIntroSegments(map.segments + lastAssStyleHints)
                } else map.segments
                introMap = map.copy(segments = merged, autoSkip = merged.any { it.confidence >= 0.7f })
                introSegments = merged
            }
        }
    }

    /** 外部 ASS 歌词解析出 OP/ED 区间后增量并入（绝不覆盖更高优先级的手动/服务器/章节标记）。 */
    fun mergeAssStyleIntroSegments(segments: List<IntroSegment>) {
        if (segments.isEmpty()) return
        lastAssStyleHints = segments
        val req = lastIntroRequest
        val chapterAllowed = req?.preferredSource == null ||
            req.preferredSource.split(',', '，')
                .mapNotNull(IntroRepository::normalizeSourceKey)
                .any { it == "chapter" }
        if (!chapterAllowed) return
        val base = introMap?.segments.orEmpty()
        val merged = IntroRepository.mergeIntroSegments(base + segments)
        introMap = IntroMap(
            itemId = req?.itemId ?: resumeItemId.orEmpty(),
            segments = merged,
            autoSkip = merged.any { it.confidence >= 0.7f },
        )
        introSegments = merged
    }

    /** 用户在播放页保存/清除手动标记后立即生效（不重拉网络）。 */
    fun applyManualIntroMark(mark: IntroManualMark?, durationMs: Long) {
        autoSkippedKeys.clear()
        val manualSegs = mark?.toIntroSegments(durationMs).orEmpty()
        val prev = introMap?.segments.orEmpty().filterNot { it.source.equals("manual", true) }
        val merged = IntroRepository.mergeIntroSegments(manualSegs + prev)
        introMap = IntroMap(
            itemId = lastIntroRequest?.itemId ?: resumeItemId.orEmpty(),
            segments = merged,
            autoSkip = merged.any { it.confidence >= 0.7f },
        )
        introSegments = merged
    }

    internal fun subtitleMimeType(codec: String): String = resolveSubtitleMimeType(codec)

    private fun effectiveDurationMs(): Long =
        player?.duration?.takeIf { it > 0L } ?: knownDurationMs.coerceAtLeast(0L)

    /** 记录续播用的 item/server 标识与已知时长（保存进度与完播判定用）。 */
    fun setResumeIdentity(itemId: String, serverId: String, knownDurationMs: Long = 0L) {
        if (resumeItemId != itemId || resumeServerId != serverId) {
            progressPersister.resetSession()
        }
        resumeItemId = itemId
        resumeServerId = serverId
        this.knownDurationMs = knownDurationMs.coerceAtLeast(0L)
    }

    /** 保存当前进度到 PlaybackPositionDao（续播）。 */
    fun saveProgress(
        overridePosMs: Long? = null,
        overrideDurMs: Long? = null,
        forceWatched: Boolean = false,
    ) {
        if (positionDao == null) return
        val id = resumeItemId ?: return
        val p = player
        val pos = (overridePosMs ?: p?.currentPosition ?: lastPosMs).coerceAtLeast(0L)
        val dur = (overrideDurMs?.takeIf { it > 0L } ?: effectiveDurationMs()).coerceAtLeast(0L)
        val watched = forceWatched || (dur > 0L && pos >= dur * 0.90)
        if (!watched && pos <= 0L) return
        val entity = app.cineark.tv.core.player.db.PlaybackPosition(
            itemId = id,
            serverId = resumeServerId ?: "",
            positionMs = if (watched) 0L else pos,
            durationMs = dur,
            watched = watched,
        )
        // 串行 FIFO 落盘且在播放器释放后继续完成；仅终态确认完播（forceWatched=true）时锁定终态，避免中途误拖后回拖丢失进度。
        progressPersister.enqueue(entity, lockTerminalWatched = forceWatched)
    }

    /** 应用退后台或失焦暂停时立即落盘并向服务器补报暂停进度。 */
    fun flushPausedProgress() {
        cancelPendingProgressReports()
        if (stoppedReported || !playbackReadySeen) return
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
        val dur = effectiveDurationMs()
        lastPosMs = pos
        saveProgress(overridePosMs = pos, overrideDurMs = dur)
        lastReportAtMs = android.os.SystemClock.elapsedRealtime()
        lastReportedPlaying = false
        lastReportedPlayWhenReady = player?.playWhenReady ?: false
        reportProgress(pos, dur, true)
    }

    private fun flushStoppedReport(completed: Boolean) {
        cancelPendingProgressReports()
        if (stoppedReported) return
        stoppedReported = true
        val dur = effectiveDurationMs()
        val rawPos = player?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
        val finalPos = when {
            completed -> if (dur > 0L) maxOf(rawPos, dur) else maxOf(rawPos, lastPosMs)
            !playbackReadySeen -> initialResumeMs
            else -> rawPos
        }
        val isCompleted = completed || (playbackReadySeen && dur > 0L && finalPos >= dur * 0.90)
        if (playbackReadySeen || isCompleted) {
            saveProgress(overridePosMs = finalPos, overrideDurMs = dur, forceWatched = isCompleted)
        }
        onProgressReport?.invoke(finalPos, dur, true, true, isCompleted)
    }

    /** 设置叠加画布尺寸（由播放页 onSizeChanged 提供）。 */
    fun setCanvasSize(w: Int, h: Int) {
        if (w > 0) canvasWidth = w
        if (h > 0) canvasHeight = h
    }

    /** 应用用户设置：片头/片尾跳过开关 + 弹幕不透明度。 */
    fun applyUserPrefs(skipIntro: Boolean, skipOutro: Boolean, danmakuOpacity: Float) {
        skipIntroEnabled = skipIntro
        skipOutroEnabled = skipOutro
        opacity = danmakuOpacity.coerceIn(0f, 1f)
    }

    /** 即时更新弹幕样式（不透明度 / 字号 / 滚动速度 / 区域）。 */
    fun applyDanmakuStyle(
        opacity: Float,
        fontSizeLabel: String,
        speedLabel: String,
        areaLabel: String = "全屏",
    ) {
        val fontSizePx = when (fontSizeLabel) {
            "小" -> 34f
            "大" -> 52f
            else -> 42f
        }
        val speedMultiplier = when (speedLabel) {
            "0.75×", "慢" -> 0.75f
            "1.25×", "快" -> 1.25f
            "1.5×" -> 1.50f
            else -> 1.0f
        }
        val speedPx = 226f * speedMultiplier
        val maxLanes = when (areaLabel) {
            "1/4 屏" -> 3
            "半屏" -> 5
            "3/4 屏" -> 8
            else -> 11
        }
        this.opacity = opacity.coerceIn(0.1f, 1f)
        danmakuContext.config = danmakuContext.config.copy(
            fontSize = fontSizePx,
            scrollSpeed = speedPx,
            speedMultiplier = speedMultiplier,
            maxLanes = maxLanes,
        )
    }

    fun isSkipIntroEnabled(): Boolean = skipIntroEnabled
    fun isSkipOutroEnabled(): Boolean = skipOutroEnabled

    private data class FlattenedTextTrack(
        val flatIndex: Int,
        val group: androidx.media3.common.Tracks.Group,
        val trackIndex: Int,
        val format: androidx.media3.common.Format,
        val isExternal: Boolean,
        val isSelected: Boolean,
    )

    private fun flattenedTextTracks(): List<FlattenedTextTrack> {
        val p = player ?: return emptyList()
        val list = mutableListOf<FlattenedTextTrack>()
        var idx = 0
        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                val isExt = fmt.id?.startsWith("ext:") == true
                list += FlattenedTextTrack(
                    flatIndex = idx++,
                    group = group,
                    trackIndex = i,
                    format = fmt,
                    isExternal = isExt,
                    isSelected = group.isTrackSelected(i),
                )
            }
        }
        return list
    }

    private data class FlattenedAudioTrack(
        val flatIndex: Int,
        val group: androidx.media3.common.Tracks.Group,
        val trackIndex: Int,
        val format: androidx.media3.common.Format,
        val isSelected: Boolean,
    )

    private fun flattenedAudioTracks(): List<FlattenedAudioTrack> {
        val p = player ?: return emptyList()
        val list = mutableListOf<FlattenedAudioTrack>()
        var idx = 0
        for (group in p.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                list += FlattenedAudioTrack(
                    flatIndex = idx++,
                    group = group,
                    trackIndex = i,
                    format = group.getTrackFormat(i),
                    isSelected = group.isTrackSelected(i),
                )
            }
        }
        return list
    }

    /** 当前选中字幕轨索引；字幕关闭或无选中轨时返回 null。 */
    fun selectedSubtitleTrackIndex(): Int? {
        val p = player ?: return null
        if (p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return null
        return flattenedTextTracks().firstOrNull { it.isSelected }?.flatIndex
    }

    /** 当前选中音轨索引（展平所有音频轨道组，兼容 MKV/MP4 多音轨）；无音轨时返回 null。 */
    fun selectedAudioTrackIndex(): Int? {
        val tracks = flattenedAudioTracks()
        return tracks.firstOrNull { it.isSelected }?.flatIndex
    }

    /** 当前播放倍速。 */
    fun currentPlaybackSpeed(): Float = playbackSpeed

    /** 字幕开关（在 prepare 后调用；若轨道未就绪则延到轨道/帧回调再应用）。 */
    fun setSubtitleEnabled(enabled: Boolean) {
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingSubtitlePolicy = enabled
        applySubtitlePolicy()
    }

    /** 字幕开关 + 首选字幕版本策略（在 prepare 后调用；支持外挂与内封字幕混合匹配）。 */
    fun setSubtitlePolicy(enabled: Boolean, preferredVersion: String) {
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        preferredSubtitleVersion = preferredVersion
        pendingSubtitlePolicy = enabled && preferredVersion.trim() != "关闭"
        applySubtitlePolicy()
    }

    /** 当前文本（字幕）轨道摘要列表：中文语言名 + 去重消歧（外挂与内封全部展平）。 */
    fun subtitleTracks(): List<Pair<Int, String>> {
        val tracks = flattenedTextTracks()
        val rawLabels = tracks.map { item ->
            val fmt = item.format
            val langName = formatTrackLanguageName(fmt.language)
            val label = fmt.label?.trim()?.takeIf { it.isNotBlank() }
            val isSsa = fmt.sampleMimeType == MimeTypes.TEXT_SSA || fmt.codecs == MimeTypes.TEXT_SSA
            val core = when {
                label != null && langName != null -> {
                    val lower = label.lowercase()
                    when {
                        lower.contains("simplified") || lower.contains("hans") || lower.contains("简体") || lower.contains("简中") -> "简体中文"
                        lower.contains("traditional") || lower.contains("hant") || lower.contains("繁体") || lower.contains("繁中") -> "繁体中文"
                        label.equals(langName, ignoreCase = true) || label.equals(fmt.language, ignoreCase = true) -> langName
                        else -> "$langName · $label"
                    }
                }
                label != null -> {
                    val lower = label.lowercase()
                    when {
                        lower.contains("simplified") -> "简体中文"
                        lower.contains("traditional") -> "繁体中文"
                        else -> label
                    }
                }
                langName != null -> langName
                else -> "字幕 ${item.flatIndex + 1}"
            }
            val tags = buildList {
                if (item.isExternal && "外挂" !in core) add("外挂")
                if (isSsa && "ASS" !in core.uppercase()) add("ASS")
            }
            if (tags.isNotEmpty()) "$core · ${tags.joinToString("/")}" else core
        }
        val uniqueLabels = disambiguateTrackLabels(rawLabels)
        return tracks.mapIndexed { i, item -> item.flatIndex to uniqueLabels[i] }
    }

    /** 选中第 index 条字幕轨道（0 起，支持跨多个外挂/内封轨道组切换）。 */
    fun selectSubtitleTrack(index: Int) {
        val p = player ?: return
        val target = flattenedTextTracks().getOrNull(index) ?: return
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingSubtitlePolicy = null
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setOverrideForType(TrackSelectionOverride(target.group.mediaTrackGroup, target.trackIndex))
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        tracksRevision += 1
    }

    /** 关闭字幕轨。 */
    fun disableSubtitles() {
        val p = player ?: return
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingSubtitlePolicy = null
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        tracksRevision += 1
    }

    /** 当前音频轨道摘要列表：展平全部 C.TRACK_TYPE_AUDIO 轨道组 + 中文语言名/编码/声道 + 重名消歧。 */
    fun audioTracks(): List<Pair<Int, String>> {
        val tracks = flattenedAudioTracks()
        if (tracks.isEmpty()) return emptyList()
        val rawLabels = tracks.map { item ->
            val fmt = item.format
            val langName = formatTrackLanguageName(fmt.language)
            val customLabel = fmt.label?.trim()?.takeIf { it.isNotBlank() && !it.equals(fmt.language, ignoreCase = true) }
            val codec = formatAudioCodecLabel(fmt.sampleMimeType, fmt.codecs)
            val ch = formatChannelLayout(fmt.channelCount)
            val tech = listOfNotNull(codec, ch).joinToString(" ")
            val head = customLabel ?: langName ?: "音轨 ${item.flatIndex + 1}"
            if (tech.isNotBlank()) "$head · $tech" else head
        }
        val uniqueLabels = disambiguateTrackLabels(rawLabels)
        return tracks.mapIndexed { i, item -> item.flatIndex to uniqueLabels[i] }
    }

    /** 起播前预选音轨意图（在轨道就绪后自动锁定，用户手动切轨会清除该待选状态）。 */
    internal fun setPreferredAudio(spec: PreferredAudioSpec?) {
        pendingRestoreAudioTrackIndex = null
        pendingPreferredAudio = spec
        if (spec != null) applyPreferredAudioPolicy()
    }

    /** 选中第 index 条音频轨道（跨全部音频轨道组）。 */
    fun selectAudioTrack(index: Int) {
        val p = player ?: return
        val target = flattenedAudioTracks().getOrNull(index) ?: return
        pendingRestoreAudioTrackIndex = null
        pendingPreferredAudio = null
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setOverrideForType(TrackSelectionOverride(target.group.mediaTrackGroup, target.trackIndex))
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .build()
        tracksRevision += 1
    }

    private fun applyPendingTrackRestores() {
        if (pendingRestoreSubtitlesDisabled) {
            if (player != null) {
                disableSubtitles()
            }
        } else {
            pendingRestoreSubtitleTrackIndex?.let { idx ->
                val tracks = flattenedTextTracks()
                when (resolvePendingTrackRestore(idx, tracks.size, playbackReadySeen)) {
                    TrackRestoreDecision.APPLY -> selectSubtitleTrack(idx)
                    TrackRestoreDecision.DROP_OUT_OF_RANGE -> pendingRestoreSubtitleTrackIndex = null
                    TrackRestoreDecision.WAIT_FOR_TRACKS, TrackRestoreDecision.NONE -> Unit
                }
            }
        }
        pendingRestoreAudioTrackIndex?.let { idx ->
            val tracks = flattenedAudioTracks()
            when (resolvePendingTrackRestore(idx, tracks.size, playbackReadySeen)) {
                TrackRestoreDecision.APPLY -> selectAudioTrack(idx)
                TrackRestoreDecision.DROP_OUT_OF_RANGE -> pendingRestoreAudioTrackIndex = null
                TrackRestoreDecision.WAIT_FOR_TRACKS, TrackRestoreDecision.NONE -> Unit
            }
        }
    }

    private fun applyPreferredAudioPolicy() {
        val spec = pendingPreferredAudio ?: return
        val tracks = flattenedAudioTracks()
        if (tracks.isEmpty()) return
        val candidates = tracks.map { t ->
            AudioTrackMatchCandidate(
                flatIndex = t.flatIndex,
                language = t.format.language,
                channels = t.format.channelCount,
                codecLabel = formatAudioCodecLabel(t.format.sampleMimeType, t.format.codecs),
            )
        }
        val chosen = matchExoAudioTrackIndex(candidates, spec)
        if (chosen != null) {
            selectAudioTrack(chosen)
        }
        pendingPreferredAudio = null
    }

    /** 播放速度倍率（0.25x–4x）；透传音轨自动切 PCM 软解以确保电视端变速稳定生效。 */
    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4f)
        playbackSpeedState = clamped
        val needPcmRebuild = kotlin.math.abs(clamped - 1f) > 0.01f &&
            !forcePcmAudioForSpeed &&
            !preferFfmpegAudioState &&
            audioCodecLikelyPassthrough(mediaStats.audioCodec)
        val curSrc = lastSource
        if (needPcmRebuild && curSrc != null && player != null) {
            forcePcmAudioForSpeed = true
            val curPos = player?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
            val wasPlaying = player?.playWhenReady ?: true
            val prevSubDisabled = player?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true
            val prevSubTrack = if (prevSubDisabled) null else selectedSubtitleTrackIndex()
            val prevAudioTrack = selectedAudioTrackIndex()
            player?.release()
            player = null
            pendingRestoreSubtitlesDisabled = prevSubDisabled
            pendingRestoreSubtitleTrackIndex = prevSubTrack
            pendingRestoreAudioTrackIndex = prevAudioTrack
            prepareInternal(
                source = curSrc,
                resumeFromMs = curPos,
                forceDvFallback = retriedWithDvFallback,
                forceFfmpegFallback = retriedWithFfmpegFallback,
                autoPlay = wasPlaying,
                targetPlaybackSpeed = clamped,
            )
            applyPendingTrackRestores()
            return
        }
        player?.setPlaybackParameters(PlaybackParameters(clamped, 1f))
    }

    private fun applySubtitlePolicy() {
        val enabled = pendingSubtitlePolicy ?: return
        val p = player ?: return
        if (!enabled || preferredSubtitleVersion.trim() == "关闭") {
            disableSubtitles()
            pendingSubtitlePolicy = null
            return
        }
        val tracks = flattenedTextTracks()
        if (tracks.isEmpty()) return
        val candidates = tracks.map { t ->
            SubtitleTrackCandidate(
                index = t.flatIndex,
                language = t.format.language,
                label = t.format.label,
                isExternal = t.isExternal,
                isDefault = (t.format.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
            )
        }
        val chosen = selectPreferredSubtitleTrackIndex(candidates, subtitleEnabled = true, preferredVersion = preferredSubtitleVersion)
        if (chosen != null) {
            selectSubtitleTrack(chosen)
        } else {
            disableSubtitles()
        }
        pendingSubtitlePolicy = null
    }

    /** 每 ~40ms 推进一次弹幕布局（近似帧驱动，无需真实 onFrame 回调）。 */
    private fun startTicker() {
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            val p = player
            val playing = p?.isPlaying == true
            val activeDanmaku = danmakuEnabledState && danmakuContext.hasDanmaku
            if (p != null) {
                val pos = p.currentPosition
                val delta = (pos - lastPosMs).coerceAtLeast(0)
                lastPosMs = pos
                if (playing || activeDanmaku || introMap?.segments?.isNotEmpty() == true) {
                    onFrame(pos, delta, canvasWidth, canvasHeight)
                }
                applyPendingTrackRestores()
                if (pendingSubtitlePolicy != null) applySubtitlePolicy()
                if (pendingPreferredAudio != null) applyPreferredAudioPolicy()
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastTelemetryAtMs >= 500L) {
                    lastTelemetryAtMs = now
                    val bufferedPos = p.bufferedPosition.coerceAtLeast(pos)
                    val exoAheadMs = (bufferedPos - pos).coerceAtLeast(0L)
                    val slot = activeBufferSlot
                    val currentOwnerKey = lastSource?.streamUrl
                    val offHeapBytes = slot?.bufferedBytesForOwner(currentOwnerKey) ?: 0
                    val effectiveBitrateBps = lastBufferConfig?.streamBitrateBps ?: detectedBitrateBps
                    val offHeapAheadMs = estimateReadAheadBufferedMs(offHeapBytes, effectiveBitrateBps)
                    bufferedAheadMs = exoAheadMs + offHeapAheadMs
                    activeReadAheadMb = if (slot != null && (slot.isInUseByOwner(currentOwnerKey) || offHeapBytes > 0)) {
                        if (offHeapBytes > 0) {
                            ((offHeapBytes + 512 * 1024) / (1024 * 1024)).coerceAtLeast(1)
                        } else {
                            slot.capacityBytes / (1024 * 1024)
                        }
                    } else {
                        0
                    }
                    downloadBytesPerSec = activeBandwidthMeter?.currentBytesPerSec(now) ?: 0L
                    if (playing && !playbackEnded && preloadedNextItemId == null) {
                        onPreloadCheckTick?.invoke(pos, effectiveDurationMs(), bufferedPos)
                    }
                }
                if (playbackReadySeen && !stoppedReported &&
                    shouldSendPeriodicProgressReport(
                        nowMs = now,
                        lastReportAtMs = lastReportAtMs,
                        positionMs = pos,
                        hasPendingDebouncedReport = seekReportPending || bufferStallReportPending,
                        playing = playing,
                    )
                ) {
                    lastReportAtMs = now
                    lastReportedPlaying = playing
                    lastReportedPlayWhenReady = p.playWhenReady
                    val dur = effectiveDurationMs()
                    saveProgress(overridePosMs = pos, overrideDurMs = dur)
                    reportProgress(pos, dur, !playing)
                } else if (playbackReadySeen && lastReportedPlaying == null && pos > 0L) {
                    lastReportedPlaying = playing
                    lastReportedPlayWhenReady = p.playWhenReady
                }
            }
            val hasPending = pendingSubtitlePolicy != null ||
                pendingPreferredAudio != null ||
                pendingRestoreSubtitlesDisabled ||
                pendingRestoreSubtitleTrackIndex != null ||
                pendingRestoreAudioTrackIndex != null
            val nextDelay = computePlayerTickIntervalMs(
                isPlaying = playing,
                hasActiveDanmaku = activeDanmaku,
                hasIntroSegments = introMap?.segments?.isNotEmpty() == true,
                hasPendingPolicy = hasPending,
            )
            handler.postDelayed(this, nextDelay)
        }
    }

    /** 播放器帧回调：驱动弹幕布局 与 intro 跳过。 */
    fun onFrame(positionMs: Long, deltaMs: Long, width: Int, height: Int) {
        danmakuPositionMs = positionMs
        renderDanmaku(positionMs, deltaMs, width, height)
        val im = introMap
        val inSeg = im?.segments?.firstOrNull { seg ->
            positionMs >= seg.startMs && positionMs < seg.endMs
        }
        if (activeIntroSegment != inSeg) {
            activeIntroSegment = inSeg
        }
        if (im != null && inSeg != null && im.autoSkip &&
            ((inSeg.kind == IntroKind.OP && skipIntroEnabled) || (inSeg.kind == IntroKind.ED && skipOutroEnabled))
        ) {
            val key = "${inSeg.kind}:${inSeg.startMs}:${inSeg.endMs}"
            if (autoSkippedKeys.add(key)) {
                player?.seekTo(inSeg.endMs)
            }
        }
    }

    private fun renderDanmaku(
        positionMs: Long = player?.currentPosition?.coerceAtLeast(0L) ?: danmakuPositionMs,
        deltaMs: Long = 0L,
        width: Int = canvasWidth,
        height: Int = canvasHeight,
    ) {
        // 延后期间不能把第 0 秒弹幕停在屏幕上。异步加载完成时也要尊重当前开关。
        if (!danmakuEnabledState || !danmakuContext.hasDanmaku || positionMs < danmakuOffsetMs) {
            if (drawOps.isNotEmpty()) drawOps = emptyList()
            return
        }
        val effectivePosMs = computeDanmakuEffectivePositionMs(positionMs, danmakuOffsetMs)
        danmakuContext.update(effectivePosMs, deltaMs, width, height)
        drawOps = danmakuContext.pendingDrawOps
    }

    private fun replaceDanmaku(timeline: DanmakuTimeline) {
        danmakuContext.replace(timeline)
        renderDanmaku()
        if (player != null && danmakuContext.hasDanmaku) startTicker()
    }

    fun loadDanmaku(
        animeName: String,
        episode: Int,
        durationMs: Long,
        sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "",
        localDanmakuUrls: List<String> = emptyList(),
        streamUrl: String? = lastSource?.streamUrl,
        itemId: String? = resumeItemId,
        seasonNumber: Int? = null,
        forceRefresh: Boolean = false,
        releaseYear: Int? = null,
        isMovie: Boolean? = null,
        originalTitle: String? = null,
        seasonName: String? = null,
    ) {
        val q = animeName.trim()
        initialDanmakuLoad = null
        if (forceRefresh) setDanmakuEnabled(true)
        danmakuJob?.cancel()
        if (q.isBlank()) {
            replaceDanmaku(DanmakuTimeline(emptyList()))
            danmakuState = DanmakuLoadState(loading = false, count = 0, query = "", message = "缺少剧名")
            return
        }
        val sidecarUrls = localDanmakuUrls.ifEmpty {
            lastSource?.externalSubtitles.orEmpty().filter(::isExternalDanmakuTrack).map { it.url }
        }
        val localDir = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "danmaku")
        danmakuState = DanmakuLoadState(
            loading = true,
            count = danmakuState.count,
            query = q,
            message = "搜索「$q」弹幕…",
        )
        val gen = episodeGeneration
        danmakuJob = scope.launch {
            val (ep, timeline) = withContext(Dispatchers.Default) {
                val loaded = try {
                    danmakuRepo.fetchForTitle(
                        keyword = q,
                        episode = episode,
                        durationMs = durationMs,
                        sourceSetting = sourceSetting,
                        customBaseUrl = customBaseUrl,
                        localDanmakuUrls = sidecarUrls,
                        streamUrl = streamUrl,
                        localDanmakuDir = localDir,
                        itemId = itemId,
                        seasonNumber = seasonNumber,
                        forceRefresh = forceRefresh,
                        releaseYear = releaseYear,
                        isMovie = isMovie,
                        originalTitle = originalTitle,
                        seasonName = seasonName,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    android.util.Log.w("CineArkPlayer", "Danmaku load failed for $q", t)
                    app.cineark.tv.feature.danmaku.DanmakuEpisode("", episode, emptyList())
                }
                loaded to DanmakuTimeline(loaded.items)
            }
            if (gen != episodeGeneration) return@launch
            replaceDanmaku(timeline)
            if (timeline.items.isNotEmpty()) {
                val detailSuffix = listOfNotNull(
                    ep.sourceLabel?.takeIf { it.isNotBlank() },
                    ep.matchedTitle?.takeIf { it.isNotBlank() && !it.equals(q, ignoreCase = true) },
                ).joinToString(" · ")
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = timeline.items.size,
                    query = q,
                    message = if (detailSuffix.isNotEmpty()) {
                        "已加载 ${timeline.items.size} 条弹幕（$detailSuffix）"
                    } else {
                        "已加载 ${timeline.items.size} 条弹幕"
                    },
                    matchedTitle = ep.matchedTitle,
                    matchedEpisodeTitle = ep.matchedEpisodeTitle,
                    sourceLabel = ep.sourceLabel,
                )
            } else {
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = 0,
                    query = q,
                    message = ep.statusMessage ?: "未命中「$q」第 $episode 集弹幕",
                )
            }
        }
    }

    /** 设置弹幕时间轴偏移（ms）：正值表示弹幕延后，负值表示弹幕提前；暂停态也可即时重绘预览。 */
    fun setDanmakuOffsetMs(offsetMs: Long) {
        val clamped = clampDanmakuOffsetMs(offsetMs)
        if (clamped == danmakuOffsetMsState) return
        danmakuOffsetMsState = clamped
        danmakuContext.requestResync()
        renderDanmaku()
    }

    fun adjustDanmakuOffsetMs(deltaMs: Long) {
        setDanmakuOffsetMs(danmakuOffsetMsState + deltaMs)
    }

    /** 手动搜片：查询候选作品及各集列表供用户自由选择。 */
    fun searchDanmakuCandidates(
        keyword: String,
        sourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
        customBaseUrl: String = "",
        episodeHint: Int = 1,
    ) {
        val q = keyword.trim()
        danmakuSearchJob?.cancel()
        danmakuSearchQuery = q
        if (q.isEmpty()) {
            danmakuSearchLoading = false
            danmakuCandidates = emptyList()
            danmakuSearchError = "请输入片名关键词"
            return
        }
        danmakuSearchLoading = true
        danmakuSearchError = null
        danmakuSearchJob = scope.launch {
            val list = withContext(Dispatchers.Default) {
                runCatching {
                    danmakuRepo.searchCandidates(
                        keyword = q,
                        sourceSetting = sourceSetting,
                        customBaseUrl = customBaseUrl,
                        episodeHint = episodeHint,
                    )
                }.getOrElse {
                    android.util.Log.w("CineArkPlayer", "Manual danmaku search failed for $q", it)
                    emptyList()
                }
            }
            danmakuCandidates = list
            danmakuSearchLoading = false
            val enabledSources = AppSettingsStore.parseDanmakuSources(sourceSetting)
            val useDandan = enabledSources.isEmpty() || enabledSources.any { it == "弹弹play" }
            val useCustom = enabledSources.any { it == "自定义" } &&
                customBaseUrl.trim().startsWith("http", ignoreCase = true)
            danmakuSearchError = when {
                list.isNotEmpty() -> null
                useDandan && !useCustom && !danmakuRepo.hasDandanCredentials() ->
                    "弹弹play 官方源需在设置中填写 AppId/Secret，或启用自定义弹幕源"
                else -> "未找到与「$q」相关的弹幕作品"
            }
        }
    }

    /** 加载用户手动选定的候选作品与集数弹幕，并归零时间偏移。 */
    fun selectDanmakuCandidateEpisode(
        candidate: app.cineark.tv.feature.danmaku.DanmakuCandidateAnime,
        episode: app.cineark.tv.feature.danmaku.DanmakuCandidateEpisode,
        durationMs: Long,
    ) {
        initialDanmakuLoad = null
        danmakuJob?.cancel()
        danmakuContext.clear()
        drawOps = emptyList()
        danmakuOffsetMsState = 0L
        danmakuEnabledState = true
        danmakuState = DanmakuLoadState(
            loading = true,
            query = candidate.animeTitle,
            message = "加载「${candidate.animeTitle} · ${episode.episodeTitle}」…",
        )
        val gen = episodeGeneration
        danmakuJob = scope.launch {
            val timeline = withContext(Dispatchers.Default) {
                val loaded = try {
                    danmakuRepo.fetchCandidateEpisode(
                        candidate = candidate,
                        episode = episode,
                        durationMs = durationMs,
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    android.util.Log.w("CineArkPlayer", "Manual danmaku fetch failed", t)
                    app.cineark.tv.feature.danmaku.DanmakuEpisode(candidate.animeId, episode.episodeNumber ?: 1, emptyList())
                }
                DanmakuTimeline(loaded.items)
            }
            if (gen != episodeGeneration) return@launch
            replaceDanmaku(timeline)
            if (timeline.items.isNotEmpty()) {
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = timeline.items.size,
                    query = candidate.animeTitle,
                    message = "已加载 ${timeline.items.size} 条弹幕（${candidate.sourceLabel} · ${candidate.animeTitle}）",
                    matchedTitle = candidate.animeTitle,
                    matchedEpisodeTitle = episode.episodeTitle,
                    sourceLabel = candidate.sourceLabel,
                )
            } else {
                danmakuState = DanmakuLoadState(
                    loading = false,
                    count = 0,
                    query = candidate.animeTitle,
                    message = "「${candidate.animeTitle} · ${episode.episodeTitle}」暂无弹幕",
                    matchedTitle = candidate.animeTitle,
                    matchedEpisodeTitle = episode.episodeTitle,
                    sourceLabel = candidate.sourceLabel,
                )
            }
        }
    }

    internal fun configureInitialDanmaku(enabled: Boolean, load: () -> Unit) {
        initialDanmakuLoad = load
        setDanmakuEnabled(enabled)
    }

    fun setDanmakuEnabled(enabled: Boolean) {
        danmakuEnabledState = enabled
        if (!enabled) drawOps = emptyList()
        else {
            val load = initialDanmakuLoad
            initialDanmakuLoad = null
            load?.invoke()
            renderDanmaku()
            if (player != null) startTicker()
        }
    }

    /** 弹幕当前开关状态（OSD 弹幕面板 Switch 用）。 */
    fun isDanmakuEnabled(): Boolean = danmakuEnabledState

    fun release() {
        episodeGeneration += 1L
        lastFailureInfo = null
        sameSourceRetryCount = 0
        pendingPrefetchedHead = null
        introJob?.cancel()
        introJob = null
        initialDanmakuLoad = null
        danmakuSearchJob?.cancel()
        danmakuJob?.cancel()
        scope.cancel()
        drawOps = emptyList()
        introSegments = emptyList()
        activeIntroSegment = null
        pendingRestoreSubtitleTrackIndex = null
        pendingRestoreSubtitlesDisabled = false
        pendingRestoreAudioTrackIndex = null
        pendingSubtitlePolicy = null
        pendingPreferredAudio = null
        cancelPendingProgressReports()
        handler.removeCallbacksAndMessages(null)
        flushStoppedReport(completed = playbackEnded)
        onProgressReport = null
        onPlaybackEnded = null
        onVideoFrameRateDetected = null
        onPreloadCheckTick = null
        preloadedNextItemId = null
        preloadedNextSource = null
        isNextEpisodePreloaded = false
        isWaitingForDisplaySync = false
        resumeAfterDisplaySync = false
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
        danmakuContext.clear()
        handler.removeCallbacksAndMessages(null)
    }
}

internal fun resolveSubtitleMimeType(codec: String): String = when (codec.lowercase()) {
    "vtt", "webvtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "ttml", "dfxp" -> MimeTypes.APPLICATION_TTML
    "pgs", "pgssub", "hdmv_pgs_subtitle", "sup" -> MimeTypes.APPLICATION_PGS
    "vobsub", "dvdsub", "dvd_subtitle", "sub" -> MimeTypes.APPLICATION_VOBSUB
    "tx3g", "mov_text" -> MimeTypes.APPLICATION_TX3G
    else -> MimeTypes.APPLICATION_SUBRIP
}

/** 识别服务端外挂轨道中的 XML 弹幕文件，避免混入字幕轨。 */
internal fun audioCodecLikelyPassthrough(codec: String?): Boolean {
    val c = codec?.trim()?.lowercase() ?: return false
    return c.contains("ac3") || c.contains("eac3") || c.contains("e-ac3") ||
        c.contains("dd+") || c.contains("dts") || c.contains("truehd") ||
        c.contains("mlp") || c.contains("atmos") || c.contains("dolby")
}

internal fun isExternalDanmakuTrack(sub: ExternalSubtitle): Boolean {
    val cleanUrl = sub.url.substringBefore('?')
    return sub.codec.equals("xml", ignoreCase = true) ||
        cleanUrl.endsWith(".xml", ignoreCase = true) ||
        sub.title.contains("弹幕") ||
        sub.title.contains("danmaku", ignoreCase = true)
}
