package app.cineark.tv.feature.player

import android.app.Application
import app.cineark.tv.core.auth.AccountIconCatalogRepository
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import app.cineark.tv.feature.home.HomeAndAccountCoordinator
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.applyIsolatedAccountMode
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyRouteFailover
import app.cineark.tv.feature.state.commitHomeSnapshot

class PlaybackSpeedContentionTest {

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

    @Test
    fun playOnServerCancelsInFlightPrefetchWarmStreamAndHomeLoadAndTrimsImageMemoryCache() = runBlocking {
        val dir = Files.createTempDirectory("playback_contention").toFile()
        val warmStarted = CountDownLatch(1)
        val warmCancelled = AtomicBoolean(false)
        val warmFinished = CountDownLatch(1)
        val homeStarted = CountDownLatch(1)
        val homeCancelled = AtomicBoolean(false)
        val homeFinished = CountDownLatch(1)
        val playbackGate = CountDownLatch(1)
        val trimCount = AtomicInteger(0)

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                when {
                    path.endsWith("/PlaybackInfo") -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """
                                {
                                  "PlaySessionId": "sess-1",
                                  "MediaSources": [
                                    {
                                      "Id": "ver-1",
                                      "Protocol": "Http",
                                      "IsRemote": true,
                                      "Container": "mkv",
                                      "Path": "https://cdn.prefetch.test/video.mkv"
                                    }
                                  ]
                                }
                                """.trimIndent().toResponseBody("application/json".toMediaType()),
                            )
                            .build()
                    }
                    path.endsWith("/video.mkv") -> {
                        warmStarted.countDown()
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                            Thread.sleep(10)
                        }
                        warmCancelled.set(chain.call().isCanceled())
                        warmFinished.countDown()
                        throw IOException("Canceled")
                    }
                    path.endsWith("/Views") || path.endsWith("/Items/Resume") || path.endsWith("/Items") -> {
                        homeStarted.countDown()
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) {
                            Thread.sleep(10)
                        }
                        homeCancelled.set(chain.call().isCanceled())
                        homeFinished.countDown()
                        throw IOException("Canceled")
                    }
                    path.contains("/Episodes") -> {
                        playbackGate.await(5, TimeUnit.SECONDS)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{"Items":[]}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("{}".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                }
            })
            .build()

        val repo = ServerRepository(InMemoryServerDao(), http)
        val server = MediaServer("s1", "Emby", "https://emby.test", ServerType.EMBY, "tok-1", "u-1")
        val store = MainStateStore(MainUiState(activeServer = server))
        val homeCoordinator = HomeAndAccountCoordinator(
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
        )
        val playback = PlaybackSessionCoordinator(
            appContext = testApp(dir),
            httpClient = { http },
            danmakuRepository = { error("unused") },
            introRepository = { error("unused") },
            serverRepository = { repo },
            playbackPositionDao = { error("unused") },
            introManualMarkDao = { error("unused") },
            settingsState = { AppSettingsStore.Settings(mediaPrefetch = true) },
            onEnableFfmpegAudioDecode = {},
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            updateDetails = store::updateDetails,
            applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = true) },
            applyItemProgressLocally = store::applyItemProgressLocally,
            currentEpoch = { 1L },
            detailServer = { server },
            onEnsureEpisodesLoaded = { _, _ -> },
            onRefreshResumeFromServer = {},
            onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
            onBeforePlaybackStart = { homeCoordinator.cancelHomeLoadForPlayback() },
            trimImageMemoryCache = { trimCount.incrementAndGet() },
            shouldTrimImageMemoryCache = { true },
        )

        val movie = LibraryItem(
            id = "m-1",
            name = "Movie",
            type = ItemType.MOVIE,
            mediaVersions = listOf(MediaVersion(id = "ver-1", name = "4K")),
        )
        val seasonTarget = LibraryItem(id = "sea-1", name = "Season 1", type = ItemType.SEASON, seriesId = "show-1")

        try {
            // 同时启动后台首页刷新与详情页流预热（warmStreamHead）
            homeCoordinator.startHomeLoad(server, skipCacheRead = true, epoch = 1L)
            playback.schedulePrefetch(server, movie)

            withTimeout(3_000L) {
                while (warmStarted.count > 0L || homeStarted.count > 0L) {
                    delay(5)
                }
            }
            assertEquals("预热流请求应已进入 OkHttp", 0L, warmStarted.count)
            assertEquals("首页后台加载请求应已进入 OkHttp", 0L, homeStarted.count)

            // 点击起播：应立即取消在途 warmStreamHead、取消在途 homeJob 并清理图片内存缓存
            playback.playOnServer(server, seasonTarget)

            withTimeout(3_000L) {
                while (warmFinished.count > 0L || homeFinished.count > 0L || trimCount.get() == 0) {
                    delay(5)
                }
            }
            assertEquals("起播必须立即取消在途 warmStreamHead 请求", 0L, warmFinished.count)
            assertTrue("底层 warmStreamHead OkHttp Call 必须被 cancel", warmCancelled.get())
            assertEquals("起播必须立即取消在途首页加载请求", 0L, homeFinished.count)
            assertTrue("底层首页加载 OkHttp Call 必须被 cancel", homeCancelled.get())
            assertEquals("起播应触发一次图片内存缓存清理", 1, trimCount.get())
        } finally {
            playback.stopPlayback()
            homeCoordinator.cancelHomeLoad()
            playbackGate.countDown()
            withTimeout(4_000L) {
                coroutineContext.job.children.toList().joinAll()
            }
            dir.deleteRecursively()
        }
    }

    @Test
    fun playWhenResolvedCancelsPrefetchAndInvokesBeforePlaybackHooks() = runBlocking {
        val dir = Files.createTempDirectory("playback_resolved_hooks").toFile()
        val beforeCount = AtomicInteger(0)
        val trimCount = AtomicInteger(0)
        val server = MediaServer("s1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u-1")
        val store = MainStateStore(MainUiState(activeServer = server))
        val repo = ServerRepository(InMemoryServerDao(), OkHttpClient())

        val playback = PlaybackSessionCoordinator(
            appContext = testApp(dir),
            httpClient = { OkHttpClient() },
            danmakuRepository = { error("unused") },
            introRepository = { error("unused") },
            serverRepository = { repo },
            playbackPositionDao = { error("unused") },
            introManualMarkDao = { error("unused") },
            settingsState = { AppSettingsStore.Settings() },
            onEnableFfmpegAudioDecode = {},
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            updateDetails = store::updateDetails,
            applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = true) },
            applyItemProgressLocally = store::applyItemProgressLocally,
            currentEpoch = { 1L },
            detailServer = { server },
            onEnsureEpisodesLoaded = { _, _ -> },
            onRefreshResumeFromServer = {},
            onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
            onBeforePlaybackStart = { beforeCount.incrementAndGet() },
            trimImageMemoryCache = { trimCount.incrementAndGet() },
            shouldTrimImageMemoryCache = { true },
        )

        try {
            playback.playWhenResolved(
                resolve = {
                    delay(20)
                    server to LibraryItem("sea-empty", "Season", ItemType.SEASON, seriesId = "show")
                },
                onReady = {},
            )
            // 等待 resolve 完成后进入 startPlayback
            withTimeout(3_000L) {
                while (beforeCount.get() == 0 || trimCount.get() == 0) delay(10)
            }
            assertEquals(1, beforeCount.get())
            assertEquals(1, trimCount.get())
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            playback.stopPlayback()
            coroutineContext.job.children.toList().joinAll()
            dir.deleteRecursively()
        }
    }

    @Test
    fun lateSchedulePrefetchIsBlockedDuringActivePlayback() = runBlocking {
        val dir = Files.createTempDirectory("late_prefetch_guard").toFile()
        val prefetchRequests = AtomicInteger(0)
        val playbackGate = CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                when {
                    path.endsWith("/PlaybackInfo") || path.endsWith("/late.mkv") -> {
                        prefetchRequests.incrementAndGet()
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(
                                """{"MediaSources":[{"Id":"v1","Protocol":"Http","IsRemote":true,"Container":"mkv","Path":"https://cdn.test/late.mkv"}]}"""
                                    .toResponseBody("application/json".toMediaType()),
                            )
                            .build()
                    }
                    path.contains("/Episodes") -> {
                        playbackGate.await(5, TimeUnit.SECONDS)
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{"Items":[]}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("{}".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()
        val repo = ServerRepository(InMemoryServerDao(), http)
        val server = MediaServer("s1", "Emby", "https://emby.test", ServerType.EMBY, "tok-1", "u-1")
        val store = MainStateStore(MainUiState(activeServer = server))
        val playback = PlaybackSessionCoordinator(
            appContext = testApp(dir),
            httpClient = { http },
            danmakuRepository = { error("unused") },
            introRepository = { error("unused") },
            serverRepository = { repo },
            playbackPositionDao = { error("unused") },
            introManualMarkDao = { error("unused") },
            settingsState = { AppSettingsStore.Settings(mediaPrefetch = true) },
            onEnableFfmpegAudioDecode = {},
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            updateDetails = store::updateDetails,
            applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = true) },
            applyItemProgressLocally = store::applyItemProgressLocally,
            currentEpoch = { 1L },
            detailServer = { server },
            onEnsureEpisodesLoaded = { _, _ -> },
            onRefreshResumeFromServer = {},
            onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
            shouldTrimImageMemoryCache = { false },
        )
        val movie = LibraryItem("m-late", "Late", ItemType.MOVIE, mediaVersions = listOf(MediaVersion("v1", "4K")))
        val season = LibraryItem("sea-1", "Season 1", ItemType.SEASON, seriesId = "show-1")
        try {
            playback.playOnServer(server, season)
            assertTrue(playback.hasActivePlayback())
            // 模拟晚到的 detailJob 完成并回调 schedulePrefetch：播放中必须直接忽略，绝不发第二路 PlaybackInfo / warmStreamHead。
            playback.schedulePrefetch(server, movie)
            delay(80)
            assertEquals("播放中晚到的 schedulePrefetch 不得触发网络预取", 0, prefetchRequests.get())
        } finally {
            playback.stopPlayback()
            playbackGate.countDown()
            coroutineContext.job.children.toList().joinAll()
            dir.deleteRecursively()
        }
    }

    @Test
    fun imageCacheTrimOnlyRunsOnInitialEntryWhenHeapPressured() = runBlocking {
        // 1. 纯阈值判定：冷启动低占用不清理；低剩余堆 (<96 MiB) 或高占用 (>=60%) 触发清理。
        assertEquals(false, shouldTrimImageMemoryCacheOnPlaybackStart(usedHeapBytes = 40L * 1024 * 1024, maxHeapBytes = 256L * 1024 * 1024))
        assertEquals(true, shouldTrimImageMemoryCacheOnPlaybackStart(usedHeapBytes = 100L * 1024 * 1024, maxHeapBytes = 192L * 1024 * 1024))
        assertEquals(true, shouldTrimImageMemoryCacheOnPlaybackStart(usedHeapBytes = 320L * 1024 * 1024, maxHeapBytes = 512L * 1024 * 1024))
        assertEquals(false, shouldTrimImageMemoryCacheOnPlaybackStart(usedHeapBytes = 0L, maxHeapBytes = 0L))

        val dir = Files.createTempDirectory("trim_entry_only").toFile()
        val trimCount = AtomicInteger(0)
        var pressured = false
        val gate = CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                gate.await(5, TimeUnit.SECONDS)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"Items":[]}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = ServerRepository(InMemoryServerDao(), http)
        val server = MediaServer("s1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u-1")
        val store = MainStateStore(MainUiState(activeServer = server))
        val playback = PlaybackSessionCoordinator(
            appContext = testApp(dir),
            httpClient = { http },
            danmakuRepository = { error("unused") },
            introRepository = { error("unused") },
            serverRepository = { repo },
            playbackPositionDao = { error("unused") },
            introManualMarkDao = { error("unused") },
            settingsState = { AppSettingsStore.Settings() },
            onEnableFfmpegAudioDecode = {},
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            updateDetails = store::updateDetails,
            applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = true) },
            applyItemProgressLocally = store::applyItemProgressLocally,
            currentEpoch = { 1L },
            detailServer = { server },
            onEnsureEpisodesLoaded = { _, _ -> },
            onRefreshResumeFromServer = {},
            onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
            trimImageMemoryCache = { trimCount.incrementAndGet() },
            shouldTrimImageMemoryCache = { pressured },
        )
        val season = LibraryItem("sea-1", "S1", ItemType.SEASON, seriesId = "show")
        try {
            // 2. 堆无压力时首次进入播放器也不清理图片内存缓存。
            playback.playOnServer(server, season)
            delay(50)
            assertEquals(0, trimCount.get())
            playback.stopPlayback()

            // 3. 堆有压力时仅首次进入播放器清理 1 次；播放页内切版/切集不再重复清空。
            pressured = true
            playback.playOnServer(server, season)
            withTimeout(2_000L) {
                while (trimCount.get() == 0) delay(10)
            }
            assertEquals(1, trimCount.get())
            playback.switchPlaybackVersion(MediaVersion("v2", "1080p"))
            playback.playOnServer(server, LibraryItem("sea-2", "S2", ItemType.SEASON, seriesId = "show"))
            delay(60)
            assertEquals("播放页内切版或切集不应重复清空图片内存缓存", 1, trimCount.get())
        } finally {
            playback.stopPlayback()
            gate.countDown()
            coroutineContext.job.children.toList().joinAll()
            dir.deleteRecursively()
        }
    }

    @Test
    fun prePlaybackSetupSeasonsEpisodesAndItemDetailBypassPeripheralBackoff() = runBlocking {
        var now = 300_000L
        val backoffHttp = OkHttpClient.Builder()
            .addInterceptor(app.cineark.tv.core.data.net.RequestBackoff(clockMs = { now }))
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val (code, body) = when {
                    path.endsWith("/Images/Primary") -> 429 to "{}"
                    path.endsWith("/Seasons") -> 200 to """{"Items":[{"Id":"sea-1","Name":"第1季","Type":"Season"}]}"""
                    path.contains("/Episodes") -> 200 to """{"Items":[{"Id":"ep-1","Name":"第1集","Type":"Episode"}]}"""
                    path.endsWith("/Items/ep-1") -> 200 to """{"Id":"ep-1","Name":"第1集","Type":"Episode"}"""
                    else -> 200 to "{}"
                }
                val builder = Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("mock")
                    .body(body.toResponseBody("application/json".toMediaType()))
                if (code == 429) builder.header("Retry-After", "60")
                builder.build()
            }
            .build()
        val server = MediaServer("s-setup", "Emby", "https://emby-setup.test", ServerType.EMBY, "tok", "u-1")
        val repo = ServerRepository(InMemoryServerDao(), backoffHttp, clockMs = { now })

        // 先由外围海报触发全 origin 429 冷却
        val posterReq = okhttp3.Request.Builder().url("https://emby-setup.test/emby/Items/p1/Images/Primary").build()
        assertEquals(429, backoffHttp.newCall(posterReq).execute().use { it.code })

        // 普通浏览调用（forPlaybackSetup = false）仍受 429 退避拦截
        assertTrue(runCatching { repo.seasons(server, "show-1", forPlaybackSetup = false) }.isFailure)

        // 起播前关键查询（forPlaybackSetup = true）绕过外围退避，正常拿到季/集/详情
        val seasons = repo.seasons(server, "show-1", forPlaybackSetup = true)
        val episodes = repo.episodes(server, "sea-1", "show-1", forPlaybackSetup = true)
        val detail = repo.itemDetail(server, "ep-1", forPlaybackSetup = true)
        assertEquals(listOf("sea-1"), seasons.map { it.id })
        assertEquals(listOf("ep-1"), episodes.map { it.id })
        assertEquals("ep-1", detail?.id)
    }

    @Test
    fun deferredInitialDanmakuReArmsWhenUserTogglesOffDuringStartupWindow() = runBlocking {
        val dir = Files.createTempDirectory("danmaku_rearm").toFile()
        val ctrl = PlayerController(
            context = testApp(dir),
            danmakuRepo = app.cineark.tv.feature.danmaku.DanmakuRepository(OkHttpClient()),
            introRepo = app.cineark.tv.feature.intro.IntroRepository(OkHttpClient()),
        )
        val loadCount = AtomicInteger(0)
        val windowGate = kotlinx.coroutines.CompletableDeferred<Boolean>()
        try {
            val job = armInitialDanmakuLoad(
                ctrl = ctrl,
                autoEnabled = true,
                scope = this,
                awaitWindow = { windowGate.await() },
                load = { loadCount.incrementAndGet() },
            )
            // 用户在 0–1.5s 延后窗口内手动关闭弹幕
            assertTrue(ctrl.isDanmakuEnabled())
            ctrl.setDanmakuEnabled(false)
            assertEquals(false, ctrl.isDanmakuEnabled())

            // 起播窗口结束后：不立即拉弹幕，但必须重新挂回按需加载回调
            windowGate.complete(true)
            job?.join()
            assertEquals("关闭状态下窗口结束后不应触发加载", 0, loadCount.get())

            // 用户稍后重新开启弹幕：应立即自动触发初始加载且仅触发一次
            ctrl.setDanmakuEnabled(true)
            assertEquals("重新打开弹幕应触发自动初始加载", 1, loadCount.get())
            ctrl.setDanmakuEnabled(false)
            ctrl.setDanmakuEnabled(true)
            assertEquals("已加载过一次后再次开关不应重复触发初始回调", 1, loadCount.get())
        } finally {
            ctrl.release()
            dir.deleteRecursively()
        }
    }

    @Test
    fun shouldForcePcmForSpeedOnBuildAndStageAudioRuntimePreserveSpeedSafety() {
        // 1.5x + IEC61937/SYSTEM 且编码未知（按直通保守假设）-> 强制 PCM
        assertTrue(
            shouldForcePcmForSpeedOnBuild(
                speed = 1.5f,
                configuredAudioMode = AudioOutputMode.IEC61937,
                audioCodec = null,
                assumePassthroughWhenCodecUnknown = true,
            ),
        )
        assertTrue(
            shouldForcePcmForSpeedOnBuild(
                speed = 1.5f,
                configuredAudioMode = AudioOutputMode.SYSTEM,
                audioCodec = null,
                assumePassthroughWhenCodecUnknown = true,
            ),
        )
        // 1.0x 保持原模式，不强制 PCM
        assertFalse(
            shouldForcePcmForSpeedOnBuild(
                speed = 1.0f,
                configuredAudioMode = AudioOutputMode.IEC61937,
                audioCodec = "truehd",
                assumePassthroughWhenCodecUnknown = true,
            ),
        )
        // PCM -> IEC61937/SYSTEM 切换时，1.5x 下 AC3/TrueHD/未知强制 PCM，AAC 或 1.0x 不强制
        assertTrue(shouldForcePcmForSpeedOnBuild(1.5f, AudioOutputMode.IEC61937, "ac3", assumePassthroughWhenCodecUnknown = true))
        assertTrue(shouldForcePcmForSpeedOnBuild(1.5f, AudioOutputMode.SYSTEM, "truehd", assumePassthroughWhenCodecUnknown = true))
        assertTrue(shouldForcePcmForSpeedOnBuild(1.5f, AudioOutputMode.IEC61937, "dts-hd", assumePassthroughWhenCodecUnknown = false))
        assertFalse(shouldForcePcmForSpeedOnBuild(1.5f, AudioOutputMode.IEC61937, "aac", assumePassthroughWhenCodecUnknown = true))
        assertFalse(shouldForcePcmForSpeedOnBuild(1.5f, AudioOutputMode.PCM, "truehd", assumePassthroughWhenCodecUnknown = true))

        val outputMode = PlayerOutputModeController()
        outputMode.resetForPrepare(AudioOutputMode.IEC61937, DolbyVisionCompatMode.NATIVE, null)
        outputMode.forcePcmAudioForSpeed = shouldForcePcmForSpeedOnBuild(
            speed = 1.5f,
            configuredAudioMode = AudioOutputMode.IEC61937,
            audioCodec = null,
            assumePassthroughWhenCodecUnknown = true,
        )
        val (effectiveMode, _) = outputMode.stageAudioRuntimeForBuild(forceFfmpegFallback = false)
        assertEquals(AudioOutputMode.PCM, effectiveMode)
        assertEquals(true, outputMode.forcePcmAudioForSpeed)

        // 切回 1.0x 恢复配置的直通模式
        outputMode.forcePcmAudioForSpeed = shouldForcePcmForSpeedOnBuild(
            speed = 1.0f,
            configuredAudioMode = AudioOutputMode.IEC61937,
            audioCodec = "truehd",
            assumePassthroughWhenCodecUnknown = true,
        )
        val (restoredMode, _) = outputMode.stageAudioRuntimeForBuild(forceFfmpegFallback = false)
        assertEquals(AudioOutputMode.IEC61937, restoredMode)
    }

    @Test
    fun switchVersionAndEpisodeSwitchReleaseActiveControllerBeforeStartingNextSource() = runBlocking {
        val dir = Files.createTempDirectory("switch_release_before_start").toFile()
        val gate = CountDownLatch(1)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                gate.await(5, TimeUnit.SECONDS)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"Items":[]}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val repo = ServerRepository(InMemoryServerDao(), http)
        val server = MediaServer("s1", "JF", "https://jf.test", ServerType.JELLYFIN, "tok", "u-1")
        val store = MainStateStore(MainUiState(activeServer = server, detailServer = server))
        val appContext = testApp(dir)
        val playback = PlaybackSessionCoordinator(
            appContext = appContext,
            httpClient = { http },
            danmakuRepository = { app.cineark.tv.feature.danmaku.DanmakuRepository(http) },
            introRepository = { app.cineark.tv.feature.intro.IntroRepository(http) },
            serverRepository = { repo },
            playbackPositionDao = { error("unused") },
            introManualMarkDao = { error("unused") },
            settingsState = { AppSettingsStore.Settings() },
            onEnableFfmpegAudioDecode = {},
            scope = this,
            readAccount = { store.accountState.value },
            readDetails = { store.detailsState.value },
            updateDetails = store::updateDetails,
            applyRouteFailover = { srv, srvs -> store.applyRouteFailover(srv, srvs, syncDetailServer = true) },
            applyItemProgressLocally = store::applyItemProgressLocally,
            currentEpoch = { 1L },
            detailServer = { server },
            onEnsureEpisodesLoaded = { _, _ -> },
            onRefreshResumeFromServer = {},
            onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
        )
        val publishMethod = PlaybackSessionCoordinator::class.java.getDeclaredMethod(
            "publishPlayback",
            PlayerController::class.java,
            LibraryItem::class.java,
            String::class.java,
            PlaySource::class.java,
            MediaServer::class.java,
            String::class.java,
            String::class.java,
        ).apply { isAccessible = true }
        val pendingResumeField = PlaybackSessionCoordinator::class.java
            .getDeclaredField("pendingVersionSwitchResumeMs")
            .apply { isAccessible = true }

        val movie = LibraryItem(
            id = "m-1",
            name = "Test Movie",
            type = ItemType.MOVIE,
            mediaVersions = listOf(MediaVersion("v1", "4K HEVC"), MediaVersion("v2", "4K DV P8"), MediaVersion("v3", "1080p")),
        )
        val oldCtrl1 = PlayerController(
            context = appContext,
            danmakuRepo = app.cineark.tv.feature.danmaku.DanmakuRepository(http),
            introRepo = app.cineark.tv.feature.intro.IntroRepository(http),
            baseHttpClient = http,
        )
        val oldCtrl2 = PlayerController(
            context = appContext,
            danmakuRepo = app.cineark.tv.feature.danmaku.DanmakuRepository(http),
            introRepo = app.cineark.tv.feature.intro.IntroRepository(http),
            baseHttpClient = http,
        )
        var stopped1 = false
        var stopped2 = false
        oldCtrl1.setProgressReporter { _, _, _, stopped, _ -> if (stopped) stopped1 = true }
        oldCtrl2.setProgressReporter { _, _, _, stopped, _ -> if (stopped) stopped2 = true }
        // 模拟旧控制器已有播放进度（29_010ms）
        val reporterField = PlayerController::class.java.getDeclaredField("progressReporter").apply { isAccessible = true }
        val reporter1 = reporterField.get(oldCtrl1)
        reporter1.javaClass.getDeclaredMethod("resetForPrepare", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(reporter1, 29_010L)

        try {
            publishMethod.invoke(playback, oldCtrl1, movie, "v1", null, server, null, null)
            assertSame(oldCtrl1, playback.controller.value)

            // 1. 切换片源：必须在新源解析完成前立刻置空 controller 并释放旧控制器，促使 SurfaceView 卸载
            playback.switchPlaybackVersion(MediaVersion("v2", "4K DV P8"))
            assertNull("切源后 controller 应立即置空以卸载旧 SurfaceView", playback.controller.value)
            assertTrue("切源后旧控制器应立即执行 release()", stopped1)
            assertEquals("v2", playback.currentSession.value?.activeVersionId)
            assertEquals(29_010L, pendingResumeField.get(playback))

            // 2. 加载期间连续二次切源，不应把已捕获的续播进度清零
            playback.switchPlaybackVersion(MediaVersion("v3", "1080p"))
            assertNull(playback.controller.value)
            assertEquals("v3", playback.currentSession.value?.activeVersionId)
            assertEquals("连续切源应保留原续播进度", 29_010L, pendingResumeField.get(playback))

            // 3. 非预载切集同样应先置空并释放旧控制器
            publishMethod.invoke(playback, oldCtrl2, movie, "v1", null, server, null, null)
            assertSame(oldCtrl2, playback.controller.value)
            assertNull("publishPlayback 后应清空暂存切源进度", pendingResumeField.get(playback))
            playback.playOnServer(server, LibraryItem("m-2", "Next Movie", ItemType.MOVIE))
            assertNull("非预载切集后 controller 应立即置空", playback.controller.value)
            assertTrue("非预载切集后旧控制器应立即执行 release()", stopped2)
        } finally {
            playback.stopPlayback()
            gate.countDown()
            coroutineContext.job.children.toList().joinAll()
            dir.deleteRecursively()
        }
    }
}
