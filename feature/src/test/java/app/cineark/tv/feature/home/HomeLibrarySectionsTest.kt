package app.cineark.tv.feature.home

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.main.hasRenderableStartupHomeCache
import app.cineark.tv.feature.state.StartupSessionSnapshot
import app.cineark.tv.feature.state.applyIsolatedAccountMode
import app.cineark.tv.feature.state.applyRouteFailover
import app.cineark.tv.feature.state.applyStartupSnapshot
import app.cineark.tv.feature.state.commitHomeSnapshot
import app.cineark.tv.feature.server.cacheScope

class HomeLibrarySectionsTest {
    private class InMemoryServerDao : ServerAccountDao {
        private val rows = mutableListOf<ServerAccount>()
        private var nextId = 1L
        override suspend fun all(): List<ServerAccount> = rows.sortedByDescending { it.lastUsed }
        override suspend fun byServerId(serverId: String): ServerAccount? = rows.firstOrNull { it.serverId == serverId }
        override suspend fun active(): ServerAccount? = rows.maxByOrNull { it.lastUsed }
        override suspend fun upsert(account: ServerAccount): Long {
            val idx = rows.indexOfFirst { it.serverId == account.serverId }
            return if (idx >= 0) {
                rows[idx] = account.copy(id = rows[idx].id)
                rows[idx].id
            } else {
                val id = nextId++
                rows.add(account.copy(id = id))
                id
            }
        }
        override suspend fun delete(id: Long) { rows.removeAll { it.id == id } }
        override suspend fun deleteByServerId(serverId: String) { rows.removeAll { it.serverId == serverId } }
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun touch(id: Long, ts: Long) = Unit
    }

