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
import org.junit.Assert.assertFalse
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
        override suspend fun preparePlayedChange(account: String, item: String, revision: String, confirmedAt: Long): Int {
            var updated = 0
            rows.computeIfPresent(account to item) { _, prev ->
                if (prev.pendingId == revision) {
                    updated = 1
                    prev.copy(playedChangePending = true, playSession = null, sourceId = null, lastPlayed = confirmedAt)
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

    @Test
    fun playedRetryRespectsNewerRemoteActivityAndStillFinishesInterruptedReset() = runBlocking {
        val account = ServerAccount(
            serverId = "s1", userId = "u1", name = "Primary", baseUrl = "https://s1.test",
            accessToken = "tok-1", type = ServerType.JELLYFIN,
        )
        val dao = InMemoryPlaybackSyncDao()
        val writes = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val id = req.url.pathSegments.last()
            if (req.method != "GET") writes += "${req.method} $id"
            val time = if (id == "reset") "00:00:01" else "00:00:02"
            val body = """{"Id":"$id","Type":"Movie","UserData":{"Played":${id != "rewatch"},"LastPlayedDate":"1970-01-01T${time}Z"}}"""
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val repo = ServerRepository(InMemoryServerDao(account), http, syncStore = { dao })
        for (id in listOf("reset", "finished", "rewatch")) {
            dao.upsert(PlaybackPosition(id, "s1", 0, 120_000, lastPlayed = 500, watched = id == "rewatch", pendingId = id))
            dao.preparePlayedChange("s1", id, id, confirmedAt = 1_000)
        }
        assertTrue(repo.progressSync.replayPending())
        assertEquals(listOf("DELETE reset"), writes)
        assertTrue(dao.pending().isEmpty())
        assertEquals(null, dao.get("s1", "finished"))
        assertEquals(null, dao.get("s1", "rewatch"))
    }

    @Test
    fun filterAndSortResumeItemsCollapsesSameSeriesAndPreservesSpecials() {
        val s1e1 = LibraryItem(
            id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "show-1",
            parentIndexNumber = 1, indexNumber = 1, playbackPositionTicks = 200L, runTicks = 1000L, lastPlayedMs = 1_000L,
        )
        val s1e10 = LibraryItem(
            id = "ep-10", name = "第10集", type = ItemType.EPISODE, seriesId = "show-1",
            parentIndexNumber = 1, indexNumber = 10, playbackPositionTicks = 300L, runTicks = 1000L, lastPlayedMs = 5_000L,
        )
        val special = LibraryItem(
            id = "sp-1", name = "OVA", type = ItemType.EPISODE, seriesId = "show-1",
            parentIndexNumber = 0, indexNumber = 1, playbackPositionTicks = 150L, runTicks = 1000L, lastPlayedMs = 2_000L,
        )
        val otherShow = LibraryItem(
            id = "other-1", name = "别剧第1集", type = ItemType.EPISODE, seriesId = "show-2",
            parentIndexNumber = 1, indexNumber = 1, playbackPositionTicks = 100L, runTicks = 1000L, lastPlayedMs = 3_000L,
        )
        val zeroProgressNextUp = LibraryItem(
            id = "zero-ep", name = "0进度下一集", type = ItemType.EPISODE, seriesId = "show-3",
            parentIndexNumber = 1, indexNumber = 2, playbackPositionTicks = 0L, runTicks = 1000L, lastPlayedMs = 9_000L,
        )
        val filtered = filterAndSortResumeItems(listOf(s1e1, special, otherShow, s1e10, zeroProgressNextUp))
        assertEquals(listOf("ep-10", "other-1", "sp-1"), filtered.map { it.id })

        // 时间戳相同时优先较后季/集
        val tieFiltered = filterAndSortResumeItems(
            listOf(s1e1.copy(lastPlayedMs = null), s1e10.copy(lastPlayedMs = null)),
        )
        assertEquals(listOf("ep-10"), tieFiltered.map { it.id })
    }

    @Test
    fun clearStaleEarlierEpisodeResumesResetsEarlierEpisodesAndProtectsSpecialsAndRewatches() = runBlocking {
        val account = ServerAccount(
            serverId = "s1",
            userId = "u1",
            name = "Primary",
            baseUrl = "https://s1.test",
            accessToken = "tok-1",
            type = ServerType.JELLYFIN,
        )
        val syncDao = InMemoryPlaybackSyncDao()
        val playedRequests = mutableListOf<String>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val body = when {
                    path.endsWith("/Items/Resume") -> """{"Items":[
                        {"Id":"s1-e1","Name":"第1集","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":1,"IndexNumber":1,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":2000000}},
                        {"Id":"s2-e1","Name":"第1集","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":2,"IndexNumber":1,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":3000000}},
                        {"Id":"s2-e2","Name":"重看集","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":2,"IndexNumber":2,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":4000000}},
                        {"Id":"s2-e3","Name":"已看","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":2,"IndexNumber":3,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":4000000}},
                        {"Id":"s2-e4","Name":"待同步","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":2,"IndexNumber":4,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":4000000}},
                        {"Id":"s0-e1","Name":"特别篇","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":0,"IndexNumber":1,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":1000000}},
                        {"Id":"other-e1","Name":"他剧第1集","Type":"Episode","SeriesId":"show-2","ParentIndexNumber":1,"IndexNumber":1,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":1000000}}
                    ]}"""
                    path.contains("/PlayedItems/") -> {
                        playedRequests += "${req.method}:$path"
                        "{}"
                    }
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
        val server = repo.account("s1")!!
        val completedAt = 10_000L
        syncDao.upsert(PlaybackPosition("s2-e3", "s1", 0L, 1_000L, lastPlayed = 100L, watched = true))
        syncDao.upsert(PlaybackPosition("s2-e4", "s1", 200L, 1_000L, lastPlayed = 100L, pendingId = "pending"))
        // s2-e2 模拟在完播之后刚重开本地续播，不应被清理
        syncDao.upsert(
            PlaybackPosition(
                itemId = "s2-e2",
                serverId = "s1",
                positionMs = 400L,
                durationMs = 1_000L,
                lastPlayed = completedAt + 5_000L,
                watched = false,
            ),
        )
        val finalEpisode = LibraryItem(
            id = "s2-e12",
            name = "大结局",
            type = ItemType.EPISODE,
            seriesId = "show-1",
            parentIndexNumber = 2,
            indexNumber = 12,
            userDataPlayed = true,
        )

        val cleared = clearStaleEarlierEpisodeResumes(
            repo = repo,
            dao = syncDao,
            server = server,
            completedEpisode = finalEpisode,
            completedAtMs = completedAt,
        )

        assertEquals(listOf("s1-e1", "s2-e1"), cleared)
        assertEquals(
            listOf(
                "POST:/Users/u1/PlayedItems/s1-e1",
                "DELETE:/Users/u1/PlayedItems/s1-e1",
                "POST:/Users/u1/PlayedItems/s2-e1",
                "DELETE:/Users/u1/PlayedItems/s2-e1",
            ),
            playedRequests,
        )
        assertEquals(0L, syncDao.get("s1", "s1-e1")?.positionMs)
        assertEquals(0L, syncDao.get("s1", "s2-e1")?.positionMs)
        assertEquals(400L, syncDao.get("s1", "s2-e2")?.positionMs)
        assertEquals(true, syncDao.get("s1", "s2-e3")?.watched)
        assertEquals("pending", syncDao.get("s1", "s2-e4")?.pendingId)
    }

    @Test
    fun reconcileSeriesAfterEpisodeCompletedMarksWholeSeriesOnFinalFinaleAndOnlySeasonOnMidSeasonFinale() = runBlocking {
        val account = ServerAccount(
            serverId = "s1",
            userId = "u1",
            name = "Primary",
            baseUrl = "https://s1.test",
            accessToken = "tok-1",
            type = ServerType.EMBY,
        )
        val syncDao = InMemoryPlaybackSyncDao()
        val playedRequests = mutableListOf<String>()
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val seasonId = req.url.queryParameter("SeasonId")
                val body = when {
                    path.endsWith("/Items/Resume") -> """{"Items":[
                        {"Id":"s1-e1","Name":"第1集","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":1,"IndexNumber":1,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":2000000,"LastPlayedDate":"2026-12-31T10:00:00.000Z"}}
                    ]}"""
                    path.endsWith("/Shows/show-1/Seasons") -> """{"Items":[
                        {"Id":"sea-0","Name":"特别篇","Type":"Season","IndexNumber":0,"UserData":{"Played":false}},
                        {"Id":"sea-1","Name":"第 1 季","Type":"Season","IndexNumber":1,"UserData":{"Played":false}},
                        {"Id":"sea-2","Name":"第 2 季","Type":"Season","IndexNumber":2,"UserData":{"Played":false}}
                    ]}"""
                    path.endsWith("/Shows/show-1/Episodes") && seasonId == "sea-1" -> """{"Items":[
                        {"Id":"s1-e1","Name":"第1集","Type":"Episode","SeriesId":"show-1","SeasonId":"sea-1","ParentIndexNumber":1,"IndexNumber":1,"UserData":{"Played":false,"PlaybackPositionTicks":2000000,"LastPlayedDate":"2026-12-31T10:00:00.000Z"}},
                        {"Id":"s1-e12","Name":"第12集","Type":"Episode","SeriesId":"show-1","SeasonId":"sea-1","ParentIndexNumber":1,"IndexNumber":12,"UserData":{"Played":true,"LastPlayedDate":"2026-12-31T11:00:00.000Z"}}
                    ]}"""
                    path.endsWith("/Shows/show-1/Episodes") && seasonId == "sea-2" -> """{"Items":[
                        {"Id":"s2-e1","Name":"第1集","Type":"Episode","SeriesId":"show-1","SeasonId":"sea-2","ParentIndexNumber":2,"IndexNumber":1,"UserData":{"Played":false}},
                        {"Id":"s2-e12","Name":"大结局","Type":"Episode","SeriesId":"show-1","SeasonId":"sea-2","ParentIndexNumber":2,"IndexNumber":12,"UserData":{"Played":true,"LastPlayedDate":"2026-12-31T12:00:00.000Z"}}
                    ]}"""
                    path.contains("/PlayedItems/") -> {
                        playedRequests += "${req.method}:$path"
                        "{}"
                    }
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
        val server = repo.account("s1")!!

        // 1) 看完非末季（第 1 季）的最后一集：仅标第 1 季已看，保留第 2 季供 Next Up 顺延
        val s1Finale = LibraryItem(
            id = "s1-e12", name = "第12集", type = ItemType.EPISODE,
            seriesId = "show-1", seasonId = "sea-1", parentIndexNumber = 1, indexNumber = 12, userDataPlayed = true,
        )
        val midResult = reconcileSeriesAfterEpisodeCompleted(repo, syncDao, server, s1Finale, completedAtMs = 10_000L)
        assertEquals("sea-1", midResult.markedContainerId)
        assertFalse(midResult.markedEntireSeries)
        assertEquals(listOf("POST:/emby/Users/u1/PlayedItems/sea-1"), playedRequests)

        // 2) 看完末季（第 2 季）的最后一集：自动把整部剧标为已看，彻底阻断 Emby Next Up 推回第 1 集
        playedRequests.clear()
        val seriesFinale = LibraryItem(
            id = "s2-e12", name = "大结局", type = ItemType.EPISODE,
            seriesId = "show-1", seasonId = "sea-2", parentIndexNumber = 2, indexNumber = 12, userDataPlayed = true,
        )
        val finalResult = reconcileSeriesAfterEpisodeCompleted(repo, syncDao, server, seriesFinale, completedAtMs = 20_000L)
        assertEquals("show-1", finalResult.markedContainerId)
        assertTrue(finalResult.markedEntireSeries)
        assertEquals(listOf("POST:/emby/Users/u1/PlayedItems/show-1"), playedRequests)

        // 3) 特别篇（Season 0）绝不触发整剧/整季自动标已看
        playedRequests.clear()
        val special = LibraryItem(
            id = "s0-e1", name = "OVA", type = ItemType.EPISODE,
            seriesId = "show-1", seasonId = "sea-0", parentIndexNumber = 0, indexNumber = 1, userDataPlayed = true,
        )
        val specialResult = reconcileSeriesAfterEpisodeCompleted(repo, syncDao, server, special, completedAtMs = 30_000L)
        assertEquals(null, specialResult.markedContainerId)
        assertTrue(playedRequests.isEmpty())

        // 4) 即使服务器时钟快于本机且入参缺失 indexNumber，看完末集仍准确标全剧已看
        playedRequests.clear()
        val missingIndexFinale = LibraryItem(
            id = "s2-e12", name = "大结局", type = ItemType.EPISODE,
            seriesId = "show-1", seasonId = "sea-2", parentIndexNumber = 2, indexNumber = null, userDataPlayed = true,
        )
        val skewResult = reconcileSeriesAfterEpisodeCompleted(repo, syncDao, server, missingIndexFinale, completedAtMs = 1L)
        assertEquals("show-1", skewResult.markedContainerId)
        assertTrue(skewResult.markedEntireSeries)
        assertEquals(listOf("POST:/emby/Users/u1/PlayedItems/show-1"), playedRequests)
    }

    @Test
    fun clearStaleEarlierEpisodeResumesHonorsServerCompletedAtWhenServerClockIsAhead() = runBlocking {
        val account = ServerAccount(
            serverId = "s1",
            userId = "u1",
            name = "Primary",
            baseUrl = "https://s1.test",
            accessToken = "tok-1",
            type = ServerType.JELLYFIN,
        )
        val syncDao = InMemoryPlaybackSyncDao()
        val playedRequests = mutableListOf<String>()
        // 服务器时钟比客户端快 10 分钟：local completedAt=1_000_000L，serverCompletedAt=1_600_000L
        // 旧集 s1-e1 的远端 LastPlayedDate 为 1_300_000L（1970-01-01T00:21:40Z），早于 serverCompletedAt 但晚于客户端本地时钟
        // 新重看集 s1-e2 的远端 LastPlayedDate 为 1_610_000L（1970-01-01T00:26:50Z），晚于 serverCompletedAt 必须受保护
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val body = when {
                    path.endsWith("/Items/Resume") -> """{"Items":[
                        {"Id":"s1-e1","Name":"旧续播集","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":1,"IndexNumber":1,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":2000000,"LastPlayedDate":"1970-01-01T00:21:40Z"}},
                        {"Id":"s1-e2","Name":"新重看集","Type":"Episode","SeriesId":"show-1","ParentIndexNumber":1,"IndexNumber":2,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":3000000,"LastPlayedDate":"1970-01-01T00:26:50Z"}}
                    ]}"""
                    path.contains("/PlayedItems/") -> {
                        playedRequests += "${req.method}:$path"
                        "{}"
                    }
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
        val server = repo.account("s1")!!
        val finale = LibraryItem(
            id = "s1-e12",
            name = "大结局",
            type = ItemType.EPISODE,
            seriesId = "show-1",
            parentIndexNumber = 1,
            indexNumber = 12,
            userDataPlayed = true,
        )

        val cleared = clearStaleEarlierEpisodeResumes(
            repo = repo,
            dao = syncDao,
            server = server,
            completedEpisode = finale,
            completedAtMs = 1_000_000L,
            serverCompletedAtMs = 1_600_000L,
        )

        assertEquals(listOf("s1-e1"), cleared)
        assertEquals(
            listOf("POST:/Users/u1/PlayedItems/s1-e1", "DELETE:/Users/u1/PlayedItems/s1-e1"),
            playedRequests,
        )
    }
}
