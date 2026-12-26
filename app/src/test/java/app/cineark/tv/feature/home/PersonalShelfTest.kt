package app.cineark.tv.feature.home

import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.LibraryItemParser
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.state.orderedServerLibraries
import app.cineark.tv.feature.state.personalExpandedGridCards
import app.cineark.tv.feature.state.personalFavoritesShelf
import app.cineark.tv.feature.state.personalHistoryShelf
import app.cineark.tv.feature.state.personalServers
import app.cineark.tv.feature.state.rawServerLibraries
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.cineark.tv.feature.search.CrossServerAndSearchCoordinator
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.details.combineDetailsEyebrowText
import app.cineark.tv.feature.details.formatDetailsCrossServerOriginLabel
import app.cineark.tv.feature.search.shouldShowSearchCardServerBadge
import app.cineark.tv.feature.search.shouldShowSearchMultiServerRow
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.isUnfinishedResumeItem
import app.cineark.tv.feature.server.filterAndSortResumeItems
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalServerFeedState
import app.cineark.tv.feature.state.PersonalState
import app.cineark.tv.feature.state.PersonalExpandedGridTarget
import app.cineark.tv.feature.state.selectDrawerLibraryViews
import app.cineark.tv.feature.state.prependRecentLibraryViewId

class PersonalShelfTest {
    private val serverA = MediaServer("srv-a", "家里NAS", "https://a.test", ServerType.JELLYFIN, "tok-a", "u1")
    private val serverB = MediaServer("srv-b", "云端Emby", "https://b.test", ServerType.EMBY, "tok-b", "u2")
    private val serverC = MediaServer("srv-c", "朋友服", "https://c.test", ServerType.JELLYFIN, "tok-c", "u3")
    private val unauthed = MediaServer("srv-d", "未登录", "https://d.test", ServerType.JELLYFIN, "", "")

    private class FakeDao : ServerAccountDao {
        override suspend fun all(): List<ServerAccount> = emptyList()
        override suspend fun byServerId(serverId: String): ServerAccount? = null
        override suspend fun active(): ServerAccount? = null
        override suspend fun upsert(account: ServerAccount): Long = 1L
        override suspend fun delete(id: Long) = Unit
        override suspend fun deleteByServerId(serverId: String) = Unit
        override suspend fun updateProfileFields(profile: ServerProfileUpdate) = 0
        override suspend fun touch(id: Long, ts: Long) = Unit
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
    fun activeServerAlwaysFirstAndUnauthedServersExcluded() {
        val state = MainUiState(
            servers = listOf(serverB, unauthed, serverA, serverC),
            activeServer = serverA,
        )
        assertEquals(listOf(serverA, serverB, serverC), state.personalServers())

        val single = MainUiState(servers = listOf(serverA), activeServer = serverA)
        assertFalse(single.personalHistoryShelf().isMultiServer)
        assertFalse(single.personalFavoritesShelf().isMultiServer)

        val unauthedOnly = MainUiState(servers = listOf(unauthed), activeServer = unauthed)
        assertTrue(unauthedOnly.personalServers().isEmpty())
    }

    @Test
    fun unfinishedResumeFilterExcludesPlayedAndCompletedItemsAndSortsByLastPlayedDesc() {
        val played = LibraryItem(
            id = "done-played", name = "已播完", type = ItemType.MOVIE,
            userDataPlayed = true, playbackPositionTicks = 500L, runTicks = 1000L, lastPlayedMs = 9_000L,
        )
        val completed100 = LibraryItem(
            id = "done-100", name = "进度满100%", type = ItemType.MOVIE,
            userDataPlayed = false, playbackPositionTicks = 1000L, runTicks = 1000L, lastPlayedMs = 8_000L,
        )
        val completedOver = LibraryItem(
            id = "done-over", name = "进度超100%", type = ItemType.EPISODE,
            userDataPlayed = false, playbackPositionTicks = 1200L, runTicks = 1000L, lastPlayedMs = 7_500L,
        )
        val older = LibraryItem(
            id = "r-old", name = "较早续播", type = ItemType.MOVIE,
            userDataPlayed = false, playbackPositionTicks = 300L, runTicks = 1000L, lastPlayedMs = 1_000L,
        )
        val newer = LibraryItem(
            id = "r-new", name = "最新续播", type = ItemType.EPISODE,
            userDataPlayed = false, playbackPositionTicks = 999L, runTicks = 1000L, lastPlayedMs = 5_000L,
        )
        val noTimestamp = LibraryItem(
            id = "r-no-ts", name = "无时间戳续播", type = ItemType.MOVIE,
            userDataPlayed = false, playbackPositionTicks = 100L, runTicks = 1000L, lastPlayedMs = null,
        )

        assertFalse(isUnfinishedResumeItem(played))
        assertFalse(isUnfinishedResumeItem(completed100))
        assertFalse(isUnfinishedResumeItem(completedOver))
        assertTrue(isUnfinishedResumeItem(older))
        assertTrue(isUnfinishedResumeItem(newer))

        val filtered = filterAndSortResumeItems(listOf(played, older, completed100, newer, completedOver, noTimestamp, newer))
        assertEquals(listOf("r-new", "r-old", "r-no-ts"), filtered.map { it.id })
    }

