package app.cineark.tv.feature.player

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.BuildConfig
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.app.MainActivity
import app.cineark.tv.feature.server.CachedHome
import app.cineark.tv.feature.server.LibraryCache
import app.cineark.tv.core.data.cache.db.MetadataCache
import app.cineark.tv.core.data.home.ChartMediaType
import app.cineark.tv.core.data.home.ChartSource
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.settings.resolveTmdbLanguage
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.player.db.IntroManualMark
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackStateDatabase
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.feature.metadata.MetadataRepository
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.job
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
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.io.File
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import app.cineark.tv.feature.account.AccountPasswordField
import app.cineark.tv.feature.home.HeroFacts
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.server.buildCrossServerCandidates
import app.cineark.tv.feature.details.buildRatingBadges
import app.cineark.tv.feature.server.cacheScope
import app.cineark.tv.feature.state.isDetailFavorite

class DeviceRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun passwordStartsMaskedAndTogglesWithoutChangingInput() {
        val tv = BuildConfig.IS_TV_FLAVOR
        val profile = resolveArkUiProfile(tv, windowWidthDp = if (tv) 960 else 360, windowHeightDp = 720)
        val sample = "TestOnly123"
        var latest = ""
        compose.setContent {
            CompositionLocalProvider(LocalArkUiProfile provides profile) {
                var password by remember { mutableStateOf("") }
                AccountPasswordField(password, { password = it; latest = it })
            }
        }
        if (tv) {
            compose.onNodeWithTag("login_password_field")
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionCenter) }
        }
        val field = compose.onNode(hasSetTextAction(), useUnmergedTree = true)
        field.performTextInput(sample)
        field.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        compose.onNodeWithText(sample).assertDoesNotExist()
        compose.onNodeWithContentDescription("显示密码").performClick()
        compose.onNodeWithText(sample).assertIsDisplayed()
        compose.onNodeWithContentDescription("隐藏密码").performClick()
        compose.onNodeWithText(sample).assertDoesNotExist()
        compose.runOnIdle { assertEquals(sample, latest) }
    }

    @Test
    fun sixRatingsFitOnOneScrollableLineAtNarrowWidth() {
        val badges = buildRatingBadges(
            Ratings(tmdb = 8.4, imdb = 8.7, douban = 9.4, RT = 73, bangumi = 7.5),
            serverCommunityRating = 8.5,
            enabledSources = setOf("豆瓣", "IMDb", "TMDB", "烂番茄", "Bangumi", "媒体库"),
        )
        assertEquals(6, badges.size)
        var count by mutableStateOf(0)
        val summary = "剧情 / 科幻 · 2026 · PG-13"
        compose.setContent {
            Column(Modifier.width(240.dp)) {
                HeroFacts(summary, badges.take(count), compact = true)
            }
        }
        // 中英文的字形高度不同，检查纵向中心和完整可见性。
        fun centerY(text: String): Float {
            val bounds = compose.onNodeWithText(text).getUnclippedBoundsInRoot()
            return (bounds.top.value + bounds.bottom.value) / 2
        }
        for (size in listOf(0, 1, 2, 3, 6)) {
            compose.runOnIdle { count = size }
            val bottom = compose.onNodeWithText(summary).assertIsDisplayed().getUnclippedBoundsInRoot().bottom
            badges.drop(size).forEach { compose.onNodeWithText(it.source).assertDoesNotExist() }
            if (size == 0) continue
            val y = centerY(badges.first().source)
            for (badge in badges.take(size)) {
                val label = compose.onNodeWithText(badge.source)
                label.performScrollTo().assertIsDisplayed()
                assertTrue(label.getUnclippedBoundsInRoot().top >= bottom)
                compose.onNodeWithText(badge.scoreText).performScrollTo().assertIsDisplayed()
                assertEquals(y, centerY(badge.source), 1f)
                assertEquals(y, centerY(badge.scoreText), 1f)
            }
        }
    }

    @Test
    fun delayedFirstAccountCannotOverwriteSecondHomeOrResumeCache() {
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val prefix = UUID.randomUUID().toString()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    val owner = if ("/Users/A/" in path) "A" else "B"
                    if (owner == "A") {
                        firstStarted.countDown()
                        releaseFirst.await(10, TimeUnit.SECONDS)
                        finished.countDown()
                    }
                    val rows = if ("/Views" in path) "[]" else
                        """[{"Id":"42","Type":"Movie","Name":"$owner","UserData":{"PlaybackPositionTicks":50000000}}]"""
                    return MockResponse().setBody("""{"Items":$rows,"TotalRecordCount":1}""")
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val endpoint = "http://127.0.0.1:${server.port}"
            fun account(id: String) = MediaServer(
                id = prefix + id, name = id, userId = id, type = ServerType.JELLYFIN,
                baseUrl = endpoint, accessToken = "test",
            )
            val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
            compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
            try {
                compose.runOnIdle { vm.openServer(account("A")) }
                assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
                compose.runOnIdle { vm.openServer(account("B")) }
                compose.waitUntil(5000) {
                    vm.uiState.value.resumeItems.firstOrNull()?.name == "B" &&
                        runBlocking { LibraryCache.read(context, prefix + "B", account("B").cacheScope()) } != null
                }
                releaseFirst.countDown()
                assertTrue(finished.await(5, TimeUnit.SECONDS))
                server.shutdown()
                compose.waitForIdle()
                assertEquals("B", vm.uiState.value.items.single().name)
                assertEquals("B", vm.uiState.value.resumeItems.single().name)
                assertNull(runBlocking { LibraryCache.read(context, prefix + "A", account("A").cacheScope()) })
                assertEquals("B", runBlocking { LibraryCache.read(context, prefix + "B", account("B").cacheScope()) }?.items?.single()?.name)
            } finally {
                releaseFirst.countDown()
                for (owner in listOf("A", "B")) {
                    File(context.filesDir, "home_cache/$prefix$owner.json").delete()
                }
            }
        }
    }

    @Test
    fun pruningDoesNotRemoveAnAccountAddedDuringTheScan() = runBlocking {
        val root = File(context.cacheDir, "snapshots-${UUID.randomUUID()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(context) {
            override fun getFilesDir(): File = root
        }
        try {
            val snapshotTime = System.currentTimeMillis() - 2000
            for (id in listOf("old", "new", "live")) {
                LibraryCache.write(isolated, id, CachedHome(accountScope = id))
                LibraryCache.writeView(isolated, id, "movies", id, emptyList())
                if (id != "new") {
                    File(root, "home_cache/$id.json").setLastModified(snapshotTime - 1000)
                    File(root, "view_cache/${id}_movies.json").setLastModified(snapshotTime - 1000)
                }
            }
            LibraryCache.prune(isolated, setOf("live"), nowMs = snapshotTime)
            for (id in listOf("new", "live")) {
                assertNotNull(LibraryCache.read(isolated, id, id))
                assertNotNull(LibraryCache.readView(isolated, id, "movies", id))
            }
            assertNull(LibraryCache.read(isolated, "old", "old"))
            assertNull(LibraryCache.readView(isolated, "old", "movies", "old"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun migrationPreservesProgressAndIsolatesIdenticalItemIds() = runBlocking {
        val name = "positions-${UUID.randomUUID()}.db"
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("""CREATE TABLE playback_position (
                    item_id TEXT NOT NULL PRIMARY KEY, server_id TEXT NOT NULL,
                    position_ms INTEGER NOT NULL, duration_ms INTEGER NOT NULL,
                    last_played INTEGER NOT NULL, watched INTEGER NOT NULL)""")
                db.execSQL("INSERT INTO playback_position VALUES ('42', 'A', 4000, 9000, 12, 0)")
                db.version = 1
            }
            val db = Room.databaseBuilder(context, PlaybackStateDatabase::class.java, name)
                .addMigrations(PlaybackStateDatabase.MIGRATION_1_2, PlaybackStateDatabase.MIGRATION_2_3, PlaybackStateDatabase.MIGRATION_3_4)
                .build()
            try {
                val dao = db.playbackPositionDao()
                assertEquals(4000L, dao.get("A", "42")?.positionMs)
                assertNull(dao.get("B", "42"))
                dao.upsert(PlaybackPosition("42", "B", 7000, 9000))
                dao.markWatched("B", "42")
                assertFalse(dao.getByIds("A", listOf("42")).single().watched)
                assertTrue(dao.get("B", "42")!!.watched)
                dao.delete("B", "42")
                assertEquals(4000L, dao.get("A", "42")?.positionMs)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun playerCanFinishAnOfflineAudioStream() {
        // 一秒单声道静音，走正式播放器与 HTTP 数据源，不连接外部服务器。
        val wav = ByteBuffer.allocate(16044).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(16036).put("WAVEfmt ".toByteArray()).putInt(16)
            putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            put("data".toByteArray()).putInt(16000)
        }.array()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()
        val graph = (context.applicationContext as CineArkApplication).graph
        val ended = CountDownLatch(1)
        lateinit var controller: PlayerController
        instrumentation.runOnMainSync {
            controller = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = client)
            controller.setOnPlaybackEnded { ended.countDown() }
            controller.prepare(PlaySource("42", "https://example.test/sample.wav", "wav", true))
        }
        try {
            val completed = ended.await(15, TimeUnit.SECONDS)
            assertTrue(controller.playerError ?: "没有收到播放完成回调", completed)
        } finally {
            instrumentation.runOnMainSync { controller.release() }
        }
    }

    private fun wavMockResponse(wav: ByteArray): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "audio/wav")
            .addHeader("Content-Length", wav.size.toString())
            .setBody(Buffer().write(wav))

    @Test
    fun accountSwitchAToBToAIgnoresDelayedFirstAResponse() {
        val firstAStarted = CountDownLatch(1)
        val releaseFirstA = CountDownLatch(1)
        val firstAFinished = CountDownLatch(1)
        val secondAActive = AtomicBoolean(false)
        val prefix = UUID.randomUUID().toString()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    if ("/Views" in path) return MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                    if ("/Users/A/" in path) {
                        return if (!secondAActive.get()) {
                            firstAStarted.countDown()
                            releaseFirstA.await(10, TimeUnit.SECONDS)
                            firstAFinished.countDown()
                            MockResponse().setBody(
                                """{"Items":[{"Id":"a1","Type":"Movie","Name":"A1","UserData":{"PlaybackPositionTicks":50000000}}],"TotalRecordCount":1}""",
                            )
                        } else {
                            MockResponse().setBody(
                                """{"Items":[{"Id":"a2","Type":"Movie","Name":"A2","UserData":{"PlaybackPositionTicks":80000000}}],"TotalRecordCount":1}""",
                            )
                        }
                    }
                    return MockResponse().setBody(
                        """{"Items":[{"Id":"b1","Type":"Movie","Name":"B","UserData":{"PlaybackPositionTicks":30000000}}],"TotalRecordCount":1}""",
                    )
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val endpoint = "http://127.0.0.1:${server.port}"
            fun account(id: String) = MediaServer(
                id = prefix + id, name = id, userId = id, type = ServerType.JELLYFIN,
                baseUrl = endpoint, accessToken = "test",
            )
            val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
            compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
            try {
                compose.runOnIdle { vm.openServer(account("A")) }
                assertTrue(firstAStarted.await(5, TimeUnit.SECONDS))
                compose.runOnIdle { vm.openServer(account("B")) }
                compose.waitUntil(5000) {
                    vm.uiState.value.items.firstOrNull()?.name == "B" &&
                        vm.uiState.value.resumeItems.firstOrNull()?.name == "B"
                }
                secondAActive.set(true)
                compose.runOnIdle { vm.openServer(account("A")) }
                compose.waitUntil(5000) {
                    vm.uiState.value.items.firstOrNull()?.name == "A2" &&
                        vm.uiState.value.resumeItems.firstOrNull()?.name == "A2" &&
                        runBlocking { LibraryCache.read(context, prefix + "A", account("A").cacheScope()) }?.items?.firstOrNull()?.name == "A2"
                }
                releaseFirstA.countDown()
                assertTrue(firstAFinished.await(5, TimeUnit.SECONDS))
                server.shutdown()
                compose.waitForIdle()
                assertEquals("A2", vm.uiState.value.items.single().name)
                assertEquals("A2", vm.uiState.value.resumeItems.single().name)
                val cachedA = runBlocking { LibraryCache.read(context, prefix + "A", account("A").cacheScope()) }
                assertEquals("A2", cachedA?.items?.single()?.name)
                assertEquals("A2", cachedA?.resumeItems?.single()?.name)
            } finally {
                releaseFirstA.countDown()
                for (owner in listOf("A", "B")) {
                    File(context.filesDir, "home_cache/$prefix$owner.json").delete()
                }
            }
        }
    }

    @Test
    fun stoppingAnotherServersVersionRoutesFavoriteBackToOriginalAccount() {
        val audio = buildSilentWav(10)
        val favorites = java.util.concurrent.CopyOnWriteArrayList<String>()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl?.encodedPath.orEmpty()
                    return when {
                        "/FavoriteItems/" in path -> {
                            favorites += "${request.method} $path"
                            MockResponse().setResponseCode(204)
                        }
                        "/Videos/" in path -> wavMockResponse(audio)
                        "/PlaybackInfo" in path -> MockResponse().setResponseCode(404)
                        "/Sessions/" in path -> MockResponse().setResponseCode(204)
                        path.endsWith("/Items/shared") -> MockResponse().setBody(
                            """{"Id":"shared","Name":"Movie","Type":"Movie","RunTimeTicks":100000000,"MediaSources":[{"Id":"src","Container":"wav"}]}""",
                        )
                        else -> MockResponse().setBody("""{"Items":[]}""")
                    }
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            fun account(user: String) = MediaServer(
                id = UUID.randomUUID().toString(), name = user, userId = user, type = ServerType.JELLYFIN,
                baseUrl = "http://127.0.0.1:${server.port}", accessToken = "test-$user",
            )
            val original = account("original")
            val other = account("other")
            val item = LibraryItem("shared", "Movie", ItemType.MOVIE)
            val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
            compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
            try {
                compose.runOnIdle {
                    vm.openItemOnServer(original, item)
                    vm.playCrossServerCandidate(buildCrossServerCandidates(other, item).single())
                }
                compose.waitUntil(10_000) { vm.controller.value?.player != null }
                assertEquals(other, vm.currentSession.value?.server)
                compose.runOnIdle {
                    vm.stopPlayback()
                    assertEquals(original, vm.uiState.value.detailServer)
                    vm.toggleFavorite()
                }
                compose.waitUntil(5000) { vm.uiState.value.isDetailFavorite(item) }
                assertEquals(listOf("POST /Users/original/FavoriteItems/shared"), favorites)
            } finally {
                compose.runOnIdle { vm.stopPlayback() }
            }
        }
    }

    @Test
    fun sameServerRefreshInvalidatesOldHomeWithoutStoppingPlayback() {
        val firstHomeStarted = CountDownLatch(1)
        val releaseFirstHome = CountDownLatch(1)
        val firstHomeFinished = CountDownLatch(1)
        val secondHomeActive = AtomicBoolean(false)
        val wav10s = buildSilentWav(10)
        val prefix = UUID.randomUUID().toString()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        "/Videos/m1/stream" in path -> wavMockResponse(wav10s)
                        "/Items/m1/PlaybackInfo" in path -> MockResponse().setResponseCode(404)
                        "/Users/S/Items/m1" in path -> MockResponse().setBody(
                            """{"Id":"m1","Type":"Movie","Name":"Movie 1","RunTimeTicks":100000000,"MediaSources":[{"Id":"src1","Name":"Direct","Container":"wav"}]}""",
                        )
                        "/Sessions/Playing" in path -> MockResponse().setResponseCode(204)
                        "/MediaSegments/" in path || "/IntroTimestamps" in path || "/IntroSkipperSegments" in path ->
                            MockResponse().setResponseCode(404)
                        "/Views" in path -> MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                        "/Users/S/Items" in path -> {
                            if (!secondHomeActive.get()) {
                                firstHomeStarted.countDown()
                                releaseFirstHome.await(10, TimeUnit.SECONDS)
                                firstHomeFinished.countDown()
                                MockResponse().setBody(
                                    """{"Items":[{"Id":"old1","Type":"Movie","Name":"Home-Old"}],"TotalRecordCount":1}""",
                                )
                            } else {
                                MockResponse().setBody(
                                    """{"Items":[{"Id":"new1","Type":"Movie","Name":"Home-New"}],"TotalRecordCount":1}""",
                                )
                            }
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val srv = MediaServer(
                id = prefix + "S", name = "S", userId = "S", type = ServerType.JELLYFIN,
                baseUrl = "http://127.0.0.1:${server.port}", accessToken = "test",
            )
            val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
            compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
            try {
                compose.runOnIdle { vm.openServer(srv) }
                assertTrue(firstHomeStarted.await(5, TimeUnit.SECONDS))
                compose.runOnIdle {
                    vm.play(LibraryItem(id = "m1", name = "Movie 1", type = ItemType.MOVIE, runTicks = 100_000_000L))
                }
                compose.waitUntil(10_000) {
                    vm.controller.value?.player != null && vm.currentSession.value?.item?.id == "m1"
                }
                val activeController = vm.controller.value!!
                secondHomeActive.set(true)
                compose.runOnIdle { vm.openServer(srv) }
                compose.waitUntil(5000) { vm.uiState.value.items.firstOrNull()?.name == "Home-New" }
                releaseFirstHome.countDown()
                assertTrue(firstHomeFinished.await(5, TimeUnit.SECONDS))
                compose.waitForIdle()
                assertEquals("Home-New", vm.uiState.value.items.single().name)
                assertSame(activeController, vm.controller.value)
                assertEquals("m1", vm.currentSession.value?.item?.id)
                assertNotNull(vm.controller.value?.player)
                val completed = vm.playbackCompleted.value
                compose.runOnIdle { activeController.player!!.seekTo(9_000) }
                compose.waitUntil(15_000) { activeController.playbackEnded }
                compose.runOnIdle { assertEquals(completed + 1, vm.playbackCompleted.value) }
            } finally {
                releaseFirstHome.countDown()
                compose.runOnIdle { vm.stopPlayback() }
                File(context.filesDir, "home_cache/${prefix}S.json").delete()
            }
        }
    }

    @Test
    fun deepLinkOnlyNavigatesForLatestPlayableTarget() {
        val audio = buildSilentWav(60)
        val delayed = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fallback = AtomicBoolean(false)
        val movie = """{"Id":"new","Type":"Movie","Name":"New","RunTimeTicks":600000000,"MediaSources":[{"Id":"src","Container":"wav"}]}"""
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        "/Users/S/Items/old" in path -> {
                            delayed.countDown()
                            release.await(15, TimeUnit.SECONDS)
                            MockResponse().setBody(movie.replace("new", "old"))
                        }
                        "/Users/S/Items/empty" in path -> MockResponse().setBody(
                            """{"Id":"empty","Type":"Series","Name":"Empty"}""",
                        )
                        "/Users/S/Items/new" in path -> MockResponse().setResponseCode(404)
                        "/Users/S/Items?" in path && fallback.get() ->
                            MockResponse().setBody("""{"Items":[$movie],"TotalRecordCount":1}""")
                        "/Videos/new/stream" in path -> wavMockResponse(audio)
                        "/Sessions/" in path -> MockResponse().setResponseCode(204)
                        "/PlaybackInfo" in path -> MockResponse().setResponseCode(404)
                        else -> MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                    }
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val srv = MediaServer(
                id = UUID.randomUUID().toString(), name = "S", userId = "S", type = ServerType.JELLYFIN,
                baseUrl = "http://127.0.0.1:${server.port}", accessToken = "test",
            )
            val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
            compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
            fun open(id: String) = compose.runOnIdle {
                val parent = vm.viewModelScope.coroutineContext.job
                val before = parent.children.toSet()
                vm.deepLinkOpen(id)
                parent.children.single { it !in before }
            }
            try {
                compose.runOnIdle { vm.openServer(srv) }
                compose.waitUntil(10_000) { !vm.uiState.value.loading }
                val old = open("old")
                assertTrue(delayed.await(5, TimeUnit.SECONDS))
                fallback.set(true)
                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("cineark://open?itemId=new"))
                val latest = open(requireNotNull(MainActivity.itemId(intent)))
                release.countDown()
                runBlocking { withTimeout(15_000) { old.join(); latest.join() } }
                assertTrue(old.isCancelled)
                assertEquals(1, vm.navigateToPlayer.value)
                assertEquals("new", vm.uiState.value.currentItem?.id)
                assertEquals("new", vm.currentSession.value?.item?.id)
                assertEquals(srv, vm.currentSession.value?.server)
                assertNotNull(vm.controller.value)
                compose.runOnIdle { vm.stopPlayback() }
                intent.putExtra("cineark.tv.itemId", "empty")
                val empty = open(requireNotNull(MainActivity.itemId(intent)))
                runBlocking { withTimeout(10_000) { empty.join() } }
                assertNull(vm.currentSession.value)
                assertEquals("无可播分集", vm.detailsState.value.error)
                assertEquals(1, vm.navigateToPlayer.value)
            } finally {
                release.countDown()
                compose.runOnIdle { vm.stopPlayback() }
                File(context.filesDir, "home_cache/${srv.id}.json").delete()
            }
        }
    }

    @Test
    fun sameServerRefreshKeepsAutoNextForPlayingEpisode() {
        val audio = buildSilentWav(5)
        val episodes = (1..2).map { n ->
            """{"Id":"ep$n","Type":"Episode","Name":"Episode $n","SeriesId":"show","SeasonId":"season","IndexNumber":$n,"RunTimeTicks":50000000,"MediaSources":[{"Id":"src$n","Container":"wav"}]}"""
        }
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        "/Videos/" in path -> wavMockResponse(audio)
                        "/PlaybackInfo" in path -> MockResponse().setResponseCode(404)
                        "/Sessions/" in path || "/PlayedItems/" in path -> MockResponse().setResponseCode(204)
                        "ParentId=season" in path || "/Shows/show/Episodes" in path ->
                            MockResponse().setBody("""{"Items":[${episodes.joinToString()}],"TotalRecordCount":2}""")
                        "/Users/S/Items/ep1" in path -> MockResponse().setBody(episodes.first())
                        "/Users/S/Items/ep2" in path -> MockResponse().setBody(episodes.last())
                        else -> MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                    }
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val srv = MediaServer(
                id = UUID.randomUUID().toString(), name = "S", userId = "S", type = ServerType.JELLYFIN,
                baseUrl = "http://127.0.0.1:${server.port}", accessToken = "test",
            )
            val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
            compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
            try {
                compose.runOnIdle {
                    vm.openServer(srv)
                    vm.selectSeason("season")
                }
                compose.waitUntil(5000) { vm.uiState.value.episodes.size == 2 }
                compose.runOnIdle { vm.play(vm.uiState.value.episodes.first()) }
                // 会话在选源前就记录了服务器，控制器需等到播放源解析完成才会发布。
                compose.waitUntil(10_000) {
                    vm.currentSession.value?.server == srv && vm.controller.value?.player != null
                }
                val first = requireNotNull(vm.controller.value)
                compose.runOnIdle { vm.openServer(srv) }
                compose.waitUntil(15_000) { first.playbackEnded || vm.controller.value !== first }
                compose.runOnIdle { assertEquals("ep2", vm.currentSession.value?.item?.id) }
                compose.waitUntil(10_000) {
                    val next = vm.controller.value
                    next !== first && next?.player != null && vm.currentSession.value?.server == srv
                }
                assertEquals("ep2", vm.currentSession.value?.item?.id)
            } finally {
                compose.runOnIdle { vm.stopPlayback() }
                File(context.filesDir, "home_cache/${srv.id}.json").delete()
            }
        }
    }

    @Test
    fun returningToSeriesIgnoresLateEpisodesFromNestedDetail() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    if ("/Shows/" in path && "/Episodes?" in path) {
                        val series = if ("SeasonId=seasonB" in path) "B" else "A"
                        if (series == "B") {
                            started.countDown()
                            release.await(15, TimeUnit.SECONDS)
                        }
                        return MockResponse().setBody(
                            """{"Items":[{"Id":"ep$series","Name":"Episode","Type":"Episode","SeriesId":"$series","SeasonId":"season$series"}]}""",
                        )
                    }
                    return MockResponse().setResponseCode(404)
                }
            }
            server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
            val srv = MediaServer(
                id = UUID.randomUUID().toString(), name = "S", userId = "S", type = ServerType.JELLYFIN,
                baseUrl = "http://127.0.0.1:${server.port}", accessToken = "test",
            )
            val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
            compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
            fun open(id: String) {
                vm.openItemOnServer(srv, LibraryItem(id = id, name = id, type = ItemType.SERIES))
                vm.cancelPendingDetailLoad()
            }
            try {
                compose.runOnIdle {
                    open("A")
                    vm.selectSeason("seasonA")
                }
                compose.waitUntil(5000) { vm.uiState.value.episodes.singleOrNull()?.id == "epA" }
                val pending = compose.runOnIdle {
                    vm.pushDetailSnapshot()
                    open("B")
                    // 等待这次选季的任务真正结束，避免只等到服务器响应就提前断言。
                    val parent = vm.viewModelScope.coroutineContext.job
                    val before = parent.children.toSet()
                    vm.selectSeason("seasonB")
                    parent.children.single { it !in before }
                }
                assertTrue(started.await(5, TimeUnit.SECONDS))
                compose.runOnIdle { assertTrue(vm.popDetailSnapshot()) }
                release.countDown()
                runBlocking { withTimeout(10_000) { pending.join() } }
                val restored = vm.uiState.value
                assertEquals("A", restored.currentItem?.id)
                assertEquals("seasonA", restored.selectedSeasonId)
                assertEquals(listOf("epA"), restored.episodes.map { it.id })
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun stopPlaybackReportCompletesOnOldServerAfterAccountSwitchWithoutDuplicateOrLeakingProgress() {
        val wav1s = buildSilentWav(1)
        val wav10s = buildSilentWav(10)
        val prefix = UUID.randomUUID().toString()
        val graph = (context.applicationContext as CineArkApplication).graph

        // Case 1: 完播（watched=true）时延迟停止上报 + 切号 + 重复停止调用 → 原服仅收 1 次 Stopped 且置已看，新账号无旧进度
        run {
            val stopStarted = CountDownLatch(1)
            val releaseStop = CountDownLatch(1)
            val setPlayedDone = CountDownLatch(1)
            val serverAStopCount = AtomicInteger(0)
            val serverASetPlayedCount = AtomicInteger(0)
            val serverBPlaybackReports = AtomicInteger(0)

            MockWebServer().use { serverA ->
                MockWebServer().use { serverB ->
                    serverA.dispatcher = object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val path = request.path.orEmpty()
                            return when {
                                "/Videos/mA/stream" in path -> wavMockResponse(wav1s)
                                "/Items/mA/PlaybackInfo" in path -> MockResponse().setResponseCode(404)
                                "/Users/A/Items/mA" in path -> MockResponse().setBody(
                                    """{"Id":"mA","Type":"Movie","Name":"MovieA","RunTimeTicks":10000000,"MediaSources":[{"Id":"srcA","Name":"Direct","Container":"wav"}]}""",
                                )
                                "/Sessions/Playing/Stopped" in path -> {
                                    serverAStopCount.incrementAndGet()
                                    stopStarted.countDown()
                                    releaseStop.await(10, TimeUnit.SECONDS)
                                    MockResponse().setResponseCode(204)
                                }
                                "/Sessions/Playing" in path -> MockResponse().setResponseCode(204)
                                "/Users/A/PlayedItems/mA" in path -> {
                                    serverASetPlayedCount.incrementAndGet()
                                    setPlayedDone.countDown()
                                    MockResponse().setResponseCode(200)
                                }
                                "/Users/A/Items/Resume" in path -> MockResponse().setBody(
                                    """{"Items":[{"Id":"mA","Type":"Movie","Name":"MovieA","UserData":{"PlaybackPositionTicks":5000000}}],"TotalRecordCount":1}""",
                                )
                                "/Views" in path -> MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                                "/Users/A/Items" in path -> MockResponse().setBody(
                                    """{"Items":[{"Id":"mA","Type":"Movie","Name":"MovieA","RunTimeTicks":10000000}],"TotalRecordCount":1}""",
                                )
                                else -> MockResponse().setResponseCode(404)
                            }
                        }
                    }
                    serverB.dispatcher = object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val path = request.path.orEmpty()
                            return when {
                                "/Sessions/Playing" in path || "/PlayedItems/" in path -> {
                                    serverBPlaybackReports.incrementAndGet()
                                    MockResponse().setResponseCode(204)
                                }
                                "/Users/B/Items/Resume" in path || "/Views" in path ->
                                    MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                                "/Users/B/Items" in path -> MockResponse().setBody(
                                    """{"Items":[{"Id":"mB","Type":"Movie","Name":"MovieB"}],"TotalRecordCount":1}""",
                                )
                                else -> MockResponse().setResponseCode(404)
                            }
                        }
                    }
                    serverA.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                    serverB.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                    val accA = MediaServer(
                        id = "${prefix}A1", name = "A1", userId = "A", type = ServerType.JELLYFIN,
                        baseUrl = "http://127.0.0.1:${serverA.port}", accessToken = "test",
                    )
                    val accB = MediaServer(
                        id = "${prefix}B1", name = "B1", userId = "B", type = ServerType.JELLYFIN,
                        baseUrl = "http://127.0.0.1:${serverB.port}", accessToken = "test",
                    )
                    val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
                    compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
                    runBlocking {
                        graph.serverAccountDao.upsert(app.cineark.tv.core.auth.store.db.ServerAccount(
                            serverId = accA.id, name = accA.name, userId = "A", accessToken = "test",
                            baseUrl = accA.baseUrl, type = accA.type,
                        ))
                    }
                    try {
                        compose.runOnIdle { vm.openServer(accA) }
                        compose.waitUntil(5000) { vm.uiState.value.items.firstOrNull()?.name == "MovieA" }
                        compose.runOnIdle {
                            vm.play(LibraryItem(id = "mA", name = "MovieA", type = ItemType.MOVIE, runTicks = 10_000_000L))
                        }
                        assertTrue("未收到 A 服停止上报", stopStarted.await(15, TimeUnit.SECONDS))
                        compose.runOnIdle {
                            vm.openServer(accB)
                            vm.stopPlayback()
                        }
                        compose.waitUntil(5000) {
                            vm.uiState.value.activeServer?.id == accB.id &&
                                vm.uiState.value.items.firstOrNull()?.name == "MovieB"
                        }
                        releaseStop.countDown()
                        assertTrue("切号后原服未收到 setPlayed", setPlayedDone.await(10, TimeUnit.SECONDS))
                        Thread.sleep(250)
                        compose.waitForIdle()
                        assertEquals(1, serverAStopCount.get())
                        assertEquals(1, serverASetPlayedCount.get())
                        assertEquals(0, serverBPlaybackReports.get())
                        assertEquals(accB.id, vm.uiState.value.activeServer?.id)
                        assertEquals("MovieB", vm.uiState.value.items.single().name)
                        assertTrue(vm.uiState.value.resumeItems.isEmpty())
                        assertNull(vm.uiState.value.items.single().playbackPositionTicks)
                        assertFalse(vm.uiState.value.items.single().userDataPlayed)
                    } finally {
                        releaseStop.countDown()
                        compose.runOnIdle { vm.stopPlayback() }
                        runBlocking { graph.serverAccountDao.deleteByServerId(accA.id) }
                        runBlocking { graph.playbackPositionDao.delete(accA.id, "mA") }
                        File(context.filesDir, "home_cache/${accA.id}.json").delete()
                        File(context.filesDir, "home_cache/${accB.id}.json").delete()
                    }
                }
            }
        }

        // Case 2: 未完播（<90%）中途切号停止 → 原服仅收 1 次 Stopped 且不误标已看
        run {
            val stopStarted = CountDownLatch(1)
            val releaseStop = CountDownLatch(1)
            val stopFinished = CountDownLatch(1)
            val serverAStopCount = AtomicInteger(0)
            val serverASetPlayedCount = AtomicInteger(0)

            MockWebServer().use { serverA ->
                MockWebServer().use { serverB ->
                    serverA.dispatcher = object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val path = request.path.orEmpty()
                            return when {
                                "/Videos/mEarly/stream" in path -> wavMockResponse(wav10s)
                                "/Items/mEarly/PlaybackInfo" in path -> MockResponse().setResponseCode(404)
                                "/Users/A/Items/mEarly" in path -> MockResponse().setBody(
                                    """{"Id":"mEarly","Type":"Movie","Name":"EarlyA","RunTimeTicks":100000000,"MediaSources":[{"Id":"srcE","Name":"Direct","Container":"wav"}]}""",
                                )
                                "/Sessions/Playing/Stopped" in path -> {
                                    serverAStopCount.incrementAndGet()
                                    stopStarted.countDown()
                                    releaseStop.await(10, TimeUnit.SECONDS)
                                    stopFinished.countDown()
                                    MockResponse().setResponseCode(204)
                                }
                                "/Sessions/Playing" in path -> MockResponse().setResponseCode(204)
                                "/Users/A/PlayedItems/" in path -> {
                                    serverASetPlayedCount.incrementAndGet()
                                    MockResponse().setResponseCode(200)
                                }
                                "/Views" in path || "/Resume" in path ->
                                    MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                                "/Users/A/Items" in path -> MockResponse().setBody(
                                    """{"Items":[{"Id":"mEarly","Type":"Movie","Name":"EarlyA","RunTimeTicks":100000000}],"TotalRecordCount":1}""",
                                )
                                else -> MockResponse().setResponseCode(404)
                            }
                        }
                    }
                    serverB.dispatcher = object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val path = request.path.orEmpty()
                            return when {
                                "/Views" in path || "/Resume" in path ->
                                    MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                                "/Users/B/Items" in path -> MockResponse().setBody(
                                    """{"Items":[{"Id":"mB2","Type":"Movie","Name":"MovieB2"}],"TotalRecordCount":1}""",
                                )
                                else -> MockResponse().setResponseCode(404)
                            }
                        }
                    }
                    serverA.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                    serverB.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                    val accA = MediaServer(
                        id = "${prefix}A2", name = "A2", userId = "A", type = ServerType.JELLYFIN,
                        baseUrl = "http://127.0.0.1:${serverA.port}", accessToken = "test",
                    )
                    val accB = MediaServer(
                        id = "${prefix}B2", name = "B2", userId = "B", type = ServerType.JELLYFIN,
                        baseUrl = "http://127.0.0.1:${serverB.port}", accessToken = "test",
                    )
                    val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
                    runBlocking {
                        graph.serverAccountDao.upsert(app.cineark.tv.core.auth.store.db.ServerAccount(
                            serverId = accA.id, name = accA.name, userId = "A", accessToken = "test",
                            baseUrl = accA.baseUrl, type = accA.type,
                        ))
                    }
                    try {
                        compose.runOnIdle { vm.openServer(accA) }
                        compose.waitUntil(5000) { vm.uiState.value.items.firstOrNull()?.name == "EarlyA" }
                        compose.runOnIdle {
                            vm.play(LibraryItem(id = "mEarly", name = "EarlyA", type = ItemType.MOVIE, runTicks = 100_000_000L))
                        }
                        compose.waitUntil(10_000) {
                            vm.controller.value?.player != null && vm.currentSession.value?.item?.id == "mEarly"
                        }
                        compose.runOnIdle {
                            vm.openServer(accB)
                            vm.stopPlayback()
                        }
                        assertTrue(stopStarted.await(10, TimeUnit.SECONDS))
                        compose.waitUntil(5000) { vm.uiState.value.items.firstOrNull()?.name == "MovieB2" }
                        releaseStop.countDown()
                        assertTrue(stopFinished.await(10, TimeUnit.SECONDS))
                        Thread.sleep(250)
                        assertEquals(1, serverAStopCount.get())
                        assertEquals(0, serverASetPlayedCount.get())
                    } finally {
                        releaseStop.countDown()
                        compose.runOnIdle { vm.stopPlayback() }
                        runBlocking { graph.serverAccountDao.deleteByServerId(accA.id) }
                        runBlocking { graph.playbackPositionDao.delete(accA.id, "mEarly") }
                        File(context.filesDir, "home_cache/${accA.id}.json").delete()
                        File(context.filesDir, "home_cache/${accB.id}.json").delete()
                    }
                }
            }
        }
    }

    @Test
    fun rapidDetailSwitchesKeepFinalDetailPrefetchAndPlaybackServerConsistent() {
        val oldDetailStarted = CountDownLatch(1)
        val releaseOldDetail = CountDownLatch(1)
        val oldDetailFinished = CountDownLatch(1)
        val serverBPrefetchDone = CountDownLatch(1)
        val serverAPrefetchOrPlayCount = AtomicInteger(0)
        val serverBPrefetchCount = AtomicInteger(0)
        val wav10s = buildSilentWav(10)
        val prefix = UUID.randomUUID().toString()
        val graph = (context.applicationContext as CineArkApplication).graph
        val prevPrefetch = graph.settingsStore.state.value.mediaPrefetch
        val prevRatingSources = graph.settingsStore.state.value.ratingSources

        // 预写入负缓存并关闭外部评分拉取，确保测试完全离线且快速执行到 prefetch 阶段。
        val lang = resolveTmdbLanguage(graph.settingsStore.state.value.preferredMetadataLang)
        val now = System.currentTimeMillis()
        runBlocking {
            for (mode in listOf("wiki", "tmdb")) {
                graph.metadataCacheDao.put(
                    MetadataCache(
                        provider = MetadataRepository.PROVIDER_BASE,
                        key = "$lang|$mode|movie||||FinalB|",
                        payload = "",
                        cachedAt = now,
                        ttlMs = 3_600_000L,
                        staleAt = now + 3_600_000L,
                        expireAt = now + 3_600_000L,
                        isNegative = true,
                    ),
                )
            }
        }
        graph.settingsStore.setRatingSources("媒体库")
        graph.settingsStore.setMediaPrefetch(true)

        MockWebServer().use { serverA ->
            MockWebServer().use { serverB ->
                serverA.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val path = request.path.orEmpty()
                        return when {
                            "/Users/A/Items/oldA" in path -> {
                                oldDetailStarted.countDown()
                                releaseOldDetail.await(10, TimeUnit.SECONDS)
                                oldDetailFinished.countDown()
                                MockResponse().setBody(
                                    """{"Id":"oldA","Type":"Movie","Name":"OldA","Overview":"OldA overview","MediaSources":[{"Id":"srcOldA","Name":"Direct","Container":"wav"}]}""",
                                )
                            }
                            "/PlaybackInfo" in path || "/Videos/" in path -> {
                                serverAPrefetchOrPlayCount.incrementAndGet()
                                wavMockResponse(wav10s)
                            }
                            "/Similar" in path || "/Views" in path || "/Resume" in path ->
                                MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                            "/Users/A/Items" in path -> MockResponse().setBody(
                                """{"Items":[{"Id":"oldA","Type":"Movie","Name":"OldA"}],"TotalRecordCount":1}""",
                            )
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                }
                serverB.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val path = request.path.orEmpty()
                        return when {
                            "/Users/B/Items/finalB" in path -> MockResponse().setBody(
                                """{"Id":"finalB","Type":"Movie","Name":"FinalB","Overview":"FinalB overview","RunTimeTicks":100000000,"MediaSources":[{"Id":"srcFinalB","Name":"4K","Container":"wav"}]}""",
                            )
                            "/Items/finalB/PlaybackInfo" in path -> {
                                serverBPrefetchCount.incrementAndGet()
                                MockResponse().setResponseCode(404)
                            }
                            "/Videos/finalB/stream" in path -> {
                                serverBPrefetchDone.countDown()
                                wavMockResponse(wav10s)
                            }
                            "/Sessions/Playing" in path -> MockResponse().setResponseCode(204)
                            "/Similar" in path || "/Users/B/Items" in path ->
                                MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}""")
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                }
                serverA.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                serverB.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
                val accA = MediaServer(
                    id = "${prefix}A", name = "ServerA", userId = "A", type = ServerType.JELLYFIN,
                    baseUrl = "http://127.0.0.1:${serverA.port}", accessToken = "test",
                )
                val accB = MediaServer(
                    id = "${prefix}B", name = "ServerB", userId = "B", type = ServerType.JELLYFIN,
                    baseUrl = "http://127.0.0.1:${serverB.port}", accessToken = "test",
                )
                val vm = compose.runOnIdle { ViewModelProvider(compose.activity)[MainViewModel::class.java] }
                compose.waitUntil(5000) { vm.uiState.value.serversLoaded }
                try {
                    compose.runOnIdle { vm.openServer(accA) }
                    compose.waitUntil(5000) { vm.uiState.value.activeServer?.id == accA.id }
                    compose.runOnIdle {
                        vm.openItemOnServer(
                            accA,
                            LibraryItem(id = "oldA", name = "OldA", type = ItemType.MOVIE),
                            fromCrossServer = false,
                        )
                    }
                    assertTrue(oldDetailStarted.await(5, TimeUnit.SECONDS))
                    compose.runOnIdle {
                        vm.openSearchHit(
                            TmdbProvider.SearchHit(
                                id = 0L, title = "", year = null, tmdbRating = null,
                                posterUrl = null, overview = null, mediaType = "wiki",
                            ),
                        )
                        vm.openChartWork(
                            ChartWork(
                                source = ChartSource.TMDB, mediaType = ChartMediaType.MOVIE,
                                id = "cw1", title = "",
                            ),
                        )
                        vm.openItemOnServer(
                            accB,
                            LibraryItem(id = "finalB", name = "FinalB", type = ItemType.MOVIE, overview = "FinalB overview"),
                            fromCrossServer = true,
                        )
                    }
                    compose.waitUntil(10_000) {
                        vm.uiState.value.currentItem?.id == "finalB" && !vm.detailsState.value.loading
                    }
                    assertTrue("未触发目标服 B 的媒体预取", serverBPrefetchDone.await(10, TimeUnit.SECONDS))
                    releaseOldDetail.countDown()
                    assertTrue(oldDetailFinished.await(5, TimeUnit.SECONDS))
                    compose.waitForIdle()
                    assertEquals("finalB", vm.uiState.value.currentItem?.id)
                    assertEquals("FinalB", vm.uiState.value.currentItem?.name)
                    assertEquals(0, serverAPrefetchOrPlayCount.get())
                    assertTrue(serverBPrefetchCount.get() >= 1)

                    compose.runOnIdle { vm.play(vm.uiState.value.currentItem!!) }
                    compose.waitUntil(10_000) {
                        vm.currentSession.value?.server != null && vm.controller.value != null
                    }
                    assertEquals(accB.id, vm.currentSession.value?.server?.id)
                    assertEquals("finalB", vm.currentSession.value?.item?.id)
                    assertEquals(0, serverAPrefetchOrPlayCount.get())
                } finally {
                    releaseOldDetail.countDown()
                    compose.runOnIdle { vm.stopPlayback() }
                    graph.settingsStore.setMediaPrefetch(prevPrefetch)
                    graph.settingsStore.setRatingSources(prevRatingSources)
                    File(context.filesDir, "home_cache/${accA.id}.json").delete()
                    File(context.filesDir, "home_cache/${accB.id}.json").delete()
                }
            }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun switchingEpisodesResetsPerEpisodeFlagsWhilePreservingScreenState() {
        val tv = BuildConfig.IS_TV_FLAVOR
        val profile = resolveArkUiProfile(tv, windowWidthDp = if (tv) 960 else 800, windowHeightDp = 480)
        val wav70s = buildSilentWav(70)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav70s.size.toString()).body(wav70s.toResponseBody()).build()
        }.build()
        val graph = (context.applicationContext as CineArkApplication).graph
        val prevSkipBehavior = graph.settingsStore.state.value.introSkipBehavior
        val prevSkipIntro = graph.settingsStore.state.value.skipIntro
        graph.settingsStore.setIntroSkipBehavior("仅提示")
        graph.settingsStore.setSkipIntro(true)

        val ep1 = LibraryItem(id = "ep1", name = "第一集", type = ItemType.EPISODE, seriesId = "s1", seriesName = "测试剧", parentIndexNumber = 1, indexNumber = 1, runTicks = 700_000_000L)
        val ep2 = LibraryItem(id = "ep2", name = "第二集", type = ItemType.EPISODE, seriesId = "s1", seriesName = "测试剧", parentIndexNumber = 1, indexNumber = 2, runTicks = 700_000_000L)
        val ep3 = LibraryItem(id = "ep3", name = "第三集", type = ItemType.EPISODE, seriesId = "s1", seriesName = "测试剧", parentIndexNumber = 1, indexNumber = 3, runTicks = 700_000_000L)
        val cancelledIds = mutableListOf<String>()
        val introMark = IntroManualMark(
            scopeKey = "test_ep_switch",
            title = "测试剧",
            introStartMs = 0L,
            introEndMs = 20_000L,
            outroOffsetFromEndMs = null,
            outroStartMs = null,
            updatedAt = System.currentTimeMillis(),
        )
        lateinit var controller: PlayerController
        instrumentation.runOnMainSync {
            controller = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = client)
            controller.applyUserPrefs(skipIntro = false, skipOutro = false, danmakuOpacity = 1f)
            controller.prepare(PlaySource("ep1", "https://example.test/ep.wav", "wav", true))
            controller.applyManualIntroMark(introMark, 70_000L)
        }
        val activeSession = mutableStateOf(PlayerSession(item = ep1))
        val testBackHost = object : ArkBackHandlerHost {
            @androidx.compose.runtime.Composable
            override fun Register(enabled: Boolean, onBack: () -> Unit) {
                androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
            }
        }
        try {
            compose.setContent {
                CompositionLocalProvider(
                    LocalArkUiProfile provides profile,
                    LocalArkBackHandlerHost provides testBackHost,
                ) {
                    PlayerScreen(
                        session = activeSession.value,
                        controller = controller,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(ep1, ep2, ep3),
                        onCancelAutoNext = { cancelledIds += it },
                        onBack = {},
                    )
                }
            }
            // 1) 第 1 集进入片头区间，出现「跳过片头」提示；按返回键仅关闭当前集跳过提示。
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("跳过片头").fetchSemanticsNodes().isNotEmpty()
            }
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("跳过片头").fetchSemanticsNodes().isEmpty()
            }

            // 2) 开启页面级状态 showInfoHud，并切到第 1 集末尾 12s 取消自动连播。
            if (tv) {
                compose.onAllNodes(isFocusable()).onFirst()
                    .performSemanticsAction(SemanticsActions.RequestFocus)
                    .performKeyInput { pressKey(Key.Info) }
            } else {
                val info = hasContentDescription("播放信息与详情")
                if (compose.onAllNodes(info).fetchSemanticsNodes().isEmpty()) {
                    compose.onRoot().performTouchInput { click() }
                }
                compose.waitUntil(5_000) { compose.onAllNodes(info).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(info).performClick()
            }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().isNotEmpty()
            }
            instrumentation.runOnMainSync { controller.player?.seekTo(58_000L) }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("取消").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("取消").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("取消").fetchSemanticsNodes().isEmpty()
            }
            assertEquals(listOf("ep1"), cancelledIds)

            // 3) 切换到第 2 集并回到片头：按集重置的 dismissedSkipSegmentKey 不串集，页面级 showInfoHud 保持显示。
            instrumentation.runOnMainSync {
                controller.player?.seekTo(1_000L)
                activeSession.value = PlayerSession(item = ep2)
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("跳过片头").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("播放信息").assertIsDisplayed()

            // 4) 第 2 集进入末尾 12s：按集重置的 autoNextCancelledForId 不串集，重新展示下一集倒计时。
            instrumentation.runOnMainSync { controller.player?.seekTo(58_000L) }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("第 3 集 · 第三集").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("播放信息").assertIsDisplayed()
        } finally {
            instrumentation.runOnMainSync { controller.release() }
            graph.settingsStore.setIntroSkipBehavior(prevSkipBehavior)
            graph.settingsStore.setSkipIntro(prevSkipIntro)
        }
    }
}

internal fun buildSilentWav(durationSec: Int): ByteArray {
    val sampleRate = 8000
    val dataSize = sampleRate * 2 * durationSec
    return ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVEfmt ".toByteArray()).putInt(16)
        putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        put("data".toByteArray()).putInt(dataSize)
    }.array()
}
