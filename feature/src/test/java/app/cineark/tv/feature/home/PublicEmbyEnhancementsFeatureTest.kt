package app.cineark.tv.feature.home

import android.app.Application
import android.content.SharedPreferences
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.details.buildEpisodeRangeBuckets
import app.cineark.tv.feature.details.findEpisodeBucketIndex
import app.cineark.tv.feature.details.orderEpisodesForDisplay
import app.cineark.tv.feature.library.LibraryBrowseCoordinator
import app.cineark.tv.feature.library.LibraryQuery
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
            assertEquals(listOf("m-pl"), store.libraryState.value.libraryViewItems?.map { it.id })

            coordinator.reloadLibraryWithOptions("SortName", descending = true, collapseBoxSetItems = false, filters = null)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("m-pl"), store.libraryState.value.libraryViewItems?.map { it.id })

            coordinator.reloadLibraryWithOptions("SortName", descending = false, collapseBoxSetItems = false, filters = "IsFavorite")
            coroutineContext.job.children.toList().joinAll()
            assertTrue(store.libraryState.value.libraryViewItems!!.isEmpty())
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
}
