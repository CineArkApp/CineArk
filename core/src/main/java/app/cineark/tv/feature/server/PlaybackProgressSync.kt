package app.cineark.tv.feature.server

import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.player.db.PlaybackSyncDao
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
/** 应用级队列。磁盘与网络分开排队，慢请求不会阻塞下一次本地保存。 */
class PlaybackProgressSync(
    private val repo: ServerRepository,
    private val store: () -> PlaybackSyncDao,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val disk = Mutex()
    private val network = Array(32) { Mutex() }
    private val active = ConcurrentHashMap<Pair<String, String>, String>()
    private val recovering = Mutex()

    private fun lane(account: String) = network[account.hashCode() and (network.size - 1)]

    private suspend fun <T> local(block: suspend () -> T): T =
        disk.withLock { withContext(Dispatchers.IO) { block() } }

    private fun submit(account: String, run: suspend (MediaServer) -> Unit): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            lane(account).withLock {
                try {
                    withContext(Dispatchers.IO) { repo.account(account)?.let { run(it) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 未确认的快照留在 Room，下一次联网或冷启动继续。
                    scheduleRetry()
                }
            }
        }

    fun start(account: String, item: String, source: String, session: String, resumeMs: Long): Job {
        active[account to item] = session
        return submit(account) { repo.reportPlaybackStart(it, item, source, resumeMs * 10_000L, session) }
    }

    fun report(
        account: String, item: String, source: String, session: String, positionMs: Long, durationMs: Long,
        paused: Boolean, stopped: Boolean, completed: Boolean, persist: Boolean = true, onSynced: () -> Unit = {},
    ): Job? {
        val key = account to item
        if (active[key] != session) return null
        if (stopped) active.remove(key, session)
        if (!persist) {
            if (!stopped) return null
            return submit(account) { repo.reportPlaybackStopped(it, item, source, positionMs * 10_000L, session) }
        }
        val snapshot = PlaybackPosition(
            item, account, if (completed) 0L else positionMs.coerceAtLeast(0), durationMs.coerceAtLeast(0),
            watched = completed, pendingId = UUID.randomUUID().toString(), playSession = session, sourceId = source,
        )
        // 先取得写入顺序，再切到 IO。快照和补报标识是同一行、同一次提交。
        val saved = scope.async(start = CoroutineStart.UNDISPATCHED) {
            local {
                if (repo.account(account) == null) return@local false
                store().upsert(snapshot)
                true
            }
        }
        return submit(account) { server ->
            if (!saved.await()) return@submit
            if (!stopped) {
                if (active[key] == session && isCurrent(snapshot)) {
                    repo.reportPlaybackProgress(server, item, source, positionMs * 10_000L, paused, session)
                }
                // 活跃心跳只保存检查点，进程意外退出后仍能用 Stopped 收尾。
            } else if (sendStopped(server, snapshot)) {
                if (ack(snapshot)) onSynced()
            } else scheduleRetry()
        }
    }

    private suspend fun isCurrent(row: PlaybackPosition) =
        store().get(row.serverId, row.itemId)?.pendingId == row.pendingId

    private suspend fun ack(row: PlaybackPosition) =
        store().acknowledge(row.serverId, row.itemId, requireNotNull(row.pendingId)) == 1

    private suspend fun sendStopped(server: MediaServer, row: PlaybackPosition): Boolean {
        val ticks = (if (row.watched) row.durationMs else row.positionMs) * 10_000L
        val stopped = repo.reportPlaybackStopped(server, row.itemId, row.sourceId, ticks, row.playSession)
        if (!stopped || !row.watched) return stopped
        // 仅更新本次快照，旧请求完成时可能已有新会话或账户已被删除。
        if (store().confirmStopped(row.serverId, row.itemId, requireNotNull(row.pendingId)) == 0) return true
        return repo.setPlayed(server, row.itemId, true)
    }

    suspend fun <T> edit(account: String, block: suspend () -> T): T =
        lane(account).withLock { block() }

    suspend fun writeIfPresent(account: String, write: suspend () -> Unit) = local {
        if (repo.account(account) != null) write()
    }

    suspend fun clearAccount(account: String) {
        active.keys.filter { it.first == account }.forEach { active.remove(it) }
        local {
            store().clearAccount(account)
            store().clearMarks(account)
            store().clearSeriesPrefs(account)
        }
    }

    private var retryJob: Job? = null

    @Synchronized
    fun scheduleRetry(immediate: Boolean = false) {
        if (immediate) {
            retryJob?.cancel()
        } else if (retryJob?.isActive == true) {
            return
        }
        val delays = if (immediate) listOf(0L, 5_000L, 30_000L, 120_000L) else listOf(5_000L, 30_000L, 120_000L)
        retryJob = scope.launch {
            for (wait in delays) {
                if (wait > 0L) delay(wait)
                if (replayPending()) break
            }
        }
    }

    /** 冷启动和恢复联网时调用。只使用当前凭据，不在进度表保存 URL 或令牌。 */
    suspend fun replayPending(): Boolean {
        if (!recovering.tryLock()) return false
        try {
            for (row in store().pending()) {
                val key = row.serverId to row.itemId
                if (active.containsKey(key)) continue
                lane(row.serverId).withLock {
                    val server = repo.account(row.serverId) ?: return@withLock
                    if (active.containsKey(key) || !isCurrent(row)) return@withLock
                    if (row.playedChangePending) {
                        if (repo.setPlayed(server, row.itemId, row.watched)) ack(row)
                        return@withLock
                    }
                    val remote = repo.freshPlaybackState(server, row.itemId) ?: return@withLock
                    if (active.containsKey(key) || !isCurrent(row)) return@withLock
                    if (!row.hasPriorityOver(remote.lastPlayedMs)) {
                        store().discard(row.serverId, row.itemId, requireNotNull(row.pendingId))
                    } else if (sendStopped(server, row)) ack(row)
                }
            }
            return store().pending().none { !active.containsKey(it.serverId to it.itemId) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        } finally {
            recovering.unlock()
        }
    }
}

/** 若第二步失败，保留明确的“重置为未看”意图。重试绝不再次标记已看。 */
suspend fun resetResume(
    repo: ServerRepository, dao: PlaybackPositionDao, server: MediaServer, item: String, durationMs: Long,
): Boolean = repo.progressSync.edit(server.id) {
    val reset = PlaybackPosition(item, server.id, 0L, durationMs, pendingId = UUID.randomUUID().toString(), playedChangePending = true)
    withContext(NonCancellable) {
        // 网络写入期间离开详情页不应中断复原。正式存储先登记补偿，再进行远端操作。
        val previous = dao.get(server.id, item)
        if (dao is PlaybackSyncDao) {
            repo.progressSync.writeIfPresent(server.id) { dao.upsert(reset) }
            if (dao.get(server.id, item)?.pendingId != reset.pendingId) return@withContext false
        }
        if (!repo.setPlayed(server, item, true)) {
            if (dao is PlaybackSyncDao) {
                repo.progressSync.writeIfPresent(server.id) {
                    if (dao.get(server.id, item)?.pendingId == reset.pendingId) {
                        if (previous != null) dao.upsert(previous) else dao.delete(server.id, item)
                    }
                }
            }
            return@withContext false
        }
        if (dao !is PlaybackSyncDao) dao.upsert(reset)
        if (repo.setPlayed(server, item, false)) {
            if (dao is PlaybackSyncDao) dao.acknowledge(server.id, item, requireNotNull(reset.pendingId))
            else dao.upsert(reset.copy(pendingId = null, playedChangePending = false))
        } else repo.progressSync.scheduleRetry()
        true
    }
}