    @Test
    fun historyShelfAutoHidesEmptyOnlineServersAndRetainsFailedServersInActiveFirstOrder() {
        val aItem = LibraryItem("a1", "主服片", ItemType.MOVIE, playbackPositionTicks = 200L, runTicks = 1000L, lastPlayedMs = 300L)
        val cItem = LibraryItem("c1", "朋友服片", ItemType.EPISODE, playbackPositionTicks = 400L, runTicks = 1000L, lastPlayedMs = 500L)
        val state = MainUiState(
            servers = listOf(serverB, serverA, serverC),
            activeServer = serverA,
            personal = PersonalState(
                historyByServer = mapOf(
                    serverA.id to PersonalServerFeedState(items = listOf(aItem), loaded = true, scope = serverA.cacheScope()),
                    serverB.id to PersonalServerFeedState(items = emptyList(), loaded = true, scope = serverB.cacheScope()),
                    serverC.id to PersonalServerFeedState(
                        items = emptyList(), loaded = true, errorMessage = "连接超时", retrying = false, scope = serverC.cacheScope(),
                    ),
                ),
            ),
        )
        val shelf = state.personalHistoryShelf()
        assertTrue(shelf.isMultiServer)
        assertEquals(listOf(serverA.id, serverC.id), shelf.sections.map { it.server.id })
        assertFalse("在线 0 条续播的服务器必须自动隐藏", shelf.sections.any { it.server.id == serverB.id })
        assertEquals(listOf("a1"), shelf.sections[0].cards.map { it.item.id })
        assertFalse(shelf.sections[0].isError)
        assertTrue(shelf.sections[1].isError)
        assertEquals("连接超时", shelf.sections[1].errorMessage)

        // 若主服在线 0 条而其他服有记录，则自动隐藏主服，只展示有记录的服务器
        val state2 = state.copy(
            personal = PersonalState(
                historyByServer = mapOf(
                    serverA.id to PersonalServerFeedState(items = emptyList(), loaded = true, scope = serverA.cacheScope()),
                    serverC.id to PersonalServerFeedState(items = listOf(cItem), loaded = true, scope = serverC.cacheScope()),
                ),
            ),
        )
        assertEquals(listOf(serverC.id), state2.personalHistoryShelf().sections.map { it.server.id })
    }

    @Test
    fun homeTabNeverTriggersCrossServerPersonalObservation() = runBlocking {
        val calls = CopyOnWriteArrayList<Request>()
        val repo = ServerRepository(FakeDao(), mockHttp { req ->
            calls += req
            200 to """{"Items":[]}"""
        })
        var state = MainUiState(servers = listOf(serverA, serverB), activeServer = serverA)
        observePersonalShelf(DashboardTab.HOME, repo, { state }) { state = it(state) }
        assertTrue("首页禁止发起跨服个人数据拉取", calls.isEmpty())
    }

