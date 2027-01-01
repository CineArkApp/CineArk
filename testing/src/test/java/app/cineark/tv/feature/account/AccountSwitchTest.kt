package app.cineark.tv.feature.account

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.feature.server.CachedHome
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.cache.db.MetadataCacheDao
import app.cineark.tv.core.data.net.execute
import app.cineark.tv.app.AppGraph
import app.cineark.tv.feature.home.HomeChartsRepository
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
import app.cineark.tv.feature.search.CrossServerAndSearchCoordinator
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.home.HomeAndAccountCoordinator
import app.cineark.tv.feature.library.LibraryBrowseCoordinator
import app.cineark.tv.feature.library.LibrarySortBy
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.applyIsolatedAccountMode
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyRouteFailover
import app.cineark.tv.feature.state.commitHomeSnapshot
import app.cineark.tv.feature.player.PlaybackSessionCoordinator
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.player.createStreamingHttpClient
import app.cineark.tv.feature.state.forAccount
import app.cineark.tv.feature.state.searchWarning

class AccountSwitchTest {
    @Test
    fun cancellingSeasonLoadCannotFailTheNextPlaybackSession() = runBlocking {
        val dir = Files.createTempDirectory("cancel_playback").toFile()
        val started = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val http = mockHttp {
            started.countDown()
            gate.await(8, TimeUnit.SECONDS)
            200 to """{"Items":[]}"""
        }
        val repo = ServerRepository(InMemoryServerDao(), http)
        val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "token", "u")
        val store = MainStateStore(MainUiState(activeServer = server))
        val playback = PlaybackSessionCoordinator(
            appContext = testApp(dir), httpClient = { http }, serverRepository = { repo },
            danmakuRepository = { error("unused") }, introRepository = { error("unused") },
            playbackPositionDao = { error("unused") }, introManualMarkDao = { error("unused") },
            settingsState = { AppSettingsStore.Settings() }, onEnableFfmpegAudioDecode = {},
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            updateDetails = store::updateDetails,
            applyRouteFailover = { srv, list -> store.applyRouteFailover(srv, list, syncDetailServer = true) },
            applyItemProgressLocally = store::applyItemProgressLocally,
            currentEpoch = { 1L }, detailServer = { server }, onEnsureEpisodesLoaded = { _, _ -> },
            onRefreshResumeFromServer = {}, onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
        )
        try {
            playback.play(LibraryItem("old", "Old", ItemType.SEASON, seriesId = "show"))
            kotlinx.coroutines.withTimeout(4000L) {
                while (started.count != 0L) delay(5)
            }
            val oldJob = coroutineContext.job.children.first()
            playback.play(LibraryItem("next", "Next", ItemType.SEASON, seriesId = "show"))
            oldJob.join()
            assertEquals("next", playback.currentSession.value?.item?.id)
            assertNull(playback.currentSession.value?.setupError)
            assertNull(store.value.detailsError)
            assertNull(store.value.error)
        } finally {
            playback.stopPlayback()
            gate.countDown()
            coroutineContext.job.children.toList().joinAll()
            dir.deleteRecursively()
        }
    }

    @Test
    fun homeStartsThirdSectionWhileFirstIsStillPending() = runBlocking {
        val dir = Files.createTempDirectory("home_window").toFile()
        val gate = CountDownLatch(1)
        val firstSections = CountDownLatch(2)
        try {
            val app = testApp(dir)
            val server = MediaServer("s", "JF", "https://jf.test", ServerType.JELLYFIN, "token", "u")
            val store = MainStateStore(MainUiState(activeServer = server))
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val http = mockHttp { request ->
                val parent = request.url.queryParameter("ParentId")
                if (request.url.encodedPath.endsWith("/Views")) {
                    return@mockHttp 200 to """{"Items":[{"Id":"v1","Name":"A"},{"Id":"v2","Name":"B"},{"Id":"v3","Name":"C"}]}"""
                }
                val response = 200 to """{"Items":[{"Id":"m","Name":"M","Type":"Movie"}]}"""
                if (parent == null) return@mockHttp response
                peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                try {
                    // 只统计分区请求。让前两个请求先重叠，避免 v2 在 v1 获得调度前就完成。
                    if (parent == "v1" || parent == "v2") {
                        firstSections.countDown()
                        check(firstSections.await(3, TimeUnit.SECONDS))
                    }
                    if (parent == "v1") gate.await(8, TimeUnit.SECONDS)
                    response
                } finally {
                    active.decrementAndGet()
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http)
            val coordinator = testHomeCoordinator(
                appContext = app,
                serverRepository = { repo },
                http = http,
                dir = dir,
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> error(e) },
            )
            coordinator.startHomeLoad(server, false, 1L)
            kotlinx.coroutines.withTimeout(4000L) {
                while (store.value.librarySections.size < 2) delay(5)
            }
            assertEquals(listOf("v2", "v3"), store.value.librarySections.map { it.view.id })
            assertEquals(2, peak.get())
            gate.countDown()
            coroutineContext.job.children.toList().joinAll()
            assertEquals(listOf("v1", "v2", "v3"), store.value.librarySections.map { it.view.id })
        } finally {
            repeat(2) { firstSections.countDown() }
            gate.countDown()
            dir.deleteRecursively()
        }
    }

    private fun testHomeCoordinator(
        appContext: Application,
        serverRepository: () -> ServerRepository,
        http: OkHttpClient,
        dir: File,
        settingsState: () -> AppSettingsStore.Settings,
        scope: CoroutineScope,
        store: MainStateStore,
        onReloadServerHome: (MediaServer?) -> Unit,
        reportError: (String, Throwable) -> String,
        metadataRepository: () -> MetadataRepository = { error("unused") },
        clockMs: () -> Long = { System.currentTimeMillis() },
        onServerRemoved: (MediaServer) -> Unit = {},
    ): HomeAndAccountCoordinator = HomeAndAccountCoordinator(
        appContext = appContext,
        serverRepository = serverRepository,
        accountIconCatalogRepository = { AccountIconCatalogRepository(http, dir) },
        homeChartsRepository = { error("unused") },
        metadataRepository = metadataRepository,
        externalVideoProvider = { ExternalVideoProvider(http) },
        settingsState = settingsState,
        scope = scope,
        readAccount = { store.accountState.value },
        readHome = { store.homeState.value },
        hasLibraryViewItems = { store.libraryState.value.libraryViewItems != null },
        hasCurrentDetailItem = { store.detailsState.value.currentItem != null },
        updateAccount = store::updateAccount,
        updateHome = store::updateHome,
        applyIsolatedAccountMode = store::applyIsolatedAccountMode,
        commitHomeSnapshot = store::commitHomeSnapshot,
        clearLibraryViewItems = { store.updateLibrary { it.copy(libraryViewItems = null) } },
        applyRouteFailover = { srv, list -> store.applyRouteFailover(srv, list, syncDetailServer = false) },
        currentEpoch = { 1L },
        onReloadServerHome = onReloadServerHome,
        reportError = reportError,
        clockMs = clockMs,
        onServerRemoved = onServerRemoved,
    )

    private fun testLibraryCoordinator(
        appContext: Application,
        serverRepository: ServerRepository,
        settingsState: () -> AppSettingsStore.Settings,
        scope: CoroutineScope,
        store: MainStateStore,
        currentEpoch: () -> Long = { 1L },
        reportError: (String, Throwable) -> String,
        clockMs: () -> Long = { System.currentTimeMillis() },
    ): LibraryBrowseCoordinator = LibraryBrowseCoordinator(
        appContext = appContext,
        serverRepository = serverRepository,
        settingsState = settingsState,
        scope = scope,
        readAccount = { store.accountState.value },
        readHomeLibraryViews = { store.homeState.value.libraryViews },
        readLibrary = { store.libraryState.value },
        updateLibrary = store::updateLibrary,
        updateFavorites = { favs -> store.updatePersonal { it.copy(favorites = favs) } },
        updateHomeLibraryViews = { views -> store.updateHome { it.copy(libraryViews = views) } },
        currentEpoch = currentEpoch,
        reportError = reportError,
        clockMs = clockMs,
    )

    private fun searchCoordinator(
        http: OkHttpClient,
        timeoutMs: Long,
        scope: CoroutineScope,
        store: MainStateStore,
    ): CrossServerAndSearchCoordinator {
        val repo = ServerRepository(InMemoryServerDao(), http)
        return CrossServerAndSearchCoordinator(
            serverRepository = { repo }, metadataRepository = { error("unused") },
            settingsState = { AppSettingsStore.Settings(searchSource = "媒体库", crossServerSearch = true) },
            scope = scope,
            readAccount = { store.accountState.value },
            readSearch = { store.searchState.value },
            readDetails = { store.detailsState.value },
            updateSearch = store::updateSearch,
            updateDetails = store::updateDetails,
            currentEpoch = { 1L }, serverTimeoutMs = timeoutMs,
        )
    }

    @Test
    fun searchPublishesFastGroupsInStableOrderAndLimitsConcurrentServers() = runBlocking {
        val servers = List(6) { MediaServer("s$it", "S$it", "https://s$it.test", ServerType.JELLYFIN, "token", "u") }
        val store = MainStateStore(MainUiState(activeServer = servers.last(), servers = servers))
        val gate = CountDownLatch(1)
        val firstWave = CountDownLatch(3)
        val peak = AtomicInteger()
        val active = AtomicInteger()
        val http = mockHttp { request ->
            val id = request.url.host.substringBefore('.')
            peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            try {
                firstWave.countDown()
                firstWave.await(3, TimeUnit.SECONDS)
                if (id == "s5") gate.await(8, TimeUnit.SECONDS)
                200 to """{"Items":[{"Id":"$id","Name":"M","Type":"Movie"}]}"""
            } finally {
                active.decrementAndGet()
            }
        }
        val coordinator = searchCoordinator(http, 7000L, this, store)
        try {
            coordinator.search("film")
            kotlinx.coroutines.withTimeout(4000L) {
                while (store.value.crossServerSearchGroups.size < 5) delay(5)
            }
            assertTrue(store.value.searchLoading)
            assertEquals(3, peak.get())
            assertEquals(servers.dropLast(1), store.value.crossServerSearchGroups.map { it.server })
        } finally {
            gate.countDown()
        }
        coroutineContext.job.children.toList().joinAll()
        assertFalse(store.value.searchLoading)
        assertEquals(listOf("s5", "s0", "s1", "s2", "s3", "s4"), store.value.serverSearchResults.map { it.id })
    }

    @Test
    fun remoteVersionRequiresMatchingSeasonAndEpisodeAndReportsUnavailableServers() = runBlocking {
        val names = listOf("local", "missingseason", "missingepisode", "wrongseason", "wrongtype", "offline", "exact")
        val servers = names.map { MediaServer(it, it, "https://$it.test", ServerType.JELLYFIN, "token", "u") }
        val episode = LibraryItem("local-ep", "八", ItemType.EPISODE, seriesName = "剧集",
            seriesId = "show", parentIndexNumber = 2, indexNumber = 8)
        val store = MainStateStore(MainUiState(activeServer = servers.first(), servers = servers, currentItem = episode))
        val http = mockHttp { req ->
            val host = req.url.host.substringBefore('.')
            val season = if (host == "missingseason") 1 else 2
            val number = if (host == "missingepisode") 1 else 8
            val parent = if (host == "wrongseason") 1 else season
            val ep = """{"Id":"ep","Name":"八","Type":"Episode","SeriesId":"show","SeasonId":"season","IndexNumber":$number,"ParentIndexNumber":$parent}"""
            when {
                host == "offline" -> 503 to "offline"
                host == "wrongtype" -> 200 to """{"Items":[{"Id":"bad","Name":"剧集","Type":"Movie"}]}"""
                req.url.queryParameter("SearchTerm") != null ->
                    200 to """{"Items":[{"Id":"show","Name":"剧集","Type":"Series"}]}"""
                req.url.encodedPath.endsWith("/Seasons") ->
                    200 to """{"Items":[{"Id":"season","Name":"季","Type":"Season","IndexNumber":$season}]}"""
                req.url.encodedPath.endsWith("/Episodes") -> 200 to """{"Items":[$ep]}"""
                else -> 200 to ep
            }
        }
        val coordinator = searchCoordinator(http, 3000L, this, store)
        coordinator.searchCrossServerVersions(servers.first())
        coroutineContext.job.children.toList().joinAll()
        assertEquals(listOf("exact"), store.value.crossServerVersions.map { it.server.id })
        assertEquals(8, store.value.crossServerVersions.single().item.indexNumber)
        assertEquals(listOf("offline"), store.value.failedVersionServers)
        store.updateDetails { it.copy(currentItem = episode.copy(indexNumber = null)) }
        coordinator.searchCrossServerVersions(servers.first())
        coroutineContext.job.children.toList().joinAll()
        assertTrue(store.value.crossServerVersions.isEmpty())
    }

    @Test
    fun partialSearchRetainsIdenticalIdsAndClearsWarningOnRetry() = runBlocking {
        val servers = listOf("a", "b", "slow").map {
            MediaServer(it, it, "https://$it.test", ServerType.JELLYFIN, "token", "u")
        }
        val store = MainStateStore(MainUiState(activeServer = servers.first(), servers = servers))
        val http = mockHttp { req ->
            if (req.url.host == "slow.test" && req.url.queryParameter("SearchTerm") == "first") {
                400 to "bad request"
            } else 200 to """{"Items":[{"Id":"shared","Name":"Movie","Type":"Movie"}]}"""
        }
        val coordinator = searchCoordinator(http, 3000L, this, store)
        coordinator.search("first")
        coroutineContext.job.children.toList().joinAll()
        assertEquals(listOf("a", "b"), store.value.crossServerSearchGroups.map { it.server.id })
        assertEquals(2, store.value.serverSearchResults.size)
        assertEquals(listOf("slow"), store.value.failedSearchServers)
        assertTrue(store.value.searchWarning(store.value.failedSearchServers)!!.contains("slow"))
        assertNull(store.value.searchError)
        coordinator.search("second")
        coroutineContext.job.children.toList().joinAll()
        assertEquals(3, store.value.crossServerSearchGroups.size)
        assertTrue(store.value.failedSearchServers.isEmpty())
    }

    @Test
    fun crossServerVersionsShowRemoteMatchBeforeLocalAndExcludeCurrentItem() = runBlocking {
        val local = MediaServer("local", "Local", "https://local.test", ServerType.JELLYFIN, "tok", "u")
        val remote = local.copy(id = "remote", baseUrl = "https://remote.test")
        val store = MainStateStore(MainUiState(activeServer = local, servers = listOf(remote, local),
            currentItem = LibraryItem("original", "Movie", ItemType.MOVIE)))
        val gate = CountDownLatch(1)
        val http = mockHttp { request ->
            val isLocal = request.url.host == "local.test"
            if (isLocal) gate.await(6, TimeUnit.SECONDS)
            val id = if (isLocal) "copy" else "original"
            val match = """{"Id":"$id","Name":"Movie","Type":"Movie"}"""
            if (request.url.queryParameter("SearchTerm") != null) {
                200 to """{"Items":[{"Id":"original","Name":"Movie","Type":"Movie"},$match]}"""
            } else 200 to match
        }
        val coordinator = searchCoordinator(http, 5000L, this, store)
        try {
            coordinator.searchCrossServerVersions(local)
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.crossServerVersions.isEmpty()) delay(5)
            }
            assertTrue(store.value.crossServerSearching)
            assertEquals(remote, store.value.crossServerVersions.single().server)
        } finally {
            gate.countDown()
        }
        coroutineContext.job.children.toList().joinAll()
        assertFalse(store.value.crossServerSearching)
        assertEquals(listOf(local, remote), store.value.crossServerVersions.map { it.server })
        assertEquals(listOf("copy", "original"), store.value.crossServerVersions.map { it.item.id })
    }

    @Test
    fun manualSearchConsumesDebounceAndSupersededQueryCannotPublish() = runBlocking {
        val server = MediaServer("test", "Test", "https://search.test", ServerType.JELLYFIN, "token", "u")
        val store = MainStateStore(MainUiState(activeServer = server))
        val gate = CountDownLatch(1)
        val calls = AtomicInteger()
        val http = mockHttp { request ->
            val term = request.url.queryParameter("SearchTerm")
            calls.incrementAndGet()
            if (term == "old") gate.await(5, TimeUnit.SECONDS)
            200 to """{"Items":[{"Id":"$term","Name":"M","Type":"Movie"}]}"""
        }
        val coordinator = searchCoordinator(http, 6000L, this, store)
        try {
            coordinator.search("old")
            kotlinx.coroutines.withTimeout(3000L) { while (calls.get() == 0) delay(5) }
            coordinator.scheduleSearch("ignored")
            coordinator.scheduleSearch("new")
            coordinator.search(" new ")
            coordinator.search("new")
            kotlinx.coroutines.withTimeout(3000L) { while (store.value.lastSearchQuery != "new") delay(5) }
        } finally {
            gate.countDown()
        }
        delay(400)
        assertEquals(2, calls.get())
        assertEquals("new", store.value.serverSearchResults.single().id)
        assertFalse(store.value.searchLoading)
    }

    @Test
    fun timeoutFreesSlotForQueuedSearchAndClearsLoading() = runBlocking {
        val servers = List(4) { MediaServer("s$it", "S", "https://s$it.test", ServerType.JELLYFIN, "tok", "u") }
        val store = MainStateStore(MainUiState(activeServer = servers.first(), servers = servers))
        val gate = CountDownLatch(1)
        val http = mockHttp { request ->
            if (request.url.host != "s3.test") gate.await(5, TimeUnit.SECONDS)
            200 to """{"Items":[{"Id":"${request.url.host}","Name":"M","Type":"Movie"}]}"""
        }
        try {
            val coordinator = searchCoordinator(http, 500L, this, store)
            coordinator.search("film")
            val jobs = coroutineContext.job.children.toList()
            kotlinx.coroutines.withTimeout(3000L) { jobs.joinAll() }
            assertFalse(store.value.searchLoading)
            assertEquals("s3.test", store.value.serverSearchResults.single().id)
            assertEquals(setOf("s0", "s1", "s2"), store.value.failedSearchServers.toSet())
        } finally {
            gate.countDown()
        }
    }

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
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int {
            val i = rows.indexOfFirst { it.id == profile.id }
            if (i < 0) return 0
            rows[i] = rows[i].copy(name = profile.name, username = profile.username, avatarTag = profile.avatarTag)
            return 1
        }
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
            heroItems = listOf(old), serverSearchResults = listOf(old), itemFavoriteOverrides = mapOf((a.id to "42") to true),
            updateStatus = "ok",
        )
        for (target in listOf(b, null)) {
            val next = initial.forAccount(target)
            assertEquals(target, next.activeServer)
            assertEquals(target != null, next.loading)
            assertFalse(next.detailsLoading)
            assertFalse(next.libraryLoading)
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
            val store = MainStateStore(MainUiState(activeServer = serverA))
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
            val coordinator = testLibraryCoordinator(
                appContext = testApp(tempDir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                currentEpoch = { epoch },
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            val moviesView = MediaLibraryView(id = "v-movies", name = "电影", collectionType = "movies")

            // 1) 首次打开视图发 1 次请求，TTL 内再次打开命中内存缓存 0 请求
            coordinator.openLibraryView(moviesView)
            val deadline1 = System.currentTimeMillis() + 3_000L
            while (store.value.libraryViewItems?.firstOrNull()?.id != "m-1" && System.currentTimeMillis() < deadline1) {
                Thread.sleep(10)
            }
            assertEquals(listOf("m-1"), store.value.libraryViewItems?.map { it.id })
            assertEquals(1, hits.get())

            coordinator.openLibraryView(moviesView)
            assertEquals("TTL 内重开同一媒体库不应重复请求服务器", 1, hits.get())

            // 2) 切换排序缓存复用
            coordinator.reloadLibraryWithOptions("SortName", descending = false, collapseBoxSetItems = false, filters = null)
            val deadline2 = System.currentTimeMillis() + 3_000L
            while (hits.get() < 2 || store.value.libraryLoading) {
                if (System.currentTimeMillis() > deadline2) break
                Thread.sleep(10)
            }
            assertEquals(2, hits.get())
            assertFalse(store.value.loading)
            coordinator.reloadLibraryWithOptions("SortName", descending = false, collapseBoxSetItems = false, filters = null)
            assertEquals("TTL 内重复切换相同排序不应重打网络", 2, hits.get())

            // 3) 缓存过期后发起 A 服慢请求，在途切号到 B 服，旧 A 响应不得覆写 B 状态
            nowMs += CachePolicy.LIBRARY_VIEW_MEMORY_TTL_MS + 1L
            slowAEnabled.set(true)
            coordinator.openLibraryView(moviesView)
            assertTrue(slowAStarted.await(3, TimeUnit.SECONDS))

            epoch++
            coordinator.onAccountSwitched()
            store.replace(store.value.forAccount(serverB))
            coordinator.openLibraryView(moviesView)
            val deadline3 = System.currentTimeMillis() + 3_000L
            while (store.value.libraryViewItems?.firstOrNull()?.id != "fresh-b" && System.currentTimeMillis() < deadline3) {
                Thread.sleep(10)
            }
            releaseSlowA.countDown()
            Thread.sleep(80)
            assertEquals(listOf("fresh-b"), store.value.libraryViewItems?.map { it.id })
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun queuesLimitConcurrencyAndOnlyApiRateLimitsBlockOtherQueues() = runBlocking {
        val dir = Files.createTempDirectory("dispatcher_test").toFile()
        try {
            val graph = AppGraph(testApp(dir))
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val hits = AtomicInteger()
            val ready = CountDownLatch(8)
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
            val preview = measured(graph.previewHttpClient)
            assertEquals(1, preview.dispatcher.maxRequestsPerHost)
            assertSame(api.connectionPool, preview.connectionPool)
            assertEquals(3, api.dispatcher.maxRequestsPerHost)
            assertEquals(4, images.dispatcher.maxRequestsPerHost)
            val req = Request.Builder().url("https://jf.test/").build()
            List(32) { index ->
                async { listOf(api, images, preview)[index % 3].execute(req) { it.code } }
            }.awaitAll()
            assertEquals(8, peak.get())
            assertEquals(429, images.execute(req.newBuilder().url("https://jf.test/busy").build()) { it.code })
            assertTrue(runCatching { images.execute(req) { it.code } }.isFailure)
            assertEquals(200, api.execute(req) { it.code })
            assertEquals(200, preview.execute(req) { it.code })
            assertEquals(35, hits.get())
            assertEquals(429, api.execute(req.newBuilder().url("https://jf.test/busy").build()) { it.code })
            assertTrue(runCatching { api.execute(req) { it.code } }.isFailure)
            assertTrue(runCatching { preview.execute(req) { it.code } }.isFailure)
            assertEquals(36, hits.get())
            val player = createStreamingHttpClient(api, "jf.test", activePlayback = true)
            assertEquals(200, player.execute(req) { it.code })
            assertEquals(200, api.execute(req.newBuilder().url("https://other.test/").build()) { it.code })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun homeAndViewSnapshotsRequireMatchingIdentityEvenWithIdenticalServerAndViewIds() = runBlocking {
        val dir = Files.createTempDirectory("snapshot_scope").toFile()
        try {
            val app = testApp(dir)
            val owner = MediaServer("s", "Home", "https://jf.test", ServerType.JELLYFIN, "tok", "user")
            val scope = owner.cacheScope()
            val items = listOf(LibraryItem("private", "Movie", ItemType.MOVIE))
            LibraryCache.write(app, owner.id, CachedHome(items = items, accountScope = scope))
            LibraryCache.writeView(app, owner.id, "movies", scope, items)
            for (other in listOf(
                owner.copy(userId = "other"),
                owner.copy(accessToken = "new"),
                owner.copy(baseUrl = "https://other.test"),
                owner.copy(type = ServerType.EMBY),
            )) {
                assertNull(LibraryCache.read(app, other.id, other.cacheScope()))
                assertNull(LibraryCache.readView(app, other.id, "movies", other.cacheScope()))
            }
            assertEquals(items, LibraryCache.read(app, owner.id, scope)?.items)
            assertEquals(items, LibraryCache.readView(app, owner.id, "movies", scope))
            for (path in listOf("home_cache/s.json", "view_cache/s_movies.json")) {
                val file = File(dir, path)
                file.writeText(file.readText().replace(",\"accountScope\":\"$scope\"", ""))
            }
            assertNull(LibraryCache.read(app, owner.id, scope))
            assertNull(LibraryCache.readView(app, owner.id, "movies", scope))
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
            val store = MainStateStore(MainUiState(activeServer = server))
            val hits = AtomicInteger()
            var failResume = false
            val http = mockHttp { request ->
                hits.incrementAndGet()
                when {
                    request.url.encodedPath.endsWith("/Resume") && failResume -> 503 to "{}"
                    request.url.encodedPath.endsWith("/Views") -> 200 to
                        """{"Items":[{"Id":"v1","Name":"A","CollectionType":"movies"},{"Id":"v2","Name":"B","CollectionType":"movies"}]}"""
                    else -> 200 to """{"Items":[{"Id":"m","Name":"M","Type":"Movie","UserData":{"PlaybackPositionTicks":600000000}}]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http)
            val coordinator = testHomeCoordinator(
                appContext = app,
                serverRepository = { repo },
                http = http,
                dir = dir,
                settingsState = { AppSettingsStore.Settings(hideHomeRecommendations = true) },
                scope = this,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> error(e) },
            )
            coordinator.startHomeLoad(server, false, 1L)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(6, hits.getAndSet(0))
            assertEquals(2, store.value.librarySections.size)
            coordinator.onAccountSwitched()
            store.replace(MainUiState(activeServer = server))
            failResume = true
            coordinator.startHomeLoad(server, false, 1L)
            coroutineContext.job.children.toList().joinAll()
            assertEquals(1, hits.get())
            assertEquals(2, store.value.librarySections.size)
            assertEquals("m", store.value.resumeItems.single().id)
            assertEquals("m", LibraryCache.read(app, server.id, server.cacheScope())?.resumeItems?.single()?.id)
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
            val store = MainStateStore(MainUiState(activeServer = server))
            val browser = testLibraryCoordinator(
                appContext = testApp(dir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings(libraryDefaultSort = "名称") },
                scope = this,
                store = store,
                reportError = { _, e -> error(e) },
            )
            suspend fun settled() = coroutineContext.job.children.toList().joinAll()
            browser.openLibraryView(null)
            settled()
            browser.reloadLibraryWithOptions("SortName", false, false, "IsFavorite")
            settled()
            assertEquals("m", store.value.libraryViewItems?.single()?.id)
            assertTrue(repo.setFavorite(server, "m", false))
            browser.reloadLibraryWithOptions("SortName", false, false, null)
            settled()
            browser.reloadLibraryWithOptions("SortName", false, false, "IsFavorite")
            settled()
            assertEquals(2, hits.get())
            assertEquals(0, store.value.libraryViewItems?.size)

            // 模拟重新收藏后从详情页回到媒体库，observeLibraryChanges 应自动重拉当前 IsFavorite 筛选。
            favorite = true
            assertTrue(repo.setFavorite(server, "m", true))
            val observer = launch { browser.observeLibraryChanges() }
            try {
                val deadline = System.currentTimeMillis() + 3_000L
                while ((store.value.libraryViewItems?.size ?: 0) == 0 && System.currentTimeMillis() < deadline) {
                    delay(15)
                }
                assertEquals(3, hits.get())
                assertEquals("m", store.value.libraryViewItems?.single()?.id)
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
                    // 成功的空观看列表才应命中冷却。缺少 Items 属于无效响应，下一次需单独补拉。
                    path.endsWith("/Users/u1/Items") -> 200 to """{"Items":[],"TotalRecordCount":0}"""
                    else -> 200 to "{}"
                }
            }
            val repo = ServerRepository(dao, http, clockMs = { nowMs })
            val server = repo.servers().single()
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
            fun newCoordinator() = testHomeCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                http = http,
                dir = tempDir,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )

            val coordinator = newCoordinator()
            coordinator.syncAllAccountProfiles(listOf(server))
            assertTrue(store.value.activeServer?.avatarUrl.orEmpty().contains("tag1"))
            assertEquals(store.value.servers.single(), store.value.activeServer)
            val hitsAfterFirst = profileHits.get()
            assertTrue(hitsAfterFirst >= 1)

            // 冷却期内再次同步应直接跳过
            nowMs += CachePolicy.SERVER_ACCOUNT_SYNC_COOLDOWN_MS - 1_000L
            coordinator.syncAllAccountProfiles(listOf(server))
            newCoordinator().syncAllAccountProfiles(listOf(server))
            assertEquals("冷却期内重复进谁在看不得再次同步资料", hitsAfterFirst, profileHits.get())

            // 超过冷却期后允许重新同步
            nowMs += 2_000L
            val newSession = server.copy(accessToken = "replaced")
            store.updateAccount { it.copy(activeServer = newSession, servers = listOf(newSession)) }
            coordinator.syncAllAccountProfiles(listOf(server))
            assertTrue(profileHits.get() > hitsAfterFirst)
            assertEquals(newSession, store.value.activeServer)
            assertEquals(listOf(newSession), store.value.servers)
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
                    accountScope = server.cacheScope(),
                ),
            )

            val http = mockHttp { req ->
                if (req.url.encodedPath.endsWith("/Users/u1/Items/Resume")) {
                    200 to """{"Items":[{"Id":"ep-1","Name":"Episode 1","Type":"Episode","UserData":{"PlaybackPositionTicks":600000000}}]}"""
                } else {
                    200 to """{"Items":[]}"""
                }
            }
            val repo = ServerRepository(InMemoryServerDao(), http, clockMs = { nowMs })
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server, items = listOf(existingMovie)))

            val coordinator = testHomeCoordinator(
                appContext = app,
                serverRepository = { repo },
                http = http,
                dir = tempDir,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            coordinator.recordHomeCacheTimestamp(server, originalCachedAtMs)

            // 2 分钟后刷新继续观看：磁盘 cachedAtMs 必须保留全量首页同步时间戳，不得滑动重置软 TTL
            nowMs += 120_000L
            coordinator.refreshResumeFromServer(server)
            assertEquals(listOf("ep-1"), store.value.resumeItems.map { it.id })
            val afterFirst = LibraryCache.read(app, server.id, server.cacheScope(), nowMs = nowMs)
            assertNotNull(afterFirst)
            assertEquals(listOf("ep-1"), afterFirst!!.resumeItems.map { it.id })
            assertEquals("refreshResumeFromServer 不得重置全量首页缓存时间戳", originalCachedAtMs, afterFirst.cachedAtMs)

            // 即使内存未预先登记时间戳（冷回退读盘），refreshResumeFromServer 仍应保留磁盘上的全量时间戳
            val freshCoordinator = testHomeCoordinator(
                appContext = app,
                serverRepository = { repo },
                http = http,
                dir = tempDir,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            nowMs += 30_000L
            freshCoordinator.refreshResumeFromServer(server)
            val afterSecond = LibraryCache.read(app, server.id, server.cacheScope(), nowMs = nowMs)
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
            val store = MainStateStore(MainUiState(activeServer = server))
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
            val coordinator = testLibraryCoordinator(
                appContext = testApp(tempDir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                reportError = { _, e -> e.message.orEmpty() },
                clockMs = { nowMs },
            )
            val mixedView = MediaLibraryView(id = "v-mixed", name = "混合库", collectionType = null)
            val (defaultSort, defaultDesc) = LibrarySortBy.fromSetting(AppSettingsStore.Settings().libraryDefaultSort)

            // 1) 打开混合库加载默认未过滤列表（Movie + Series）
            coordinator.openLibraryView(mixedView)
            val deadline1 = System.currentTimeMillis() + 3_000L
            while ((store.value.libraryLoading || store.value.libraryViewItems?.map { it.id } != listOf("m-all", "s-all")) &&
                System.currentTimeMillis() < deadline1
            ) {
                Thread.sleep(10)
            }
            assertEquals(listOf("m-all", "s-all"), store.value.libraryViewItems?.map { it.id })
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
            while ((store.value.libraryLoading || store.value.libraryViewItems?.map { it.id } != listOf("s-1")) &&
                System.currentTimeMillis() < deadline2
            ) {
                Thread.sleep(10)
            }
            assertEquals(listOf("s-1"), store.value.libraryViewItems?.map { it.id })
            assertTrue(store.value.libraryHasMore)
            assertEquals(2, recordedQueries.size)
            assertEquals("Series", recordedQueries[1].first)
            assertEquals("0", recordedQueries[1].second)

            // 3) 触底分页 loadMoreLibrary 必须继续携带 typeOverride=SERIES，不得混入未过滤条目或污染默认缓存键
            coordinator.loadMoreLibrary()
            val deadline3 = System.currentTimeMillis() + 3_000L
            while ((store.value.libraryLoadingMore || store.value.libraryViewItems?.size != 2) &&
                System.currentTimeMillis() < deadline3
            ) {
                Thread.sleep(10)
            }
            assertEquals(3, recordedQueries.size)
            assertEquals("Series", recordedQueries[2].first)
            assertEquals("1", recordedQueries[2].second)
            assertEquals(listOf("s-1", "s-2"), store.value.libraryViewItems?.map { it.id })

            // 4) 重开混合库应命中未被污染的默认未过滤缓存，直接返回 m-all + s-all 且不重打网络
            coordinator.openLibraryView(mixedView)
            assertEquals("未过滤基础缓存键不应被 typeOverride 分页污染", 3, recordedQueries.size)
            assertEquals(listOf("m-all", "s-all"), store.value.libraryViewItems?.map { it.id })

            // 5) 切换排序后再切回默认排序，应命中 openLibraryView 写入的 $cacheId:$typeKey 内存缓存
            coordinator.reloadLibraryWithOptions("SortName", descending = false, collapseBoxSetItems = false, filters = null)
            val deadline4 = System.currentTimeMillis() + 3_000L
            while ((store.value.libraryLoading || store.value.libraryViewItems?.map { it.id } != listOf("s-all", "m-all")) &&
                System.currentTimeMillis() < deadline4
            ) {
                Thread.sleep(10)
            }
            assertEquals(4, recordedQueries.size)
            assertEquals(listOf("s-all", "m-all"), store.value.libraryViewItems?.map { it.id })
            coordinator.reloadLibraryWithOptions(defaultSort.apiValue, descending = defaultDesc, collapseBoxSetItems = false, filters = null)
            assertEquals("切回默认排序应命中 openLibraryView 预填的分类型内存缓存", 4, recordedQueries.size)
            assertEquals(listOf("m-all", "s-all"), store.value.libraryViewItems?.map { it.id })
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
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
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
            val coordinator = testHomeCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                http = http,
                dir = tempDir,
                settingsState = { AppSettingsStore.Settings(ratingSources = "媒体库") },
                scope = scope,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                metadataRepository = { MetadataRepository(cache = InMemoryMetadataCacheDao(), http = http) },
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
            val store = MainStateStore(MainUiState(servers = listOf(server), activeServer = server))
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
            val coordinator = testHomeCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                http = http,
                dir = tempDir,
                settingsState = { AppSettingsStore.Settings(ratingSources = "媒体库") },
                scope = scope,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                metadataRepository = { MetadataRepository(cache = InMemoryMetadataCacheDao(), http = http) },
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

    @Test
    fun loginSecondServerIsIsolatedFromGlobalLoadingAndClearLoginCancelsInFlight() {
        val tempDir = Files.createTempDirectory("multi_server_login").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val slowGate = CountDownLatch(1)
        val slowEntered = CountDownLatch(1)
        try {
            val existing = ServerAccount(
                serverId = "srv-1",
                userId = "u1",
                name = "主服一",
                baseUrl = "https://srv1.test",
                accessToken = "tok1",
                type = ServerType.JELLYFIN,
                username = "bob",
            )
            val dao = InMemoryServerDao(listOf(existing))
            val http = mockHttp { req ->
                val url = req.url.toString()
                if (req.url.host == "slow.test") {
                    slowEntered.countDown()
                    slowGate.await(5, TimeUnit.SECONDS)
                    return@mockHttp 500 to "{}"
                }
                when {
                    "/System/Info/Public" in url -> 200 to """{"ProductName":"Jellyfin Server","ServerName":"副服二"}"""
                    "/Users/AuthenticateByName" in url -> 200 to """{"AccessToken":"tok2","ServerId":"jf-2","User":{"Id":"u2","Name":"alice"}}"""
                    "/Users/u2" in url -> 200 to """{"Id":"u2","Name":"alice"}"""
                    else -> 200 to "{}"
                }
            }
            val repo = ServerRepository(dao, http, tempDir)
            // 模拟首页或详情页仍处于全局 loading=true 时进入「添加账号」页
            val store = MainStateStore(
                MainUiState(
                    servers = runBlocking { repo.servers() },
                    serversLoaded = true,
                    loading = true,
                    error = "旧页面错误",
                ),
            )
            val coordinator = testHomeCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                http = http,
                dir = tempDir,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                onReloadServerHome = {},
                reportError = { _, e -> e.message.orEmpty() },
                metadataRepository = { MetadataRepository(cache = InMemoryMetadataCacheDao(), http = http) },
            )

            assertFalse("全局 loading=true 不应让添加账号页陷入转圈禁用", store.value.loginLoading)
            assertNull(store.value.loginError)

            val doneLatch = CountDownLatch(1)
            var loggedIn: MediaServer? = null
            coordinator.loginServer(
                server = MediaServer("srv-2", "https://srv2.test", "https://srv2.test", ServerType.JELLYFIN),
                username = "alice",
                password = "secret",
            ) { srv ->
                loggedIn = srv
                doneLatch.countDown()
            }
            assertTrue("第二个服务器应顺利登录完成", doneLatch.await(5, TimeUnit.SECONDS))
            val afterAdd = store.value
            assertTrue(loggedIn?.id?.startsWith("acct-") == true)
            assertEquals(loggedIn?.id, afterAdd.servers.single { it.id != "srv-1" }.id)
            assertEquals("应保留主服并成功新增第二个服务器", 2, afterAdd.servers.size)
            assertFalse(afterAdd.loginLoading)
            assertNull(afterAdd.loginError)

            // 验证退出添加账号页时 clearLoginState 能立即取消在途登录并复位 loginLoading
            val cancelledDone = AtomicInteger(0)
            coordinator.loginServer(
                server = MediaServer("srv-3", "https://slow.test", "https://slow.test", ServerType.JELLYFIN),
                username = "charlie",
                password = "secret",
            ) { cancelledDone.incrementAndGet() }
            assertTrue(slowEntered.await(5, TimeUnit.SECONDS))
            assertTrue(store.value.loginLoading)

            coordinator.clearLoginState()
            val afterClear = store.value
            assertFalse(afterClear.loginLoading)
            assertNull(afterClear.loginError)
            slowGate.countDown()
            Thread.sleep(100)
            assertEquals(0, cancelledDone.get())
            assertFalse(store.value.loginLoading)
        } finally {
            slowGate.countDown()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun removingNonActiveAccountPurgesItsSearchResultsAndCrossServerVersions() = runBlocking {
        val tempDir = Files.createTempDirectory("remove_non_active_search").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val accA = ServerAccount(
                serverId = "srv-a",
                userId = "ua",
                name = "AccountA",
                baseUrl = "https://a.test",
                accessToken = "tok-a",
                type = ServerType.JELLYFIN,
                lastUsed = 200L,
            )
            val accB = ServerAccount(
                serverId = "srv-b",
                userId = "ub",
                name = "AccountB",
                baseUrl = "https://b.test",
                accessToken = "tok-b",
                type = ServerType.JELLYFIN,
                lastUsed = 100L,
            )
            val dao = InMemoryServerDao(listOf(accA, accB))
            var onlyBMatches = false
            val http = mockHttp { req ->
                val host = req.url.host
                when {
                    host == "a.test" && onlyBMatches -> 200 to """{"Items":[]}"""
                    host == "a.test" -> 200 to """{"Items":[{"Id":"a-1","Name":"Alpha","Type":"Movie"}]}"""
                    host == "b.test" -> 200 to """{"Items":[{"Id":"b-1","Name":"SecretB","Type":"Movie"}]}"""
                    else -> 200 to """{"Items":[]}"""
                }
            }
            val repo = ServerRepository(dao, http, tempDir)
            val initialServers = repo.servers()
            val srvA = initialServers.first { it.id == "srv-a" }
            val srvB = initialServers.first { it.id == "srv-b" }
            val store = MainStateStore(
                MainUiState(
                    servers = initialServers,
                    activeServer = srvA,
                    crossServerVersions = listOf(
                        CrossServerVersionCandidate(
                            key = "b:b-1",
                            server = srvB,
                            item = LibraryItem("b-1", "SecretB", ItemType.MOVIE),
                            serverLabel = "AccountB",
                            displayName = "SecretB",
                            resolutionSpec = "1080P",
                            detailSpec = "HEVC",
                        ),
                    ),
                ),
            )
            val searchCoordinator = CrossServerAndSearchCoordinator(
                serverRepository = { repo },
                metadataRepository = { error("unused") },
                settingsState = { AppSettingsStore.Settings(searchSource = "媒体库", crossServerSearch = true) },
                scope = scope,
                readAccount = { store.accountState.value },
                readSearch = { store.searchState.value },
                readDetails = { store.detailsState.value },
                updateSearch = store::updateSearch,
                updateDetails = store::updateDetails,
                currentEpoch = { 1L },
            )
            var reloaded = false
            val removedCallbacksDone = AtomicInteger(0)
            val homeCoordinator = testHomeCoordinator(
                appContext = testApp(tempDir),
                serverRepository = { repo },
                http = http,
                dir = tempDir,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                onReloadServerHome = { reloaded = true },
                reportError = { _, e -> e.message.orEmpty() },
                onServerRemoved = { removed ->
                    searchCoordinator.onServerRemoved(removed.id)
                    removedCallbacksDone.incrementAndGet()
                },
            )

            // 1) A 与 B 均命中跨服搜索，移除非当前账号 B 后，仅保留 A 的结果且不误重刷 A 首页
            searchCoordinator.search("secret")
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading || store.value.crossServerSearchGroups.size < 2) {
                    delay(10)
                }
            }
            assertEquals(listOf("srv-a", "srv-b"), store.value.crossServerSearchGroups.map { it.server.id })

            homeCoordinator.removeServer(srvB)
            // 等待账号移除与 onServerRemoved（含 updateSearch + updateDetails）完整执行完毕
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.servers.any { it.id == "srv-b" } || removedCallbacksDone.get() < 1) {
                    delay(10)
                }
            }
            val afterRemove1 = store.value
            assertFalse("移除非当前账号不应触发当前账号首页重载", reloaded)
            assertEquals(srvA.id, afterRemove1.activeServer?.id)
            assertEquals(listOf("srv-a"), afterRemove1.crossServerSearchGroups.map { it.server.id })
            assertEquals(listOf("a-1"), afterRemove1.serverSearchResults.map { it.id })
            assertTrue("跨服版本候选中也不得残留已删账号", afterRemove1.crossServerVersions.isEmpty())

            // 2) 若跨服搜索结果仅来自非当前账号 B，移除 B 后须清空结果并重置 lastSearchQuery
            dao.upsert(accB)
            val refreshed = repo.servers()
            store.updateAccount { it.copy(servers = refreshed) }
            onlyBMatches = true
            searchCoordinator.search("only-b")
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading || store.value.lastSearchQuery != "only-b") {
                    delay(10)
                }
            }
            assertEquals(listOf("b-1"), store.value.serverSearchResults.map { it.id })

            homeCoordinator.removeServer(srvB)
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.servers.any { it.id == "srv-b" } || removedCallbacksDone.get() < 2) {
                    delay(10)
                }
            }
            val afterRemove2 = store.value
            assertTrue(afterRemove2.crossServerSearchGroups.isEmpty())
            assertTrue(afterRemove2.serverSearchResults.isEmpty())
            assertEquals("", afterRemove2.lastSearchQuery)
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun rapidQueryChangeNeverMixesNewLibraryWithStaleTmdbResults() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val matrixTmdbGate = CountDownLatch(1)
        val matrixTmdbEntered = CountDownLatch(1)
        val duneLibGate = CountDownLatch(1)
        val duneLibEntered = CountDownLatch(1)
        try {
            val server = MediaServer("srv-1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u1")
            val store = MainStateStore(MainUiState(activeServer = server, servers = listOf(server)))
            val http = mockHttp { req ->
                val url = req.url.toString()
                when {
                    req.url.host == "jf.test" -> {
                        val term = req.url.queryParameter("SearchTerm").orEmpty()
                        if (term == "dune") {
                            duneLibEntered.countDown()
                            duneLibGate.await(5, TimeUnit.SECONDS)
                        }
                        200 to """{"Items":[{"Id":"lib-$term","Name":"Lib $term","Type":"Movie"}]}"""
                    }
                    "api.themoviedb.org/3/search/movie" in url -> {
                        val q = req.url.queryParameter("query").orEmpty()
                        if (q == "matrix") {
                            matrixTmdbEntered.countDown()
                            matrixTmdbGate.await(5, TimeUnit.SECONDS)
                        }
                        200 to """{"results":[{"id":${q.hashCode().and(0xFFFF)},"title":"TMDB $q","release_date":"2020-01-01"}]}"""
                    }
                    "api.themoviedb.org/3/search/tv" in url -> {
                        val q = req.url.queryParameter("query").orEmpty()
                        if (q == "matrix") {
                            matrixTmdbGate.await(5, TimeUnit.SECONDS)
                        }
                        200 to """{"results":[]}"""
                    }
                    else -> 404 to "{}"
                }
            }
            val serverRepo = ServerRepository(InMemoryServerDao(), http)
            val metaRepo = MetadataRepository(InMemoryMetadataCacheDao(), http, tmdbKeyProvider = { "tmdb-key" })
            val coordinator = CrossServerAndSearchCoordinator(
                serverRepository = { serverRepo },
                metadataRepository = { metaRepo },
                settingsState = { AppSettingsStore.Settings(searchSource = "全部", crossServerSearch = false) },
                scope = scope,
                readAccount = { store.accountState.value },
                readSearch = { store.searchState.value },
                readDetails = { store.detailsState.value },
                updateSearch = store::updateSearch,
                updateDetails = store::updateDetails,
                currentEpoch = { 1L },
            )

            // 先完成旧关键词 batman（媒体库 + TMDB 均有结果）
            coordinator.search("batman")
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading || store.value.searchResults.isEmpty()) delay(10)
            }
            assertEquals(listOf("lib-batman"), store.value.serverSearchResults.map { it.id })
            assertEquals(listOf("TMDB batman"), store.value.searchResults.map { it.title })

            // 切换为 matrix：媒体库立刻返回，TMDB 仍阻塞 → 不得将 lib-matrix 与旧 TMDB batman 混排显示
            coordinator.search("matrix")
            assertTrue(matrixTmdbEntered.await(3, TimeUnit.SECONDS))
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.serverSearchResults.map { it.id } != listOf("lib-matrix")) {
                    delay(10)
                }
            }
            val midState1 = store.value
            assertEquals(listOf("lib-matrix"), midState1.serverSearchResults.map { it.id })
            assertTrue("新媒体库结果落盘时必须清空未返回的旧 TMDB 结果", midState1.searchResults.isEmpty())
            assertTrue(midState1.searchLoading)

            matrixTmdbGate.countDown()
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading) delay(10)
            }
            val doneMatrix = store.value
            assertEquals(listOf("lib-matrix"), doneMatrix.serverSearchResults.map { it.id })
            assertEquals(listOf("TMDB matrix"), doneMatrix.searchResults.map { it.title })

            // 反向验证：切换为 dune，TMDB 抢先返回、媒体库阻塞 → 不得将 TMDB dune 与旧 lib-matrix 混排显示
            coordinator.search("dune")
            assertTrue(duneLibEntered.await(3, TimeUnit.SECONDS))
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchResults.map { it.title } != listOf("TMDB dune")) {
                    delay(10)
                }
            }
            val midState2 = store.value
            assertEquals(listOf("TMDB dune"), midState2.searchResults.map { it.title })
            assertTrue("新 TMDB 结果落盘时必须清空未返回的旧媒体库结果", midState2.serverSearchResults.isEmpty())
            assertTrue(midState2.searchLoading)

            duneLibGate.countDown()
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading) delay(10)
            }
            val doneDune = store.value
            assertEquals(listOf("lib-dune"), doneDune.serverSearchResults.map { it.id })
            assertEquals(listOf("TMDB dune"), doneDune.searchResults.map { it.title })
        } finally {
            matrixTmdbGate.countDown()
            duneLibGate.countDown()
            scope.cancel()
        }
    }

    @Test
    fun allMediaServersReturning503SetsSearchErrorInsteadOfEmptyNoMatch() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val s1 = MediaServer("s1", "S1", "https://s1.test", ServerType.JELLYFIN, "tok1", "u1")
            val s2 = MediaServer("s2", "S2", "https://s2.test", ServerType.JELLYFIN, "tok2", "u2")
            val store = MainStateStore(MainUiState(activeServer = s1, servers = listOf(s1, s2)))
            var mode = "all503"
            val http = mockHttp { req ->
                val host = req.url.host
                when {
                    host == "api.themoviedb.org" -> 200 to """{"results":[]}"""
                    mode == "all503" -> 503 to "Service Unavailable"
                    mode == "allEmpty" -> 200 to """{"Items":[]}"""
                    mode == "partial503" -> if (host == "s1.test") 503 to "Service Unavailable"
                    else 200 to """{"Items":[{"Id":"ok-2","Name":"Recovered","Type":"Movie"}]}"""
                    else -> 200 to """{"Items":[]}"""
                }
            }
            val serverRepo = ServerRepository(InMemoryServerDao(), http)
            val metaRepo = MetadataRepository(InMemoryMetadataCacheDao(), http, tmdbKeyProvider = { "tmdb-key" })
            val coordinator = CrossServerAndSearchCoordinator(
                serverRepository = { serverRepo },
                metadataRepository = { metaRepo },
                settingsState = { AppSettingsStore.Settings(searchSource = "全部", crossServerSearch = true) },
                scope = scope,
                readAccount = { store.accountState.value },
                readSearch = { store.searchState.value },
                readDetails = { store.detailsState.value },
                updateSearch = store::updateSearch,
                updateDetails = store::updateDetails,
                currentEpoch = { 1L },
            )

            // 1) 所有媒体服务器均返回 503 且无外部结果：必须设置 searchError，不得误判为无匹配结果，且不污染全局 error
            coordinator.search("outage")
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading || store.value.lastSearchQuery != "outage") delay(10)
            }
            val failedState = store.value
            assertFalse(failedState.searchLoading)
            assertTrue(failedState.serverSearchResults.isEmpty())
            assertTrue(failedState.searchResults.isEmpty())
            assertNotNull("所有媒体服务器 503 时必须输出搜索错误而非静默无结果", failedState.searchError)
            assertTrue("错误信息应反映 503/服务端不可用: ${failedState.searchError}", failedState.searchError!!.contains("503"))
            assertNull("搜索错误不得污染首页/库全局 error", failedState.error)

            // 2) 真正返回空结果（HTTP 200 []）时 searchError 为 null（正常展示“无匹配结果”）
            mode = "allEmpty"
            // 等待超过 RequestBackoff 3s 冷却期前用独立仓库模拟恢复后的正常查询
            val cleanRepo = ServerRepository(InMemoryServerDao(), http)
            val cleanCoordinator = CrossServerAndSearchCoordinator(
                serverRepository = { cleanRepo },
                metadataRepository = { metaRepo },
                settingsState = { AppSettingsStore.Settings(searchSource = "媒体库", crossServerSearch = true) },
                scope = scope,
                readAccount = { store.accountState.value },
                readSearch = { store.searchState.value },
                readDetails = { store.detailsState.value },
                updateSearch = store::updateSearch,
                updateDetails = store::updateDetails,
                currentEpoch = { 1L },
            )
            cleanCoordinator.search("missing")
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading || store.value.lastSearchQuery != "missing") delay(10)
            }
            val emptyState = store.value
            assertNull("正常空搜索不应报错", emptyState.searchError)
            assertTrue(emptyState.serverSearchResults.isEmpty())

            // 3) 仅部分服务器 503、另一台返回结果时正常展示结果且不报错
            mode = "partial503"
            cleanCoordinator.search("partial")
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.searchLoading || store.value.lastSearchQuery != "partial") delay(10)
            }
            val partialState = store.value
            assertNull(partialState.searchError)
            assertEquals(listOf("s1"), partialState.failedSearchServers)
            assertEquals(listOf("ok-2"), partialState.serverSearchResults.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun libraryAllTypeFilterClearsInitialDashboardTypeRestriction() = runBlocking {
        val tempDir = Files.createTempDirectory("lib_all_type_clear").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val server = MediaServer("srv-all", "All", "https://all.test", ServerType.JELLYFIN, "tok", "u1")
            val store = MainStateStore(MainUiState(activeServer = server))
            val seenTypes = java.util.Collections.synchronizedList(mutableListOf<String?>())
            val repo = ServerRepository(
                dao = InMemoryServerDao(),
                http = mockHttp { req ->
                    val inc = req.url.queryParameter("IncludeItemTypes")
                    seenTypes += inc
                    when (inc) {
                        "Movie" -> 200 to """{"TotalRecordCount":1,"Items":[{"Id":"m-only","Name":"MovieOnly","Type":"Movie"}]}"""
                        "Movie,Series" -> 200 to """{"TotalRecordCount":2,"Items":[{"Id":"m-only","Name":"MovieOnly","Type":"Movie"},{"Id":"s-also","Name":"SeriesAlso","Type":"Series"}]}"""
                        else -> 200 to """{"TotalRecordCount":0,"Items":[]}"""
                    }
                },
            )
            val browser = testLibraryCoordinator(
                appContext = testApp(tempDir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                reportError = { _, e -> e.message.orEmpty() },
            )

            // 从首页“电影 → 查看全部”进入媒体库（view = null, typeFilter = MOVIE）
            browser.openLibraryView(null, ItemType.MOVIE)
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.libraryLoading || store.value.libraryViewItems.isNullOrEmpty()) delay(10)
            }
            assertEquals(listOf("m-only"), store.value.libraryViewItems?.map { it.id })

            // 在筛选栏切换为“全部类型”（typeOverride = null）应解除 MOVIE 限制，请求 Movie,Series
            browser.reloadLibraryWithOptions("DateCreated", descending = true, collapseBoxSetItems = false, filters = null, typeOverride = null)
            kotlinx.coroutines.withTimeout(3000L) {
                while (store.value.libraryLoading || (store.value.libraryViewItems?.size ?: 0) < 2) delay(10)
            }
            assertEquals(listOf("m-only", "s-also"), store.value.libraryViewItems?.map { it.id })
            assertEquals(listOf("Movie", "Movie,Series"), seenTypes.toList())

            // 再次以 MOVIE 打开时不得被刚才的 Movie,Series 缓存污染
            browser.openLibraryView(null, ItemType.MOVIE)
            assertEquals(listOf("m-only"), store.value.libraryViewItems?.map { it.id })
        } finally {
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun openLibraryViewSynchronouslyClearsStaleItemsBeforeAsyncLoad() = runBlocking {
        val tempDir = Files.createTempDirectory("lib_sync_clear_test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val releaseNetwork = CountDownLatch(1)
        try {
            val server = MediaServer(
                id = "srv-a",
                name = "A",
                baseUrl = "http://127.0.0.1:8096",
                type = ServerType.EMBY,
                userId = "u1",
                accessToken = "tok1",
            )
            val staleHomeItem = LibraryItem(id = "home-stale", name = "StaleHome", type = ItemType.MOVIE)
            val store = MainStateStore(
                MainUiState(
                    activeServer = server,
                    items = listOf(staleHomeItem),
                    libraryViewItems = null,
                ),
            )
            val repo = ServerRepository(
                dao = InMemoryServerDao(),
                http = mockHttp {
                    releaseNetwork.await(3, TimeUnit.SECONDS)
                    200 to """{"TotalRecordCount":1,"Items":[{"Id":"anime-1","Name":"千与千寻","Type":"Movie"}]}"""
                },
            )
            val browser = testLibraryCoordinator(
                appContext = testApp(tempDir),
                serverRepository = repo,
                settingsState = { AppSettingsStore.Settings() },
                scope = scope,
                store = store,
                reportError = { _, e -> e.message.orEmpty() },
            )
            val animeView = MediaLibraryView(id = "v-anime", name = "动画电影", collectionType = "movies")

            // 未命中内存缓存时，必须同步置空 libraryViewItems 并进入 loading，避免首帧回退展示首页旧条目抢焦后失焦。
            browser.openLibraryView(animeView)
            val immediate = store.value
            assertTrue("未命中缓存时应同步进入加载态", immediate.libraryLoading)
            assertFalse("媒体库加载态不应污染首页 loading", immediate.loading)
            assertEquals("首帧必须同步清空旧库列表而非留 null 回退首页 items", emptyList<LibraryItem>(), immediate.libraryViewItems)

            releaseNetwork.countDown()
            kotlinx.coroutines.withTimeout(3_000L) {
                while (store.value.libraryLoading || store.value.libraryViewItems.isNullOrEmpty()) delay(10)
            }
            assertEquals(listOf("anime-1"), store.value.libraryViewItems?.map { it.id })
        } finally {
            releaseNetwork.countDown()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun navStateFallsBackToAddAccountWhenNoServersRemain() {
        val whoState = app.cineark.tv.app.NavState(
            current = app.cineark.tv.app.Route.WhoIsWatching,
        )
        val popped = whoState.pop(hasServers = false, hasCurrentItem = false)
        assertEquals(app.cineark.tv.app.Route.AddAccount, popped.active(hasServers = false))

        val loginState = app.cineark.tv.app.NavState(
            current = app.cineark.tv.app.Route.Login,
        )
        assertEquals(
            app.cineark.tv.app.Route.AddAccount,
            loginState.pop(hasServers = false, hasCurrentItem = false).active(hasServers = false),
        )
    }
}
