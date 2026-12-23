package app.cineark.tv.feature.player

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DetailsEpisodeRegressionTest {

    private val serverA = MediaServer(
        id = "srv-a",
        name = "主服 A",
        baseUrl = "http://a.test:8096",
        type = ServerType.JELLYFIN,
        accessToken = "tok-a",
        userId = "u1",
    )

    private val serverB = MediaServer(
        id = "srv-b",
        name = "副服 B",
        baseUrl = "http://b.test:8096",
        type = ServerType.JELLYFIN,
        accessToken = "tok-b",
        userId = "u2",
    )

    private class FakeServerAccountDao : ServerAccountDao {
        override suspend fun all(): List<ServerAccount> = emptyList()
        override suspend fun byServerId(serverId: String): ServerAccount? = null
        override suspend fun active(): ServerAccount? = null
        override suspend fun upsert(account: ServerAccount): Long = 1L
        override suspend fun delete(id: Long) = Unit
        override suspend fun deleteByServerId(serverId: String) = Unit
        override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
        override suspend fun touch(id: Long, ts: Long) = Unit
    }

    private class FakePlaybackPositionDao(
        initial: List<PlaybackPosition> = emptyList(),
        private val onGetByIds: (suspend (String, List<String>) -> Unit)? = null,
    ) : PlaybackPositionDao {
        private val rows = initial.associateBy { it.serverId to it.itemId }.toMutableMap()

        override suspend fun get(serverId: String, itemId: String): PlaybackPosition? =
            rows[serverId to itemId]

        override suspend fun getByIds(serverId: String, itemIds: List<String>): List<PlaybackPosition> {
            onGetByIds?.invoke(serverId, itemIds)
            return itemIds.mapNotNull { rows[serverId to it] }
        }

        override suspend fun upsert(pos: PlaybackPosition) {
            rows[pos.serverId to pos.itemId] = pos
        }

        override suspend fun markWatched(serverId: String, itemId: String) {
            rows[serverId to itemId]?.let { rows[serverId to itemId] = it.copy(watched = true) }
        }

        override suspend fun delete(serverId: String, itemId: String) {
            rows.remove(serverId to itemId)
        }

        override suspend fun prune(cutoff: Long) {
            rows.entries.removeAll { it.value.lastPlayed < cutoff }
        }
    }

    private fun mockHttp(handler: (Request) -> Pair<Int, String>): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val (code, body) = handler(req)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    private fun episodeJson(
        id: String,
        name: String,
        seriesId: String,
        seasonId: String,
        index: Int,
        played: Boolean = false,
        positionTicks: Long = 0L,
        withAudioDetail: Boolean = false,
    ): String {
        val sources = if (withAudioDetail) {
            ""","MediaSources":[{"Id":"src-$id","Name":"4K","Container":"mkv","MediaStreams":[{"Type":"Video","Width":3840,"Height":2160,"Codec":"hevc"},{"Type":"Audio","Index":1,"Codec":"eac3","Channels":6,"IsDefault":true,"DisplayTitle":"国语 DD+ 5.1"}]}]"""
        } else {
            ""
        }
        return """{"Id":"$id","Name":"$name","Type":"Episode","SeriesId":"$seriesId","SeasonId":"$seasonId","IndexNumber":$index,"UserData":{"Played":$played,"PlaybackPositionTicks":$positionTicks}$sources}"""
    }

    private fun launchAndCaptureChild(scope: CoroutineScope, block: () -> Unit): Job {
        val parent = scope.coroutineContext[Job]!!
        val before = parent.children.toSet()
        block()
        return parent.children.single { it !in before }
    }

    @Test
    fun rapidSeasonSwitchIgnoresLateOldSeasonEpisodesAndPreview() {
        val oldSeasonStarted = CountDownLatch(1)
        val releaseOldSeason = CountDownLatch(1)
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                "/Shows/ser-1/Episodes" in url && "SeasonId=season-1" in url -> {
                    oldSeasonStarted.countDown()
                    releaseOldSeason.await(10, TimeUnit.SECONDS)
                    200 to """{"Items":[${episodeJson("s1-e1", "第一季第1集", "ser-1", "season-1", 1)},${episodeJson("s1-e2", "第一季第2集", "ser-1", "season-1", 2)}]}"""
                }
                "/Shows/ser-1/Episodes" in url && "SeasonId=season-2" in url -> {
                    200 to """{"Items":[${episodeJson("s2-e1", "第二季第1集", "ser-1", "season-2", 1)},${episodeJson("s2-e2", "第二季第2集", "ser-1", "season-2", 2)}]}"""
                }
                "/Users/u1/Items/s1-e1" in url -> {
                    200 to episodeJson("s1-e1", "第一季第1集", "ser-1", "season-1", 1, withAudioDetail = true)
                }
                "/Users/u1/Items/s2-e1" in url -> {
                    200 to episodeJson("s2-e1", "第二季第1集", "ser-1", "season-2", 1, withAudioDetail = true)
                }
                else -> 404 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        var state = MainUiState(
            activeServer = serverA,
            currentItem = LibraryItem(id = "ser-1", name = "测试剧集", type = ItemType.SERIES),
            seasons = listOf(
                LibraryItem(id = "season-1", name = "第1季", type = ItemType.SEASON, seriesId = "ser-1", indexNumber = 1),
                LibraryItem(id = "season-2", name = "第2季", type = ItemType.SEASON, seriesId = "ser-1", indexNumber = 2),
            ),
        )
        val stateLock = Any()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val loader = DetailsEpisodeLoader(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readState = { synchronized(stateLock) { state } },
                updateState = { transform -> synchronized(stateLock) { state = transform(state) } },
                currentEpoch = { 1L },
                detailServer = { serverA },
                currentSessionItemSeriesId = { null },
            )

            // 先切到第一季并阻塞其分集响应
            val oldJob = launchAndCaptureChild(scope) { loader.selectSeason("season-1") }
            assertTrue(oldSeasonStarted.await(5, TimeUnit.SECONDS))

            // 再快速切到第二季并等待第二季与预览集完全落定
            val newJob = launchAndCaptureChild(scope) { loader.selectSeason("season-2") }
            runBlocking { withTimeout(5_000) { newJob.join() } }

            val afterNew = synchronized(stateLock) { state }
            assertEquals("season-2", afterNew.selectedSeasonId)
            assertEquals(listOf("s2-e1", "s2-e2"), afterNew.episodes.map { it.id })
            assertEquals("s2-e1", afterNew.detailsPreviewEpisode?.id)
            assertTrue(afterNew.detailsPreviewEpisode?.mediaVersions?.any { it.audioTracks.isNotEmpty() } == true)

            // 最后放行第一季晚到响应并等待旧任务彻底结束，断言状态仍完全属于第二季
            releaseOldSeason.countDown()
            runBlocking { withTimeout(5_000) { oldJob.join() } }

            val finalState = synchronized(stateLock) { state }
            assertEquals("season-2", finalState.selectedSeasonId)
            assertEquals(listOf("s2-e1", "s2-e2"), finalState.episodes.map { it.id })
            assertEquals("s2-e1", finalState.detailsPreviewEpisode?.id)
            assertTrue(finalState.detailsPreviewEpisode?.mediaVersions?.any { it.audioTracks.isNotEmpty() } == true)
        } finally {
            releaseOldSeason.countDown()
            scope.cancel()
        }
    }

    @Test
    fun rapidSeasonSwitchIgnoresLatePreviewDetailFromPreviousSeason() {
        val oldPreviewStarted = CountDownLatch(1)
        val releaseOldPreview = CountDownLatch(1)
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                "/Shows/ser-1/Episodes" in url && "SeasonId=season-1" in url ->
                    200 to """{"Items":[${episodeJson("s1-e1", "第一季第1集", "ser-1", "season-1", 1)}]}"""
                "/Shows/ser-1/Episodes" in url && "SeasonId=season-2" in url ->
                    200 to """{"Items":[${episodeJson("s2-e1", "第二季第1集", "ser-1", "season-2", 1)}]}"""
                "/Users/u1/Items/s1-e1" in url -> {
                    oldPreviewStarted.countDown()
                    releaseOldPreview.await(10, TimeUnit.SECONDS)
                    200 to episodeJson("s1-e1", "第一季第1集", "ser-1", "season-1", 1, withAudioDetail = true)
                }
                "/Users/u1/Items/s2-e1" in url ->
                    200 to episodeJson("s2-e1", "第二季第1集", "ser-1", "season-2", 1, withAudioDetail = true)
                else -> 404 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        var state = MainUiState(
            activeServer = serverA,
            currentItem = LibraryItem(id = "ser-1", name = "测试剧集", type = ItemType.SERIES),
        )
        val stateLock = Any()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val loader = DetailsEpisodeLoader(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readState = { synchronized(stateLock) { state } },
                updateState = { transform -> synchronized(stateLock) { state = transform(state) } },
                currentEpoch = { 1L },
                detailServer = { serverA },
                currentSessionItemSeriesId = { null },
            )

            val oldJob = launchAndCaptureChild(scope) { loader.selectSeason("season-1") }
            assertTrue(oldPreviewStarted.await(5, TimeUnit.SECONDS))

            val newJob = launchAndCaptureChild(scope) { loader.selectSeason("season-2") }
            runBlocking { withTimeout(5_000) { newJob.join() } }

            releaseOldPreview.countDown()
            runBlocking { withTimeout(5_000) { oldJob.join() } }

            val finalState = synchronized(stateLock) { state }
            assertEquals("season-2", finalState.selectedSeasonId)
            assertEquals(listOf("s2-e1"), finalState.episodes.map { it.id })
            assertEquals("s2-e1", finalState.detailsPreviewEpisode?.id)
        } finally {
            releaseOldPreview.countDown()
            scope.cancel()
        }
    }

    @Test
    fun loadEpisodesMergesLocalResumeProgressAndReloadSelectedSeasonRefreshesCurrentSeason() {
        val season2RequestCount = AtomicInteger(0)
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                "/Shows/ser-1/Episodes" in url && "SeasonId=season-2" in url -> {
                    val call = season2RequestCount.incrementAndGet()
                    if (call == 1) {
                        200 to """{"Items":[${episodeJson("e1", "第1集", "ser-1", "season-2", 1, played = true)},${episodeJson("e2", "第2集", "ser-1", "season-2", 2)},${episodeJson("e3", "第3集", "ser-1", "season-2", 3)}]}"""
                    } else {
                        200 to """{"Items":[${episodeJson("e1", "第1集", "ser-1", "season-2", 1, played = true)},${episodeJson("e2", "第2集", "ser-1", "season-2", 2, played = true)},${episodeJson("e3", "第3集", "ser-1", "season-2", 3, played = true)}]}"""
                    }
                }
                "/Users/u1/Items/e3" in url ->
                    200 to episodeJson("e3", "第3集", "ser-1", "season-2", 3, played = false, positionTicks = 0L, withAudioDetail = true)
                else -> 404 to "{}"
            }
        }
        val dao = FakePlaybackPositionDao(
            initial = listOf(
                PlaybackPosition(itemId = "e2", serverId = serverA.id, positionMs = 30_000L, durationMs = 2_400_000L, lastPlayed = 1_000L, watched = false),
                PlaybackPosition(itemId = "e3", serverId = serverA.id, positionMs = 15_000L, durationMs = 2_400_000L, lastPlayed = 2_000L, watched = false),
            ),
        )
        var state = MainUiState(
            activeServer = serverA,
            currentItem = LibraryItem(id = "ser-1", name = "测试剧集", type = ItemType.SERIES),
        )
        val stateLock = Any()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val loader = DetailsEpisodeLoader(
                serverRepository = { ServerRepository(FakeServerAccountDao(), http) },
                playbackPositionDao = { dao },
                scope = scope,
                readState = { synchronized(stateLock) { state } },
                updateState = { transform -> synchronized(stateLock) { state = transform(state) } },
                currentEpoch = { 1L },
                detailServer = { serverA },
                currentSessionItemSeriesId = { null },
            )

            // 未选中季时 reloadSelectedSeason 不触发网络请求
            loader.reloadSelectedSeason("ser-1")
            assertEquals(0, season2RequestCount.get())

            val firstJob = launchAndCaptureChild(scope) { loader.selectSeason("season-2") }
            runBlocking { withTimeout(5_000) { firstJob.join() } }

            val loaded = synchronized(stateLock) { state }
            assertEquals("e3", loaded.lastPlayedEpisodeId)
            assertEquals(150_000_000L, loaded.episodes.first { it.id == "e3" }.playbackPositionTicks)
            assertEquals("e3", loaded.detailsPreviewEpisode?.id)
            // 预览详情服务端返回 0 进度时保留本地短续播进度
            assertEquals(150_000_000L, loaded.detailsPreviewEpisode?.playbackPositionTicks)

            // 整剧标已看后经由 reloadSelectedSeason 重载当前选中季
            val reloadJob = launchAndCaptureChild(scope) { loader.reloadSelectedSeason("ser-1") }
            runBlocking { withTimeout(5_000) { reloadJob.join() } }

            val reloaded = synchronized(stateLock) { state }
            assertEquals(2, season2RequestCount.get())
            assertTrue(reloaded.episodes.all { it.userDataPlayed })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun loadSeasonsAndEnsureEpisodesRespectCancellationAndServerChanges() {
        val seasonsStarted = CountDownLatch(1)
        val releaseSeasons = CountDownLatch(1)
        val ensureStarted = CountDownLatch(1)
        val releaseEnsure = CountDownLatch(1)
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                "/Shows/ser-1/Seasons" in url -> {
                    seasonsStarted.countDown()
                    releaseSeasons.await(10, TimeUnit.SECONDS)
                    200 to """{"Items":[{"Id":"season-1","Name":"第1季","Type":"Season","SeriesId":"ser-1","IndexNumber":1}]}"""
                }
                "/Shows/ser-2/Episodes" in url -> {
                    ensureStarted.countDown()
                    releaseEnsure.await(10, TimeUnit.SECONDS)
                    200 to """{"Items":[${episodeJson("ep-2-1", "第1集", "ser-2", "season-2", 1)}]}"""
                }
                "/Shows/ser-2/Seasons" in url ->
                    200 to """{"Items":[{"Id":"season-2","Name":"第1季","Type":"Season","SeriesId":"ser-2","IndexNumber":1}]}"""
                else -> 404 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        var currentServer: MediaServer = serverA
        var state = MainUiState(
            activeServer = serverA,
            currentItem = LibraryItem(id = "ser-1", name = "剧集一", type = ItemType.SERIES),
        )
        val stateLock = Any()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val loader = DetailsEpisodeLoader(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readState = { synchronized(stateLock) { state } },
                updateState = { transform -> synchronized(stateLock) { state = transform(state) } },
                currentEpoch = { 1L },
                detailServer = { currentServer },
                currentSessionItemSeriesId = { null },
            )

            // loadSeasons 返回前发生失效（如离开详情/切服）后不得写入季和集
            val seasonsJob = launchAndCaptureChild(scope) { loader.loadSeasons("ser-1") }
            assertTrue(seasonsStarted.await(5, TimeUnit.SECONDS))
            loader.cancelEpisodes()
            releaseSeasons.countDown()
            runBlocking { withTimeout(5_000) { seasonsJob.join() } }
            assertTrue(synchronized(stateLock) { state.seasons.isEmpty() && state.episodes.isEmpty() })

            // ensureEpisodesLoadedForEpisode 返回前若发生 cancelEpisodes，不得覆盖状态
            val ep = LibraryItem(id = "ep-2-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-2", seasonId = "season-2")
            synchronized(stateLock) { state = state.copy(currentItem = ep, selectedSeasonId = null) }
            runBlocking {
                val ensureDeferred = async(Dispatchers.IO) { loader.ensureEpisodesLoadedForEpisode(serverA, ep) }
                assertTrue(ensureStarted.await(5, TimeUnit.SECONDS))
                loader.cancelEpisodes()
                currentServer = serverB
                releaseEnsure.countDown()
                withTimeout(5_000) { ensureDeferred.await() }
            }
            assertTrue(synchronized(stateLock) { state.episodes.isEmpty() })
            assertNull(synchronized(stateLock) { state.selectedSeasonId })
        } finally {
            releaseSeasons.countDown()
            releaseEnsure.countDown()
            scope.cancel()
        }
    }

    @Test
    fun refreshAfterPlaybackAdvancesPreviewAndGuardsAgainstSeasonSwitch() {
        val staleRefreshStarted = CountDownLatch(1)
        val releaseStaleRefresh = CountDownLatch(1)
        val staleMode = AtomicInteger(0)
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                "/Sessions/Playing/Stopped" in url -> 204 to ""
                "/Shows/ser-1/Episodes" in url && "SeasonId=season-1" in url -> {
                    if (staleMode.get() == 1) {
                        staleRefreshStarted.countDown()
                        releaseStaleRefresh.await(10, TimeUnit.SECONDS)
                    }
                    200 to """{"Items":[${episodeJson("e1", "第1集", "ser-1", "season-1", 1, played = true)},${episodeJson("e2", "第2集", "ser-1", "season-1", 2, played = false)}]}"""
                }
                "/Shows/ser-1/Episodes" in url && "SeasonId=season-2" in url ->
                    200 to """{"Items":[${episodeJson("s2-e1", "第二季第1集", "ser-1", "season-2", 1, played = false)}]}"""
                "/Users/u1/Items/e2" in url ->
                    200 to episodeJson("e2", "第2集", "ser-1", "season-1", 2, played = false, withAudioDetail = true)
                "/Users/u1/Items/s2-e1" in url ->
                    200 to episodeJson("s2-e1", "第二季第1集", "ser-1", "season-2", 1, played = false, withAudioDetail = true)
                else -> 404 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        val series = LibraryItem(id = "ser-1", name = "测试剧集", type = ItemType.SERIES)
        val ep1 = LibraryItem(id = "e1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-1", seasonId = "season-1", indexNumber = 1)
        var state = MainUiState(
            activeServer = serverA,
            currentItem = series,
            selectedSeasonId = "season-1",
            episodes = listOf(ep1),
            lastPlayedEpisodeId = "e1",
        )
        val stateLock = Any()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val loader = DetailsEpisodeLoader(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readState = { synchronized(stateLock) { state } },
                updateState = { transform -> synchronized(stateLock) { state = transform(state) } },
                currentEpoch = { 1L },
                detailServer = { serverA },
                currentSessionItemSeriesId = { null },
            )

            // 正常播后刷新：第1集已看，预览集顺延到第2集并补齐音轨详情
            runBlocking {
                withTimeout(5_000) { loader.refreshSeriesEpisodesAfterPlayback(serverA, ep1) }
            }
            val refreshed = synchronized(stateLock) { state }
            assertEquals(listOf("e1", "e2"), refreshed.episodes.map { it.id })
            assertNotNull(refreshed.detailsPreviewEpisode)
            assertEquals("e2", refreshed.detailsPreviewEpisode?.id)
            assertTrue(refreshed.detailsPreviewEpisode?.mediaVersions?.any { it.audioTracks.isNotEmpty() } == true)

            // 播后刷新滞后于切季时，不得覆盖新季分集与预览集
            staleMode.set(1)
            val refreshDone = CompletableDeferred<Unit>()
            runBlocking {
                // 与播放器保持一致，先完成停播上报，使上一次刷新写入的分集缓存失效。
                assertTrue(repo.reportPlaybackStopped(serverA, ep1.id, positionTicks = 50_000_000L))
                val refreshJob = async(Dispatchers.IO) {
                    loader.refreshSeriesEpisodesAfterPlayback(serverA, ep1)
                    refreshDone.complete(Unit)
                }
                assertTrue(staleRefreshStarted.await(5, TimeUnit.SECONDS))
                val s2Job = launchAndCaptureChild(scope) { loader.selectSeason("season-2") }
                withTimeout(5_000) { s2Job.join() }
                releaseStaleRefresh.countDown()
                withTimeout(5_000) {
                    refreshJob.await()
                    refreshDone.await()
                }
            }
            val afterRace = synchronized(stateLock) { state }
            assertEquals("season-2", afterRace.selectedSeasonId)
            assertEquals(listOf("s2-e1"), afterRace.episodes.map { it.id })
            assertEquals("s2-e1", afterRace.detailsPreviewEpisode?.id)
        } finally {
            releaseStaleRefresh.countDown()
            scope.cancel()
        }
    }
}