    private fun testApp(root: File): Application = object : Application() {
        override fun getFilesDir(): File = root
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
    fun homeLoadsAllTwelveLibrariesAcrossCollectionTypesWithoutTruncation() = runBlocking {
        val dir = Files.createTempDirectory("home_all_libs").toFile()
        try {
            val server = MediaServer("s1", "Emby", "https://emby.test", ServerType.EMBY, "tok", "u1")
            val store = MainStateStore(MainUiState(activeServer = server))
            val viewDefs = listOf(
                Triple("v1", "华语电影", "movies"),
                Triple("v2", "外语电影", "movies"),
                Triple("v3", "国产剧集", "tvshows"),
                Triple("v4", "欧美剧集", "tvshows"),
                Triple("v5", "日韩动漫", "tvshows"),
                Triple("v6", "纪录片", "homevideos"),
                Triple("v7", "电影合集", "boxsets"),
                Triple("v8", "音乐专辑", "music"),
                Triple("v9", "播放列表", "playlists"),
                Triple("v10", "混合目录", null),
                Triple("v11", "4K精选", "movies"),
                Triple("v12", "最后媒体库", "tvshows"),
            )
            val viewsJson = viewDefs.joinToString(",") { (id, name, ct) ->
                val ctField = if (ct != null) ""","CollectionType":"$ct"""" else ""
                """{"Id":"$id","Name":"$name"$ctField}"""
            }
            val http = mockHttp { req ->
                val path = req.url.encodedPath
                val parent = req.url.queryParameter("ParentId")
                val includeTypes = req.url.queryParameter("IncludeItemTypes")
                val recursive = req.url.queryParameter("Recursive")
                when {
                    path.endsWith("/Views") -> 200 to """{"Items":[$viewsJson]}"""
                    path.endsWith("/Resume") -> 200 to """{"Items":[]}"""
                    path.endsWith("/Items/Latest") -> when (parent) {
                        // 模拟非标准库与混合库在 /Items/Latest 下返回空，需要回退到 browse。
                        "v6", "v7", "v8", "v9", "v10" -> 200 to "[]"
                        else -> 200 to """[{"Id":"item-$parent","Name":"Title $parent","Type":"Movie"}]"""
                    }
                    parent == "v6" || parent == "v7" || parent == "v9" -> {
                        // homevideos / boxsets / playlists 应使用 Recursive=false 且不携带 IncludeItemTypes。
                        if (includeTypes == null && recursive == "false") {
                            200 to """{"TotalRecordCount":1,"Items":[{"Id":"direct-$parent","Name":"Direct $parent","Type":"Video"}]}"""
                        } else {
                            200 to """{"TotalRecordCount":0,"Items":[]}"""
                        }
                    }
                    parent == "v8" -> {
                        if (includeTypes == "MusicAlbum") {
                            200 to """{"TotalRecordCount":1,"Items":[{"Id":"album-v8","Name":"Album","Type":"MusicAlbum"}]}"""
                        } else {
                            200 to """{"TotalRecordCount":0,"Items":[]}"""
                        }
                    }
                    parent == "v10" -> {
                        // 混合目录按 Movie,Series 查空时应自动回退直属子项（Recursive=false）。
                        if (includeTypes == null && recursive == "false") {
                            200 to """{"TotalRecordCount":1,"Items":[{"Id":"folder-v10","Name":"Mixed Item","Type":"Video"}]}"""
                        } else {
                            200 to """{"TotalRecordCount":0,"Items":[]}"""
                        }
                    }
                    else -> 200 to """{"TotalRecordCount":1,"Items":[{"Id":"seed-1","Name":"Seed","Type":"Movie"}]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http)
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(dir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> error(e) },
                sectionRetryDelayMs = 10L,
            )

            coordinator.startHomeLoad(server, skipCacheRead = false, epoch = 1L)
            coroutineContext.job.children.toList().joinAll()

            assertEquals(viewDefs.map { it.first }, store.value.libraryViews.map { it.id })
            assertEquals(viewDefs.map { it.first }, store.value.librarySections.map { it.view.id })
            assertEquals("最后媒体库", store.value.librarySections.last().view.name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun homeRecoversRemainingLibrariesAfterTransientBackoffCascade() = runBlocking {
        val dir = Files.createTempDirectory("home_backoff_retry").toFile()
        try {
            val nowMs = AtomicLong(100_000L)
            val server = MediaServer("s1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u1")
            val store = MainStateStore(MainUiState(activeServer = server))
            val ids = (1..8).map { "v$it" }
            val viewsJson = ids.joinToString(",") { """{"Id":"$it","Name":"库 $it","CollectionType":"movies"}""" }
            val v3Attempts = AtomicInteger(0)
            val sectionUpdates = AtomicInteger(0)
            val http = mockHttp { req ->
                val path = req.url.encodedPath
                val parent = req.url.queryParameter("ParentId")
                when {
                    path.endsWith("/Views") -> 200 to """{"Items":[$viewsJson]}"""
                    path.endsWith("/Resume") -> 200 to """{"Items":[]}"""
                    path.endsWith("/Items/Latest") && parent == "v3" && v3Attempts.incrementAndGet() == 1 -> {
                        // 触发同主机 503 → RequestBackoff 写入 3000ms read 冷却，首轮后续分库会级联失败。
                        503 to "{}"
                    }
                    parent != null -> 200 to """{"Items":[{"Id":"m-$parent","Name":"Movie $parent","Type":"Movie"}]}"""
                    else -> 200 to """{"Items":[{"Id":"seed","Name":"Seed","Type":"Movie"}]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http, clockMs = { nowMs.get() })
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(dir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = { fn ->
                    val prevViews = store.value.libraryViews
                    store.updateHome(fn)
                    // 首轮 8 个分库回调全部结束后，模拟 3.2s 冷却期流逝以越过 RequestBackoff 3s 窗口。
                    if (prevViews.size == ids.size && sectionUpdates.incrementAndGet() == ids.size) {
                        nowMs.addAndGet(4_000L)
                    }
                },
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> error(e) },
                clockMs = { nowMs.get() },
                sectionRetryDelayMs = 20L,
            )

            coordinator.startHomeLoad(server, skipCacheRead = false, epoch = 1L)
            coroutineContext.job.children.toList().joinAll()

            assertEquals("首轮触发 RequestBackoff 冷却后，补拉应完整恢复全部 8 个媒体库", ids, store.value.librarySections.map { it.view.id })
            val cached = LibraryCache.read(testApp(dir), server.id, server.cacheScope(), nowMs = nowMs.get())
            assertEquals(ids, cached?.librarySections?.map { it.view.id })
            assertTrue("全部恢复后快照应标记完整缓存时间戳", (cached?.cachedAtMs ?: 0L) > 1L)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun homeRecoversWhenInitialViewsCallFailsTransiently() = runBlocking {
        val dir = Files.createTempDirectory("home_views_retry").toFile()
        try {
            val nowMs = AtomicLong(50_000L)
            val server = MediaServer("s1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u1")
            val store = MainStateStore(MainUiState(activeServer = server))
            val viewsHits = AtomicInteger(0)
            val http = mockHttp { req ->
                val path = req.url.encodedPath
                val parent = req.url.queryParameter("ParentId")
                when {
                    path.endsWith("/Views") && viewsHits.incrementAndGet() == 1 -> {
                        // 返回瞬态 500（不污染 movies/series 的 RequestBackoff 冷却）验证 /Views 自身重试。
                        500 to "{}"
                    }
                    path.endsWith("/Views") -> 200 to """{"Items":[{"Id":"v1","Name":"电影","CollectionType":"movies"},{"Id":"v2","Name":"剧集","CollectionType":"tvshows"}]}"""
                    path.endsWith("/Resume") -> 200 to """{"Items":[]}"""
                    parent != null -> 200 to """{"Items":[{"Id":"item-$parent","Name":"Item","Type":"Movie"}]}"""
                    else -> 200 to """{"Items":[{"Id":"seed","Name":"Seed","Type":"Movie"}]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http, clockMs = { nowMs.get() })
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(dir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> error(e) },
                clockMs = { nowMs.get() },
                sectionRetryDelayMs = 15L,
            )

            coordinator.startHomeLoad(server, skipCacheRead = false, epoch = 1L)
            coroutineContext.job.children.toList().joinAll()

            assertEquals(2, viewsHits.get())
            assertEquals(listOf("v1", "v2"), store.value.libraryViews.map { it.id })
            assertEquals(listOf("v1", "v2"), store.value.librarySections.map { it.view.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mergeHomeLibrarySectionsDeduplicatesViewsAndPreservesFullOrder() {
        val views = (1..15).map { MediaLibraryView("v$it", "库$it") } + MediaLibraryView("v3", "重复库3")
        val sectionsMap = views.associate { v ->
            v.id to HomeLibrarySection(v, listOf(LibraryItem("item_${v.id}", "片 ${v.id}", ItemType.MOVIE)))
        } + ("v10" to HomeLibrarySection(MediaLibraryView("v10", "空库"), emptyList()))

        val merged = mergeHomeLibrarySections(views, sectionsMap)
        assertEquals(14, merged.size)
        assertEquals((1..15).filter { it != 10 }.map { "v$it" }, merged.map { it.view.id })
    }

    @Test
    fun computeRevealAdjacentSectionScrollPxAccountsForOverhangingBoundaryRow() {
        // 1080p TV 视口 0..1080px，当前 lastVis(index=3) 底部延伸至 1218px（超界 138px）：必须一次滚入 146px 而非 4px。
        val downDelta = computeRevealAdjacentSectionScrollPx(
            targetColumnIndex = 4,
            firstVisibleIndex = 2,
            firstVisibleOffset = -120,
            lastVisibleIndex = 3,
            lastVisibleEndOffset = 1218,
            viewportStartOffset = 0,
            viewportEndOffset = 1080,
            mainAxisItemSpacing = 0,
            revealMarginPx = 8,
        )
        assertEquals(146f, downDelta)

        // 4K TV 画布上 lastVis 超界 1192px + 12px 间距：必须一次滚入 1212px。
        val down4kDelta = computeRevealAdjacentSectionScrollPx(
            targetColumnIndex = 6,
            firstVisibleIndex = 4,
            firstVisibleOffset = -300,
            lastVisibleIndex = 5,
            lastVisibleEndOffset = 3352,
            viewportStartOffset = 0,
            viewportEndOffset = 2160,
            mainAxisItemSpacing = 12,
            revealMarginPx = 8,
        )
        assertEquals(1212f, down4kDelta)

        // 向上返回相邻行（firstVis=1，顶部超界 200px）：必须向上滚动 -208px，避免旧版 -4px 无法揭露 Hero/上一行。
        val upDelta = computeRevealAdjacentSectionScrollPx(
            targetColumnIndex = 0,
            firstVisibleIndex = 1,
            firstVisibleOffset = -200,
            lastVisibleIndex = 2,
            lastVisibleEndOffset = 900,
            viewportStartOffset = 0,
            viewportEndOffset = 1080,
            mainAxisItemSpacing = 0,
            revealMarginPx = 8,
        )
        assertEquals(-208f, upDelta)

        // 非紧邻行返回 null，交由 scrollToItem 直接跳转。
        assertNull(
            computeRevealAdjacentSectionScrollPx(
                targetColumnIndex = 8,
                firstVisibleIndex = 1,
                firstVisibleOffset = 0,
                lastVisibleIndex = 3,
                lastVisibleEndOffset = 1080,
                viewportStartOffset = 0,
                viewportEndOffset = 1080,
            ),
        )
    }

    @Test
    fun verticalDpadTraversalReachesFinalLibrarySectionAndWalksBackToHero() {
        val hero = listOf(LibraryItem("h1", "Hero", ItemType.MOVIE))
        val resume = listOf(LibraryItem("r1", "Resume", ItemType.EPISODE))
        val views = (1..12).map { MediaLibraryView("lib$it", "媒体库$it") }
        val charts = listOf(
            HomeChartRow(
                key = "tmdb_hot",
                title = "热门电影",
                isLandscape = true,
                works = listOf(ChartWork(ChartSource.TMDB, ChartMediaType.MOVIE, "w1", "Work 1")),
            ),
        )
        val sections = views.map { v ->
            HomeLibrarySection(v, listOf(LibraryItem("item_${v.id}", "片 ${v.name}", ItemType.MOVIE)))
        }

        val entries = buildHomeDashboardSectionEntries(
            showHero = true,
            heroItems = hero,
            resumeItems = resume,
            libraryViews = views,
            homeCharts = charts,
            librarySections = sections,
            orderedTypes = emptyList(),
            groups = emptyMap(),
        )
        // hero(1) + resume(1) + views(1) + charts(1) + 12 library sections = 16 个分区。
        assertEquals(16, entries.size)
        assertEquals("sec_lib12", entries.last().sectionKey)
        assertEquals(entries.indices.toList(), entries.map { it.columnIndex })

        val visitedDown = mutableListOf(0)
        var pos = 0
        while (true) {
            val next = resolveVerticalSectionStep(pos, entries.size, directionDown = true) ?: break
            visitedDown += next
            pos = next
        }
        assertEquals(entries.indices.toList(), visitedDown)
        assertEquals("sec_lib12", entries[pos].sectionKey)
        assertNull(resolveVerticalSectionStep(pos, entries.size, directionDown = true))

        val visitedUp = mutableListOf(pos)
        while (true) {
            val prev = resolveVerticalSectionStep(pos, entries.size, directionDown = false) ?: break
            visitedUp += prev
            pos = prev
        }
        assertEquals(entries.indices.reversed().toList(), visitedUp)
        assertEquals(DASHBOARD_RETURN_HERO_SECTION, entries[pos].sectionKey)
        assertNull(resolveVerticalSectionStep(pos, entries.size, directionDown = false))
    }

    @Test
    fun silentHomeLoadPreservesLibraryViewItemsLoadingAndErrorWhileWarmingHome() = runBlocking {
        val dir = Files.createTempDirectory("home_silent_load").toFile()
        try {
            val server = MediaServer("s2", "Secondary", "https://s2.test", ServerType.JELLYFIN, "tok", "u2")
            val activeLibraryItem = LibraryItem("opened-1", "Opened Film", ItemType.MOVIE)
            val store = MainStateStore(
                MainUiState(
                    activeServer = server,
                    libraryViewItems = listOf(activeLibraryItem),
                    loading = true,
                    error = null,
                    libraryLoading = true,
                    libraryError = null,
                ),
            )
            var failAll = false
            val http = mockHttp { req ->
                if (failAll) return@mockHttp 503 to "{}"
                val path = req.url.encodedPath
                val parent = req.url.queryParameter("ParentId")
                when {
                    path.endsWith("/Views") -> 200 to """{"Items":[{"Id":"v1","Name":"电影库","CollectionType":"movies"}]}"""
                    path.endsWith("/Resume") -> 200 to """{"Items":[]}"""
                    parent != null -> 200 to """{"Items":[{"Id":"home-sec-1","Name":"Home Sec","Type":"Movie"}]}"""
                    else -> 200 to """{"Items":[{"Id":"home-seed","Name":"Home Seed","Type":"Movie"}]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http)
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(dir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                sectionRetryDelayMs = 10L,
            )

            // 1) silentLoading=true 成功路径：预热首页数据，同时绝不覆盖并发媒体库浏览的 loading 与 libraryViewItems。
            coordinator.startHomeLoad(server, skipCacheRead = false, epoch = 1L, silentLoading = true)
            coroutineContext.job.children.toList().joinAll()

            assertEquals(listOf("opened-1"), store.value.libraryViewItems?.map { it.id })
            assertTrue("silentLoading 不得把正在加载的状态提前翻成 loading=false", store.value.loading)
            assertTrue(store.value.libraryLoading)
            assertNull(store.value.error)
            assertNull(store.value.libraryError)
            assertEquals(listOf("v1"), store.value.librarySections.map { it.view.id })

            // 2) silentLoading=true 失败路径：不得把错误写入首页或媒体库 error，也不抹掉已加载的媒体库列表。
            failAll = true
            store.updateHome { it.copy(items = emptyList(), librarySections = emptyList(), loading = false, error = null) }
            store.updateLibrary { it.copy(loading = false, error = null) }
            coordinator.startHomeLoad(server, skipCacheRead = true, epoch = 1L, silentLoading = true)
            coroutineContext.job.children.toList().joinAll()

            assertEquals(listOf("opened-1"), store.value.libraryViewItems?.map { it.id })
            assertEquals(false, store.value.loading)
            assertEquals(false, store.value.libraryLoading)
            assertNull("silentLoading 失败不得污染共享 error", store.value.error)
            assertNull(store.value.libraryError)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cancelHomeLoadForPlaybackResumesInterruptedHomeLoadWithoutWipingLibraryView() = runBlocking {
        val dir = Files.createTempDirectory("home_playback_resume").toFile()
        try {
            val server = MediaServer("s-rec", "ServerB", "https://sb.test", ServerType.JELLYFIN, "tok", "u2")
            val activeLibraryItem = LibraryItem("opened-b", "Opened B", ItemType.MOVIE)
            val store = MainStateStore(
                MainUiState(
                    activeServer = server,
                    libraryViewItems = listOf(activeLibraryItem),
                    loading = false,
                    error = null,
                ),
            )
            val blockFirstHome = java.util.concurrent.atomic.AtomicBoolean(true)
            val firstRequestEntered = java.util.concurrent.CountDownLatch(1)
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    val parent = req.url.queryParameter("ParentId")
                    if (blockFirstHome.get()) {
                        firstRequestEntered.countDown()
                        val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                            Thread.sleep(10)
                        }
                        throw java.io.IOException("Canceled")
                    }
                    val body = when {
                        path.endsWith("/Views") ->
                            """{"Items":[{"Id":"v1","Name":"电影","CollectionType":"movies"},{"Id":"v2","Name":"剧集","CollectionType":"tvshows"}]}"""
                        path.endsWith("/Resume") -> """{"Items":[]}"""
                        parent != null -> """{"Items":[{"Id":"item-$parent","Name":"Item $parent","Type":"Movie"}]}"""
                        else -> """{"Items":[{"Id":"home-b1","Name":"Home B1","Type":"Movie"}]}"""
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                })
                .build()
            val repo = ServerRepository(InMemoryServerDao(), http)
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(dir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                sectionRetryDelayMs = 10L,
            )

            // 1. 跨服直开媒体库触发 silentLoading=true 预热首页，尚在加载中时用户直接起播 -> 中断首页加载并记录断点。
            coordinator.startHomeLoad(server, skipCacheRead = false, epoch = 1L, silentLoading = true)
            kotlinx.coroutines.withTimeout(3_000L) {
                while (firstRequestEntered.count > 0L) kotlinx.coroutines.delay(5)
            }
            coordinator.cancelHomeLoadForPlayback()
            // 播放期间切集/切版再次调用 cancelHomeLoadForPlayback() 不得抹掉已记录的首页断点。
            coordinator.cancelHomeLoadForPlayback()
            assertTrue("中断时尚未加载完首页", store.value.librarySections.isEmpty())

            // 2. 退出播放后自动续拉被中断的首页，完整恢复全部媒体库，同时绝不清空 libraryViewItems。
            blockFirstHome.set(false)
            assertTrue(coordinator.resumeInterruptedHomeLoadIfNeeded(server, epoch = 1L))
            coroutineContext.job.children.toList().joinAll()

            assertEquals(listOf("v1", "v2"), store.value.librarySections.map { it.view.id })
            assertEquals(listOf("opened-b"), store.value.libraryViewItems?.map { it.id })
            // 完整恢复后再调用不应重复拉取
            assertEquals(false, coordinator.resumeInterruptedHomeLoadIfNeeded(server, epoch = 1L))

            // 3. 显式 cancelHomeLoad()（如切号）应清除断点，后续退出播放不再误续拉旧服。
            blockFirstHome.set(true)
            val secondEntered = java.util.concurrent.CountDownLatch(1)
            coordinator.startHomeLoad(server, skipCacheRead = true, epoch = 1L, silentLoading = false)
            kotlinx.coroutines.delay(20)
            coordinator.cancelHomeLoadForPlayback()
            coordinator.cancelHomeLoad()
            assertEquals(false, coordinator.resumeInterruptedHomeLoadIfNeeded(server, epoch = 1L))
            assertEquals(1L, secondEntered.count)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resumingInterruptedUncachedHomeLoadPreservesExistingHeroAndPartialSectionsWithoutFlicker() = runBlocking {
        val dir = Files.createTempDirectory("home_uncached_resume_noflicker").toFile()
        try {
            val server = MediaServer("s-new", "NewServer", "https://new.test", ServerType.JELLYFIN, "tok", "u1")
            val partialMovie = LibraryItem("m1", "Partial Movie", ItemType.MOVIE)
            val partialSection = HomeLibrarySection(
                MediaLibraryView("v1", "电影", "movies"),
                listOf(partialMovie),
            )
            val store = MainStateStore(
                MainUiState(
                    activeServer = server,
                    items = listOf(partialMovie),
                    heroItems = listOf(partialMovie),
                    librarySections = listOf(partialSection),
                ),
            )
            val observedEmptyHeroOrSections = java.util.concurrent.atomic.AtomicBoolean(false)
            val blockSecondSection = java.util.concurrent.atomic.AtomicBoolean(true)
            val secondSectionEntered = java.util.concurrent.CountDownLatch(1)
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    val path = req.url.encodedPath
                    val parent = req.url.queryParameter("ParentId")
                    if (parent == "v2" && blockSecondSection.get()) {
                        secondSectionEntered.countDown()
                        val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                            Thread.sleep(10)
                        }
                        throw java.io.IOException("Canceled")
                    }
                    val body = when {
                        path.endsWith("/Views") ->
                            """{"Items":[{"Id":"v1","Name":"电影","CollectionType":"movies"},{"Id":"v2","Name":"剧集","CollectionType":"tvshows"}]}"""
                        path.endsWith("/Resume") -> """{"Items":[]}"""
                        parent == "v1" -> """{"Items":[{"Id":"m1","Name":"Partial Movie","Type":"Movie"}]}"""
                        parent == "v2" -> """{"Items":[{"Id":"s1","Name":"Series 1","Type":"Series"}]}"""
                        else -> """{"Items":[{"Id":"m1","Name":"Partial Movie","Type":"Movie"}]}"""
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                })
                .build()
            val repo = ServerRepository(InMemoryServerDao(), http)
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(dir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = { fn ->
                    store.updateHome(fn)
                    if (store.value.heroItems.isEmpty() || store.value.librarySections.isEmpty()) {
                        observedEmptyHeroOrSections.set(true)
                    }
                },
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                    if (store.value.heroItems.isEmpty() || store.value.librarySections.isEmpty()) {
                        observedEmptyHeroOrSections.set(true)
                    }
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                sectionRetryDelayMs = 10L,
            )

            // 1. 全新服务器无磁盘缓存，首次拉取加载到 v2 时因起播被中断（此时内存已有 m1 与 v1，但尚未写入磁盘缓存）。
            coordinator.startHomeLoad(server, skipCacheRead = false, epoch = 1L, silentLoading = true)
            kotlinx.coroutines.withTimeout(3_000L) {
                while (secondSectionEntered.count > 0L) kotlinx.coroutines.delay(5)
            }
            coordinator.cancelHomeLoadForPlayback()

            // 2. 退播续拉时磁盘仍无缓存（cached == null）且 silentLoading == true：不得先清空已有 heroItems/librarySections 导致闪烁。
            blockSecondSection.set(false)
            assertTrue(coordinator.resumeInterruptedHomeLoadIfNeeded(server, epoch = 1L))
            coroutineContext.job.children.toList().joinAll()

            assertEquals(false, observedEmptyHeroOrSections.get())
            assertEquals(listOf("v1", "v2"), store.value.librarySections.map { it.view.id })
            assertTrue(store.value.heroItems.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun hasRenderableStartupHomeCacheAcceptsSectionsOnlyAndAppliesWithLoadingFalse() {
        val sec = HomeLibrarySection(
            MediaLibraryView("v1", "电影库", "movies"),
            listOf(LibraryItem("m1", "Movie 1", ItemType.MOVIE)),
        )
        val sectionsOnly = app.cineark.tv.feature.server.CachedHome(
            items = emptyList(),
            resumeItems = emptyList(),
            libraryViews = listOf(sec.view),
            librarySections = listOf(sec),
            cachedAtMs = 1_000L,
            accountScope = "scope-1",
        )
        assertTrue(hasRenderableStartupHomeCache(sectionsOnly))
        assertEquals(
            false,
            hasRenderableStartupHomeCache(sectionsOnly.copy(librarySections = emptyList())),
        )
        assertEquals(false, hasRenderableStartupHomeCache(null))

        val srv = MediaServer("s-startup", "NAS", "https://nas.test", ServerType.JELLYFIN, "tok", "u1")
        val store = MainStateStore(MainUiState(loading = true))
        store.applyStartupSnapshot(
            StartupSessionSnapshot(
                servers = listOf(srv),
                activeServer = srv,
                isolatedAccountMode = false,
                items = sectionsOnly.items,
                libraryViews = sectionsOnly.libraryViews,
                librarySections = sectionsOnly.librarySections,
                loading = false,
                clearLibraryViewItems = true,
            ),
        )
        assertEquals(false, store.value.loading)
        assertEquals(listOf("v1"), store.value.librarySections.map { it.view.id })
    }

    @Test
    fun homeFeedFailoverUpdatesActiveHomeLoadScopeSoPlaybackResumeWorks() = runBlocking {
        val dir = Files.createTempDirectory("home_failover_scope").toFile()
        try {
            val dao = InMemoryServerDao()
            dao.upsert(
                ServerAccount(
                    serverId = "s-fo",
                    userId = "u1",
                    name = "Failover",
                    baseUrl = "https://primary.test",
                    defaultBaseUrl = "https://primary.test",
                    accessToken = "tok",
                    type = ServerType.JELLYFIN,
                    physicalServerId = "phys-fo",
                    routesJson = """[{"id":"r2","name":"Backup","url":"https://backup.test"}]""",
                ),
            )
            val initialServer = MediaServer(
                id = "s-fo",
                name = "Failover",
                baseUrl = "https://primary.test",
                defaultBaseUrl = "https://primary.test",
                type = ServerType.JELLYFIN,
                accessToken = "tok",
                userId = "u1",
                physicalServerId = "phys-fo",
                routes = listOf(ServerRoute("r2", "Backup", "https://backup.test")),
            )
            val store = MainStateStore(MainUiState(servers = listOf(initialServer), activeServer = initialServer))
            val blockBackup = java.util.concurrent.atomic.AtomicBoolean(true)
            val backupEntered = java.util.concurrent.CountDownLatch(1)
            val http = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val req = chain.request()
                    val host = req.url.host
                    val path = req.url.encodedPath
                    val parent = req.url.queryParameter("ParentId")
                    when {
                        host == "primary.test" ->
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(503)
                                .message("Down")
                                .body("{}".toResponseBody("application/json".toMediaType()))
                                .build()
                        host == "backup.test" && path.endsWith("/System/Info/Public") ->
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body("""{"Id":"phys-fo","ProductName":"Jellyfin Server"}""".toResponseBody("application/json".toMediaType()))
                                .build()
                        host == "backup.test" && blockBackup.get() -> {
                            backupEntered.countDown()
                            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
                            while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                                Thread.sleep(10)
                            }
                            throw java.io.IOException("Canceled")
                        }
                        host == "backup.test" -> {
                            val body = when {
                                path.endsWith("/Views") -> """{"Items":[{"Id":"v1","Name":"电影","CollectionType":"movies"}]}"""
                                path.endsWith("/Resume") -> """{"Items":[]}"""
                                parent != null -> """{"Items":[{"Id":"m-fo","Name":"Recovered","Type":"Movie"}]}"""
                                else -> """{"Items":[{"Id":"m-fo","Name":"Recovered","Type":"Movie"}]}"""
                            }
                            Response.Builder()
                                .request(req)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(body.toResponseBody("application/json".toMediaType()))
                                .build()
                        }
                        else -> error("unexpected host $host")
                    }
                })
                .build()
            val repo = ServerRepository(dao, http)
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(dir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                readAccount = { store.accountState.value },
                readHome = { store.homeState.value },
                hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
                hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
                updateAccount = store::updateAccount,
                updateHome = store::updateHome,
                applyIsolatedAccountMode = store::applyIsolatedAccountMode,
                commitHomeSnapshot = { srv, items, hero, resume, views, sections, silent, clearLib, loading, error ->
                    store.commitHomeSnapshot(srv, items, hero, resume, views, sections, silent, clearLib, loading, error)
                },
                clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
                applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = false) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                sectionRetryDelayMs = 10L,
            )

            coordinator.startHomeLoad(initialServer, skipCacheRead = true, epoch = 1L)
            kotlinx.coroutines.withTimeout(3_000L) {
                while (backupEntered.count > 0L) kotlinx.coroutines.delay(5)
            }
            val failedOverServer = store.accountState.value.activeServer!!
            assertEquals("https://backup.test", failedOverServer.baseUrl)

            // 在容灾线路加载过程中起播中断，退出播放后必须能匹配容灾线路 scope 续拉成功
            coordinator.cancelHomeLoadForPlayback()
            blockBackup.set(false)
            assertTrue(
                "容灾后中断断点应更新为 backup.test 的 cacheScope",
                coordinator.resumeInterruptedHomeLoadIfNeeded(failedOverServer, epoch = 1L),
            )
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("v1"), store.value.librarySections.map { it.view.id })
        } finally {
            dir.deleteRecursively()
        }
    }
}
