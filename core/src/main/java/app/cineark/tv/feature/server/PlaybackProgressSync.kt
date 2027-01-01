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

    fun isActive(account: String, item: String): Boolean =
        active.containsKey(account to item)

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
        if (store().preparePlayedChange(row.serverId, row.itemId, requireNotNull(row.pendingId), System.currentTimeMillis()) == 0) return true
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
                    val remote = repo.freshPlaybackState(server, row.itemId) ?: return@withLock
                    if (active.containsKey(key) || !isCurrent(row)) return@withLock
                    if (!row.hasPriorityOver(remote.lastPlayedMs)) {
                        store().discard(row.serverId, row.itemId, requireNotNull(row.pendingId))
                    } else if (row.playedChangePending) {
                        if (remote.userDataPlayed == row.watched || repo.setPlayed(server, row.itemId, row.watched)) ack(row)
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
    autoCleanupBeforeMs: Long? = null,
): Boolean = repo.progressSync.edit(server.id) {
    val reset = PlaybackPosition(item, server.id, 0L, durationMs, pendingId = UUID.randomUUID().toString(), playedChangePending = true)
    withContext(NonCancellable) {
        // 网络写入期间离开详情页不应中断复原。正式存储先登记补偿，再进行远端操作。
        val previous = dao.get(server.id, item)
        if (autoCleanupBeforeMs != null && (
                repo.progressSync.isActive(server.id, item) || previous?.watched == true ||
                    previous?.pendingId != null || (previous?.lastPlayed ?: 0L) > autoCleanupBeforeMs
            )
        ) return@withContext false
        if (dao is PlaybackSyncDao) {
            repo.progressSync.writeIfPresent(server.id) {
                // 排队期间可能已经开始重看或写入了新的播放快照。
                if (autoCleanupBeforeMs != null &&
                    (repo.progressSync.isActive(server.id, item) || dao.get(server.id, item) != previous)
                ) return@writeIfPresent
                dao.upsert(reset)
            }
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
        if (dao is PlaybackSyncDao) {
            if (dao.preparePlayedChange(server.id, item, requireNotNull(reset.pendingId), System.currentTimeMillis()) == 0) {
                return@withContext false
            }
        } else dao.upsert(reset)
        if (repo.setPlayed(server, item, false)) {
            if (dao is PlaybackSyncDao) dao.acknowledge(server.id, item, requireNotNull(reset.pendingId))
            else dao.upsert(reset.copy(pendingId = null, playedChangePending = false))
        } else repo.progressSync.scheduleRetry()
        true
    }
}

/**
 * 当剧集较后单集完播或被手动标为已看时，自动清理同一剧集更早集数残留的未播完续播进度
 * （例如此前随手点开过第 1 集后直接跳看到最后一集并看完，避免旧集继续滞留在「继续观看 / 观看记录」）。
 */
suspend fun clearStaleEarlierEpisodeResumes(
    repo: ServerRepository,
    dao: PlaybackPositionDao,
    server: MediaServer,
    completedEpisode: LibraryItem,
    completedAtMs: Long = System.currentTimeMillis(),
    serverCompletedAtMs: Long? = completedEpisode.lastPlayedMs,
): List<String> {
    if (completedEpisode.type != ItemType.EPISODE || completedEpisode.seriesId.isNullOrBlank()) {
        return emptyList()
    }
    // 自动重置会修改远端已看状态，仅处理目标账号返回的续播，不采信首页或详情快照。
    val remoteResumes = try {
        repo.resumeItems(server, 50)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return emptyList()
    }
    val stale = findStaleEarlierEpisodeResumes(completedEpisode, remoteResumes)
    val remoteThresholdMs = serverCompletedAtMs ?: completedAtMs
    val clearedIds = ArrayList<String>(stale.size)
    for (ep in stale) {
        if ((ep.lastPlayedMs ?: 0L) > remoteThresholdMs) continue
        val ok = try {
            resetResume(repo, dao, server, ep.id, (ep.runTicks ?: 0L) / 10_000L, autoCleanupBeforeMs = completedAtMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (ok) clearedIds += ep.id
    }
    return clearedIds
}

/** 单集完播或手动标已看后的剧集级收敛结果。 */
data class SeriesCompletionReconcileResult(
    /** 若触发了整剧/整季自动标已看，则为对应的 seriesId 或 seasonId；否则为 null。 */
    val markedContainerId: String? = null,
    val markedEntireSeries: Boolean = false,
    /** 被清理残留续播进度的更早单集 ID。 */
    val clearedStaleEpisodeIds: List<String> = emptyList(),
)

/**
 * 单集完播或手动标为已看后的剧集级自动收敛：
 * - 若该集是整部剧最后一季的最后一集（且前面存在未看集或残留续播），自动把整部剧标为已看，
 *   防止 Emby/Jellyfin 的 `/Shows/NextUp` 因前面未看集继续把早期集数推回「接下来观看」；
 * - 若该集是非末季的最后一集，仅自动把当前季标为已看（保留下一季进入 Next Up），并清理更早季残留续播；
 * - 若为中间集或无法确认季/集边界，仅清理同一剧集更早集数残留的未播完续播进度。
 * 特别篇（Season 0）及完播后新开启的本地/远端重看均受保护不会被误覆盖。
 */
suspend fun reconcileSeriesAfterEpisodeCompleted(
    repo: ServerRepository,
    dao: PlaybackPositionDao,
    server: MediaServer,
    completedEpisode: LibraryItem,
    completedAtMs: Long = System.currentTimeMillis(),
): SeriesCompletionReconcileResult {
    val seriesId = completedEpisode.seriesId?.takeIf { it.isNotBlank() } ?: return SeriesCompletionReconcileResult()
    if (completedEpisode.type != ItemType.EPISODE || completedEpisode.parentIndexNumber == 0) {
        return SeriesCompletionReconcileResult()
    }
    val remoteResumes = try {
        repo.resumeItems(server, 50)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    val allSeasons = try {
        repo.seasons(server, seriesId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
    val regularSeasons = allSeasons.filterNot { it.isSpecialsSeason() }
    val currentSeason = completedEpisode.seasonId?.takeIf { it.isNotBlank() }?.let { sid ->
        regularSeasons.firstOrNull { it.id == sid }
    } ?: completedEpisode.parentIndexNumber?.let { sn ->
        regularSeasons.firstOrNull { it.indexNumber == sn }
    } ?: regularSeasons.singleOrNull()

    val seasonId = currentSeason?.id
    val regularSeasonEps = if (seasonId != null) {
        try {
            repo.episodes(server, seasonId, seriesId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }.filter { it.type == ItemType.EPISODE && it.parentIndexNumber != 0 }
    } else {
        emptyList()
    }

    val matchedServerEp = regularSeasonEps.firstOrNull { it.id == completedEpisode.id }
    val serverCompletedAtMs = matchedServerEp?.lastPlayedMs
    val effectiveCompletedEpNum = matchedServerEp?.indexNumber ?: completedEpisode.indexNumber

    suspend fun isProtectedRewatch(episodeId: String, remoteLastPlayedMs: Long? = null): Boolean {
        if (episodeId == completedEpisode.id) return false
        if (repo.progressSync.isActive(server.id, episodeId)) return true
        // 远端时间戳仅与同服务器的 completedEpisode 远端时间戳比对，避免客户端与服务器时钟偏差导致误判。
        if (serverCompletedAtMs != null && remoteLastPlayedMs != null && remoteLastPlayedMs > serverCompletedAtMs) {
            return true
        }
        val localRow = try {
            dao.get(server.id, episodeId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return localRow != null && !localRow.watched && localRow.positionMs > 0L && localRow.lastPlayed > completedAtMs
    }

    val sameSeriesResumes = remoteResumes.filter {
        it.type == ItemType.EPISODE && it.seriesId == seriesId && it.id != completedEpisode.id
    }
    val hasProtectedSeriesRewatch = sameSeriesResumes.any { isProtectedRewatch(it.id, it.lastPlayedMs) }

    val maxEpNum = regularSeasonEps.mapNotNull { it.indexNumber }.maxOrNull()
    val isLastEpInSeason = matchedServerEp != null && (
        (maxEpNum != null && effectiveCompletedEpNum == maxEpNum) ||
            (maxEpNum == null && regularSeasonEps.lastOrNull()?.id == completedEpisode.id)
        )
    val maxSeasonNum = regularSeasons.mapNotNull { it.indexNumber }.maxOrNull()
    val isLastRegularSeason = currentSeason != null && (
        regularSeasons.size == 1 ||
            (maxSeasonNum != null && currentSeason.indexNumber == maxSeasonNum) ||
            (maxSeasonNum == null && regularSeasons.lastOrNull()?.id == currentSeason.id)
        )
    val staleCandidates = findStaleEarlierEpisodeResumes(completedEpisode, remoteResumes)

    if (isLastEpInSeason && currentSeason != null && !hasProtectedSeriesRewatch) {
        val hasProtectedSeasonRewatch = regularSeasonEps.any { isProtectedRewatch(it.id, it.lastPlayedMs) }
        if (!hasProtectedSeasonRewatch) {
            val hasUnwatchedInCurrentSeason = regularSeasonEps.any {
                it.id != completedEpisode.id && !it.userDataPlayed
            }
            if (isLastRegularSeason) {
                val hasUnwatchedEarlierSeason = regularSeasons.any {
                    it.id != currentSeason.id && !it.userDataPlayed
                }
                if (hasUnwatchedInCurrentSeason || hasUnwatchedEarlierSeason || staleCandidates.isNotEmpty()) {
                    val marked = try {
                        repo.progressSync.edit(server.id) {
                            val blockedNow = sameSeriesResumes.any { isProtectedRewatch(it.id, it.lastPlayedMs) } ||
                                regularSeasonEps.any { isProtectedRewatch(it.id, it.lastPlayedMs) }
                            if (blockedNow) false else repo.setPlayed(server, seriesId, true)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (marked) {
                        val idsToDelete = buildSet {
                            regularSeasonEps.forEach { if (it.id != completedEpisode.id) add(it.id) }
                            sameSeriesResumes.forEach { add(it.id) }
                        }
                        idsToDelete.forEach { id ->
                            try {
                                dao.delete(server.id, id)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                            }
                        }
                        return SeriesCompletionReconcileResult(
                            markedContainerId = seriesId,
                            markedEntireSeries = true,
                            clearedStaleEpisodeIds = staleCandidates.map { it.id },
                        )
                    }
                } else {
                    return SeriesCompletionReconcileResult()
                }
            } else {
                var markedSeasonId: String? = null
                if (hasUnwatchedInCurrentSeason || !currentSeason.userDataPlayed) {
                    val marked = try {
                        repo.progressSync.edit(server.id) {
                            val blockedNow = regularSeasonEps.any { isProtectedRewatch(it.id, it.lastPlayedMs) }
                            if (blockedNow) false else repo.setPlayed(server, currentSeason.id, true)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (marked) {
                        markedSeasonId = currentSeason.id
                        regularSeasonEps.forEach { ep ->
                            if (ep.id != completedEpisode.id) {
                                try {
                                    dao.delete(server.id, ep.id)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }
                val currentSeasonEpIds = regularSeasonEps.mapTo(HashSet(regularSeasonEps.size)) { it.id }
                val remoteThresholdMs = serverCompletedAtMs ?: completedAtMs
                val remainingStale = staleCandidates.filter { ep ->
                    (markedSeasonId == null || ep.id !in currentSeasonEpIds) &&
                        !isProtectedRewatch(ep.id, ep.lastPlayedMs) &&
                        (ep.lastPlayedMs ?: 0L) <= remoteThresholdMs
                }
                val clearedIds = ArrayList<String>()
                for (ep in remainingStale) {
                    val ok = try {
                        resetResume(repo, dao, server, ep.id, (ep.runTicks ?: 0L) / 10_000L, autoCleanupBeforeMs = completedAtMs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (ok) clearedIds += ep.id
                }
                return SeriesCompletionReconcileResult(
                    markedContainerId = markedSeasonId,
                    markedEntireSeries = false,
                    clearedStaleEpisodeIds = clearedIds,
                )
            }
        }
    }

    val cleared = clearStaleEarlierEpisodeResumes(
        repo = repo,
        dao = dao,
        server = server,
        completedEpisode = completedEpisode,
        completedAtMs = completedAtMs,
        serverCompletedAtMs = serverCompletedAtMs ?: completedEpisode.lastPlayedMs,
    )
    return SeriesCompletionReconcileResult(clearedStaleEpisodeIds = cleared)
}
