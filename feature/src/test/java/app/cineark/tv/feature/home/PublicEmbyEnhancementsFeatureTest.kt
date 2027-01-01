package app.cineark.tv.feature.home

import android.app.Application
import android.content.SharedPreferences
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.account.AccountAndRouteCoordinator
import app.cineark.tv.feature.details.buildEpisodeRangeBuckets
import app.cineark.tv.feature.details.findEpisodeBucketIndex
import app.cineark.tv.feature.details.orderEpisodesForDisplay
import app.cineark.tv.feature.library.LibraryBrowseCoordinator
import app.cineark.tv.feature.library.LibraryQuery
import app.cineark.tv.feature.library.LibrarySortBy
import app.cineark.tv.feature.library.LibraryStatusFilter
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.PersonalServerFeedState
import app.cineark.tv.feature.state.PersonalState
import app.cineark.tv.feature.state.applyIsolatedAccountMode
import app.cineark.tv.feature.state.applyItemPlayedLocally
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyRouteFailover
import app.cineark.tv.feature.state.commitHomeSnapshot
import app.cineark.tv.feature.state.personalHistoryShelf
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PublicEmbyEnhancementsFeatureTest {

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

    private fun testApp(dir: File): Application = object : Application() {
        override fun getFilesDir(): File = dir
        override fun getCacheDir(): File = dir
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            throw UnsupportedOperationException("unused")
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

    // [B1] 合集 / 文件夹 / 播放列表多级点击下钻与返回键快照恢复
    @Test
    fun libraryBrowseCoordinatorSupportsMultiLevelContainerDrillDownAndPopRestore() = runBlocking {
        val dir = Files.createTempDirectory("cineark_b1_test").toFile()
        try {
            val srv = MediaServer("s1", "公益服", "https://emby.test", ServerType.EMBY, "tok", "u1")
            val store = MainStateStore(MainUiState(servers = listOf(srv), activeServer = srv))
            val http = mockHttp { req ->
                val path = req.url.encodedPath
                val parentId = req.url.queryParameter("ParentId")
                when {
                    path.contains("/Playlists/pl-1/Items") -> 200 to """{
                        "TotalRecordCount": 1,
                        "Items": [{"Id": "m-pl", "Name": "歌单电影", "Type": "Movie"}]
                    }"""
                    parentId == "view-root" -> 200 to """{
                        "TotalRecordCount": 2,
                        "Items": [
                            {"Id": "box-1", "Name": "指环王三部曲", "Type": "BoxSet", "IsFolder": true},
                            {"Id": "pl-1", "Name": "年度片单", "Type": "Playlist", "IsFolder": true}
                        ]
                    }"""
                    parentId == "box-1" -> 200 to """{
                        "TotalRecordCount": 2,
                        "Items": [
                            {"Id": "lotr-1", "Name": "护戒使者", "Type": "Movie"},
                            {"Id": "sub-folder", "Name": "幕后花絮目录", "Type": "Folder", "IsFolder": true}
                        ]
                    }"""
                    parentId == "sub-folder" -> 200 to """{
                        "TotalRecordCount": 1,
                        "Items": [{"Id": "extra-1", "Name": "导演访谈", "Type": "Movie"}]
                    }"""
                    else -> 200 to """{"TotalRecordCount":0,"Items":[]}"""
                }
            }
            val repo = ServerRepository(FakeDao(), http)
            val coordinator = LibraryBrowseCoordinator(
                appContext = testApp(dir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = this,
                readAccount = { store.accountState.value },
                readHomeLibraryViews = { store.homeState.value.libraryViews },
                readLibrary = { store.libraryState.value },
                updateLibrary = store::updateLibrary,
                updateFavorites = {},
                updateHomeLibraryViews = {},
                currentEpoch = { 1L },
                reportError = { _, e -> e.message.orEmpty() },
            )

            // 1) 打开根媒体库
            coordinator.openLibraryView(MediaLibraryView("view-root", "合集库", "boxsets"))
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("box-1", "pl-1"), store.libraryState.value.libraryViewItems?.map { it.id })
            assertFalse(store.libraryState.value.canNavigateUpContainer)

            // 2) 第 1 层下钻：进入合集 BoxSet
            val boxItem = store.libraryState.value.libraryViewItems!!.first { it.id == "box-1" }
            coordinator.openContainerItem(boxItem, pushCurrentIfInLibrary = true)
            coroutineContext.job.children.toList().joinAll()
            assertEquals("指环王三部曲", store.libraryState.value.activeContainerTitle)
            assertTrue(store.libraryState.value.canNavigateUpContainer)
            assertEquals(listOf("lotr-1", "sub-folder"), store.libraryState.value.libraryViewItems?.map { it.id })

            // 3) 第 2 层下钻：进入子文件夹
            val subFolder = store.libraryState.value.libraryViewItems!!.first { it.id == "sub-folder" }
            coordinator.openContainerItem(subFolder, pushCurrentIfInLibrary = true)
            coroutineContext.job.children.toList().joinAll()
            assertEquals("幕后花絮目录", store.libraryState.value.activeContainerTitle)
            assertEquals(listOf("extra-1"), store.libraryState.value.libraryViewItems?.map { it.id })

            // 4) 按返回逐级弹出，零请求恢复上级快照
            assertTrue(coordinator.popContainerLevel())
            assertEquals("指环王三部曲", store.libraryState.value.activeContainerTitle)
            assertEquals(listOf("lotr-1", "sub-folder"), store.libraryState.value.libraryViewItems?.map { it.id })

            assertTrue(coordinator.popContainerLevel())
            assertEquals(null, store.libraryState.value.activeContainerTitle)
            assertFalse(store.libraryState.value.canNavigateUpContainer)
            assertEquals(listOf("box-1", "pl-1"), store.libraryState.value.libraryViewItems?.map { it.id })
            assertFalse(coordinator.popContainerLevel())

            // 5) 下钻打开播放列表（走专用 /Playlists/{id}/Items），并在播放列表内排序与按「我的最爱」筛选不丢列表
            val plItem = store.libraryState.value.libraryViewItems!!.first { it.id == "pl-1" }
            coordinator.openContainerItem(plItem, pushCurrentIfInLibrary = true)
            coroutineContext.job.children.toList().joinAll()
            assertEquals("年度片单", store.libraryState.value.activeContainerTitle)
            assertTrue(store.libraryState.value.activeContainerIsPlaylist)
            assertFalse(store.libraryState.value.activeContainerIsBoxSet)
            assertEquals(listOf("m-pl"), store.libraryState.value.libraryViewItems?.map { it.id })

            coordinator.reloadLibraryWithOptions("SortName", descending = true, collapseBoxSetItems = false, filters = null)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("m-pl"), store.libraryState.value.libraryViewItems?.map { it.id })

            coordinator.reloadLibraryWithOptions("PlaylistOrder", descending = false, collapseBoxSetItems = false, filters = "IsFavorite")
            coroutineContext.job.children.toList().joinAll()
            assertTrue(store.libraryState.value.libraryViewItems!!.isEmpty())

            assertTrue(coordinator.popContainerLevel())
            assertFalse(store.libraryState.value.activeContainerIsPlaylist)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun playlistFiltersAndSortsAcrossPagesWithoutReusingUnsortedFirstPage() = runBlocking {
        val dir = Files.createTempDirectory("playlist-pages").toFile()
        try {
            val server = MediaServer("s1", "公益服", "https://emby.test", ServerType.EMBY, "tok", "u1")
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
            val starts = java.util.concurrent.CopyOnWriteArrayList<Int>()
            val http = mockHttp { req ->
                val start = req.url.queryParameter("StartIndex")!!.toInt()
                val limit = req.url.queryParameter("Limit")!!.toInt().coerceAtMost(100)
                starts.add(start)
                if (req.url.encodedPath.endsWith("/Playlists/duplicates/Items")) {
                    val ids = listOf("a", "a", "a", "a", "b", "c", "d").drop(start).take(2)
                    val rows = ids.joinToString(",") { """{"Id":"$it","Name":"$it","Type":"Movie"}""" }
                    return@mockHttp 200 to """{"TotalRecordCount":7,"Items":[$rows]}"""
                }
                val rows = (1..101).drop(start).take(limit).joinToString(",") { n ->
                    val name = (102 - n).toString().padStart(3, '0')
                    val created = if (n == 101) "2026-05-01" else "2025-05-01"
                    """{"Id":"m-$n","Name":"$name","Type":"Movie","CommunityRating":$n,"DateCreated":"${created}T00:00:00Z","UserData":{"IsFavorite":${n == 101}}}"""
                }
                200 to """{"TotalRecordCount":101,"Items":[$rows]}"""
            }
            val coordinator = LibraryBrowseCoordinator(
                appContext = testApp(dir), serverRepository = ServerRepository(FakeDao(), http),
                settingsState = { AppSettingsStore.Settings() }, scope = this,
                readAccount = { store.accountState.value }, readHomeLibraryViews = { emptyList() },
                readLibrary = { store.libraryState.value }, updateLibrary = store::updateLibrary,
                updateFavorites = {}, updateHomeLibraryViews = {}, currentEpoch = { 1L },
                reportError = { _, e -> error(e) },
            )
            val playlist = LibraryItem("pl", "片单", ItemType.OTHER, serverItemType = "Playlist")
            coordinator.openContainerItem(playlist, pushCurrentIfInLibrary = false)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf(0), starts.toList())
            assertTrue(store.libraryState.value.libraryHasMore)

            coordinator.reloadLibraryWithOptions("PlaylistOrder", false, false, "IsFavorite")
            coroutineContext.job.children.toList().joinAll()
            val filtered = store.libraryState.value
            assertEquals(listOf("m-101"), filtered.libraryViewItems!!.map { it.id })
            assertEquals(1, filtered.libraryTotalCount)
            assertFalse(filtered.libraryHasMore)
            assertTrue(100 in starts)

            // 片单顺序支持降序倒排，且普通媒体库排序选项不露出「片单顺序」
            assertFalse(LibrarySortBy.PLAYLIST_ORDER in LibrarySortBy.availableOptions(isPlaylistContainer = false))
            assertEquals(LibrarySortBy.PLAYLIST_ORDER, LibrarySortBy.availableOptions(isPlaylistContainer = true).first())
            coordinator.reloadLibraryWithOptions("PlaylistOrder", true, false, null)
            coroutineContext.job.children.toList().joinAll()
            assertEquals((101 downTo 1).map { "m-$it" }, store.libraryState.value.libraryViewItems!!.map { it.id })
            assertFalse(store.libraryState.value.libraryHasMore)

            coordinator.reloadLibraryWithOptions("DateCreated", true, false, null, ItemType.MOVIE)
            coroutineContext.job.children.toList().joinAll()
            assertEquals("m-101", store.libraryState.value.libraryViewItems!!.first().id)
            for ((sort, desc) in listOf("SortName" to false, "CommunityRating" to true)) {
                coordinator.reloadLibraryWithOptions(sort, desc, false, null)
                coroutineContext.job.children.toList().joinAll()
                val state = store.libraryState.value
                assertEquals((101 downTo 1).map { "m-$it" }, state.libraryViewItems!!.map { it.id })
                assertFalse(state.libraryHasMore)
            }
            coordinator.openContainerItem(playlist, pushCurrentIfInLibrary = false)
            coroutineContext.job.children.toList().joinAll()
            coordinator.loadMoreLibrary()
            coroutineContext.job.children.toList().joinAll()
            assertEquals((1..101).map { "m-$it" }, store.libraryState.value.libraryViewItems!!.map { it.id })
            assertEquals(listOf(0, 100), starts.toList())

            starts.clear()
            coordinator.openContainerItem(playlist.copy(id = "duplicates"), pushCurrentIfInLibrary = false)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("a"), store.libraryState.value.libraryViewItems!!.map { it.id })
            coordinator.loadMoreLibrary()
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("a", "b", "c"), store.libraryState.value.libraryViewItems!!.map { it.id })
            coordinator.reloadLibraryWithOptions("SortName", false, false, null)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf(0, 2, 4, 6), starts.toList())
            assertEquals(listOf("a", "b", "c", "d"), store.libraryState.value.libraryViewItems!!.map { it.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun failedHistoryQueryKeepsCacheAndRetriesDuringProfileCooldown() = runBlocking {
        val dir = Files.createTempDirectory("watch-retry").toFile()
        try {
            val server = MediaServer("s1", "公益服", "https://emby.test", ServerType.EMBY, "tok", "u1", username = "user")
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
            val app = testApp(dir)
            val key = server.cacheScope()
            var now = 1_700_000_000_000L
            LibraryCache.recordProfileSync(app, server.id, key, now - 120_000L)
            val attempts = java.util.concurrent.atomic.AtomicInteger()
            val http = mockHttp { req ->
                if (req.url.queryParameter("SortBy") != "DatePlayed") 200 to "{}"
                else when (attempts.incrementAndGet()) {
                    1, 3 -> 503 to "{}"
                    2 -> 200 to """{"Items":[{"Id":"ep","Type":"Episode","UserData":{"LastPlayedDate":"2023-11-10T10:00:00Z"}}]}"""
                    4 -> 200 to "{}"
                    5 -> 404 to "{}"
                    else -> 200 to """{"Items":[]}"""
                }
            }
            val repo = ServerRepository(FakeDao(), http, clockMs = { now })
            val coordinator = AccountAndRouteCoordinator(
                appContext = app, serverRepository = { repo }, accountIconCatalogRepository = { error("unused") },
                scope = this, readAccount = { store.accountState.value }, updateAccount = store::updateAccount,
                onReloadServerHome = {}, reportError = { _, e -> error(e) }, clockMs = { now },
                onServerRemoved = {}, onRemoveHomeCacheTimestamp = {}, readLocalLastPlayedByServer = { emptyMap() },
            )
            coordinator.syncAllAccountProfiles(listOf(server))
            assertEquals(null, LibraryCache.profileLastWatchedAt(app, server.id, key))
            now += 4_000L // 越过网络层的 503 退避，仍在账号资料冷却期内
            coordinator.syncAllAccountProfiles(listOf(server))
            val saved = LibraryCache.profileLastWatchedAt(app, server.id, key)!!
            assertTrue(saved > 0L)
            coordinator.syncAllAccountProfiles(listOf(server), forceRefresh = true)
            assertEquals(saved, LibraryCache.profileLastWatchedAt(app, server.id, key))
            now += 4_000L
            repeat(2) {
                coordinator.syncAllAccountProfiles(listOf(server))
                assertEquals(saved, LibraryCache.profileLastWatchedAt(app, server.id, key))
            }
            coordinator.syncAllAccountProfiles(listOf(server))
            assertEquals(6, attempts.get())
            assertEquals(-1L, LibraryCache.profileLastWatchedAt(app, server.id, key))
            coordinator.syncAllAccountProfiles(listOf(server))
            assertEquals(6, attempts.get())
        } finally {
            dir.deleteRecursively()
        }
    }

    // [B5] 本地筛选器 FAVORITE 准确读取 item.userDataFavorite
    @Test
    fun libraryQueryFavoriteFilterMatchesItemsMarkedFavorite() {
        val items = listOf(
            LibraryItem("1", "普通片", ItemType.MOVIE, userDataFavorite = false),
            LibraryItem("2", "最爱片", ItemType.MOVIE, userDataFavorite = true),
            LibraryItem("3", "最爱剧", ItemType.SERIES, userDataFavorite = true),
        )
        val favOnly = LibraryQuery.apply(items, status = LibraryStatusFilter.FAVORITE)
        assertEquals(listOf("2", "3"), favOnly.map { it.id })
    }

    // [F5] 首页与跨服历史页接入「接下来观看 (Next Up)」（含去重、继承剧集评分与缓存落盘）
    @Test
    fun homeAndHistoryIntegrateNextUpWithoutDuplicatingResumeItems() = runBlocking {
        val dir = Files.createTempDirectory("cineark_f5_test").toFile()
        try {
            val srvA = MediaServer("sa", "主力服", "https://a.test", ServerType.JELLYFIN, "tok-a", "u1")
            val srvB = MediaServer("sb", "追番服", "https://b.test", ServerType.EMBY, "tok-b", "u2")
            val store = MainStateStore(MainUiState(servers = listOf(srvA, srvB), activeServer = srvA))
            val http = mockHttp { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/Views") -> 200 to """{"Items":[{"Id":"v-tv","Name":"番剧库","CollectionType":"tvshows"}]}"""
                    path.endsWith("/Items/Resume") -> 200 to """{"Items":[
                        {"Id":"ep-2","Name":"第2集","Type":"Episode","SeriesId":"show-1","SeriesName":"迷宫饭","RunTimeTicks":1000,"UserData":{"Played":false,"PlaybackPositionTicks":400}}
                    ]}"""
                    path.endsWith("/Shows/NextUp") -> 200 to """{"Items":[
                        {"Id":"ep-2","Name":"第2集","Type":"Episode","SeriesId":"show-1","SeriesName":"迷宫饭"},
                        {"Id":"ep-5","Name":"第5集","Type":"Episode","SeriesId":"show-1","SeriesName":"迷宫饭"}
                    ]}"""
                    else -> 200 to """{"TotalRecordCount":1,"Items":[
                        {"Id":"show-1","Name":"迷宫饭","Type":"Series","CommunityRating":9.1}
                    ]}"""
                }
            }
            val repo = ServerRepository(FakeDao(), http)
            val app = testApp(dir)
            val coordinator = HomeAndAccountCoordinator(
                appContext = app,
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { false },
                hasCurrentDetailItem = { false },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { s, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(s, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = {},
                applyRouteFailover = { s, srvs -> store.applyRouteFailover(s, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> error(e) },
                sectionRetryDelayMs = 10L,
            )

            coordinator.startHomeLoad(srvA, skipCacheRead = false, epoch = 1L)
            coroutineContext.job.children.toList().joinAll()

            // ep-2 已在继续观看中，NextUp 仅保留去重后的 ep-5，且自动继承所属 Series 9.1 评分并写入磁盘缓存
            assertEquals(listOf("ep-2"), store.homeState.value.resumeItems.map { it.id })
            assertEquals(listOf("ep-5"), store.homeState.value.nextUpItems.map { it.id })
            assertEquals(9.1, store.homeState.value.nextUpItems.single().communityRating!!, 0.001)
            val cached = LibraryCache.read(app, srvA.id, srvA.cacheScope())
            assertEquals(listOf("ep-5"), cached?.nextUpItems?.map { it.id })

            // 首页分区索引：next_up 紧跟 resume 之后
            val sectionEntries = buildHomeDashboardSectionEntries(
                showHero = false,
                heroItems = emptyList(),
                resumeItems = store.homeState.value.resumeItems,
                libraryViews = store.homeState.value.libraryViews,
                homeCharts = emptyList(),
                librarySections = store.homeState.value.librarySections,
                orderedTypes = emptyList(),
                groups = emptyMap(),
                nextUpItems = store.homeState.value.nextUpItems,
            )
            assertEquals(listOf("resume", "next_up", "views", "sec_v-tv"), sectionEntries.map { it.sectionKey })
            assertEquals(
                DASHBOARD_NEXT_UP_SECTION_KEY,
                resolveFirstHomeBodySectionKey(
                    resumeItems = emptyList(),
                    libraryViews = store.homeState.value.libraryViews,
                    homeCharts = emptyList(),
                    librarySections = emptyList(),
                    orderedTypes = emptyList(),
                    nextUpItems = store.homeState.value.nextUpItems,
                ),
            )

            // 跨服历史页：主服热回退 + 副服 NextUp 聚合且不重复
            store.updatePersonal {
                it.copy(
                    personal = PersonalState(
                        historyByServer = mapOf(
                            srvB.id to PersonalServerFeedState(
                                items = emptyList(),
                                nextUpItems = listOf(LibraryItem("b-next-1", "新番下一集", ItemType.EPISODE)),
                                loaded = true,
                                scope = srvB.cacheScope(),
                            ),
                        ),
                    ),
                )
            }
            val historyShelf = store.value.personalHistoryShelf()
            assertEquals(listOf(srvA.id, srvB.id), historyShelf.sections.map { it.server.id })
            assertEquals(listOf("ep-2", "ep-5"), historyShelf.sections[0].cards.map { it.item.id })
            assertEquals(listOf("b-next-1"), historyShelf.sections[1].cards.map { it.item.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    // [F8] 剧集选集列表「正序 / 倒序」切换与真实集号区间分段
    @Test
    fun orderEpisodesForDisplayReversesBucketsWithTrueEpisodeNumbers() {
        val raw60 = (1..60).map { n ->
            // 故意让部分单集缺失 indexNumber，验证倒序仍能补齐真实 1-based 集号
            LibraryItem("ep-$n", "第 $n 集", ItemType.EPISODE, indexNumber = if (n % 2 == 0) n else null)
        }
        val desc = orderEpisodesForDisplay(raw60, descending = true)
        assertEquals("ep-60", desc.first().id)
        assertEquals(1, desc.last().indexNumber)

        val buckets = buildEpisodeRangeBuckets(desc)
        assertEquals(listOf("60-41", "40-21", "20-1"), buckets.map { it.label })
        assertEquals(0, findEpisodeBucketIndex(buckets, desc, "ep-55"))
        assertEquals(2, findEpisodeBucketIndex(buckets, desc, "ep-3"))
    }

    @Test
    fun keepAliveWatchedSyncBypassesProfileCooldownOnRestartAndNextUpPromotesToResumeLocally() = runBlocking {
        val dir = Files.createTempDirectory("cineark_f6_cooldown").toFile()
        try {
            val srv = MediaServer(
                id = "s-keep",
                name = "保号服",
                baseUrl = "https://keep.test",
                type = ServerType.EMBY,
                accessToken = "tok-k",
                userId = "uk",
                username = "already_synced_user",
            )
            val app = testApp(dir)
            val nowMs = 1_700_000_000_000L
            // 模拟 2 分钟前刚落盘过资料同步时间戳，但进程重启后内存态 serverLastWatchedMs 为空
            LibraryCache.recordProfileSync(app, srv.id, srv.cacheScope(), nowMs - 120_000L)

            val store = MainStateStore(
                MainUiState(
                    servers = listOf(srv),
                    activeServer = srv,
                    nextUpItems = listOf(LibraryItem("ep-next", "下一集", ItemType.EPISODE, seriesId = "sr-1", runTicks = 10_000_000L)),
                ),
            )
            val http = mockHttp { req ->
                if (req.url.queryParameter("SortBy") == "DatePlayed") {
                    200 to """{"Items":[{"Id":"ep-old","Name":"旧集","Type":"Episode","UserData":{"Played":true,"LastPlayedDate":"2026-12-28T10:00:00.000Z"}}]}"""
                } else {
                    200 to "{}"
                }
            }
            val repo = ServerRepository(FakeDao(), http)
            val coordinator = HomeAndAccountCoordinator(
                appContext = app,
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings() },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { false },
                hasCurrentDetailItem = { false },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { s, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(s, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = {},
                applyRouteFailover = { s, srvs -> store.applyRouteFailover(s, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> error(e) },
                clockMs = { nowMs },
            )

            coordinator.refreshAccountProfiles(forceRefresh = false)
            coroutineContext.job.children.toList().joinAll()
            assertTrue(
                "即使命中 10 分钟资料冷却，重启后缺失的保号观看时间戳也必须补拉",
                (store.accountState.value.serverLastWatchedMs[srv.id] ?: 0L) > 0L,
            )

            // 播放 NextUp 条目中途退出时，本地乐观更新应立即将其移入继续观看而非短暂消失
            val nextEp = store.homeState.value.nextUpItems.single()
            store.applyItemProgressLocally(nextEp, positionMs = 300_000L, durationMs = 1_000_000L, watched = false, updateHome = true)
            assertTrue(store.homeState.value.nextUpItems.isEmpty())
            assertEquals(listOf("ep-next"), store.homeState.value.resumeItems.map { it.id })

            // 手动标为已看时立即刷新该服保号观看时间
            val beforePlayedTs = store.accountState.value.serverLastWatchedMs[srv.id] ?: 0L
            store.applyItemPlayedLocally(srv.id, nextEp, nextPlayed = true, isSeries = false, sameDetailServer = true, sameSeries = false)
            assertTrue((store.accountState.value.serverLastWatchedMs[srv.id] ?: 0L) >= beforePlayedTs)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun playlistLocalSortCapsAt1000ItemsAndMarksTruncated() = runBlocking {
        val dir = Files.createTempDirectory("playlist-cap-1000").toFile()
        try {
            val server = MediaServer("s1", "大歌单服", "https://emby.test", ServerType.EMBY, "tok", "u1")
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
            val totalPlaylistSize = 1_250
            val http = mockHttp { req ->
                val start = req.url.queryParameter("StartIndex")!!.toInt()
                val limit = req.url.queryParameter("Limit")!!.toInt().coerceAtMost(200)
                val end = (start + limit).coerceAtMost(totalPlaylistSize)
                val rows = (start until end).joinToString(",") { idx ->
                    val n = idx + 1
                    """{"Id":"p-$n","Name":"Item ${n.toString().padStart(4, '0')}","Type":"Movie"}"""
                }
                200 to """{"TotalRecordCount":$totalPlaylistSize,"Items":[$rows]}"""
            }
            val coordinator = LibraryBrowseCoordinator(
                appContext = testApp(dir),
                serverRepository = ServerRepository(FakeDao(), http),
                settingsState = { AppSettingsStore.Settings() },
                scope = this,
                readAccount = { store.accountState.value },
                readHomeLibraryViews = { emptyList() },
                readLibrary = { store.libraryState.value },
                updateLibrary = store::updateLibrary,
                updateFavorites = {},
                updateHomeLibraryViews = {},
                currentEpoch = { 1L },
                reportError = { _, e -> error(e) },
            )
            val hugePlaylist = LibraryItem("pl-huge", "超大片单", ItemType.OTHER, serverItemType = "Playlist")
            coordinator.openContainerItem(hugePlaylist, pushCurrentIfInLibrary = false)
            coroutineContext.job.children.toList().joinAll()
            assertFalse(store.libraryState.value.playlistLocalSortTruncated)

            coordinator.reloadLibraryWithOptions("SortName", descending = true, collapseBoxSetItems = false, filters = null)
            coroutineContext.job.children.toList().joinAll()
            val state = store.libraryState.value
            assertEquals("超大播放列表本地排序应截断在 1000 条保护上限", 1_000, state.libraryViewItems?.size)
            assertTrue("截断发生时必须设置 playlistLocalSortTruncated=true 提示用户", state.playlistLocalSortTruncated)

            coordinator.reloadLibraryWithOptions("PlaylistOrder", false, false, null)
            coroutineContext.job.children.toList().joinAll()
            assertFalse(store.libraryState.value.playlistLocalSortTruncated)
            assertEquals(totalPlaylistSize, store.libraryState.value.libraryTotalCount)
            repeat(3) {
                coordinator.loadMoreLibrary()
                coroutineContext.job.children.toList().joinAll()
            }
            assertEquals((1..totalPlaylistSize).map { "p-$it" }, store.libraryState.value.libraryViewItems!!.map { it.id })
            assertFalse(store.libraryState.value.libraryHasMore)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun boxSetFallbackPaginationPreservesEffectiveTypesAndPopContainerReloadsOnRevisionChange() = runBlocking {
        val dir = Files.createTempDirectory("boxset-pagination-rev").toFile()
        try {
            val server = MediaServer("s1", "合集服", "https://emby.test", ServerType.EMBY, "tok", "u1")
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
            val recordedQueries = mutableListOf<String>()
            var failPlaylist = false
            var parentReloadCount = 0
            val http = mockHttp { req ->
                val parentId = req.url.queryParameter("ParentId").orEmpty()
                val includeTypes = req.url.queryParameter("IncludeItemTypes").orEmpty()
                val start = req.url.queryParameter("StartIndex")?.toIntOrNull() ?: 0
                val limit = req.url.queryParameter("Limit")?.toIntOrNull() ?: 100
                recordedQueries += "$parentId|$includeTypes|$start|$limit"
                when (parentId) {
                    "box-big" -> {
                        if (includeTypes.isBlank()) {
                            200 to """{"TotalRecordCount":0,"Items":[]}"""
                        } else {
                            val total = 120
                            val end = (start + limit).coerceAtMost(total)
                            val items = (start until end).joinToString(",") { idx ->
                                """{"Id":"bx-${idx + 1}","Name":"合集片 ${idx + 1}","Type":"Movie"}"""
                            }
                            200 to """{"TotalRecordCount":$total,"Items":[$items]}"""
                        }
                    }
                    "pl-fail" -> {
                        if (failPlaylist) 500 to "Internal Error"
                        else 200 to """{"TotalRecordCount":0,"Items":[]}"""
                    }
                    "folder-parent" -> {
                        parentReloadCount++
                        200 to """{"TotalRecordCount":1,"Items":[{"Id":"f-item-$parentReloadCount","Name":"父目录条目$parentReloadCount","Type":"Movie"}]}"""
                    }
                    "folder-child" -> {
                        200 to """{"TotalRecordCount":1,"Items":[{"Id":"c-item-1","Name":"子目录条目","Type":"Movie"}]}"""
                    }
                    else -> 200 to """{"TotalRecordCount":0,"Items":[]}"""
                }
            }
            val repo = ServerRepository(FakeDao(), http)
            val coordinator = LibraryBrowseCoordinator(
                appContext = testApp(dir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = this,
                readAccount = { store.accountState.value },
                readHomeLibraryViews = { emptyList() },
                readLibrary = { store.libraryState.value },
                updateLibrary = store::updateLibrary,
                updateFavorites = {},
                updateHomeLibraryViews = {},
                currentEpoch = { 1L },
                reportError = { _, e -> e.message ?: "err" },
            )

            // 1) BoxSet 首次无类型返回空触发 Movie,Series 回退，第 2 页 loadMore 必须继续携带 IncludeItemTypes=Movie,Series
            val bigBox = LibraryItem("box-big", "大合集", ItemType.OTHER, serverItemType = "BoxSet")
            coordinator.openContainerItem(bigBox, pushCurrentIfInLibrary = false)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(100, store.libraryState.value.libraryViewItems?.size)
            assertTrue(store.libraryState.value.libraryHasMore)
            assertTrue(store.libraryState.value.activeContainerIsBoxSet)

            coordinator.loadMoreLibrary()
            coroutineContext.job.children.toList().joinAll()
            assertEquals(120, store.libraryState.value.libraryViewItems?.size)
            assertFalse(store.libraryState.value.libraryHasMore)
            assertTrue(
                "第 2 页请求必须延续回退后的 Movie,Series 类型，避免再次拿到空页",
                recordedQueries.any { it.startsWith("box-big|Movie,Series|100|") },
            )

            // 2) 容器加载失败时仍须保留 activeContainerIsPlaylist 标记，避免 UI 退化为默认媒体库排序
            failPlaylist = true
            val badPlaylist = LibraryItem("pl-fail", "异常片单", ItemType.OTHER, serverItemType = "Playlist")
            coordinator.openContainerItem(badPlaylist, pushCurrentIfInLibrary = false)
            coroutineContext.job.children.toList().joinAll()
            assertTrue(store.libraryState.value.activeContainerIsPlaylist)
            assertFalse(store.libraryState.value.activeContainerIsBoxSet)

            // 3) 子容器期间父层 revision 变更后，popContainerLevel 必须自动刷新父容器数据
            val parentFolder = LibraryItem("folder-parent", "父目录", ItemType.OTHER, serverItemType = "Folder")
            val childFolder = LibraryItem("folder-child", "子目录", ItemType.OTHER, serverItemType = "Folder")
            coordinator.openContainerItem(parentFolder, pushCurrentIfInLibrary = false)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("f-item-1"), store.libraryState.value.libraryViewItems?.map { it.id })

            coordinator.openContainerItem(childFolder, pushCurrentIfInLibrary = true)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("c-item-1"), store.libraryState.value.libraryViewItems?.map { it.id })

            repo.invalidateServerCache(server.id)
            assertTrue(coordinator.popContainerLevel())
            coroutineContext.job.children.toList().joinAll()
            assertEquals(
                "父目录 revision 失效后返回应自动拉取最新数据",
                listOf("f-item-2"),
                store.libraryState.value.libraryViewItems?.map { it.id },
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}
