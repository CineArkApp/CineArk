package app.cineark.tv.feature.player

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import kotlinx.coroutines.CoroutineScope

/**
 * 播放进度持久化与防抖上报器：集中管理本地 DB 串行落盘、暂停/缓冲抖动过滤、Seek 防抖与心跳上报。
 */
internal class PlayerProgressReporter(
    persistScope: CoroutineScope,
    private val positionDao: PlaybackPositionDao?,
    private val handler: Handler,
    private val playerProvider: () -> ExoPlayer?,
    private val isWaitingForDisplaySyncProvider: () -> Boolean,
) {
    private val progressPersister = SerializedProgressPersister(persistScope) { entity ->
        positionDao?.upsert(entity)
    }
    private val pauseReports = PauseReportFilter()

    var resumeItemId: String? = null
        private set
    private var resumeServerId: String? = null
    private var knownDurationMs = 0L
    var initialResumeMs: Long = 0L
        private set
    var playbackReadySeen = false
        private set
    private var stoppedReported = false
    var lastPosMs = 0L
    private var lastReportAtMs = 0L
    private var lastReportedPlaying: Boolean? = null
    private var lastReportedPlayWhenReady: Boolean? = null
    private var seekReportPending = false
    private var bufferStallReportPending = false
    private var onProgressReport: ((positionMs: Long, durationMs: Long, isPaused: Boolean, stopped: Boolean, completed: Boolean) -> Unit)? = null

    fun setProgressReporter(
        cb: (positionMs: Long, durationMs: Long, isPaused: Boolean, stopped: Boolean, completed: Boolean) -> Unit,
    ) { onProgressReport = cb }

    fun clearCallbacks() { onProgressReport = null }

    fun effectiveDurationMs(): Long = playerProvider()?.duration?.takeIf { it > 0L } ?: knownDurationMs.coerceAtLeast(0L)

    fun resetSession() = progressPersister.resetSession()

    fun setResumeIdentity(itemId: String, serverId: String, knownDurationMs: Long = 0L) {
        if (resumeItemId != itemId || resumeServerId != serverId) progressPersister.resetSession()
        resumeItemId = itemId
        resumeServerId = serverId
        this.knownDurationMs = knownDurationMs.coerceAtLeast(0L)
    }

    fun resetForPrepare(resumeFromMs: Long) {
        cancelPendingReports()
        pauseReports.reset()
        lastPosMs = resumeFromMs.coerceAtLeast(0L)
        initialResumeMs = resumeFromMs.coerceAtLeast(0L)
        playbackReadySeen = false
        stoppedReported = false
        lastReportAtMs = SystemClock.elapsedRealtime()
        lastReportedPlaying = null
        lastReportedPlayWhenReady = null
    }

    fun resetForNextEpisode(itemId: String, serverId: String, knownDurationMs: Long, resumeFromMs: Long) {
        cancelPendingReports()
        pauseReports.reset()
        playbackReadySeen = false
        stoppedReported = false
        onProgressReport = null
        setResumeIdentity(itemId, serverId, knownDurationMs)
        val startMs = resumeFromMs.coerceAtLeast(0L)
        lastPosMs = startMs
        initialResumeMs = startMs
        lastReportAtMs = SystemClock.elapsedRealtime()
        lastReportedPlaying = null
        lastReportedPlayWhenReady = null
    }

    fun markPlaybackReady() {
        playbackReadySeen = true
    }

    fun saveProgress(overridePosMs: Long? = null, overrideDurMs: Long? = null, forceWatched: Boolean = false) {
        if (positionDao == null) return
        val id = resumeItemId ?: return
        val pos = (overridePosMs ?: playerProvider()?.currentPosition ?: lastPosMs).coerceAtLeast(0L)
        val dur = (overrideDurMs?.takeIf { it > 0L } ?: effectiveDurationMs()).coerceAtLeast(0L)
        val watched = forceWatched || (dur > 0L && pos >= dur * 0.90)
        if (!watched && pos <= 0L) return
        val entity = PlaybackPosition(id, resumeServerId ?: "", if (watched) 0L else pos, dur, watched = watched)
        progressPersister.enqueue(entity, lockTerminalWatched = forceWatched)
    }

    fun flushPausedProgress() {
        cancelPendingReports()
        if (stoppedReported || !playbackReadySeen) return
        val p = playerProvider()
        val pos = p?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
        val dur = effectiveDurationMs()
        lastPosMs = pos
        saveProgress(overridePosMs = pos, overrideDurMs = dur)
        lastReportAtMs = SystemClock.elapsedRealtime()
        lastReportedPlaying = false
        lastReportedPlayWhenReady = p?.playWhenReady ?: false
        reportProgress(pos, dur, true)
    }

    fun flushStoppedReport(completed: Boolean) {
        cancelPendingReports()
        if (stoppedReported) return
        stoppedReported = true
        val dur = effectiveDurationMs()
        val rawPos = playerProvider()?.currentPosition?.coerceAtLeast(0L) ?: lastPosMs
        val finalPos = when {
            completed -> if (dur > 0L) maxOf(rawPos, dur) else maxOf(rawPos, lastPosMs)
            !playbackReadySeen -> initialResumeMs
            else -> rawPos
        }
        val isCompleted = completed || (playbackReadySeen && dur > 0L && finalPos >= dur * 0.90)
        if (playbackReadySeen || isCompleted) saveProgress(finalPos, dur, forceWatched = isCompleted)
        onProgressReport?.invoke(finalPos, dur, true, true, isCompleted)
    }

    fun cancelPendingReports() {
        handler.removeCallbacks(bufferStallReportRunnable)
        handler.removeCallbacks(seekReportRunnable)
        bufferStallReportPending = false
        seekReportPending = false
    }

    fun onIsPlayingChanged(exoPlayer: ExoPlayer, playing: Boolean) {
        if (isWaitingForDisplaySyncProvider() || !playbackReadySeen || stoppedReported || exoPlayer.playbackState == Player.STATE_ENDED) return
        when (classifyIsPlayingChange(playing, exoPlayer.playWhenReady, lastReportedPlaying, lastReportedPlayWhenReady)) {
            PlaybackStateReportAction.REPORT_IMMEDIATELY -> reportPlaybackStateNow(exoPlayer, playing)
            PlaybackStateReportAction.DEBOUNCE_BUFFER_STALL -> scheduleBufferStallReport()
            PlaybackStateReportAction.IGNORE_AND_CANCEL_BUFFER_DEBOUNCE -> {
                handler.removeCallbacks(bufferStallReportRunnable)
                bufferStallReportPending = false
            }
        }
    }

    fun onPositionDiscontinuity(newPositionMs: Long, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK && playbackReadySeen && !stoppedReported) {
            lastPosMs = newPositionMs.coerceAtLeast(0L)
            scheduleSeekReport()
        }
    }

    fun onPlayWhenReadyChanged(exoPlayer: ExoPlayer, playWhenReady: Boolean) {
        if (isWaitingForDisplaySyncProvider() || playWhenReady || !playbackReadySeen || stoppedReported || exoPlayer.playbackState == Player.STATE_ENDED) return
        if (classifyIsPlayingChange(false, false, lastReportedPlaying, lastReportedPlayWhenReady) == PlaybackStateReportAction.REPORT_IMMEDIATELY) {
            reportPlaybackStateNow(exoPlayer, playing = false)
        }
    }

    fun onTickProgress(p: ExoPlayer, nowMs: Long, playing: Boolean, posMs: Long) {
        if (playbackReadySeen && !stoppedReported &&
            shouldSendPeriodicProgressReport(nowMs, lastReportAtMs, posMs, seekReportPending || bufferStallReportPending, playing = playing)
        ) {
            lastReportAtMs = nowMs
            lastReportedPlaying = playing
            lastReportedPlayWhenReady = p.playWhenReady
            val dur = effectiveDurationMs()
            saveProgress(overridePosMs = posMs, overrideDurMs = dur)
            reportProgress(posMs, dur, !playing)
        } else if (playbackReadySeen && lastReportedPlaying == null && posMs > 0L) {
            lastReportedPlaying = playing
            lastReportedPlayWhenReady = p.playWhenReady
        }
    }

    private fun reportProgress(pos: Long, dur: Long, paused: Boolean) {
        if (pauseReports.accept(pos, paused)) onProgressReport?.invoke(pos, dur, paused, false, false)
    }

    private fun reportPlaybackStateNow(p: Player, playing: Boolean) {
        cancelPendingReports()
        lastReportedPlaying = playing
        lastReportedPlayWhenReady = p.playWhenReady
        lastReportAtMs = SystemClock.elapsedRealtime()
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

    private val bufferStallReportRunnable = Runnable {
        bufferStallReportPending = false
        val p = playerProvider() ?: return@Runnable
        if (!playbackReadySeen || stoppedReported) return@Runnable
        if (p.isPlaying || p.playbackState == Player.STATE_ENDED || lastReportedPlaying == false) return@Runnable
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = effectiveDurationMs()
        lastPosMs = pos
        lastReportedPlaying = false
        lastReportedPlayWhenReady = p.playWhenReady
        lastReportAtMs = SystemClock.elapsedRealtime()
        saveProgress(overridePosMs = pos, overrideDurMs = dur)
        reportProgress(pos, dur, true)
    }

    private val seekReportRunnable = Runnable {
        seekReportPending = false
        val p = playerProvider() ?: return@Runnable
        if (!playbackReadySeen || stoppedReported) return@Runnable
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = effectiveDurationMs()
        lastPosMs = pos
        lastReportAtMs = SystemClock.elapsedRealtime()
        val reportedPaused = if (bufferStallReportPending) !(lastReportedPlaying ?: false) else !p.isPlaying
        saveProgress(overridePosMs = pos, overrideDurMs = dur)
        reportProgress(pos, dur, reportedPaused)
    }
}