    @Test
    fun historyObserverFetchesResumeOnlyAndPerServerRetryRecoversFailure() = runBlocking {
        val calls = CopyOnWriteArrayList<Request>()
        val bAttempt = AtomicInteger(0)
        var nowMs = 10_000L
        val repo = ServerRepository(FakeDao(), mockHttp { req ->
            calls += req
            when (req.url.host) {
                "a.test" -> 200 to """{"Items":[
                    {"Id":"m-unfinished","Name":"未看完电影","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":300,"LastPlayedDate":"2026-09-12T10:00:00Z"}},
                    {"Id":"m-played","Name":"已播完电影","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":true,"PlaybackPositionTicks":400,"LastPlayedDate":"2026-09-12T12:00:00Z"}},
                    {"Id":"m-full","Name":"进度满电影","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":1000,"LastPlayedDate":"2026-09-12T11:00:00Z"}}
                ]}"""
                "b.test" -> {
                    if (bAttempt.incrementAndGet() == 1) {
                        503 to "{}"
                    } else {
                        200 to """{"Items":[{"Id":"b-ep","Name":"跨服续播","Type":"Episode","RunTimeTicks":2000,"UserData":{"Played":false,"PlaybackPositionTicks":500,"LastPlayedDate":"2026-09-12T13:00:00Z"}}]}"""
                    }
                }
                else -> 200 to """{"Items":[]}"""
            }
        }, clockMs = { nowMs })
        var state = MainUiState(servers = listOf(serverB, serverA, serverC), activeServer = serverA)
        val job = launch {
            observePersonalShelf(DashboardTab.HISTORY, repo, { state }) { state = it(state) }
        }
        try {
            withTimeout(5_000) {
                while (state.personal.historyByServer.size < 3 ||
                    state.personal.historyByServer.values.any { it.loading }
                ) {
                    yield()
                }
            }
            // 严禁任何 IsPlayed 查询，只查 /Resume
            assertTrue(calls.all { it.url.encodedPath.endsWith("/Items/Resume") })
            assertTrue(calls.none { it.url.queryParameter("Filters") == "IsPlayed" })

            val shelfBeforeRetry = state.personalHistoryShelf()
            // serverA 排第一（仅保留未看完条目），serverB 失败保留，serverC 在线 0 条自动隐藏
            assertEquals(listOf(serverA.id, serverB.id), shelfBeforeRetry.sections.map { it.server.id })
            assertEquals(listOf("m-unfinished"), shelfBeforeRetry.sections[0].cards.map { it.item.id })
            assertTrue(shelfBeforeRetry.sections[1].isError)

            // 过 3 秒退避窗口后单服重试 serverB 立即恢复
            nowMs += 3_500L
            performRetryPersonalHistoryServer(serverB.id, repo, { state }) { state = it(state) }
            val shelfAfterRetry = state.personalHistoryShelf()
            assertEquals(listOf(serverA.id, serverB.id), shelfAfterRetry.sections.map { it.server.id })
            assertFalse(shelfAfterRetry.sections[1].isError)
            assertEquals(listOf("b-ep"), shelfAfterRetry.sections[1].cards.map { it.item.id })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun favoritesSplitMoviesAndSeriesPerServerAutoHideEmptyAndSupportPerServerRetry() = runBlocking {
        val bAttempt = AtomicInteger(0)
        var nowMs = 10_000L
        val repo = ServerRepository(FakeDao(), mockHttp { req ->
            when (req.url.host) {
                "a.test" -> 200 to """{"Items":[
                    {"Id":"s1","Name":"剧集甲","Type":"Series"},
                    {"Id":"m1","Name":"电影甲","Type":"Movie"},
                    {"Id":"m2","Name":"电影乙","Type":"Movie"}
                ]}"""
                "b.test" -> {
                    if (bAttempt.incrementAndGet() == 1) {
                        503 to "{}"
                    } else {
                        200 to """{"Items":[{"Id":"bs1","Name":"云端剧集","Type":"Series"}]}"""
                    }
                }
                else -> 200 to """{"Items":[]}"""
            }
        }, clockMs = { nowMs })
        var state = MainUiState(servers = listOf(serverB, serverA, serverC), activeServer = serverA)
        val job = launch {
            observePersonalShelf(DashboardTab.FAVORITES, repo, { state }) { state = it(state) }
        }
        try {
            withTimeout(5_000) {
                while (state.personal.favoritesByServer.size < 3 ||
                    state.personal.favoritesByServer.values.any { it.loading }
                ) {
                    yield()
                }
            }
            val shelf = state.personalFavoritesShelf()
            // serverA 置顶，serverB 失败保留，serverC 在线 0 收藏自动隐藏
            assertEquals(listOf(serverA.id, serverB.id), shelf.sections.map { it.server.id })
            val aRows = shelf.sections[0].rows
            assertEquals(listOf("电影", "剧集"), aRows.map { it.title })
            assertEquals(listOf("m1", "m2"), aRows[0].cards.map { it.item.id })
            assertEquals(listOf("s1"), aRows[1].cards.map { it.item.id })
            assertTrue(shelf.sections[1].isError)

            // 展开全屏「全部」网格目标按 (server, feed, itemType) 精准解析卡片
            val expandedMovies = state.personalExpandedGridCards(
                PersonalExpandedGridTarget(serverA, PersonalFeed.FAVORITES, ItemType.MOVIE, "家里NAS · 电影"),
            )
            assertEquals(listOf("m1", "m2"), expandedMovies.map { it.item.id })

            // 过退避窗口后重试 serverB 仅展示非空「剧集」行（自动跳过空「电影」行）
            nowMs += 3_500L
            performRetryPersonalFavoritesServer(serverB.id, repo, { state }) { state = it(state) }
            val recovered = state.personalFavoritesShelf()
            assertEquals(listOf(serverA.id, serverB.id), recovered.sections.map { it.server.id })
            assertEquals(listOf("剧集"), recovered.sections[1].rows.map { it.title })
            assertEquals(listOf("bs1"), recovered.sections[1].rows[0].cards.map { it.item.id })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun libraryRecencyOrderingPromotesRecentViewsIntoDrawerTopFiveWhenOverSix() {
        val views = (1..9).map { MediaLibraryView("v$it", "媒体库$it") }

        // <=6 个库全部原序展示，不产生溢出项
        val smallPreview = selectDrawerLibraryViews(views.take(6), listOf("v6", "v4"))
        assertEquals(views.take(6).map { it.id }, smallPreview.visibleViews.map { it.id })
        assertEquals(0, smallPreview.overflowCount)

        // >6 个库将最近打开置顶进前 5，剩余统计为 overflowCount
        val recent = prependRecentLibraryViewId(
            prependRecentLibraryViewId(listOf("stale-id"), "v7"),
            "v9",
        )
        assertEquals(listOf("v9", "v7", "stale-id"), recent)
        val preview = selectDrawerLibraryViews(views, recent)
        assertEquals(listOf("v9", "v7", "v1", "v2", "v3"), preview.visibleViews.map { it.id })
        assertEquals(4, preview.overflowCount)

        val state = MainUiState(
            servers = listOf(serverA),
            activeServer = serverA,
            libraryViews = views,
            recentLibraryViewIds = mapOf(serverA.id to recent),
        )
        assertEquals(
            listOf("v9", "v7", "v1", "v2", "v3", "v4", "v5", "v6", "v8"),
            state.orderedServerLibraries(serverA.id).views.map { it.id },
        )
    }

    @Test
    fun crossServerLibrariesLoaderCachesAndRetriesFailedServerIndependently() = runBlocking {
        val bAttempt = AtomicInteger(0)
        var nowMs = 10_000L
        val repo = ServerRepository(FakeDao(), mockHttp { req ->
            when (req.url.host) {
                "b.test" -> if (bAttempt.incrementAndGet() == 1) 503 to "{}"
                else 200 to """{"Items":[{"Id":"bv1","Name":"云端电影","CollectionType":"movies"}]}"""
                else -> 200 to """{"Items":[{"Id":"av1","Name":"本地电影","CollectionType":"movies"}]}"""
            }
        }, clockMs = { nowMs })
        val localViews = listOf(MediaLibraryView("av1", "本地电影", "movies"))
        var state = MainUiState(
            servers = listOf(serverA, serverB),
            activeServer = serverA,
            libraryViews = localViews,
        )
        performLoadAllServerLibraries(repo, { state }) { state = it(state) }
        assertEquals(localViews, state.rawServerLibraries(serverA.id).views)
        assertTrue(state.rawServerLibraries(serverB.id).error != null)

        nowMs += 3_500L
        performRetryServerLibraries(serverB.id, repo, { state }) { state = it(state) }
        assertNull(state.rawServerLibraries(serverB.id).error)
        assertEquals(listOf("bv1"), state.rawServerLibraries(serverB.id).views.map { it.id })
    }

    @Test
    fun detailsOriginLabelAndSearchMultiServerGatesBehaveAsSpecified() {
        assertNull(formatDetailsCrossServerOriginLabel(serverA, serverA))
        assertNull(formatDetailsCrossServerOriginLabel(null, serverA))
        assertEquals("来自 云端Emby", formatDetailsCrossServerOriginLabel(serverB, serverA))
        assertEquals("第 1 季 · 第 2 集 · 来自 云端Emby", combineDetailsEyebrowText("第 1 季 · 第 2 集", "来自 云端Emby"))
        assertEquals("来自 云端Emby", combineDetailsEyebrowText(null, "来自 云端Emby"))
        assertEquals("共 2 季", combineDetailsEyebrowText("共 2 季", null))

        // 单服隐藏控制行与角标；多服仅在跨服开+全部服务器范围时显示角标
        assertFalse(shouldShowSearchMultiServerRow(listOf(serverA)))
        assertTrue(shouldShowSearchMultiServerRow(listOf(serverA, serverB)))
        assertFalse(shouldShowSearchCardServerBadge(listOf(serverA), crossServerSearch = true, searchServerScopeId = null))
        assertFalse(shouldShowSearchCardServerBadge(listOf(serverA, serverB), crossServerSearch = false, searchServerScopeId = null))
        assertFalse(shouldShowSearchCardServerBadge(listOf(serverA, serverB), crossServerSearch = true, searchServerScopeId = serverB.id))
        assertTrue(shouldShowSearchCardServerBadge(listOf(serverA, serverB), crossServerSearch = true, searchServerScopeId = null))
    }

    @Test
    fun searchCoordinatorRespectsSingleServerScopeOverride() = runBlocking {
        val hitHosts = CopyOnWriteArrayList<String>()
        val repo = ServerRepository(FakeDao(), mockHttp { req ->
            hitHosts += req.url.host
            200 to """{"Items":[{"Id":"hit-${req.url.host}","Name":"沙丘","Type":"Movie"}]}"""
        })
        var state = MainUiState(
            servers = listOf(serverA, serverB),
            activeServer = serverA,
            searchServerScopeId = serverB.id,
        )
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { error("unused") },
            settingsState = { AppSettingsStore.Settings(searchSource = "媒体库", crossServerSearch = true) },
            scope = this,
            readState = { state },
            updateState = { state = it(state) },
            currentEpoch = { 1L },
            serverTimeoutMs = 3_000L,
        )
        coordinator.search("沙丘")
        coroutineContext.job.children.toList().joinAll()

        assertEquals(listOf("b.test"), hitHosts)
        assertEquals(listOf(serverB.id), state.crossServerSearchGroups.map { it.server.id })
        assertEquals(listOf("hit-b.test"), state.serverSearchResults.map { it.id })
    }

    @Test
    fun searchClearsStaleCrossServerResultsOnScopeChangeAndResetsScopeOnClear() = runBlocking {
        val gateA = CountDownLatch(1)
        val aStarted = CountDownLatch(1)
        var blockA = false
        var crossServer = true
        val repo = ServerRepository(FakeDao(), mockHttp { req ->
            if (req.url.host == "a.test" && blockA) {
                aStarted.countDown()
                gateA.await(5, TimeUnit.SECONDS)
            }
            200 to """{"Items":[{"Id":"hit-${req.url.host}","Name":"沙丘","Type":"Movie"}]}"""
        })
        var state = MainUiState(
            servers = listOf(serverA, serverB),
            activeServer = serverA,
        )
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { error("unused") },
            settingsState = { AppSettingsStore.Settings(searchSource = "媒体库", crossServerSearch = crossServer) },
            scope = this,
            readState = { state },
            updateState = { state = it(state) },
            currentEpoch = { 1L },
            serverTimeoutMs = 3_000L,
        )
        try {
            coordinator.search("沙丘")
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("hit-a.test", "hit-b.test"), state.serverSearchResults.map { it.id })

            // 关闭跨服搜索并强刷时，必须在 a.test 返回前立刻清空旧跨服结果，避免把 b.test 条目误当本服点击
            crossServer = false
            blockA = true
            coordinator.search("沙丘", force = true)
            withTimeout(3_000L) {
                while (aStarted.count != 0L) delay(5)
            }
            assertTrue("切换跨服开关后必须立刻清空旧的跨服搜索结果", state.serverSearchResults.isEmpty())
            assertTrue(state.crossServerSearchGroups.isEmpty())
            gateA.countDown()
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("hit-a.test"), state.serverSearchResults.map { it.id })

            // 清空搜索时同步重置单服范围
            state = state.copy(searchServerScopeId = serverB.id)
            coordinator.clearSearch()
            assertNull(state.searchServerScopeId)
            assertTrue(state.serverSearchResults.isEmpty())
        } finally {
            gateA.countDown()
        }
    }

