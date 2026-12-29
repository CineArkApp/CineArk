package app.cineark.tv.feature.player

import android.app.Application
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoTimeoutException
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.ActiveAccountStore
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerAccountDao
import app.cineark.tv.core.auth.store.db.ServerProfileUpdate
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.cache.CachePolicy
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.feature.server.CachedHome
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.IntroManualMarkDao
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackPositionDao
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroLookupRequest
import app.cineark.tv.feature.intro.IntroRepository
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import app.cineark.tv.feature.state.MainStateStore
import app.cineark.tv.feature.state.MainUiState
import app.cineark.tv.feature.state.applyItemProgressLocally
import app.cineark.tv.feature.state.applyRouteFailover

class NonP0EmulatorVerificationTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val app get() = context.applicationContext as Application
    private val graph get() = (context.applicationContext as CineArkApplication).graph

    private fun playerDiag(ctrl: PlayerController?): String {
        var info = "ctrl=null"
        instrumentation.runOnMainSync {
            val p = ctrl?.player
            info = "err=${ctrl?.playerError}, state=${p?.playbackState}, suppress=${p?.playbackSuppressionReason}, pwr=${p?.playWhenReady}"
        }
        return info
    }

    private fun buildWav(durationSamples: Int = 8000): ByteArray {
        val dataSize = durationSamples * 2
        return ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray()).putInt(16)
            putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(dataSize)
        }.array()
    }

    private class InMemoryAccountDao(initial: List<ServerAccount> = emptyList()) : ServerAccountDao {
        private val rows = initial.toMutableList()
        private var nextId = (rows.maxOfOrNull { it.id } ?: 0L) + 1L
        override suspend fun all(): List<ServerAccount> = rows.sortedByDescending { it.lastUsed }
        override suspend fun byServerId(serverId: String): ServerAccount? = rows.firstOrNull { it.serverId == serverId }
        override suspend fun active(): ServerAccount? = all().firstOrNull()
        override suspend fun upsert(account: ServerAccount): Long {
            val assigned = if (account.id == 0L) account.copy(id = nextId++) else account
            rows.removeAll { it.id == assigned.id || it.serverId == assigned.serverId }
            rows += assigned
            return assigned.id
        }
        override suspend fun updateProfileFields(profile: ServerProfileUpdate): Int = 0
        override suspend fun delete(id: Long) { rows.removeAll { it.id == id } }
        override suspend fun deleteByServerId(serverId: String) { rows.removeAll { it.serverId == serverId } }
        override suspend fun touch(id: Long, ts: Long) {}
    }

    private object NoopPositionDao : PlaybackPositionDao {
        override suspend fun get(serverId: String, itemId: String): PlaybackPosition? = null
        override suspend fun getByIds(serverId: String, itemIds: List<String>): List<PlaybackPosition> = emptyList()
        override suspend fun latestPlayedByServer(): List<app.cineark.tv.core.player.db.ServerLastPlayedSummary> = emptyList()
        override suspend fun upsert(pos: PlaybackPosition) {}
        override suspend fun markWatched(serverId: String, itemId: String) {}
        override suspend fun delete(serverId: String, itemId: String) {}
        override suspend fun prune(cutoff: Long) {}
    }

    private object NoopIntroMarkDao : IntroManualMarkDao {
        override suspend fun get(scopeKey: String): IntroManualMark? = null
        override suspend fun upsert(mark: IntroManualMark) {}
        override suspend fun delete(scopeKey: String) {}
        override suspend fun listAll(): List<IntroManualMark> = emptyList()
        override suspend fun clearAll() {}
    }

    @Test
    fun expired403SourceTriggersPlaybackInfoReResolveAndCompletesOnExoPlayer() {
        val wav = buildWav(8000)
        val playbackInfoHits = AtomicInteger(0)
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.contains("/PlaybackInfo") -> {
                            val hit = playbackInfoHits.incrementAndGet()
                            val streamUrl = server.url(if (hit == 1) "/expired.wav" else "/fresh.wav").toString()
                            MockResponse().setBody(
                                """{"PlaySessionId":"ps-$hit","MediaSources":[{"Id":"src-1","Container":"wav","Protocol":"Http","IsRemote":true,"Path":"$streamUrl"}]}""",
                            )
                        }
                        path.startsWith("/expired.wav") -> MockResponse().setResponseCode(403).setBody("Forbidden")
                        path.startsWith("/fresh.wav") -> MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "audio/wav")
                            .addHeader("Content-Length", wav.size.toString())
                            .setBody(Buffer().write(wav))
                        path.contains("/Sessions/Playing") -> MockResponse().setResponseCode(204)
                        else -> MockResponse().setResponseCode(200).setBody("{}")
                    }
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val baseUrl = server.url("/").toString().trimEnd('/')
            val srv = MediaServer(
                id = "acct-retry-test",
                name = "Test",
                baseUrl = baseUrl,
                type = ServerType.JELLYFIN,
                accessToken = "tok",
                userId = "u1",
            )
            val repo = ServerRepository(
                dao = InMemoryAccountDao(
                    listOf(
                        ServerAccount(1L, srv.id, "u1", "Test", baseUrl, "tok", ServerType.JELLYFIN, defaultBaseUrl = baseUrl),
                    ),
                ),
                http = OkHttpClient(),
                syncStore = { graph.playbackDb.playbackPositionDao() },
            )
            val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val store = MainStateStore(MainUiState(activeServer = srv, servers = listOf(srv)))
            val coordinator = PlaybackSessionCoordinator(
                appContext = app,
                httpClient = { OkHttpClient() },
                danmakuRepository = { graph.danmakuRepository },
                introRepository = { graph.introRepository },
                serverRepository = { repo },
                playbackPositionDao = { NoopPositionDao },
                introManualMarkDao = { NoopIntroMarkDao },
                settingsState = { AppSettingsStore.Settings(danmakuEnabled = false, skipIntro = false) },
                onEnableFfmpegAudioDecode = {},
                scope = mainScope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                updateDetails = store::updateDetails,
                applyRouteFailover = { s, srvs -> store.applyRouteFailover(s, srvs, syncDetailServer = true) },
                applyItemProgressLocally = store::applyItemProgressLocally,
                currentEpoch = { 1L },
                detailServer = { srv },
                onEnsureEpisodesLoaded = { _, _ -> },
                onRefreshResumeFromServer = {},
                onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
                startupBackgroundDeferMs = 0L,
            )
            try {
                val movie = LibraryItem("m1", "Retry Movie", ItemType.MOVIE, runTicks = 10_000_000L)
                instrumentation.runOnMainSync { coordinator.playOnServer(srv, movie) }

                // 等待首次过期地址返回 HTTP 403
                val deadline1 = System.currentTimeMillis() + 10_000L
                while (System.currentTimeMillis() < deadline1 && coordinator.controller.value?.playerError == null) {
                    Thread.sleep(50L)
                }
                val firstCtrl = coordinator.controller.value
                assertNotNull("应已创建播放器", firstCtrl)
                assertEquals(PlaybackErrorKind.HTTP_SOURCE_EXPIRED, firstCtrl?.lastFailureInfo?.kind)
                assertEquals(1, playbackInfoHits.get())

                // 点击重试：应重新请求 PlaybackInfo 获取 /fresh.wav 并顺利播完
                instrumentation.runOnMainSync { coordinator.retryPlayback(preferFfmpeg = false) }
                val deadline2 = System.currentTimeMillis() + 15_000L
                while (System.currentTimeMillis() < deadline2 && coordinator.playbackCompleted.value < 1) {
                    Thread.sleep(50L)
                }
                assertTrue("重新解析 PlaybackInfo 后应重新请求服务端", playbackInfoHits.get() >= 2)
                val completed = coordinator.playbackCompleted.value >= 1
                assertTrue(
                    if (completed) "" else "新播放地址应完成播放 (${playerDiag(coordinator.controller.value)})",
                    completed,
                )
            } finally {
                instrumentation.runOnMainSync { coordinator.stopPlayback() }
                mainScope.cancel()
            }
        }
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun releaseTimeoutDuringPlaybackDoesNotReopenOrReportErrorAfterExit() {
        val wav = buildWav(durationSamples = 80_000)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()
        val blocked = CountDownLatch(1)
        val resumeThread = CountDownLatch(1)
        val timeouts = AtomicInteger()
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = client)
            ctrl.prepare(PlaySource("timeout", "https://example.test/timeout.wav", "wav", true),
                audioOutputMode = AudioOutputMode.PCM)
        }
        try {
            compose.waitUntil(15_000) { ctrl.isPlaying || ctrl.playerError != null }
            assertNull(ctrl.playerError)
            instrumentation.runOnMainSync { ctrl.setAudioOutputMode(AudioOutputMode.SYSTEM) }
            compose.waitUntil(15_000) { ctrl.isPlaying || ctrl.playerError != null }
            assertNull(ctrl.playerError)
            instrumentation.runOnMainSync {
                val exo = checkNotNull(ctrl.player)
                exo.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if ((error.cause as? ExoTimeoutException)?.timeoutOperation == ExoTimeoutException.TIMEOUT_OPERATION_RELEASE) {
                            timeouts.incrementAndGet()
                        }
                    }
                })
                // 暂停播放线程，确保真实 release() 超时回调在主线程同步触发。
                exo.createMessage { _, _ ->
                    blocked.countDown()
                    resumeThread.await(5, TimeUnit.SECONDS)
                }.send()
            }
            assertTrue(blocked.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { ctrl.release() }
            resumeThread.countDown()
            instrumentation.waitForIdleSync()
            assertEquals(1, timeouts.get())
            assertNull(ctrl.player)
            assertNull(ctrl.playerError)
            assertEquals(0L, ctrl.playbackMediaToken)
        } finally {
            resumeThread.countDown()
            instrumentation.runOnMainSync { if (ctrl.player != null) ctrl.release() }
        }
    }

    @Test
    fun prefetchedHeadChunkIsReusedByRealExoPlayerWithoutReRequestingHeadBytes() {
        val wav = buildWav(8000)
        val headSize = 4096
        val rangeHeaders = CopyOnWriteArrayList<String?>()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val range = request.getHeader("Range")
                    rangeHeaders += range
                    val start = if (range != null && range.startsWith("bytes=")) {
                        range.removePrefix("bytes=").substringBefore('-').toIntOrNull() ?: 0
                    } else 0
                    val endReq = if (range != null && range.startsWith("bytes=")) {
                        range.removePrefix("bytes=").substringAfter('-').toIntOrNull()
                    } else null
                    val end = minOf(wav.size - 1, endReq ?: (wav.size - 1))
                    val slice = wav.copyOfRange(start, end + 1)
                    return if (range != null) {
                        MockResponse()
                            .setResponseCode(206)
                            .addHeader("Content-Type", "audio/wav")
                            .addHeader("Content-Range", "bytes $start-$end/${wav.size}")
                            .addHeader("Content-Length", slice.size.toString())
                            .setBody(Buffer().write(slice))
                    } else {
                        MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "audio/wav")
                            .addHeader("Content-Length", wav.size.toString())
                            .setBody(Buffer().write(wav))
                    }
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val url = server.url("/stream.wav").toString()
            val prefetcher = MediaPrefetcher(OkHttpClient())
            val src = PlaySource("i1", url, "wav", directPlay = true)
            // 先预取前 4096 字节（验证 PrefetchedHeadDataSource 在真实 ExoPlayer 中零重复下载）
            val headChunk = PrefetchedHeadChunk(
                url = url,
                bytes = wav.copyOfRange(0, headSize),
                totalLength = wav.size.toLong(),
            )
            // 同步验证 prefetcher 自身缓存路径也可用
            assertTrue(runBlocking { prefetcher.warmStreamHead(src) })
            assertNotNull(prefetcher.consumePrefetchedHead(url))
            rangeHeaders.clear()

            val ended = CountDownLatch(1)
            lateinit var ctrl: PlayerController
            instrumentation.runOnMainSync {
                ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = OkHttpClient())
                ctrl.setOnPlaybackEnded { ended.countDown() }
                ctrl.prepare(src, prefetchedHead = headChunk)
            }
            try {
                val completed = ended.await(15, TimeUnit.SECONDS)
                assertTrue(
                    if (completed) "" else "ExoPlayer 复用首段后应完成播放 (${playerDiag(ctrl)})",
                    completed,
                )
                assertTrue("应从偏移 $headSize 发起上游请求，实际: $rangeHeaders", rangeHeaders.any { it?.startsWith("bytes=$headSize-") == true })
                assertFalse("不应再从 bytes=0- 重复拉取已预取首段，实际: $rangeHeaders", rangeHeaders.any { it == null || it.startsWith("bytes=0-") })
            } finally {
                instrumentation.runOnMainSync { ctrl.release() }
            }
        }
    }

    @Test
    fun libraryCacheStripsApiKeyOnDiskAndEnforcesHardExpiryOnReadAndPrune() = runBlocking {
        val root = File(context.cacheDir, "nonp0-cache-${UUID.randomUUID()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(context) {
            override fun getFilesDir(): File = root
        }
        try {
            val base = "https://emby.test:8920"
            val item = LibraryItem(
                id = "m1",
                name = "Emby Movie",
                type = ItemType.MOVIE,
                imageTag = "$base/emby/Items/m1/Images/Primary?api_key=LEAK_CHECK_TOKEN&tag=t1",
            )
            LibraryCache.write(
                isolated,
                "emby-1",
                CachedHome(items = listOf(item), cachedAtMs = System.currentTimeMillis(), accountScope = "sc1"),
            )
            val rawJson = File(root, "home_cache/emby-1.json").readText()
            assertFalse("磁盘缓存绝不能落盘 api_key，实际: $rawJson", rawJson.contains("LEAK_CHECK_TOKEN"))
            assertFalse(rawJson.contains("api_key="))

            val hydrated = LibraryCache.read(
                ctx = isolated,
                serverId = "emby-1",
                accountScope = "sc1",
                hydrateBaseUrl = base,
                hydrateToken = "RUNTIME_TOKEN",
                isEmby = true,
            )
            assertTrue(hydrated?.items?.single()?.imageTag?.contains("api_key=RUNTIME_TOKEN") == true)

            // 验证超过 7 天硬过期后 read 返回 null 且 prune 删除过期 home_cache
            val now = System.currentTimeMillis()
            val expiredTime = now - CachePolicy.HOME_CACHE_HARD_TTL_MS - 60_000L
            LibraryCache.write(
                isolated,
                "emby-old",
                CachedHome(items = listOf(item), cachedAtMs = expiredTime, accountScope = "sc-old"),
            )
            File(root, "home_cache/emby-old.json").setLastModified(expiredTime)
            assertNull(LibraryCache.read(isolated, "emby-old", "sc-old", nowMs = now))
            LibraryCache.prune(isolated, validServerIds = setOf("emby-old"), nowMs = now)
            assertFalse(File(root, "home_cache/emby-old.json").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun activeAccountStorePersistsSwitchedAccountAcrossRestarts() {
        val store = ActiveAccountStore(context)
        val prev = store.getActiveAccountId()
        try {
            val a = MediaServer("acct-a", "A", "https://a.test", ServerType.JELLYFIN)
            val b = MediaServer("acct-b", "B", "https://b.test", ServerType.JELLYFIN)
            store.setActiveAccountId(b.id)
            // 新建实例模拟冷启动读取
            val reloaded = ActiveAccountStore(context)
            assertEquals("acct-b", ActiveAccountStore.resolveStartupServer(listOf(a, b), reloaded.getActiveAccountId()) { it.id }?.id)
            reloaded.clearIfMatches("acct-b")
            assertEquals("acct-a", ActiveAccountStore.resolveStartupServer(listOf(a, b), reloaded.getActiveAccountId()) { it.id }?.id)
        } finally {
            store.setActiveAccountId(prev)
        }
    }

    @Test
    fun serverRouteFailoverRejectsMismatchAndSwitchesToVerifiedMockBackup() = runBlocking {
        MockWebServer().use { badServer ->
            MockWebServer().use { goodServer ->
                badServer.enqueue(MockResponse().setBody("""{"Id":"WRONG-ID","ProductName":"Jellyfin Server"}"""))
                goodServer.enqueue(MockResponse().setBody("""{"Id":"EXPECTED-ID","ProductName":"Jellyfin Server"}"""))
                badServer.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                goodServer.start(java.net.InetAddress.getByName("127.0.0.1"), 0)

                val badUrl = badServer.url("/").toString().trimEnd('/')
                val goodUrl = goodServer.url("/").toString().trimEnd('/')
                val dao = InMemoryAccountDao(
                    listOf(
                        ServerAccount(
                            id = 1L,
                            serverId = "acct-fo",
                            userId = "u1",
                            name = "FO",
                            baseUrl = "http://127.0.0.1:1",
                            defaultBaseUrl = "http://127.0.0.1:1",
                            accessToken = "SECRET",
                            type = ServerType.JELLYFIN,
                            physicalServerId = "EXPECTED-ID",
                            routesJson = """[{"id":"r1","name":"Bad","url":"$badUrl"},{"id":"r2","name":"Good","url":"$goodUrl"}]""",
                        ),
                    ),
                )
                val repo = ServerRepository(dao, OkHttpClient())
                val current = repo.servers().single()
                val switched = repo.tryFailoverRoute(current)
                assertNotNull(switched)
                assertEquals(goodUrl, switched?.baseUrl)
                // 确认两条探测请求均未附带访问令牌
                val badReq = badServer.takeRequest(2, TimeUnit.SECONDS)
                val goodReq = goodServer.takeRequest(2, TimeUnit.SECONDS)
                assertNull(badReq?.getHeader("X-Emby-Token"))
                assertNull(goodReq?.getHeader("X-Emby-Token"))
            }
        }
    }

    @Test
    fun playerControllerLoadIntroCancelsStaleEpisodeResult() {
        val ep1Started = CountDownLatch(1)
        val releaseEp1 = CountDownLatch(1)
        val introRepo = IntroRepository(
            http = OkHttpClient(),
            cache = object : app.cineark.tv.core.data.cache.db.MetadataCacheDao {
                override suspend fun get(p: String, k: String) = null
                override suspend fun put(entry: app.cineark.tv.core.data.cache.db.MetadataCache) {}
                override suspend fun prune(cutoff: Long) {}
                override suspend fun pruneExpired(nowMs: Long) {}
                override suspend fun clearProvider(p: String) {}
                override suspend fun clearAllTables() {}
            },
        )
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, introRepo, baseHttpClient = OkHttpClient())
            val ep1Seg = IntroSegment(IntroKind.OP, 0L, 90_000L, "EP1片头", source = "server", confidence = 0.99f)
            val ep2Seg = IntroSegment(IntroKind.OP, 10_000L, 40_000L, "EP2片头", source = "server", confidence = 0.99f)
            ctrl.loadIntro(
                IntroLookupRequest(
                    itemId = "ep-1",
                    durationMs = 1_200_000L,
                    preferredSource = "server",
                    serverSegments = listOf(ep1Seg),
                ),
            )
            // 立即切换到 ep-2（旧 ep-1 的 introJob 必须被取消且绝不覆盖 ep-2）
            ctrl.loadIntro(
                IntroLookupRequest(
                    itemId = "ep-2",
                    durationMs = 1_200_000L,
                    preferredSource = "server",
                    serverSegments = listOf(ep2Seg),
                ),
            )
        }
        try {
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline && ctrl.introSegments.isEmpty()) {
                Thread.sleep(50L)
            }
            assertEquals("最终应仅保留 ep-2 的片头标记", listOf("EP2片头"), ctrl.introSegments.map { it.label })
        } finally {
            ep1Started.countDown()
            releaseEp1.countDown()
            instrumentation.runOnMainSync { ctrl.release() }
        }
    }

    @Test
    fun playbackFailoverFromUnreachablePrimaryToVerifiedBackupRoute() {
        val wav = buildWav(8000)
        val deadServer = MockWebServer()
        deadServer.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
        val deadUrl = deadServer.url("/").toString().trimEnd('/')
        deadServer.shutdown()

        MockWebServer().use { backup ->
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.contains("/System/Info/Public") -> MockResponse()
                            .setResponseCode(200)
                            .setBody("""{"Id":"PHYS-EMU-FAILOVER","ProductName":"Jellyfin Server"}""")
                        path.contains("/PlaybackInfo") -> {
                            val streamUrl = backup.url("/backup.wav").toString()
                            MockResponse().setBody(
                                """{"PlaySessionId":"ps-backup","MediaSources":[{"Id":"src-1","Container":"wav","Protocol":"Http","IsRemote":true,"Path":"$streamUrl"}]}""",
                            )
                        }
                        path.startsWith("/backup.wav") -> MockResponse()
                            .setResponseCode(200)
                            .addHeader("Content-Type", "audio/wav")
                            .addHeader("Content-Length", wav.size.toString())
                            .setBody(Buffer().write(wav))
                        path.contains("/Sessions/Playing") -> MockResponse().setResponseCode(204)
                        else -> MockResponse().setResponseCode(200).setBody("{}")
                    }
                }
            }
            backup.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val backupUrl = backup.url("/").toString().trimEnd('/')
            val dao = InMemoryAccountDao(
                listOf(
                    ServerAccount(
                        id = 1L,
                        serverId = "acct-emu-failover",
                        userId = "u1",
                        name = "Failover",
                        baseUrl = deadUrl,
                        defaultBaseUrl = deadUrl,
                        accessToken = "tok",
                        type = ServerType.JELLYFIN,
                        physicalServerId = "PHYS-EMU-FAILOVER",
                        routesJson = """[{"id":"r-backup","name":"Backup","url":"$backupUrl"}]""",
                    ),
                ),
            )
            val repo = ServerRepository(
                dao = dao,
                http = OkHttpClient(),
                syncStore = { graph.playbackDb.playbackPositionDao() },
            )
            val srv = runBlocking { repo.servers().single() }
            val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val store = MainStateStore(MainUiState(activeServer = srv, detailServer = srv, servers = listOf(srv)))
            val coordinator = PlaybackSessionCoordinator(
                appContext = app,
                httpClient = { OkHttpClient() },
                danmakuRepository = { graph.danmakuRepository },
                introRepository = { graph.introRepository },
                serverRepository = { repo },
                playbackPositionDao = { NoopPositionDao },
                introManualMarkDao = { NoopIntroMarkDao },
                settingsState = { AppSettingsStore.Settings(danmakuEnabled = false, skipIntro = false) },
                onEnableFfmpegAudioDecode = {},
                scope = mainScope,
                readAccount = { store.accountState.value },
                readDetails = { store.detailsState.value },
                updateDetails = store::updateDetails,
                applyRouteFailover = { s, srvs -> store.applyRouteFailover(s, srvs, syncDetailServer = true) },
                applyItemProgressLocally = store::applyItemProgressLocally,
                currentEpoch = { 1L },
                detailServer = { store.detailsState.value.detailServer },
                onEnsureEpisodesLoaded = { _, _ -> },
                onRefreshResumeFromServer = {},
                onRefreshSeriesEpisodesAfterPlayback = { _, _ -> },
                startupBackgroundDeferMs = 0L,
            )
            try {
                // 即使 primary 不可达且 playSource 内部回退未抛异常，也应通过身份校验切换到备用线路并同步 UI 状态
                val fallbackSource = PlaySource("m-failover", "$deadUrl/Videos/m-failover/stream?static=true", "wav", directPlay = true, playSessionId = null)
                val switched = runBlocking {
                    coordinator.resolveRouteForPlaybackRetry(
                        server = srv,
                        source = fallbackSource,
                        allowRouteFailover = true,
                        preferRouteFailover = false,
                        repo = repo,
                    )
                }
                assertNotNull("应自动切到已验证的备用线路", switched)
                assertEquals(backupUrl, switched?.baseUrl)
                assertEquals(backupUrl, store.value.activeServer?.baseUrl)
                assertEquals(backupUrl, store.value.detailServer?.baseUrl)
                assertEquals(backupUrl, store.value.servers.single().baseUrl)

                val movie = LibraryItem("m-failover", "Failover Movie", ItemType.MOVIE, runTicks = 10_000_000L)
                instrumentation.runOnMainSync { coordinator.playOnServer(switched!!, movie) }
                val deadline = System.currentTimeMillis() + 15_000L
                while (System.currentTimeMillis() < deadline && coordinator.playbackCompleted.value < 1) {
                    Thread.sleep(50L)
                }
                val completed = coordinator.playbackCompleted.value >= 1
                assertTrue(
                    if (completed) "" else "备用线路切换后真实 ExoPlayer 应顺利完成播放 (${playerDiag(coordinator.controller.value)})",
                    completed,
                )
            } finally {
                instrumentation.runOnMainSync { coordinator.stopPlayback() }
                mainScope.cancel()
            }
        }
    }
}
