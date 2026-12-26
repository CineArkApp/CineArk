package app.cineark.tv.feature.player

import app.cineark.tv.core.player.db.PlaybackPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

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

