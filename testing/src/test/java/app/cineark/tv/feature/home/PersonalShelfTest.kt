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
import kotlinx.coroutines.CompletableDeferred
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
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.applyIsolatedAccountMode
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyRouteFailover
import app.cineark.tv.feature.state.commitHomeSnapshot
import app.cineark.tv.feature.details.combineDetailsEyebrowText
import app.cineark.tv.feature.main.PersonalShelfCoordinator
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.details.formatDetailsCrossServerOriginLabel
import app.cineark.tv.feature.search.shouldShowSearchCardServerBadge
import app.cineark.tv.feature.search.shouldShowSearchMultiServerRow
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.server.isUnfinishedResumeItem
import app.cineark.tv.feature.server.filterAndSortResumeItems
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.resolveFavoriteTargetItem
import app.cineark.tv.feature.state.PersonalServerFeedState
import app.cineark.tv.feature.state.PersonalState
import app.cineark.tv.feature.state.PersonalExpandedGridTarget
import app.cineark.tv.feature.state.selectDrawerLibraryViews
import app.cineark.tv.feature.state.prependRecentLibraryViewId
import app.cineark.tv.feature.state.toAccountState
import app.cineark.tv.feature.state.toPersonalState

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
        val store = MainStateStore(state)
        observePersonalShelf(
            tab = DashboardTab.HOME,
            repo = repo,
            readAccount = { store.accountState.value },
            readPersonal = { store.personalState.value },
            updatePersonal = store::updatePersonal,
        )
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
        val store = MainStateStore(MainUiState(servers = listOf(serverB, serverA, serverC), activeServer = serverA))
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
                while (store.value.personal.historyByServer.size < 3 ||
                    store.value.personal.historyByServer.values.any { it.loading }
                ) {
                    yield()
                }
            }
            // 严禁任何 IsPlayed 查询，仅查 /Items/Resume 与 /Shows/NextUp
            assertTrue(calls.all { it.url.encodedPath.endsWith("/Items/Resume") || it.url.encodedPath.endsWith("/Shows/NextUp") })
            assertTrue(calls.none { it.url.queryParameter("Filters") == "IsPlayed" })

            val shelfBeforeRetry = store.value.personalHistoryShelf()
            // serverA 排第一（仅保留未看完条目），serverB 失败保留，serverC 在线 0 条自动隐藏
            assertEquals(listOf(serverA.id, serverB.id), shelfBeforeRetry.sections.map { it.server.id })
            assertEquals(listOf("m-unfinished"), shelfBeforeRetry.sections[0].cards.map { it.item.id })
            assertTrue(shelfBeforeRetry.sections[1].isError)

            // 过 3 秒退避窗口后单服重试 serverB 立即恢复
            nowMs += 3_500L
            performRetryPersonalHistoryServer(
                serverId = serverB.id,
                repo = repo,
                readAccount = { store.accountState.value },
                readPersonal = { store.personalState.value },
                updatePersonal = store::updatePersonal,
            )
            val shelfAfterRetry = store.value.personalHistoryShelf()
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
                    {"Id":"e1","Name":"第 1 集","Type":"Episode"},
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
                else -> 200 to """{"Items":[{"Id":"ce1","Name":"仅分集收藏","Type":"Episode"}]}"""
            }
        }, clockMs = { nowMs })
        val store = MainStateStore(MainUiState(servers = listOf(serverB, serverA, serverC), activeServer = serverA))
        val job = launch {
            observePersonalShelf(
                tab = DashboardTab.FAVORITES,
                repo = repo,
                readAccount = { store.accountState.value },
                readPersonal = { store.personalState.value },
                updatePersonal = store::updatePersonal,
            )
        }
        try {
            withTimeout(5_000) {
                while (store.value.personal.favoritesByServer.size < 3 ||
                    store.value.personal.favoritesByServer.values.any { it.loading }
                ) {
                    yield()
                }
            }
            val shelf = store.value.personalFavoritesShelf()
            // serverA 置顶，serverB 失败保留，serverC 在线 0 收藏自动隐藏
            assertEquals(listOf(serverA.id, serverB.id), shelf.sections.map { it.server.id })
            val aRows = shelf.sections[0].rows
            assertEquals(listOf("电影", "剧集"), aRows.map { it.title })
            assertEquals(listOf("m1", "m2"), aRows[0].cards.map { it.item.id })
            assertEquals(listOf("s1"), aRows[1].cards.map { it.item.id })
            assertTrue(shelf.sections[1].isError)

            // 展开全屏「全部」网格目标按 (server, feed, itemType) 精准解析卡片
            val expandedMovies = store.value.personalExpandedGridCards(
                PersonalExpandedGridTarget(serverA, PersonalFeed.FAVORITES, ItemType.MOVIE, "家里NAS · 电影"),
            )
            assertEquals(listOf("m1", "m2"), expandedMovies.map { it.item.id })

            // 过退避窗口后重试 serverB 仅展示非空「剧集」行（自动跳过空「电影」行）
            nowMs += 3_500L
            performRetryPersonalFavoritesServer(
                serverId = serverB.id,
                repo = repo,
                readAccount = { store.accountState.value },
                readPersonal = { store.personalState.value },
                updatePersonal = store::updatePersonal,
            )
            val recovered = store.value.personalFavoritesShelf()
            assertEquals(listOf(serverA.id, serverB.id), recovered.sections.map { it.server.id })
            assertEquals(listOf("剧集"), recovered.sections[1].rows.map { it.title })
            assertEquals(listOf("bs1"), recovered.sections[1].rows[0].cards.map { it.item.id })
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun resolveFavoriteTargetPromotesEpisodeToParentSeries() {
        val episode = LibraryItem(
            id = "ep-1",
            name = "第 1 集",
            type = ItemType.EPISODE,
            seriesId = "series-99",
            seriesName = "药屋少女的呢喃",
            parentIndexNumber = 1,
            indexNumber = 1,
            playbackPositionTicks = 120_000_000L,
            runTicks = 1_440_000_000L,
        )
        val promoted = resolveFavoriteTargetItem(episode)
        assertEquals("series-99", promoted.id)
        assertEquals(ItemType.SERIES, promoted.type)
        assertEquals("药屋少女的呢喃", promoted.name)
        assertEquals(null, promoted.seriesId)
        assertEquals(null, promoted.playbackPositionTicks)

        val movie = LibraryItem(id = "mov-1", name = "奥本海默", type = ItemType.MOVIE)
        assertEquals(movie, resolveFavoriteTargetItem(movie))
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
        val store = MainStateStore(
            MainUiState(
                servers = listOf(serverA, serverB),
                activeServer = serverA,
                libraryViews = localViews,
            ),
        )
        performLoadAllServerLibraries(
            repo = repo,
            readAccount = { store.accountState.value },
            readPersonal = { store.personalState.value },
            readHomeLibraryViews = { store.homeState.value.libraryViews },
            updatePersonal = store::updatePersonal,
            updateHomeLibraryViews = { views -> store.updateHome { it.copy(libraryViews = views) } },
        )
        assertEquals(localViews, store.value.rawServerLibraries(serverA.id).views)
        assertTrue(store.value.rawServerLibraries(serverB.id).error != null)

        nowMs += 3_500L
        performRetryServerLibraries(
            serverId = serverB.id,
            repo = repo,
            readAccount = { store.accountState.value },
            readPersonal = { store.personalState.value },
            readHomeLibraryViews = { store.homeState.value.libraryViews },
            updatePersonal = store::updatePersonal,
            updateHomeLibraryViews = { views -> store.updateHome { it.copy(libraryViews = views) } },
        )
        assertNull(store.value.rawServerLibraries(serverB.id).error)
        assertEquals(listOf("bv1"), store.value.rawServerLibraries(serverB.id).views.map { it.id })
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
        val store = MainStateStore(
            MainUiState(
                servers = listOf(serverA, serverB),
                activeServer = serverA,
                searchServerScopeId = serverB.id,
            ),
        )
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { error("unused") },
            settingsState = { AppSettingsStore.Settings(searchSource = "媒体库", crossServerSearch = true) },
            scope = this,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L },
            serverTimeoutMs = 3_000L,
        )
        coordinator.search("沙丘")
        coroutineContext.job.children.toList().joinAll()

        assertEquals(listOf("b.test"), hitHosts)
        assertEquals(listOf(serverB.id), store.value.crossServerSearchGroups.map { it.server.id })
        assertEquals(listOf("hit-b.test"), store.value.serverSearchResults.map { it.id })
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
        val store = MainStateStore(
            MainUiState(
                servers = listOf(serverA, serverB),
                activeServer = serverA,
            ),
        )
        val coordinator = CrossServerAndSearchCoordinator(
            serverRepository = { repo },
            metadataRepository = { error("unused") },
            settingsState = { AppSettingsStore.Settings(searchSource = "媒体库", crossServerSearch = crossServer) },
            scope = this,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L },
            serverTimeoutMs = 3_000L,
        )
        try {
            coordinator.search("沙丘")
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("hit-a.test", "hit-b.test"), store.value.serverSearchResults.map { it.id })

            // 关闭跨服搜索并强刷时，必须在 a.test 返回前立刻清空旧跨服结果，避免把 b.test 条目误当本服点击
            crossServer = false
            blockA = true
            coordinator.search("沙丘", force = true)
            withTimeout(3_000L) {
                while (aStarted.count != 0L) delay(5)
            }
            assertTrue("切换跨服开关后必须立刻清空旧的跨服搜索结果", store.value.serverSearchResults.isEmpty())
            assertTrue(store.value.crossServerSearchGroups.isEmpty())
            gateA.countDown()
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("hit-a.test"), store.value.serverSearchResults.map { it.id })

            // 清空搜索时同步重置单服范围
            store.updateSearch { it.copy(searchServerScopeId = serverB.id) }
            coordinator.clearSearch()
            assertNull(store.value.searchServerScopeId)
            assertTrue(store.value.serverSearchResults.isEmpty())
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
                    if (req.url.encodedPath.endsWith("/Items/Resume")) {
                        resumeHits.computeIfAbsent(req.url.host) { AtomicInteger() }.incrementAndGet()
                    }
                    200 to """{"Items":[{"Id":"m-${req.url.host}","Name":"未看完","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":250,"LastPlayedDate":"2026-09-12T10:00:00Z"}}]}"""
                }
            }
        })
        val store = MainStateStore(MainUiState(servers = listOf(serverA, serverB, serverC), activeServer = serverA))
        val job = launch {
            observePersonalShelf(
                tab = DashboardTab.HISTORY,
                repo = repo,
                readAccount = { store.accountState.value },
                readPersonal = { store.personalState.value },
                revisionDebounceMs = 80L,
                updatePersonal = store::updatePersonal,
            )
        }
        try {
            withTimeout(5_000) {
                while (store.value.personal.historyByServer.size < 3 ||
                    store.value.personal.historyByServer.values.any { it.loading }
                ) yield()
            }
            assertEquals(1, resumeHits["a.test"]?.get())
            assertEquals(1, resumeHits["b.test"]?.get())
            assertEquals(1, resumeHits["c.test"]?.get())
            assertEquals("连接失败", store.value.personal.historyByServer[serverC.id]?.errorMessage)

            // 模拟 removeFromResume 对 serverA 连续两次 setPlayed (true -> false)
            assertTrue(repo.setPlayed(serverA, "m-a.test", true))
            assertTrue(repo.setPlayed(serverA, "m-a.test", false))

            withTimeout(5_000) {
                while ((resumeHits["a.test"]?.get() ?: 0) < 2 ||
                    store.value.personal.historyByServer[serverA.id]?.loading == true
                ) delay(15)
            }
            delay(150)

            // 两次连续修订合并为仅 1 次 serverA 刷新，serverB 未被误刷，失败服 serverC 错误态始终保留
            assertEquals(2, resumeHits["a.test"]?.get())
            assertEquals(1, resumeHits["b.test"]?.get())
            assertEquals(1, resumeHits["c.test"]?.get())
            assertEquals("连接失败", store.value.personal.historyByServer[serverC.id]?.errorMessage)
            assertFalse(store.value.personal.historyByServer[serverC.id]?.loading == true)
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

    @Test
    fun domainSliceProjectionsMatchLegacyMainUiStateHelpersAcrossAllEntryPoints() {
        val warmResume = LibraryItem("w1", "主服热续播", ItemType.MOVIE, playbackPositionTicks = 200L, runTicks = 1000L, lastPlayedMs = 500L)
        val bResume = LibraryItem("b1", "云端续播", ItemType.EPISODE, playbackPositionTicks = 300L, runTicks = 1000L, lastPlayedMs = 600L)
        val favMovie = LibraryItem("fm1", "收藏电影", ItemType.MOVIE)
        val favSeries = LibraryItem("fs1", "收藏剧集", ItemType.SERIES)
        val views = (1..8).map { MediaLibraryView("v$it", "媒体库$it") }
        val recent = listOf("v8", "v5")
        val state = MainUiState(
            servers = listOf(serverB, unauthed, serverA, serverC),
            activeServer = serverA,
            isolatedAccountMode = false,
            resumeItems = listOf(warmResume),
            favorites = listOf(favMovie, favSeries),
            libraryViews = views,
            recentLibraryViewIds = mapOf(serverA.id to recent),
            personal = PersonalState(
                historyByServer = mapOf(
                    serverA.id to PersonalServerFeedState(items = emptyList(), loaded = false, loading = true, scope = "stale-scope"),
                    serverB.id to PersonalServerFeedState(items = listOf(bResume), loaded = true, loading = true, scope = serverB.cacheScope()),
                    serverC.id to PersonalServerFeedState(items = emptyList(), loaded = true, errorMessage = "连接超时", scope = serverC.cacheScope()),
                ),
                favoritesByServer = mapOf(
                    serverB.id to PersonalServerFeedState(items = listOf(favSeries), loaded = true, scope = serverB.cacheScope()),
                    serverC.id to PersonalServerFeedState(items = emptyList(), loaded = true, scope = serverC.cacheScope()),
                ),
            ),
        )
        val accountState = state.toAccountState()
        val personalState = state.toPersonalState()

        // 1) personalServers（含隔离模式）
        assertEquals(state.personalServers(), accountState.personalServers())
        val isolatedState = state.copy(isolatedAccountMode = true)
        assertEquals(isolatedState.personalServers(), isolatedState.toAccountState().personalServers())
        assertEquals(listOf(serverA), isolatedState.toAccountState().personalServers())

        // 2) personalHistoryShelf（含主服热回退、scope 失配忽略、空服隐藏、失败服保留、loading 聚合）
        val sliceHistory = personalHistoryShelf(accountState, personalState, state.resumeItems)
        assertEquals(state.personalHistoryShelf(), sliceHistory)
        assertTrue(sliceHistory.loading)
        assertEquals(listOf(serverA.id, serverB.id, serverC.id), sliceHistory.sections.map { it.server.id })
        assertEquals(listOf("w1"), sliceHistory.sections[0].cards.map { it.item.id })
        assertTrue(sliceHistory.sections[2].isError)

        // 3) personalFavoritesShelf（含主服 personalState.favorites 热回退、空服隐藏）
        val sliceFavs = personalFavoritesShelf(accountState, personalState)
        assertEquals(state.personalFavoritesShelf(), sliceFavs)
        assertEquals(listOf(serverA.id, serverB.id), sliceFavs.sections.map { it.server.id })
        assertEquals(listOf("电影", "剧集"), sliceFavs.sections[0].rows.map { it.title })

        // 4) personalExpandedGridCards（RESUME / FAVORITES 带与不带 itemType）
        val resumeTarget = PersonalExpandedGridTarget(serverB, PersonalFeed.RESUME, null, "续播")
        val favTypedTarget = PersonalExpandedGridTarget(serverA, PersonalFeed.FAVORITES, ItemType.MOVIE, "电影")
        val favAllTarget = PersonalExpandedGridTarget(serverA, PersonalFeed.FAVORITES, null, "全部收藏")
        assertEquals(state.personalExpandedGridCards(resumeTarget), personalExpandedGridCards(resumeTarget, accountState, personalState, state.resumeItems))
        assertEquals(state.personalExpandedGridCards(favTypedTarget), personalExpandedGridCards(favTypedTarget, accountState, personalState, state.resumeItems))
        assertEquals(state.personalExpandedGridCards(favAllTarget), personalExpandedGridCards(favAllTarget, accountState, personalState, state.resumeItems))
        assertEquals(listOf("fm1", "fs1"), personalExpandedGridCards(favAllTarget, accountState, personalState, state.resumeItems).map { it.item.id })

        // 5) rawServerLibraries & orderedServerLibraries（fallbackLibraryViews 回退与 >6 库置顶）
        assertEquals(state.rawServerLibraries(serverA.id), rawServerLibraries(serverA.id, accountState, personalState, state.libraryViews))
        assertEquals(state.orderedServerLibraries(serverA.id), orderedServerLibraries(serverA.id, accountState, personalState, state.libraryViews))
        assertEquals(
            listOf("v8", "v5", "v1", "v2", "v3", "v4", "v6", "v7"),
            orderedServerLibraries(serverA.id, accountState, personalState, state.libraryViews).views.map { it.id },
        )
    }

    @Test
    fun collectLatestCancellationRecoversSlowServerInHistoryAndFavoritesObservers() = runBlocking {
        val bHistoryPass = AtomicInteger(0)
        val bHistoryEntered = CompletableDeferred<Unit>()
        val releaseBHistory = CompletableDeferred<Unit>()
        val bFavPass = AtomicInteger(0)
        val bFavEntered = CompletableDeferred<Unit>()
        val releaseBFav = CompletableDeferred<Unit>()

        val repo = ServerRepository(
            FakeDao(),
            mockHttp { req ->
                val host = req.url.host
                val path = req.url.encodedPath
                when {
                    host == "a.test" && path.endsWith("/Items/Resume") ->
                        200 to """{"Items":[{"Id":"h-a","Name":"A续播","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":200,"LastPlayedDate":"2026-09-12T10:00:00Z"}}]}"""
                    host == "b.test" && path.endsWith("/Items/Resume") -> {
                        val pass = bHistoryPass.incrementAndGet()
                        if (pass == 1) {
                            bHistoryEntered.complete(Unit)
                            runBlocking { releaseBHistory.await() }
                        }
                        200 to """{"Items":[{"Id":"h-b","Name":"B续播","Type":"Movie","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":300,"LastPlayedDate":"2026-09-12T11:00:00Z"}}]}"""
                    }
                    host == "a.test" && path.endsWith("/Items") ->
                        200 to """{"Items":[{"Id":"f-a","Name":"A收藏","Type":"Movie","UserData":{"IsFavorite":true}}]}"""
                    host == "b.test" && path.endsWith("/Items") -> {
                        val pass = bFavPass.incrementAndGet()
                        if (pass == 1) {
                            bFavEntered.complete(Unit)
                            runBlocking { releaseBFav.await() }
                        }
                        200 to """{"Items":[{"Id":"f-b","Name":"B收藏","Type":"Movie","UserData":{"IsFavorite":true}}]}"""
                    }
                    else -> 200 to """{"Items":[]}"""
                }
            },
        )

        // 1) 历史页：A 完成后触发 libraryRevisions[A] 取消首轮仍在等待 B 的 collectLatest；重入后 B 必须重新拉取并收口 loaded=true
        val histStore = MainStateStore(MainUiState(servers = listOf(serverA, serverB), activeServer = serverA))
        val histJob = launch {
            observePersonalShelf(
                tab = DashboardTab.HISTORY,
                repo = repo,
                readAccount = { histStore.accountState.value },
                readPersonal = { histStore.personalState.value },
                revisionDebounceMs = 0L,
                updatePersonal = histStore::updatePersonal,
            )
        }
        try {
            withTimeout(3_000L) {
                bHistoryEntered.await()
                while (histStore.value.personal.historyByServer[serverA.id]?.loaded != true) delay(5)
            }
            // A 已完成而 B 仍在首轮挂起：制造 A 的修订事件打断首轮 collectLatest
            assertTrue(repo.setPlayed(serverA, "h-a", true))
            delay(50)
            releaseBHistory.complete(Unit)
            withTimeout(4_000L) {
                while (histStore.value.personal.historyByServer[serverB.id]?.loaded != true ||
                    histStore.value.personal.historyByServer[serverB.id]?.loading == true ||
                    histStore.value.personal.historyByServer[serverA.id]?.loading == true
                ) delay(10)
            }
            assertEquals(listOf("h-b"), histStore.value.personal.historyByServer[serverB.id]?.items?.map { it.id })
            assertFalse(histStore.value.personal.historyByServer[serverB.id]?.loading == true)
        } finally {
            releaseBHistory.complete(Unit)
            histJob.cancelAndJoin()
        }

        // 2) 收藏页：同样验证 .collectLatest 取消后 B 仍会重新拉取并收口 loaded=true
        val favStore = MainStateStore(MainUiState(servers = listOf(serverA, serverB), activeServer = serverA))
        val favJob = launch {
            observePersonalShelf(
                tab = DashboardTab.FAVORITES,
                repo = repo,
                readAccount = { favStore.accountState.value },
                readPersonal = { favStore.personalState.value },
                revisionDebounceMs = 0L,
                updatePersonal = favStore::updatePersonal,
            )
        }
        try {
            withTimeout(3_000L) {
                bFavEntered.await()
                while (favStore.value.personal.favoritesByServer[serverA.id]?.loaded != true) delay(5)
            }
            assertTrue(repo.setPlayed(serverA, "f-a", true))
            delay(50)
            releaseBFav.complete(Unit)
            withTimeout(4_000L) {
                while (favStore.value.personal.favoritesByServer[serverB.id]?.loaded != true ||
                    favStore.value.personal.favoritesByServer[serverB.id]?.loading == true ||
                    favStore.value.personal.favoritesByServer[serverA.id]?.loading == true
                ) delay(10)
            }
            assertEquals(listOf("f-b"), favStore.value.personal.favoritesByServer[serverB.id]?.items?.map { it.id })
            assertFalse(favStore.value.personal.favoritesByServer[serverB.id]?.loading == true)
        } finally {
            releaseBFav.complete(Unit)
            favJob.cancelAndJoin()
        }
    }

    @Test
    fun removePersonalFavoriteFailureRevertsLocalFavoriteOverride() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("personal_fav_revert").toFile()
        try {
            val testApp = object : android.app.Application() {
                override fun getFilesDir(): java.io.File = dir
                override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences =
                    throw UnsupportedOperationException("unused")
            }
            val repo = ServerRepository(
                FakeDao(),
                mockHttp { req ->
                    when {
                        req.method == "DELETE" -> 500 to "{}"
                        else -> 200 to """{"Items":[]}"""
                    }
                },
            )
            val store = MainStateStore(MainUiState(servers = listOf(serverA), activeServer = serverA))
            val reverted = CopyOnWriteArrayList<Pair<String, String>>()
            val coordinator = PersonalShelfCoordinator(
                appContext = testApp,
                serverRepository = { repo },
                scope = this,
                readAccount = { store.accountState.value },
                readPersonal = { store.personalState.value },
                readHomeLibraryViews = { store.homeState.value.libraryViews },
                updatePersonal = store::updatePersonal,
                updateHomeLibraryViews = { views -> store.updateHome { it.copy(libraryViews = views) } },
                applyFavoriteRemovedLocally = { _, _, _ -> },
                currentAccountEpoch = { 1L },
                revertFavoriteOverrideLocally = { sid, iid -> reverted += sid to iid },
            )
            coordinator.removePersonalFavorite(PersonalCard(serverA, LibraryItem("fav-1", "Fav", ItemType.MOVIE)))
            withTimeout(3_000L) {
                while (reverted.isEmpty()) delay(10)
            }
            assertEquals(listOf(serverA.id to "fav-1"), reverted.toList())
        } finally {
            coroutineContext.job.children.toList().joinAll()
            dir.deleteRecursively()
        }
    }
}
