package app.cineark.tv.feature.server

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackSyncDao
import app.cineark.tv.core.player.db.ServerLastPlayedSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class PlaybackProgressSyncTest {

    private class InMemoryServerDao(private val account: ServerAccount) : ServerAccountDao {
        override suspend fun all(): List<ServerAccount> = listOf(account)
        override suspend fun byServerId(serverId: String): ServerAccount? =
            if (account.serverId == serverId) account else null
        override suspend fun active(): ServerAccount = account
        override suspend fun upsert(account: ServerAccount): Long = 1L
        override suspend fun delete(id: Long) = Unit
        override suspend fun deleteByServerId(serverId: String) = Unit
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun touch(id: Long, ts: Long) = Unit
    }

    private class InMemoryPlaybackSyncDao : PlaybackSyncDao {
        private val rows = ConcurrentHashMap<Pair<String, String>, PlaybackPosition>()

        override suspend fun get(serverId: String, itemId: String): PlaybackPosition? = rows[serverId to itemId]
        override suspend fun getByIds(serverId: String, itemIds: List<String>): List<PlaybackPosition> =
            itemIds.mapNotNull { rows[serverId to it] }
        override suspend fun latestPlayedByServer(): List<ServerLastPlayedSummary> =
            rows.values.groupBy { it.serverId }
                .mapNotNull { (sid, list) -> list.maxOfOrNull { it.lastPlayed }?.let { ServerLastPlayedSummary(sid, it) } }
        override suspend fun upsert(pos: PlaybackPosition) { rows[pos.serverId to pos.itemId] = pos }
        override suspend fun markWatched(serverId: String, itemId: String) {
            rows.computeIfPresent(serverId to itemId) { _, prev -> prev.copy(watched = true) }
        }
        override suspend fun delete(serverId: String, itemId: String) { rows.remove(serverId to itemId) }
        override suspend fun prune(cutoff: Long) = Unit
        override suspend fun pending(): List<PlaybackPosition> =
            rows.values.filter { it.pendingId != null }.sortedBy { it.lastPlayed }
        override suspend fun confirmStopped(account: String, item: String, revision: String): Int {
            var updated = 0
            rows.computeIfPresent(account to item) { _, prev ->
                if (prev.pendingId == revision) {
                    updated = 1
                    prev.copy(playedChangePending = true, playSession = null, sourceId = null)
                } else prev
            }
            return updated
        }
        override suspend fun acknowledge(account: String, item: String, revision: String): Int {
            var updated = 0
            rows.computeIfPresent(account to item) { _, prev ->
                if (prev.pendingId == revision) {
                    updated = 1
                    prev.copy(pendingId = null, playSession = null, sourceId = null, playedChangePending = false)
                } else prev
            }
            return updated
        }
        override suspend fun discard(account: String, item: String, revision: String): Int {
            val prev = rows[account to item]
            return if (prev?.pendingId == revision) {
                rows.remove(account to item)
                1
            } else 0
        }
        override suspend fun clearAccount(account: String) { rows.keys.removeIf { it.first == account } }
        override suspend fun clearMarks(account: String) = Unit
        override suspend fun clearSeriesPrefs(account: String) = Unit
    }

    @Test
    fun scheduleRetryImmediateCancelsSleepingBackoffAndReplaysImmediately() = runBlocking {
        val account = ServerAccount(
            serverId = "s1",
            userId = "u1",
            name = "Primary",
            baseUrl = "https://s1.test",
            accessToken = "tok-1",
            type = ServerType.JELLYFIN,
        )
        val syncDao = InMemoryPlaybackSyncDao()
        val stoppedCalls = AtomicInteger(0)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val body = when {
                    path.endsWith("/Sessions/Playing/Stopped") -> {
                        stoppedCalls.incrementAndGet()
                        "{}"
                    }
                    path.endsWith("/Items/ep-1") ->
                        """{"Id":"ep-1","Type":"Episode","UserData":{"LastPlayedDate":"2020-01-01T00:00:00Z"}}"""
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = ServerRepository(
            dao = InMemoryServerDao(account),
            http = http,
            syncStore = { syncDao },
        )
        val sync = PlaybackProgressSync(repo = repo, store = { syncDao })
        syncDao.upsert(
            PlaybackPosition(
                itemId = "ep-1",
                serverId = "s1",
                positionMs = 42_000L,
                durationMs = 120_000L,
                lastPlayed = System.currentTimeMillis(),
                watched = false,
                pendingId = "rev-1",
                playSession = "sess-1",
                sourceId = "src-1",
            ),
        )

        // 先启动非立即退避重试（首个等待 5s），确认不会立刻发送请求
        sync.scheduleRetry(immediate = false)
        delay(80)
        assertEquals("非立即退避重试应仍在 5s 等待期", 0, stoppedCalls.get())

        // 恢复联网触发 immediate=true：取消睡眠任务并在远低于 5s 的时间内立刻重放并 ack
        val startNs = System.nanoTime()
        sync.scheduleRetry(immediate = true)
        withTimeout(2_000L) {
            while (syncDao.pending().isNotEmpty()) delay(10)
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertEquals(1, stoppedCalls.get())
        assertTrue("immediate 重试应在远低于 5s 内完成（实际 ${elapsedMs}ms）", elapsedMs < 2_000L)
    }
}
