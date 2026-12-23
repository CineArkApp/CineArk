package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.data.cache.CachedHome
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.core.di.AppGraph
import app.cineark.tv.core.data.home.HomeChartsRepository
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AccountSwitchTest {
    private class InMemoryServerDao(initial: List<ServerAccount> = emptyList()) : ServerAccountDao {
        private val rows = initial.toMutableList()
        private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1L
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
        override suspend fun touch(id: Long, ts: Long) {
            val i = rows.indexOfFirst { it.id == id }
            if (i >= 0) rows[i] = rows[i].copy(lastUsed = ts)
        }
    }

    private class InMemoryMetadataCacheDao : MetadataCacheDao {
        private val store = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, MetadataCache>()
        override suspend fun get(p: String, k: String): MetadataCache? = store[p to k]
        override suspend fun put(entry: MetadataCache) { store[entry.provider to entry.key] = entry }
        override suspend fun prune(cutoff: Long) { store.entries.removeIf { it.value.cachedAt < cutoff } }
        override suspend fun pruneExpired(nowMs: Long) { store.entries.removeIf { it.value.expireAt < nowMs } }
        override suspend fun clearProvider(p: String) { store.entries.removeIf { it.key.first == p } }
        override suspend fun clearAllTables() { store.clear() }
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
    fun switchingOrRemovingAccountClearsAllPrivateRowsBeforeLoading() {
        val a = MediaServer("a", "A", "https://one.test", ServerType.EMBY)
        val b = a.copy(id = "b", userId = "b")
        val old = LibraryItem("42", "old", ItemType.MOVIE)
        val initial = MainUiState(
            servers = listOf(a, b), activeServer = a, currentItem = old, items = listOf(old),
            favorites = listOf(old), libraryViewItems = listOf(old), resumeItems = listOf(old),
            heroItems = listOf(old), serverSearchResults = listOf(old), itemFavoriteOverrides = mapOf("42" to true),
            updateStatus = "ok",
        )
        for (target in listOf(b, null)) {
            val next = initial.forAccount(target)
            assertEquals(target, next.activeServer)
            assertEquals(target != null, next.loading)
            assertNull(next.currentItem)
            assertNull(next.libraryViewItems)
            assertTrue(next.items.isEmpty() && next.resumeItems.isEmpty() && next.heroItems.isEmpty())
            assertTrue(next.serverSearchResults.isEmpty() && next.favorites.isEmpty() && next.itemFavoriteOverrides.isEmpty())
            assertEquals("ok", next.updateStatus)
        }
    }

    @Test
    fun libraryBrowseUsesMemoryTtlAndBlocksStaleAccountWriteback() = runBlocking {
        val tempDir = Files.createTempDirectory("lib_browse_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var nowMs = 10_000L
            var epoch = 1L
            val serverA = MediaServer("srv-a", "A", "https://a.test", ServerType.JELLYFIN, "tok-a", "u-a")
            val serverB = MediaServer("srv-b", "B", "https://b.test", ServerType.JELLYFIN, "tok-b", "u-b")
            var uiState = MainUiState(activeServer = serverA)
            val hits = AtomicInteger(0)
            val slowAStarted = CountDownLatch(1)
            val releaseSlowA = CountDownLatch(1)
            val slowAEnabled = java.util.concurrent.atomic.AtomicBoolean(false)

            val repo = ServerRepository(
                dao = InMemoryServerDao(),
                http = mockHttp { req ->
                    hits.incrementAndGet()
                    val url = req.url.toString()
                    if (slowAEnabled.get() && url.contains("/Users/u-a/")) {
                        slowAStarted.countDown()
                        releaseSlowA.await(5, TimeUnit.SECONDS)
                        200 to """{"TotalRecordCount":1,"Items":[{"Id":"stale-a","Name":"StaleA","Type":"Movie"}]}"""
                    } else if (url.contains("/Users/u-b/")) {
                        200 to """{"TotalRecordCount":1,"Items":[{"Id":"fresh-b","Name":"FreshB","Type":"Movie"}]}"""
                    } else {
                        200 to """{"TotalRecordCount":1,"Items":[{"Id":"m-1","Name":"Movie1","Type":"Movie"}]}"""
                    }
                },
                clockMs = { nowMs },
            )
            val coordinator = LibraryBrowseCoordinator(
                appContext = testApp(tempDir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readState = { uiState },
                updateState = { transform -> uiState = transform(uiState) },
                currentEpoch = { epoch },
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            val moviesView = MediaLibraryView(id = "v-movies", name = "电影", collectionType = "movies")

            // 1) 首次打开视图发 1 次请求，TTL 内再次打开命中内存缓存 0 请求
            coordinator.openLibraryView(moviesView)
            val deadline1 = System.currentTimeMillis() + 3_000L
            while (uiState.libraryViewItems?.firstOrNull()?.id != "m-1" && System.currentTimeMillis() < deadline1) {
                Thread.sleep(10)
            }
            assertEquals(listOf("m-1"), uiState.libraryViewItems?.map { it.id })
            assertEquals(1, hits.get())

            coordinator.openLibraryView(moviesView)
            assertEquals("TTL 内重开同一媒体库不应重复请求服务器", 1, hits.get())

            // 2) 切换排序缓存复用
            coordinator.reloadLibraryWithOptions("SortName", descending = false, collapseBoxSetItems = false, filters = null)
            val deadline2 = System.currentTimeMillis() + 3_000L
            while (hits.get() < 2 || uiState.loading) {
                if (System.currentTimeMillis() > deadline2) break
                Thread.sleep(10)
            }
            assertEquals(2, hits.get())
            coordinator.reloadLibraryWithOptions("SortName", descending = false, collapseBoxSetItems = false, filters = null)
            assertEquals("TTL 内重复切换相同排序不应重打网络", 2, hits.get())

            // 3) 缓存过期后发起 A 服慢请求，在途切号到 B 服，旧 A 响应不得覆写 B 状态
            nowMs += CachePolicy.LIBRARY_VIEW_MEMORY_TTL_MS + 1L
            slowAEnabled.set(true)
            coordinator.openLibraryView(moviesView)
            assertTrue(slowAStarted.await(3, TimeUnit.SECONDS))

            epoch++
            coordinator.onAccountSwitched()
            uiState = uiState.forAccount(serverB)
            coordinator.openLibraryView(moviesView)
            val deadline3 = System.currentTimeMillis() + 3_000L
            while (uiState.libraryViewItems?.firstOrNull()?.id != "fresh-b" && System.currentTimeMillis() < deadline3) {
                Thread.sleep(10)
            }
            releaseSlowA.countDown()
            Thread.sleep(80)
            assertEquals(listOf("fresh-b"), uiState.libraryViewItems?.map { it.id })
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun apiAndImageQueuesLimitConcurrentCallsAndShareRateLimits() = runBlocking {
        val dir = Files.createTempDirectory("dispatcher_test").toFile()
        try {
            val graph = AppGraph(testApp(dir))
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val hits = AtomicInteger()
            val ready = CountDownLatch(5)
            fun measured(client: OkHttpClient) = client.newBuilder().addInterceptor { chain ->
                hits.incrementAndGet()
                peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                ready.countDown()
                ready.await(3, TimeUnit.SECONDS)
                active.decrementAndGet()
                val status = if (chain.request().url.encodedPath == "/busy") 429 else 200
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(status).message("mock").body("{}".toResponseBody()).build()
            }.build()
            val api = measured(graph.httpClient)
            val images = measured(graph.imageHttpClient)
            assertEquals(3, api.dispatcher.maxRequestsPerHost)
            assertEquals(2, images.dispatcher.maxRequestsPerHost)
            val req = Request.Builder().url("https://jf.test/").build()
            List(32) { index ->
                async { (if (index % 2 == 0) api else images).execute(req) { it.code } }
            }.awaitAll()
            assertEquals(5, peak.get())
            assertEquals(429, images.execute(req.newBuilder().url("https://jf.test/busy").build()) { it.code })
            assertTrue(runCatching { api.execute(req) { it.code } }.isFailure)
            assertEquals(33, hits.get())
            val player = createStreamingHttpClient(api, "jf.test", activePlayback = true)
            assertEquals(200, player.execute(req) { it.code })
            assertEquals(200, api.execute(req.newBuilder().url("https://other.test/").build()) { it.code })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun switchingBackOnlyRefreshesResumeAndFailurePreservesSnapshot() = runBlocking {
        val dir = Files.createTempDirectory("home_switch").toFile()
        try {
            val app = testApp(dir)
            val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "token", "u")
            var state = MainUiState(activeServer = server)
            val hits = AtomicInteger()
            var failResume = false
            val http = mockHttp { request ->
                hits.incrementAndGet()
                when {
                    request.url.encodedPath.endsWith("/Resume") && failResume -> 503 to "{}"
                    request.url.encodedPath.endsWith("/Views") -> 200 to
                        """{"Items":[{"Id":"v1","Name":"A","CollectionType":"movies"},{"Id":"v2","Name":"B","CollectionType":"movies"}]}"""
                    else -> 200 to """{"Items":[{"Id":"m","Name":"M","Type":"Movie"}]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http)
            val coordinator = HomeAndAccountCoordinator(
                appContext = app, serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
                homeChartsRepository = { error("unused") }, metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) }, scope = this,
                readState = { state }, updateState = { state = it(state) }, currentEpoch = { 1L },
                onReloadServerHome = {}, reportError = { _, e -> error(e) },
            )
            coordinator.startHomeLoad(server, false, 1L)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(6, hits.getAndSet(0))
            assertEquals(2, state.librarySections.size)
            coordinator.onAccountSwitched()
            state = MainUiState(activeServer = server)
            failResume = true
            coordinator.startHomeLoad(server, false, 1L)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(1, hits.get())
            assertEquals(2, state.librarySections.size)
            assertEquals("m", state.resumeItems.single().id)
            assertEquals("m", LibraryCache.read(app, server.id)?.resumeItems?.single()?.id)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun removingFavoriteInvalidatesFilteredLibraryPage() = runBlocking {
        val dir = Files.createTempDirectory("favorite_filter").toFile()
        try {
            val server = MediaServer("s", "S", "https://jf.test", ServerType.JELLYFIN, "token", "u")
            val data = """{"Items":[{"Id":"m","Name":"M","Type":"Movie"}],"TotalRecordCount":1}"""
            val hits = AtomicInteger()
            var favorite = true
            val repo = ServerRepository(InMemoryServerDao(), mockHttp { request ->
                when {
                    request.url.encodedPath.contains("/FavoriteItems/") -> {
                        favorite = request.method == "POST"
                        200 to "{}"
                    }
                    request.url.queryParameter("Filters") == "IsFavorite" -> {
                        hits.incrementAndGet()
                        200 to if (favorite) data else """{"Items":[],"TotalRecordCount":0}"""
                    }
                    else -> 200 to data
                }
            })
            var state = MainUiState(activeServer = server)
            val browser = LibraryBrowseCoordinator(testApp(dir), repo,
                { AppSettingsStore.Settings(libraryDefaultSort = "名称") }, this,
                { state }, { state = it(state) }, { 1L }, { _, e -> error(e) })
            suspend fun settled() = coroutineContext.job.children.toList().joinAll()
            browser.openLibraryView(null)
            settled()
            browser.reloadLibraryWithOptions("SortName", false, false, "IsFavorite")
            settled()
            assertEquals("m", state.libraryViewItems?.single()?.id)
            assertTrue(repo.setFavorite(server, "m", false))
            browser.reloadLibraryWithOptions("SortName", false, false, null)
            settled()
            browser.reloadLibraryWithOptions("SortName", false, false, "IsFavorite")
            settled()
            assertEquals(2, hits.get())
            assertEquals(0, state.libraryViewItems?.size)

            // 模拟重新收藏后从详情页回到媒体库，observeLibraryChanges 应自动重拉当前 IsFavorite 筛选。
            favorite = true
            assertTrue(repo.setFavorite(server, "m", true))
            val observer = launch { browser.observeLibraryChanges() }
            try {
                val deadline = System.currentTimeMillis() + 3_000L
                while ((state.libraryViewItems?.size ?: 0) == 0 && System.currentTimeMillis() < deadline) {
                    delay(15)
                }
                assertEquals(3, hits.get())
                assertEquals("m", state.libraryViewItems?.single()?.id)
            } finally {
                observer.cancel()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun accountProfileSyncRespectsCooldownWindow() = runBlocking {
        val tempDir = Files.createTempDirectory("profile_sync_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var nowMs = 10_000L
            val profileHits = AtomicInteger(0)
            val dao = InMemoryServerDao(
                listOf(
                    ServerAccount(
                        serverId = "s1",
                        userId = "u1",
                        name = "HomeJF",
                        baseUrl = "https://jf.sync.test",
                        accessToken = "tok1",
                        type = ServerType.JELLYFIN,
                        username = "alice",
                    ),
                ),
            )
            val http = mockHttp { req ->
                profileHits.incrementAndGet()
                val path = req.url.encodedPath
                when {
                    path.endsWith("/Users/u1") -> 200 to """{"Name":"alice","PrimaryImageTag":"tag1"}"""
                    path.endsWith("/System/Info/Public") -> 200 to """{"ServerName":"HomeJF"}"""
                    else -> 200 to "{}"
                }
            }
            val repo = ServerRepository(dao, http, clockMs = { nowMs })
            val server = repo.servers().single()
            var uiState = MainUiState(servers = listOf(server), activeServer = server)
            fun newCoordinator() = HomeAndAccountCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, tempDir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readState = { uiState },
                updateState = { transform -> uiState = transform(uiState) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )

            val coordinator = newCoordinator()
            coordinator.syncAllAccountProfiles(listOf(server))
            val hitsAfterFirst = profileHits.get()
            assertTrue(hitsAfterFirst >= 1)

            // 冷却期内再次同步应直接跳过
            nowMs += CachePolicy.SERVER_ACCOUNT_SYNC_COOLDOWN_MS - 1_000L
            coordinator.syncAllAccountProfiles(listOf(server))
            newCoordinator().syncAllAccountProfiles(listOf(server))
            assertEquals("冷却期内重复进谁在看不得再次同步资料", hitsAfterFirst, profileHits.get())

            // 超过冷却期后允许重新同步
            nowMs += 2_000L
            coordinator.syncAllAccountProfiles(listOf(server))
            assertTrue(profileHits.get() > hitsAfterFirst)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun refreshResumeFromServerPreservesFullHomeCachedAtMs() = runBlocking {
        val tempDir = Files.createTempDirectory("home_resume_ttl_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val app = testApp(tempDir)
            val originalCachedAtMs = 100_000L
            var nowMs = originalCachedAtMs
            val server = MediaServer("srv-home", "Home", "https://home.test", ServerType.JELLYFIN, "tok", "u1")
            val existingMovie = LibraryItem("m-1", "Movie 1", ItemType.MOVIE)

            LibraryCache.write(
                app,
                server.id,
                CachedHome(
                    items = listOf(existingMovie),
                    resumeItems = emptyList(),
                    libraryViews = emptyList(),
                    librarySections = emptyList(),
                    cachedAtMs = originalCachedAtMs,
                ),
            )

            val http = mockHttp { req ->
                if (req.url.encodedPath.endsWith("/Users/u1/Items/Resume")) {
                    200 to """{"Items":[{"Id":"ep-1","Name":"Episode 1","Type":"Episode"}]}"""
                } else {
                    200 to """{"Items":[]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http, clockMs = { nowMs })
            var uiState = MainUiState(servers = listOf(server), activeServer = server, items = listOf(existingMovie))

            val coordinator = HomeAndAccountCoordinator(
                appContext = app,
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, tempDir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readState = { uiState },
                updateState = { transform -> uiState = transform(uiState) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            coordinator.recordHomeCacheTimestamp(server.id, originalCachedAtMs)

            // 2 分钟后刷新继续观看：磁盘 cachedAtMs 必须保留全量首页同步时间戳，不得滑动重置软 TTL
            nowMs += 120_000L
            coordinator.refreshResumeFromServer(server)
            assertEquals(listOf("ep-1"), uiState.resumeItems.map { it.id })
            val afterFirst = LibraryCache.read(app, server.id)
            assertNotNull(afterFirst)
            assertEquals(listOf("ep-1"), afterFirst!!.resumeItems.map { it.id })
            assertEquals("refreshResumeFromServer 不得重置全量首页缓存时间戳", originalCachedAtMs, afterFirst.cachedAtMs)

            // 即使内存未预先登记时间戳（冷回退读盘），refreshResumeFromServer 仍应保留磁盘上的全量时间戳
            val freshCoordinator = HomeAndAccountCoordinator(
                appContext = app,
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, tempDir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { error("unused") },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readState = { uiState },
                updateState = { transform -> uiState = transform(uiState) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            nowMs += 30_000L
            freshCoordinator.refreshResumeFromServer(server)
            val afterSecond = LibraryCache.read(app, server.id)
            assertNotNull(afterSecond)
            assertEquals("冷回退刷新继续观看仍须保留原始全量首页时间戳", originalCachedAtMs, afterSecond!!.cachedAtMs)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun reloadLibraryWithTypeOverridePreservesFilterOnLoadMoreAndDoesNotPoisonBaseCache() = runBlocking {
        val tempDir = Files.createTempDirectory("lib_type_override_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val nowMs = 10_000L
            val server = MediaServer("srv-mix", "Mix", "https://mix.test", ServerType.JELLYFIN, "tok", "u1")
            var uiState = MainUiState(activeServer = server)
            val recordedQueries = java.util.Collections.synchronizedList(mutableListOf<Triple<String?, String?, String?>>())

            val repo = ServerRepository(
                dao = InMemoryServerDao(),
                http = mockHttp { req ->
                    val includeTypes = req.url.queryParameter("IncludeItemTypes")
                    val startIndex = req.url.queryParameter("StartIndex")
                    val sortBy = req.url.queryParameter("SortBy")
                    recordedQueries.add(Triple(includeTypes, startIndex, sortBy))
                    when {
                        includeTypes == "Movie,Series" && startIndex == "0" && sortBy == "SortName" ->
                            200 to """{"TotalRecordCount":2,"Items":[{"Id":"s-all","Name":"SeriesAll","Type":"Series"},{"Id":"m-all","Name":"MovieAll","Type":"Movie"}]}"""
                        includeTypes == "Movie,Series" && startIndex == "0" ->
                            200 to """{"TotalRecordCount":2,"Items":[{"Id":"m-all","Name":"MovieAll","Type":"Movie"},{"Id":"s-all","Name":"SeriesAll","Type":"Series"}]}"""
                        includeTypes == "Series" && startIndex == "0" ->
                            200 to """{"TotalRecordCount":2,"Items":[{"Id":"s-1","Name":"Series1","Type":"Series"}]}"""
                        includeTypes == "Series" && startIndex == "1" ->
                            200 to """{"TotalRecordCount":2,"Items":[{"Id":"s-2","Name":"Series2","Type":"Series"}]}"""
                        else ->
                            200 to """{"TotalRecordCount":2,"Items":[{"Id":"m-poison","Name":"Poison","Type":"Movie"}]}"""
                    }
                },
                clockMs = { nowMs },
            )
            val coordinator = LibraryBrowseCoordinator(
                appContext = testApp(tempDir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                readState = { uiState },
                updateState = { transform -> uiState = transform(uiState) },
                currentEpoch = { 1L },
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            val mixedView = MediaLibraryView(id = "v-mixed", name = "混合库", collectionType = null)
            val (defaultSort, defaultDesc) = LibrarySortBy.fromSetting(AppSettingsStore.Settings().libraryDefaultSort)

            // 1) 打开混合库加载默认未过滤列表（Movie + Series）
            coordinator.openLibraryView(mixedView)
            val deadline1 = System.currentTimeMillis() + 3_000L
            while ((uiState.loading || uiState.libraryViewItems?.map { it.id } != listOf("m-all", "s-all")) &&
                System.currentTimeMillis() < deadline1
            ) {
                Thread.sleep(10)
            }
            assertEquals(listOf("m-all", "s-all"), uiState.libraryViewItems?.map { it.id })
            assertEquals(1, recordedQueries.size)
            assertEquals("Movie,Series", recordedQueries[0].first)

            // 2) 切换 typeOverride = SERIES，仅返回第 0 页 1 条（TotalRecordCount=2，仍有下一页）
            coordinator.reloadLibraryWithOptions(
                sortBy = defaultSort.apiValue,
                descending = defaultDesc,
                collapseBoxSetItems = false,
                filters = null,
                typeOverride = ItemType.SERIES,
            )
            val deadline2 = System.currentTimeMillis() + 3_000L
            while ((uiState.loading || uiState.libraryViewItems?.map { it.id } != listOf("s-1")) &&
                System.currentTimeMillis() < deadline2
            ) {
                Thread.sleep(10)
            }
            assertEquals(listOf("s-1"), uiState.libraryViewItems?.map { it.id })
            assertTrue(uiState.libraryHasMore)
            assertEquals(2, recordedQueries.size)
            assertEquals("Series", recordedQueries[1].first)
            assertEquals("0", recordedQueries[1].second)

            // 3) 触底分页 loadMoreLibrary 必须继续携带 typeOverride=SERIES，不得混入未过滤条目或污染默认缓存键
            coordinator.loadMoreLibrary()
            val deadline3 = System.currentTimeMillis() + 3_000L
            while ((uiState.libraryLoadingMore || uiState.libraryViewItems?.size != 2) &&
                System.currentTimeMillis() < deadline3
            ) {
                Thread.sleep(10)
            }
            assertEquals(3, recordedQueries.size)
            assertEquals("Series", recordedQueries[2].first)
            assertEquals("1", recordedQueries[2].second)
            assertEquals(listOf("s-1", "s-2"), uiState.libraryViewItems?.map { it.id })

            // 4) 重开混合库应命中未被污染的默认未过滤缓存，直接返回 m-all + s-all 且不重打网络
            coordinator.openLibraryView(mixedView)
            assertEquals("未过滤基础缓存键不应被 typeOverride 分页污染", 3, recordedQueries.size)
            assertEquals(listOf("m-all", "s-all"), uiState.libraryViewItems?.map { it.id })

            // 5) 切换排序后再切回默认排序，应命中 openLibraryView 写入的 $cacheId:$typeKey 内存缓存
            coordinator.reloadLibraryWithOptions("SortName", descending = false, collapseBoxSetItems = false, filters = null)
            val deadline4 = System.currentTimeMillis() + 3_000L
            while ((uiState.loading || uiState.libraryViewItems?.map { it.id } != listOf("s-all", "m-all")) &&
                System.currentTimeMillis() < deadline4
            ) {
                Thread.sleep(10)
            }
            assertEquals(4, recordedQueries.size)
            assertEquals(listOf("s-all", "m-all"), uiState.libraryViewItems?.map { it.id })
            coordinator.reloadLibraryWithOptions(defaultSort.apiValue, descending = defaultDesc, collapseBoxSetItems = false, filters = null)
            assertEquals("切回默认排序应命中 openLibraryView 预填的分类型内存缓存", 4, recordedQueries.size)
            assertEquals(listOf("m-all", "s-all"), uiState.libraryViewItems?.map { it.id })
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun heroTrailerFallsBackFromLocalErrorToDoubanThenImdbOnPlaybackError() = runBlocking {
        val tempDir = Files.createTempDirectory("hero_trailer_fallback_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val nowMs = 10_000L
            val server = MediaServer("srv-tr", "Home", "https://home.test", ServerType.JELLYFIN, "tok", "u1")
            var uiState = MainUiState(servers = listOf(server), activeServer = server)
            val doubanCalls = AtomicInteger(0)
            val http = mockHttp { req ->
                val url = req.url.toString()
                when {
                    url.contains("/LocalTrailers") -> 500 to "Server Error"
                    url.contains("m.douban.com/rexxar/api/v2/movie/3541415/trailers") -> {
                        doubanCalls.incrementAndGet()
                        200 to """{"trailers":[{"title":"中国预告片","type":"A","video_url":"https://vt3.doubanio.com/t1.mp4"}]}"""
                    }
                    url.contains("api.graphql.imdb.com") -> 200 to """
                        {
                          "data": {
                            "title": {
                              "primaryVideos": {
                                "edges": [{
                                  "node": {
                                    "id": "vi1",
                                    "name": {"value": "Official Trailer"},
                                    "contentType": {"displayName": {"value": "Trailer"}},
                                    "playbackURLs": [
                                      {"url": "https://imdb-video.media-imdb.com/hd720.mp4", "videoMimeType": "MP4", "videoDefinition": "DEF_720p"}
                                    ]
                                  }
                                }]
                              }
                            }
                          }
                        }
                    """.trimIndent()
                    else -> 404 to "{}"
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http, clockMs = { nowMs })
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, tempDir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { MetadataRepository(cache = InMemoryMetadataCacheDao(), http = http) },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(ratingSources = "媒体库") },
                scope = scope,
                readState = { uiState },
                updateState = { transform -> uiState = transform(uiState) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            val heroItem = LibraryItem(
                id = "m-inception",
                name = "盗梦空间",
                type = ItemType.MOVIE,
                year = 2010,
                imdbId = "tt1375666",
                doubanId = "3541415",
            )

            // 本地预告片 500 异常不应阻断外部兜底，应先输出豆瓣直链 MP4
            coordinator.onHeroItemFocused(heroItem)
            val deadline = System.currentTimeMillis() + 4_000L
            while (coordinator.heroTrailerUrl.value == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertEquals("https://vt3.doubanio.com/t1.mp4", coordinator.heroTrailerUrl.value)

            // 同一条目重复触发聚焦保持幂等，不重复请求
            coordinator.onHeroItemFocused(heroItem)
            assertEquals(1, doubanCalls.get())

            // 若豆瓣直链播放报错，自动切换到 IMDb 候选直链；全部失败后清空回退海报
            coordinator.onHeroTrailerPlaybackError("https://vt3.doubanio.com/t1.mp4")
            val fallbackDeadline = System.currentTimeMillis() + 2_000L
            while (coordinator.heroTrailerUrl.value == null && System.currentTimeMillis() < fallbackDeadline) {
                Thread.sleep(20)
            }
            assertEquals("https://imdb-video.media-imdb.com/hd720.mp4", coordinator.heroTrailerUrl.value)
            coordinator.onHeroTrailerPlaybackError("https://imdb-video.media-imdb.com/hd720.mp4")
            assertNull(coordinator.heroTrailerUrl.value)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun heroTrailerPublishesFastDoubanWithoutWaitingForSlowImdbOrMetadata() = runBlocking {
        val tempDir = Files.createTempDirectory("hero_trailer_fast_douban_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val slowGate = CountDownLatch(1)
        try {
            val nowMs = 20_000L
            val server = MediaServer("srv-tr2", "Home", "https://home.test", ServerType.JELLYFIN, "tok", "u1")
            var uiState = MainUiState(servers = listOf(server), activeServer = server)
            val http = mockHttp { req ->
                val url = req.url.toString()
                when {
                    url.contains("/LocalTrailers") -> 200 to "[]"
                    url.contains("m.douban.com/rexxar/api/v2/movie/3541415/trailers") ->
                        200 to """{"trailers":[{"title":"中国预告片","type":"A","video_url":"https://vt3.doubanio.com/fast.mp4"}]}"""
                    url.contains("api.graphql.imdb.com") -> {
                        slowGate.await(5, TimeUnit.SECONDS)
                        200 to """{"data":{"title":{"primaryVideos":{"edges":[{"node":{"id":"vi2","contentType":{"displayName":{"value":"Trailer"}},"playbackURLs":[{"url":"https://imdb-video.media-imdb.com/slow.mp4","videoMimeType":"MP4","videoDefinition":"DEF_720p"}]}}]}}}}"""
                    }
                    else -> {
                        // 模拟慢速外部评分源
                        slowGate.await(5, TimeUnit.SECONDS)
                        404 to "{}"
                    }
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http, clockMs = { nowMs })
            val coordinator = HomeAndAccountCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                accountIconCatalogRepository = { AccountIconCatalogRepository(http, tempDir) },
                homeChartsRepository = { error("unused") },
                metadataRepository = { MetadataRepository(cache = InMemoryMetadataCacheDao(), http = http) },
                externalVideoProvider = { ExternalVideoProvider(http) },
                settingsState = { AppSettingsStore.Settings(ratingSources = "媒体库") },
                scope = scope,
                readState = { uiState },
                updateState = { transform -> uiState = transform(uiState) },
                currentEpoch = { 1L },
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            val heroItem = LibraryItem(
                id = "m-fast-db",
                name = "盗梦空间",
                type = ItemType.MOVIE,
                year = 2010,
                imdbId = "tt1375666",
                doubanId = "3541415",
            )

            coordinator.onHeroItemFocused(heroItem)
            val deadline = System.currentTimeMillis() + 2_500L
            while (coordinator.heroTrailerUrl.value == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            assertEquals("IMDb 与元数据尚未返回时，豆瓣直链应已抢先产出", "https://vt3.doubanio.com/fast.mp4", coordinator.heroTrailerUrl.value)

            // 放行慢速 IMDb 后，若豆瓣播放报错仍可无缝切换至 IMDb 候选
            slowGate.countDown()
            coordinator.onHeroTrailerPlaybackError("https://vt3.doubanio.com/fast.mp4")
            val fallbackDeadline = System.currentTimeMillis() + 2_500L
            while (coordinator.heroTrailerUrl.value == null && System.currentTimeMillis() < fallbackDeadline) {
                Thread.sleep(20)
            }
            assertEquals("https://imdb-video.media-imdb.com/slow.mp4", coordinator.heroTrailerUrl.value)
        } finally {
            slowGate.countDown()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }
}
