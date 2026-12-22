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
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.BuildConfig
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.data.cache.CachedHome
import app.cineark.tv.core.data.cache.LibraryCache
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.player.db.PlaybackPosition
import app.cineark.tv.core.player.db.PlaybackStateDatabase
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.io.File
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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
        compose.setContent {
            Column(Modifier.width(240.dp)) {
                HeroFacts("剧情 / 科幻 · 2026 · PG-13", badges, compact = true)
            }
        }
        // 中英文的字形高度不同，检查纵向中心和完整可见性。
        fun centerY(text: String): Float {
            val bounds = compose.onNodeWithText(text).getUnclippedBoundsInRoot()
            return (bounds.top.value + bounds.bottom.value) / 2
        }
        val y = centerY("豆瓣")
        for (badge in badges) {
            val label = compose.onNodeWithText(badge.source)
            label.performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(badge.scoreText).performScrollTo().assertIsDisplayed()
            assertEquals(y, centerY(badge.source), 1f)
            assertEquals(y, centerY(badge.scoreText), 1f)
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
                        runBlocking { LibraryCache.read(context, prefix + "B") } != null
                }
                releaseFirst.countDown()
                assertTrue(finished.await(5, TimeUnit.SECONDS))
                server.shutdown()
                compose.waitForIdle()
                assertEquals("B", vm.uiState.value.items.single().name)
                assertEquals("B", vm.uiState.value.resumeItems.single().name)
                assertNull(runBlocking { LibraryCache.read(context, prefix + "A") })
                assertEquals("B", runBlocking { LibraryCache.read(context, prefix + "B") }?.items?.single()?.name)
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
                LibraryCache.write(isolated, id, CachedHome())
                LibraryCache.writeView(isolated, id, "movies", emptyList())
                if (id != "new") {
                    File(root, "home_cache/$id.json").setLastModified(snapshotTime - 1000)
                    File(root, "view_cache/${id}_movies.json").setLastModified(snapshotTime - 1000)
                }
            }
            LibraryCache.prune(isolated, setOf("live"), nowMs = snapshotTime)
            for (id in listOf("new", "live")) {
                assertNotNull(LibraryCache.read(isolated, id))
                assertNotNull(LibraryCache.readView(isolated, id, "movies"))
            }
            assertNull(LibraryCache.read(isolated, "old"))
            assertNull(LibraryCache.readView(isolated, "old", "movies"))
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
                .addMigrations(PlaybackStateDatabase.MIGRATION_1_2, PlaybackStateDatabase.MIGRATION_2_3)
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
}
