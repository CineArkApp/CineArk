package app.cineark.tv.feature.details

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.PersonalServerFeedState
import app.cineark.tv.feature.state.PersonalState
import app.cineark.tv.feature.state.applyItemFavoriteLocally
import app.cineark.tv.feature.state.applyItemPlayedLocally
import app.cineark.tv.feature.state.applyResumeRemovedLocally
import app.cineark.tv.feature.main.RecordingTestScope
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.state.isDetailFavorite
import app.cineark.tv.feature.home.observePersonalShelf
import app.cineark.tv.feature.state.personalHistoryShelf
import app.cineark.tv.feature.server.resetResume
import app.cineark.tv.feature.server.resolveResumePositionMs
import app.cineark.tv.feature.server.mergeLocalPlaybackProgress

class DetailsActionHandlerTest {

    @Test
    fun unconfirmedProgressBeatsOldServerButNeverNewerRemotePlayback() {
        val pending = PlaybackPosition("m", "a", 48000L, 100000L, 200L, pendingId = "rev")
        val movie = LibraryItem("m", "Movie", ItemType.MOVIE, playbackPositionTicks = 150000000L, lastPlayedMs = 100L)
        assertEquals(48000L, resolveResumePositionMs(null, false, 15000L, pending, 100000L, 100L))
        assertEquals(480000000L, mergeLocalPlaybackProgress(movie, pending).playbackPositionTicks)
        assertEquals(15000L, resolveResumePositionMs(null, false, 15000L, pending, 100000L, 300L))
        assertEquals(0L, resolveResumePositionMs(null, false, 15000L, pending.copy(watched = true), 100000L))
        assertEquals(15000L, resolveResumePositionMs(null, false, 15000L, pending.copy(pendingId = null), 100000L))
    }

    @Test
    fun partialResetKeepsDurableUnplayedIntent() = runBlocking {
        val dao = FakePlaybackPositionDao()
        val repo = ServerRepository(FakeServerAccountDao(), mockHttp { if (it.method == "POST") 200 to "{}" else 503 to "{}" })
        assertTrue(resetResume(repo, dao, serverA, "m", 100000L))
        val row = dao.get(serverA.id, "m")!!
        assertTrue(row.playedChangePending)
        assertNotNull(row.pendingId)
        assertFalse(row.watched)
    }

    private val serverA = MediaServer(
        id = "srv-a",
        name = "主服 A",
        baseUrl = "http://a.test:8096",
        type = ServerType.JELLYFIN,
        accessToken = "tok-a",
        userId = "ua",
    )