    @Test
    fun personalHistoryRevisionCoalescesDoubleBumpAndPreservesFailedServer() = runBlocking {
        val resumeHits = ConcurrentHashMap<String, AtomicInteger>()
        val repo = ServerRepository(FakeDao(), mockHttp { req ->
            when {
                req.url.encodedPath.contains("/PlayedItems/") -> 200 to "{}"
                req.url.host == "c.test" -> {
                    resumeHits.computeIfAbsent("c.test") { AtomicInteger() }.incrementAndGet()
                    503 to "{}"
                }
                else -> {
                    resumeHits.computeIfAbsent(req.url.host) { AtomicInteger() }.incrementAndGet()
                    200 to """{"Items":[{"Id":"m-${req.url.host}","Name":"未看完","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":250,"LastPlayedDate":"2026-09-12T10:00:00Z"}}]}"""
                }
            }
        })
        var state = MainUiState(servers = listOf(serverA, serverB, serverC), activeServer = serverA)
        val job = launch {
            observePersonalShelf(
                tab = DashboardTab.HISTORY,
                repo = repo,
                read = { state },
                revisionDebounceMs = 80L,
            ) { state = it(state) }
        }
        try {
            withTimeout(5_000) {
                while (state.personal.historyByServer.size < 3 ||
                    state.personal.historyByServer.values.any { it.loading }
                ) yield()
            }
            assertEquals(1, resumeHits["a.test"]?.get())
            assertEquals(1, resumeHits["b.test"]?.get())
            assertEquals(1, resumeHits["c.test"]?.get())
            assertEquals("连接失败", state.personal.historyByServer[serverC.id]?.errorMessage)

            // 模拟 removeFromResume 对 serverA 连续两次 setPlayed (true -> false)
            assertTrue(repo.setPlayed(serverA, "m-a.test", true))
            assertTrue(repo.setPlayed(serverA, "m-a.test", false))

            withTimeout(5_000) {
                while ((resumeHits["a.test"]?.get() ?: 0) < 2 ||
                    state.personal.historyByServer[serverA.id]?.loading == true
                ) delay(15)
            }
            delay(150)

            // 两次连续修订合并为仅 1 次 serverA 刷新，serverB 未被误刷，失败服 serverC 错误态始终保留
            assertEquals(2, resumeHits["a.test"]?.get())
            assertEquals(1, resumeHits["b.test"]?.get())
            assertEquals(1, resumeHits["c.test"]?.get())
            assertEquals("连接失败", state.personal.historyByServer[serverC.id]?.errorMessage)
            assertFalse(state.personal.historyByServer[serverC.id]?.loading == true)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun parsesFractionalServerLastPlayedDatesAcrossJellyfinAndEmby() {
        for (emby in listOf(true, false)) {
            val parser = LibraryItemParser("https://a.test", null, emby)
            fun parse(date: String) = parser.mapItem(Json.parseToJsonElement(
                """{"Id":"42","Type":"Movie","UserData":{"LastPlayedDate":"$date"}}"""
            ).jsonObject)
            val item = parse("2026-01-01T16:01:00.1234567Z")
            assertEquals(Instant.parse("2026-01-01T16:01:00.123Z").toEpochMilli(), item.lastPlayedMs)
            assertNull(parse("invalid").lastPlayedMs)
        }
    }
}