    private val serverB = MediaServer(
        id = "srv-b",
        name = "跨服 B",
        baseUrl = "http://b.test:8096",
        type = ServerType.JELLYFIN,
        accessToken = "tok-b",
        userId = "ub",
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
    ) : PlaybackPositionDao {
        val rows = initial.associateBy { it.serverId to it.itemId }.toMutableMap()
        val deletedKeys = CopyOnWriteArrayList<Pair<String, String>>()
        val upserted = CopyOnWriteArrayList<PlaybackPosition>()

        override suspend fun get(serverId: String, itemId: String): PlaybackPosition? =
            rows[serverId to itemId]

        override suspend fun getByIds(serverId: String, itemIds: List<String>): List<PlaybackPosition> =
            itemIds.mapNotNull { rows[serverId to it] }

        override suspend fun latestPlayedByServer(): List<app.cineark.tv.core.player.db.ServerLastPlayedSummary> =
            emptyList()

        override suspend fun upsert(pos: PlaybackPosition) {
            rows[pos.serverId to pos.itemId] = pos
            upserted += pos
        }

        override suspend fun markWatched(serverId: String, itemId: String) {
            rows[serverId to itemId]?.let { rows[serverId to itemId] = it.copy(watched = true) }
        }

        override suspend fun delete(serverId: String, itemId: String) {
            deletedKeys += serverId to itemId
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

    @Test
    fun historyLoadsUnfinishedResumeOnlyAcrossBothProtocolsAndRetainsFailedServer() = runBlocking {
        val calls = CopyOnWriteArrayList<Request>()
        val repo = ServerRepository(FakeServerAccountDao(), mockHttp { req ->
            calls += req
            when {
                req.url.host == "b.test" -> 503 to "{}"
                else -> 200 to """{"Items":[
                    {"Id":"42","Name":"未看完山海","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":350,"LastPlayedDate":"2026-09-12T12:12:00Z"}},
                    {"Id":"43","Name":"已播完山海","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":true,"PlaybackPositionTicks":500,"LastPlayedDate":"2026-09-12T13:00:00Z"}}
                ]}"""
            }
        })
        val servers = listOf(serverA, serverB.copy(type = ServerType.EMBY))
        val store = MainStateStore(MainUiState(activeServer = serverA, servers = servers))
        val job = launch {
            observePersonalShelf(
                tab = DashboardTab.HISTORY,
                repo = repo,
                readAccount = { store.accountState.value },
                readPersonal = { store.personalState.value },
                updatePersonal = store::updatePersonal,
            )
        }
        try {
            withTimeout(5_000) {
                while (store.value.personal.historyByServer.size < 2 ||
                    store.value.personal.historyByServer.values.any { it.loading }
                ) yield()
            }
            val shelf = store.value.personalHistoryShelf()
            assertEquals(listOf(serverA.id, serverB.id), shelf.sections.map { it.server.id })
            assertEquals(listOf("42"), shelf.sections[0].cards.map { it.item.id })
            assertTrue(shelf.sections[0].cards.all { it.item.lastPlayedMs != null && !it.item.userDataPlayed })
            assertTrue(shelf.sections[1].isError)
            assertEquals(2, calls.count { it.url.encodedPath.endsWith("/Items/Resume") })
            assertTrue("历史页严禁请求 IsPlayed", calls.none { it.url.queryParameter("Filters") == "IsPlayed" })
            assertTrue(calls.all { it.url.encodedPath.endsWith("/Items/Resume") || it.url.encodedPath.endsWith("/Shows/NextUp") })
            assertTrue(calls.any { it.url.encodedPath == "/Users/ua/Items/Resume" })
            assertTrue(calls.any { it.url.encodedPath == "/emby/Users/ub/Items/Resume" })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun favoriteLookupUsesDetailServerForMoviesAndEpisodes() {
        val item = LibraryItem("same", "影片", ItemType.MOVIE)
        val ep = LibraryItem("ep", "单集", ItemType.EPISODE)
        val remote = MainUiState(
            activeServer = serverA, detailServer = serverB, currentItem = item,
            favorites = listOf(item, ep),
            itemFavoriteOverrides = mapOf((serverA.id to item.id) to true, (serverA.id to ep.id) to true),
        )
        assertFalse(remote.isDetailFavorite(item))
        assertFalse(remote.isDetailFavorite(ep))
        assertTrue(remote.copy(detailServer = serverA).isDetailFavorite(item))
        assertTrue(remote.copy(detailServer = serverA).isDetailFavorite(ep))
        assertTrue(remote.isDetailFavorite(ep.copy(userDataFavorite = true)))
        val otherDetail = remote.copy(currentItemFavoriteOverride = true, favorites = emptyList(), itemFavoriteOverrides = emptyMap())
        assertFalse(otherDetail.isDetailFavorite(item, serverA.id))
    }

    @Test
    fun crossServerSameIdFavoriteAndPlayedDoNotMutateHomeListOrTriggerHomeRefresh() {
        val requestedHosts = CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            requestedHosts += "${req.method}:${req.url.host}:${req.url.encodedPath}"
            200 to "{}"
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao(
            initial = listOf(
                PlaybackPosition(itemId = "dup-1", serverId = serverA.id, positionMs = 45_000L, durationMs = 1_200_000L),
                PlaybackPosition(itemId = "dup-1", serverId = serverB.id, positionMs = 20_000L, durationMs = 1_200_000L),
            ),
        )
        val homeItem = LibraryItem(
            id = "dup-1",
            name = "主服影片",
            type = ItemType.MOVIE,
            userDataFavorite = false,
            userDataPlayed = false,
            playbackPositionTicks = 450_000_000L,
        )
        val remoteItem = LibraryItem(
            id = "dup-1",
            name = "跨服同ID影片",
            type = ItemType.MOVIE,
            userDataFavorite = false,
            userDataPlayed = false,
            playbackPositionTicks = 200_000_000L,
        )
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                items = listOf(homeItem),
                detailServer = serverB,
                itemFavoriteOverrides = mapOf((serverA.id to homeItem.id) to true),
                currentItem = remoteItem,
                currentItemFavoriteOverride = false,
            ),
        )
        val loadFavoritesCount = AtomicInteger(0)
        val refreshResumeCount = AtomicInteger(0)
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                detailServer = { serverB },
                onLoadFavorites = { loadFavoritesCount.incrementAndGet() },
                onRefreshResumeFromServer = { refreshResumeCount.incrementAndGet() },
                onReloadSelectedSeason = {},
            )

            val favEvents = CopyOnWriteArrayList<String>()
            val favJob = scope.captureLaunch {
                handler.toggleFavorite { ok ->
                    favEvents += "onResult:$ok:notice=${store.value.detailsNotice?.second}"
                }
            }
            runBlocking { withTimeout(5_000) { favJob.join() } }

            val afterFav = store.value
            assertEquals(true, afterFav.currentItem?.userDataFavorite)
            assertEquals(true, afterFav.currentItemFavoriteOverride)
            assertEquals(true, afterFav.itemFavoriteOverrides[serverB.id to remoteItem.id])
            assertFalse("跨服收藏不应修改主服 items 列表", afterFav.items.single().userDataFavorite)
            assertEquals("跨服收藏不应触发主服收藏刷新", 0, loadFavoritesCount.get())
            assertEquals(listOf("onResult:true:notice=已加入收藏"), favEvents)
            assertTrue(requestedHosts.any { it.startsWith("POST:b.test:/Users/ub/FavoriteItems/dup-1") })

            val playedEvents = CopyOnWriteArrayList<String>()
            val playedJob = scope.captureLaunch {
                handler.togglePlayed { ok ->
                    playedEvents += "onResult:$ok:notice=${store.value.detailsNotice?.second}"
                }
            }
            runBlocking { withTimeout(5_000) { playedJob.join() } }

            val afterPlayed = store.value
            assertEquals(true, afterPlayed.currentItem?.userDataPlayed)
            assertNull(afterPlayed.currentItem?.playbackPositionTicks)
            assertFalse("跨服标已看不应修改主服 items 列表", afterPlayed.items.single().userDataPlayed)
            assertEquals(450_000_000L, afterPlayed.items.single().playbackPositionTicks)
            assertEquals("跨服标已看不应触发主服续播刷新", 0, refreshResumeCount.get())
            assertEquals(listOf(serverB.id to "dup-1"), dao.deletedKeys)
            assertNotNull("主服本地进度不应被跨服操作删除", dao.rows[serverA.id to "dup-1"])
            assertEquals(listOf("onResult:true:notice=已标为已看"), playedEvents)
            assertTrue(requestedHosts.any { it.startsWith("POST:b.test:/Users/ub/PlayedItems/dup-1") })

            // 返回首页时仍保留 B 的详情，首页卡片明确传入 A。
            requestedHosts.clear()
            runBlocking {
                scope.captureLaunch { handler.toggleItemFavorite(homeItem, serverA) }.join()
                scope.captureLaunch { handler.toggleItemPlayed(homeItem, serverA) }.join()
            }
            assertEquals(listOf("DELETE:a.test:/Users/ua/FavoriteItems/dup-1", "POST:a.test:/Users/ua/PlayedItems/dup-1"), requestedHosts.toList())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun favoriteAndPlayedHandleSuccessFailureAndEpochInvalidationInOrder() {
        val shouldFail = AtomicInteger(0)
        val blockNext = AtomicInteger(0)
        val reqStarted = CountDownLatch(1)
        val releaseReq = CountDownLatch(1)
        val http = mockHttp {
            if (blockNext.get() == 1) {
                reqStarted.countDown()
                releaseReq.await(10, TimeUnit.SECONDS)
            }
            if (shouldFail.get() == 1) 500 to "{}" else 200 to "{}"
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao(
            initial = listOf(PlaybackPosition(itemId = "m1", serverId = serverA.id, positionMs = 10_000L, durationMs = 600_000L)),
        )
        val movie = LibraryItem(id = "m1", name = "测试电影", type = ItemType.MOVIE)
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                items = listOf(movie),
                currentItem = movie,
            ),
        )
        val epoch = AtomicInteger(1)
        val events = CopyOnWriteArrayList<String>()
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { epoch.get().toLong() },
                detailServer = { serverA },
                onLoadFavorites = { events += "loadFavorites" },
                onRefreshResumeFromServer = { events += "refreshResume:${it.id}" },
                onReloadSelectedSeason = { events += "reloadSeason:$it" },
            )

            // 1) 同服收藏成功：状态更新 → 刷新收藏 → 提示 → onResult(true)
            val favOkJob = scope.captureLaunch {
                handler.toggleFavorite { ok ->
                    events += "favResult:$ok:${store.value.detailsNotice?.second}"
                }
            }
            runBlocking { withTimeout(5_000) { favOkJob.join() } }
            assertEquals(listOf("loadFavorites", "favResult:true:已加入收藏"), events)
            assertTrue(store.value.items.single().userDataFavorite)
            assertEquals(true, store.value.itemFavoriteOverrides[serverA.id to "m1"])

            // 2) 收藏失败：不刷新收藏、发失败提示并回调 onResult(false)
            events.clear()
            shouldFail.set(1)
            val favFailJob = scope.captureLaunch {
                handler.toggleFavorite { ok ->
                    events += "favResult:$ok:${store.value.detailsNotice?.second}"
                }
            }
            runBlocking { withTimeout(5_000) { favFailJob.join() } }
            assertEquals(listOf("favResult:false:收藏失败"), events)
            assertTrue(store.value.currentItem?.userDataFavorite == true)

            // 3) 已看失败：不删除本地进度、不刷新续播、发失败提示并回调 onResult(false)
            events.clear()
            val playedFailJob = scope.captureLaunch {
                handler.togglePlayed { ok ->
                    events += "playedResult:$ok:${store.value.detailsNotice?.second}"
                }
            }
            runBlocking { withTimeout(5_000) { playedFailJob.join() } }
            assertEquals(listOf("playedResult:false:状态更新失败"), events)
            assertTrue(dao.deletedKeys.isEmpty())
            assertFalse(store.value.currentItem?.userDataPlayed == true)

            // 4) 请求途中切号（epoch 变化）：不写回状态、不弹提示、不触发 onResult
            events.clear()
            shouldFail.set(0)
            blockNext.set(1)
            val staleJob = scope.captureLaunch {
                handler.togglePlayed { ok -> events += "staleResult:$ok" }
            }
            assertTrue(reqStarted.await(5, TimeUnit.SECONDS))
            epoch.incrementAndGet()
            releaseReq.countDown()
            runBlocking { withTimeout(5_000) { staleJob.join() } }
            assertTrue(events.isEmpty())
            assertFalse(store.value.currentItem?.userDataPlayed == true)
        } finally {
            releaseReq.countDown()
            scope.cancel()
        }
    }

    @Test
    fun toggleSeriesPlayedReloadsSelectedSeasonViaCoordinatorAndUpdatesEpisodes() {
        val seasonReloadCount = AtomicInteger(0)
        val seasonReloaded = CountDownLatch(1)
        val http = mockHttp { req ->
            val url = req.url.toString()
            when {
                "/Users/ua/PlayedItems/ser-1" in url -> 200 to "{}"
                "/Users/ua/PlayedItems/ser-2" in url -> 200 to "{}"
                "/Shows/ser-1/Episodes" in url && "SeasonId=sea-1" in url -> {
                    seasonReloadCount.incrementAndGet()
                    seasonReloaded.countDown()
                    200 to """{"Items":[{"Id":"ep-1","Name":"第1集","Type":"Episode","SeriesId":"ser-1","SeasonId":"sea-1","IndexNumber":1,"UserData":{"Played":true}},{"Id":"ep-2","Name":"第2集","Type":"Episode","SeriesId":"ser-1","SeasonId":"sea-1","IndexNumber":2,"UserData":{"Played":true}}]}"""
                }
                "/Users/ua/Items/ep-1" in url ->
                    200 to """{"Id":"ep-1","Name":"第1集","Type":"Episode","SeriesId":"ser-1","SeasonId":"sea-1","IndexNumber":1,"UserData":{"Played":true}}"""
                else -> 404 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao(
            initial = listOf(
                PlaybackPosition(itemId = "ep-1", serverId = serverA.id, positionMs = 10_000L, durationMs = 2_400_000L),
                PlaybackPosition(itemId = "ep-2", serverId = serverA.id, positionMs = 20_000L, durationMs = 2_400_000L),
            ),
        )
        val series = LibraryItem(id = "ser-1", name = "测试剧集", type = ItemType.SERIES)
        val ep1 = LibraryItem(id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-1", seasonId = "sea-1", playbackPositionTicks = 100_000_000L)
        val ep2 = LibraryItem(id = "ep-2", name = "第2集", type = ItemType.EPISODE, seriesId = "ser-1", seasonId = "sea-1", playbackPositionTicks = 200_000_000L)
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                items = listOf(series),
                currentItem = series,
                selectedSeasonId = "sea-1",
                episodes = listOf(ep1, ep2),
                detailsPreviewEpisode = ep1,
            ),
        )
        val refreshResumeCalls = CopyOnWriteArrayList<String>()
        val scope = RecordingTestScope()
        try {
            val coordinator = DetailsNavigationCoordinator(
                serverRepository = { repo },
                metadataRepository = { error("unused") },
                playbackPositionDao = { dao },
                externalVideoProvider = { error("unused") },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                currentSessionItemSeriesId = { null },
                onLoadFavorites = {},
                onRefreshResumeFromServer = { refreshResumeCalls += it.id },
                onSchedulePrefetch = { _, _ -> },
            )

            val done = CountDownLatch(1)
            coordinator.togglePlayed { ok ->
                assertTrue(ok)
                done.countDown()
            }
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertTrue("整剧标记后必须重新加载当前选中季", seasonReloaded.await(5, TimeUnit.SECONDS))
            runBlocking {
                val parent = scope.coroutineContext[Job]!!
                withTimeout(5_000) {
                    parent.children.toList().forEach { it.join() }
                }
            }

            val finalState = store.value
            assertEquals(1, seasonReloadCount.get())
            assertEquals(listOf(serverA.id), refreshResumeCalls)
            assertEquals(setOf(serverA.id to "ep-1", serverA.id to "ep-2"), dao.deletedKeys.toSet())
            assertTrue(finalState.currentItem?.userDataPlayed == true)
            assertTrue(finalState.episodes.all { it.userDataPlayed && it.playbackPositionTicks == null })
            assertEquals("已标为已看", finalState.detailsNotice?.second)

            // 从收藏页操作另一部剧，不能按详情里残留的分集清理。
            dao.deletedKeys.clear()
            runBlocking { scope.captureLaunch { coordinator.toggleItemPlayed(series.copy(id = "ser-2"), serverA) }.join() }
            assertTrue(dao.deletedKeys.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun staleNoticeTickDoesNotClearNewerNotice() {
        val http = mockHttp { 200 to "{}" }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        val movie = LibraryItem(id = "m1", name = "电影", type = ItemType.MOVIE)
        val store = MainStateStore(MainUiState(activeServer = serverA, currentItem = movie))
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                detailServer = { serverA },
                onLoadFavorites = {},
                onRefreshResumeFromServer = {},
                onReloadSelectedSeason = {},
            )

            val job1 = scope.captureLaunch { handler.toggleFavorite() }
            runBlocking { withTimeout(5_000) { job1.join() } }
            val firstNotice = store.value.detailsNotice
            assertEquals(1 to "已加入收藏", firstNotice)

            val job2 = scope.captureLaunch { handler.togglePlayed() }
            runBlocking { withTimeout(5_000) { job2.join() } }
            val secondNotice = store.value.detailsNotice
            assertEquals(2 to "已标为已看", secondNotice)

            // 消费旧 tick 不应清掉新提示
            handler.consumeDetailsNotice(1)
            assertEquals(2 to "已标为已看", store.value.detailsNotice)

            // 消费当前 tick 后正常清空
            handler.consumeDetailsNotice(2)
            assertNull(store.value.detailsNotice)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun removeFromResumeOptimisticallyRemovesResetsServerAndLocalAndChecksEpoch() {
        val calls = CopyOnWriteArrayList<String>()
        val blockSecond = AtomicInteger(0)
        val reqStarted = CountDownLatch(1)
        val releaseReq = CountDownLatch(1)
        val http = mockHttp { req ->
            calls += "${req.method}:${req.url.encodedPath}"
            if (blockSecond.get() == 1 && req.method == "POST") {
                reqStarted.countDown()
                releaseReq.await(10, TimeUnit.SECONDS)
            }
            200 to "{}"
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        val item1 = LibraryItem(id = "r1", name = "续播1", type = ItemType.MOVIE, runTicks = 12_000_000_000L)
        val item2 = LibraryItem(id = "r2", name = "续播2", type = ItemType.MOVIE, runTicks = 6_000_000_000L)
        val store = MainStateStore(MainUiState(activeServer = serverA, resumeItems = listOf(item1, item2)))
        val epoch = AtomicInteger(1)
        val refreshedServers = CopyOnWriteArrayList<String>()
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { epoch.get().toLong() },
                detailServer = { serverA },
                onLoadFavorites = {},
                onRefreshResumeFromServer = { refreshedServers += it.id },
                onReloadSelectedSeason = {},
            )

            val job1 = scope.captureLaunch { handler.removeFromResume(item1) }
            // 同步乐观移除
            assertEquals(listOf("r2"), store.value.resumeItems.map { it.id })
            runBlocking { withTimeout(5_000) { job1.join() } }

            assertEquals(
                listOf("POST:/Users/ua/PlayedItems/r1", "DELETE:/Users/ua/PlayedItems/r1"),
                calls,
            )
            val saved = dao.rows[serverA.id to "r1"]
            assertNotNull(saved)
            assertEquals(0L, saved?.positionMs)
            assertEquals(1_200_000L, saved?.durationMs)
            assertFalse(saved?.watched == true)
            assertEquals(listOf(serverA.id), refreshedServers)

            // 跨服同 ID 只重置来源服，主服的同名条目和本地进度不受影响。
            val remote = scope.captureLaunch { handler.removeFromResume(item2, serverB) }
            runBlocking { withTimeout(5_000) { remote.join() } }
            assertEquals(listOf("POST:/Users/ub/PlayedItems/r2", "DELETE:/Users/ub/PlayedItems/r2"), calls.takeLast(2))
            assertEquals(listOf(item2), store.value.resumeItems)
            assertEquals(0L, dao.rows[serverB.id to "r2"]?.positionMs)
            assertNull(dao.rows[serverA.id to "r2"])
            assertEquals(listOf(serverA.id), refreshedServers)

            // 切号后不再触发旧账号续播刷新
            blockSecond.set(1)
            val job2 = scope.captureLaunch { handler.removeFromResume(item2) }
            assertTrue(reqStarted.await(5, TimeUnit.SECONDS))
            epoch.incrementAndGet()
            releaseReq.countDown()
            runBlocking { withTimeout(5_000) { job2.join() } }
            assertEquals(listOf(serverA.id), refreshedServers)
        } finally {
            releaseReq.countDown()
            scope.cancel()
        }
    }

    @Test
    fun toggleFavoriteAndPlayedAlsoSynchronizeHomeSectionsAndFavoritesLists() {
        val http = mockHttp { 200 to "{}" }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        val movie = LibraryItem(
            id = "m-sync",
            name = "同步测试",
            type = ItemType.MOVIE,
            userDataFavorite = false,
            userDataPlayed = false,
            playbackPositionTicks = 123_000_000L,
        )
        val section = app.cineark.tv.feature.server.HomeLibrarySection(
            view = app.cineark.tv.feature.server.MediaLibraryView("v1", "电影", "movies", null),
            items = listOf(movie),
        )
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                currentItem = movie,
                items = listOf(movie),
                resumeItems = listOf(movie),
                favorites = emptyList(),
                librarySections = listOf(section),
            ),
        )
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                detailServer = { serverA },
                onLoadFavorites = {
                    store.updatePersonal { it.copy(favorites = listOf(movie.copy(userDataFavorite = true))) }
                },
                onRefreshResumeFromServer = {},
                onReloadSelectedSeason = {},
            )
            val favJob = scope.captureLaunch { handler.toggleFavorite() }
            runBlocking { withTimeout(5_000) { favJob.join() } }
            val afterFav = store.value
            assertTrue(afterFav.librarySections.single().items.single().userDataFavorite)
            assertTrue(afterFav.resumeItems.single().userDataFavorite)

            val playedJob = scope.captureLaunch { handler.togglePlayed() }
            runBlocking { withTimeout(5_000) { playedJob.join() } }
            val afterPlayed = store.value
            assertTrue(afterPlayed.librarySections.single().items.single().userDataPlayed)
            assertNull(afterPlayed.librarySections.single().items.single().playbackPositionTicks)
            assertTrue(afterPlayed.favorites.single().userDataPlayed)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun removeFromResumeRollsBackOptimisticRemovalWhenServerCallFails() {
        val releaseRemote = CountDownLatch(1)
        val releaseLocal = CountDownLatch(1)
        val http = mockHttp { req ->
            if (req.url.host == "b.test") {
                releaseRemote.await(5, TimeUnit.SECONDS)
            } else {
                releaseLocal.await(5, TimeUnit.SECONDS)
            }
            503 to "{}"
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao(
            initial = listOf(
                PlaybackPosition(itemId = "r-local", serverId = serverA.id, positionMs = 30_000L, durationMs = 600_000L),
                PlaybackPosition(itemId = "r-remote", serverId = serverB.id, positionMs = 45_000L, durationMs = 600_000L),
            ),
        )
        val localItem = LibraryItem("r-local", "主服续播", ItemType.MOVIE, playbackPositionTicks = 300_000_000L, runTicks = 6_000_000_000L, lastPlayedMs = 200L)
        val remoteItem = LibraryItem("r-remote", "跨服续播", ItemType.MOVIE, playbackPositionTicks = 450_000_000L, runTicks = 6_000_000_000L, lastPlayedMs = 300L)
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                servers = listOf(serverA, serverB),
                resumeItems = listOf(localItem),
                personal = PersonalState(
                    historyByServer = mapOf(
                        serverA.id to PersonalServerFeedState(items = listOf(localItem), loaded = true, scope = serverA.cacheScope()),
                        serverB.id to PersonalServerFeedState(items = listOf(remoteItem), loaded = true, scope = serverB.cacheScope()),
                    ),
                ),
            ),
        )
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                detailServer = { serverA },
                onLoadFavorites = {},
                onRefreshResumeFromServer = {},
                onReloadSelectedSeason = {},
            )

            // 非当前服移除失败：乐观移除后自动回滚，且不清本地进度
            val remoteJob = scope.captureLaunch { handler.removeFromResume(remoteItem, serverB) }
            assertTrue(store.value.personal.historyByServer[serverB.id]?.items.orEmpty().isEmpty())
            releaseRemote.countDown()
            runBlocking { withTimeout(5_000) { remoteJob.join() } }
            assertEquals(
                listOf("r-remote"),
                store.value.personal.historyByServer[serverB.id]?.items?.map { it.id },
            )
            assertEquals(45_000L, dao.rows[serverB.id to "r-remote"]?.positionMs)

            // 当前服移除失败：同样回滚 resumeItems 与 historyByServer
            val localJob = scope.captureLaunch { handler.removeFromResume(localItem, serverA) }
            assertTrue(store.value.resumeItems.isEmpty())
            releaseLocal.countDown()
            runBlocking { withTimeout(5_000) { localJob.join() } }
            assertEquals(listOf("r-local"), store.value.resumeItems.map { it.id })
            assertEquals(
                listOf("r-local"),
                store.value.personal.historyByServer[serverA.id]?.items?.map { it.id },
            )
            assertEquals(30_000L, dao.rows[serverA.id to "r-local"]?.positionMs)
        } finally {
            releaseRemote.countDown()
            releaseLocal.countDown()
            scope.cancel()
        }
    }

    @Test
    fun toggleItemPlayedOnLastEpisodeAutomaticallyClearsEarlierStaleResume() {
        val calls = CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            calls += "${req.method}:$path"
            when {
                path.endsWith("/Items/Resume") -> 200 to """{"Items":[
                    {"Id":"ep-1","Name":"第1集","Type":"Episode","SeriesId":"ser-1","ParentIndexNumber":1,"IndexNumber":1,"RunTimeTicks":10000000,"UserData":{"Played":false,"PlaybackPositionTicks":2000000}}
                ]}"""
                else -> 200 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        val ep1 = LibraryItem(
            id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-1",
            parentIndexNumber = 1, indexNumber = 1, playbackPositionTicks = 2_000_000L, runTicks = 10_000_000L,
        )
        val ep12 = LibraryItem(
            id = "ep-12", name = "第12集", type = ItemType.EPISODE, seriesId = "ser-1",
            parentIndexNumber = 1, indexNumber = 12, playbackPositionTicks = 9_000_000L, runTicks = 10_000_000L,
        )
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                servers = listOf(serverA),
                currentItem = ep12,
                episodes = listOf(ep1, ep12),
                resumeItems = listOf(ep12, ep1),
                personal = PersonalState(
                    historyByServer = mapOf(
                        serverA.id to PersonalServerFeedState(items = listOf(ep12, ep1), loaded = true, scope = serverA.cacheScope()),
                    ),
                ),
            ),
        )
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                detailServer = { serverA },
                onLoadFavorites = {},
                onRefreshResumeFromServer = {},
                onReloadSelectedSeason = {},
            )

            val job = scope.captureLaunch { handler.toggleItemPlayed(ep12, serverA) }
            runBlocking { withTimeout(5_000) { job.join() } }

            assertTrue(store.value.resumeItems.isEmpty())
            assertTrue(store.value.personal.historyByServer[serverA.id]?.items.orEmpty().isEmpty())
            assertEquals(null, store.value.episodes.first { it.id == "ep-1" }.playbackPositionTicks)
            assertTrue(calls.contains("POST:/Users/ua/PlayedItems/ep-12"))
            assertTrue(calls.contains("POST:/Users/ua/PlayedItems/ep-1"))
            assertTrue(calls.contains("DELETE:/Users/ua/PlayedItems/ep-1"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun toggleItemPlayedOnSeriesFinaleMarksEntireSeriesAndNextUpSeriesActionClearsNextUp() {
        val calls = CopyOnWriteArrayList<String>()
        val http = mockHttp { req ->
            val path = req.url.encodedPath
            calls += "${req.method}:$path"
            when {
                path.endsWith("/Shows/ser-1/Seasons") -> 200 to """{"Items":[
                    {"Id":"sea-1","Name":"第 1 季","Type":"Season","IndexNumber":1,"UserData":{"Played":false}}
                ]}"""
                path.endsWith("/Shows/ser-1/Episodes") -> 200 to """{"Items":[
                    {"Id":"ep-1","Name":"第1集","Type":"Episode","SeriesId":"ser-1","SeasonId":"sea-1","ParentIndexNumber":1,"IndexNumber":1,"UserData":{"Played":false}},
                    {"Id":"ep-12","Name":"第12集","Type":"Episode","SeriesId":"ser-1","SeasonId":"sea-1","ParentIndexNumber":1,"IndexNumber":12,"UserData":{"Played":true}}
                ]}"""
                path.endsWith("/Items/Resume") -> 200 to """{"Items":[]}"""
                else -> 200 to "{}"
            }
        }
        val repo = ServerRepository(FakeServerAccountDao(), http)
        val dao = FakePlaybackPositionDao()
        val ep1 = LibraryItem(
            id = "ep-1", name = "第1集", type = ItemType.EPISODE, seriesId = "ser-1", seasonId = "sea-1",
            parentIndexNumber = 1, indexNumber = 1, userDataPlayed = false,
        )
        val ep12 = LibraryItem(
            id = "ep-12", name = "第12集", type = ItemType.EPISODE, seriesId = "ser-1", seasonId = "sea-1",
            parentIndexNumber = 1, indexNumber = 12, userDataPlayed = false,
        )
        val store = MainStateStore(
            MainUiState(
                activeServer = serverA,
                servers = listOf(serverA),
                currentItem = ep12,
                episodes = listOf(ep1, ep12),
                nextUpItems = listOf(ep1),
            ),
        )
        val scope = RecordingTestScope()
        try {
            val handler = DetailsActionHandler(
                serverRepository = { repo },
                playbackPositionDao = { dao },
                scope = scope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                readPersonal = { store.personalState.value },
                readResumeItems = { store.homeState.value.resumeItems },
                updateDetails = store::updateDetails,
                applyFavoriteLocally = { serverId, item, nextFav, sameServer, isActive ->
                    store.applyItemFavoriteLocally(serverId, item, nextFav, sameServer, isActive, insertIfMissingInPersonal = true)
                },
                applyPlayedLocally = store::applyItemPlayedLocally,
                applyResumeRemovedLocally = store::applyResumeRemovedLocally,
                currentEpoch = { 1L },
                detailServer = { serverA },
                onLoadFavorites = {},
                onRefreshResumeFromServer = {},
                onReloadSelectedSeason = {},
            )

            val job = scope.captureLaunch { handler.toggleItemPlayed(ep12, serverA) }
            runBlocking { withTimeout(5_000) { job.join() } }

            assertTrue(calls.contains("POST:/Users/ua/PlayedItems/ep-12"))
            assertTrue(calls.contains("POST:/Users/ua/PlayedItems/ser-1"))
            assertTrue(store.value.nextUpItems.isEmpty())
            assertTrue(store.value.episodes.all { it.userDataPlayed })
        } finally {
            scope.cancel()
        }
    }
}
