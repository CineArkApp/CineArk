package app.cineark.tv.feature.player

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.model.AccountAvatarPresets
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.AuthDatabase
import app.cineark.tv.core.auth.store.db.ServerAccount
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.data.backup.BackupManager
import app.cineark.tv.core.data.net.restrictCleartextToLan
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaChapter
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.settings.TvSettingsStore
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.util.UUID

/**
 * Android TV 端第二轮修复专项模拟器运行验证：
 * 1. Bento 章节快跳面板从底栏「章节」胶囊直开及从「设置 -> 章节列表」进入时的首帧真实进度落焦、自动滚动入视口与遥控确认快跳；
 * 2. BackupManager.applyRestoreData 直写恢复后明文 HTTP 白名单即时生效与跨端过滤手机专属设置键。
 */
@OptIn(ExperimentalTestApi::class)
class TvRound2RuntimeVerificationTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext

    private val backHost = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled = enabled, onBack = onBack)
        }
    }

    private fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 6_000L) {
        try {
            compose.waitUntil(timeoutMs) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "等待节点超时: ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun tvChapterPanelSyncsLiveProgressFocusesAndScrollsActiveChapterAndSeeksByDpad() {
        instrumentation.setInTouchMode(false)
        val graph = (context.applicationContext as CineArkApplication).graph
        val wav = buildSilentWav(120)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()

        val chapters = (0 until 20).map { idx ->
            MediaChapter(
                name = "章节标题${idx + 1}",
                startMs = idx * 5_000L,
                markerType = if (idx == 1) "IntroStart" else null,
            )
        }
        val movie = LibraryItem(
            id = "tv-ch-movie",
            name = "剧场版章节验证",
            type = ItemType.MOVIE,
            runTicks = 120_000L * 10_000L,
            chapters = chapters,
        )
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource(movie.id, "https://example.test/tv_ch.wav", "wav", true))
            ctrl.player!!.pause()
        }

        try {
            val profile = resolveArkUiProfile(isTvDevice = true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                val inputModeManager = LocalInputModeManager.current
                LaunchedEffect(Unit) {
                    inputModeManager.requestInputMode(InputMode.Keyboard)
                }
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    CineArkTheme(profile = profile) {
                        PlayerScreen(
                            session = PlayerSession(item = movie),
                            controller = ctrl,
                            settingsStore = graph.settingsStore,
                            episodes = listOf(movie),
                            onBack = {},
                        )
                    }
                }
            }

            compose.waitUntil(12_000L) {
                compose.runOnUiThread { (ctrl.player?.duration ?: 0L) > 110_000L }
            }
            // 将真实播放器定位到 72s（第 15 章：70s - 75s）
            compose.runOnUiThread {
                ctrl.player!!.seekTo(72_000L)
                ctrl.player!!.pause()
            }
            compose.waitForIdle()

            // 按下键呼出 TV 底部控制栏：单集无多音轨无字幕时，初始胶囊焦点应直接落在「章节」
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionDown) }

            val chaptersPillFocused = hasText("章节") and isFocused()
            waitFor(chaptersPillFocused)

            // 按确认键直达 Bento 章节子面板，验证首帧即以真实播放进度 72s 落焦第 15 章并自动滚入视口（绝不误锁第 1 章）
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

            val ch15Focused = hasText("15. 章节标题15", substring = true) and isFocused()
            waitFor(ch15Focused)
            compose.waitForIdle()

            val rootBounds = compose.onRoot().getBoundsInRoot()
            val ch15Bounds = compose.onNode(ch15Focused).assertIsDisplayed().getBoundsInRoot()
            assertTrue(
                "TV Bento 章节列表第 15 章应自动滚入可视窗口: ch15=$ch15Bounds, root=$rootBounds",
                ch15Bounds.top.value >= 0f && ch15Bounds.bottom.value <= rootBounds.bottom.value,
            )

            // 按下方向键移动到第 16 章（75s）并按确认键快跳
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            waitFor(hasText("16. 章节标题16", substring = true) and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

            compose.waitUntil(5_000L) { !exists(hasText("16. 章节标题16", substring = true)) }
            val jumpedPos = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("遥控确认第 16 章应跳至 75000ms 附近，实际=${jumpedPos}ms", jumpedPos in 74_500L..75_500L)

            // 路径 B：从底栏向右进入「设置」根面板 -> 「章节列表」-> 按左键返回时焦点精确恢复至「章节列表」行
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionDown) }
            waitFor(hasText("设置"))
            repeat(6) {
                if (!exists(hasText("设置") and isFocused())) {
                    compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                    compose.waitForIdle()
                }
            }
            waitFor(hasText("设置") and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            waitFor(hasText("章节列表", substring = true))

            repeat(5) {
                if (!exists(hasText("章节列表", substring = true) and isFocused())) {
                    compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
                    compose.waitForIdle()
                }
            }
            waitFor(hasText("章节列表", substring = true) and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            waitFor(hasText("16. 章节标题16", substring = true) and isFocused())

            // 按左方向键退回设置根页，验证焦点回到「章节列表」入口行
            compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
            waitFor(hasText("章节列表", substring = true) and isFocused())
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
        }
    }

    @Test
    fun tvBackupRestoreImmediatelySyncsCleartextAllowlistAndFiltersMobileKeys() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AuthDatabase::class.java).build()
        val dao = db.serverAccountDao()
        val prefName = "tv-restore-verify-${UUID.randomUUID()}"
        val isolatedPrefs = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        val isolatedCtx = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = isolatedPrefs
        }
        val proxyBackend = MockWebServer()
        proxyBackend.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody("OK:${request.requestLine}")
        }
        proxyBackend.start()

        val httpClient = OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyBackend.port)))
            .restrictCleartextToLan()
            .build()

        try {
            BackupManager.applyRestoreData(
                ctx = isolatedCtx,
                dao = dao,
                data = BackupManager.RestoreData(accounts = emptyList(), settings = emptyMap()),
                sourceLabel = "clear",
            )
            assertTrue(
                "恢复前公网明文 HTTP 应被拦截",
                runCatching {
                    httpClient.newCall(Request.Builder().url("http://tv-public-emby.example:8096/Items").build())
                        .execute().close()
                }.exceptionOrNull() is ProtocolException,
            )

            val account = ServerAccount(
                serverId = "tv-srv-http",
                userId = "u-tv",
                name = "客厅明文公益服",
                baseUrl = "http://tv-public-emby.example:8096",
                defaultBaseUrl = "http://tv-public-emby.example:8096",
                accessToken = "tok-tv",
                type = ServerType.EMBY,
                lastUsed = 2_000L,
                routesJson = AccountAvatarPresets.encodeRoutes(
                    listOf(ServerRoute(id = "tv-r2", name = "电信直连", url = "http://tv-route2.example:8097")),
                ),
                allowInsecureHttp = true,
            )
            val snapshotJson = BackupManager.encodeSnapshot(
                accounts = listOf(account),
                prefsMap = mapOf(
                    "skip_intro" to false,
                    TvSettingsStore.K_SEEK_DELAY_SEC to 3,
                ),
            )
            val crossClientData = BackupManager.decodeSnapshot(snapshotJson).let { base ->
                base.copy(
                    settings = base.settings + mapOf(
                        "mobile_auto_enter_pip" to false,
                        "mobile_background_audio" to true,
                        "mobile_server_library_layouts" to """{"tv-srv-http":{"hiddenIds":["v1"]}}""",
                    ),
                )
            }

            BackupManager.applyRestoreData(isolatedCtx, dao, crossClientData, "tv-verify")

            httpClient.newCall(Request.Builder().url("http://tv-public-emby.example:8096/Items").build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            httpClient.newCall(Request.Builder().url("http://tv-route2.example:8097/Items").build()).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            assertTrue(
                "未授权的其他明文域名仍须被拦截",
                runCatching {
                    httpClient.newCall(Request.Builder().url("http://other-unlisted.example:8096/Items").build())
                        .execute().close()
                }.exceptionOrNull() is ProtocolException,
            )

            val store = AppSettingsStore(isolatedPrefs)
            assertEquals(3, TvSettingsStore.read(store).seekDelaySec)
            assertFalse("TV 端恢复跨端备份时不得落盘手机专属键", isolatedPrefs.contains("mobile_auto_enter_pip"))
            assertFalse("TV 端恢复跨端备份时不得落盘手机专属隐藏库配置", isolatedPrefs.contains("mobile_server_library_layouts"))
        } finally {
            runCatching {
                BackupManager.applyRestoreData(
                    ctx = isolatedCtx,
                    dao = dao,
                    data = BackupManager.RestoreData(accounts = emptyList(), settings = emptyMap()),
                    sourceLabel = "cleanup",
                )
            }
            db.close()
            context.deleteSharedPreferences(prefName)
            runCatching { proxyBackend.shutdown() }
        }
    }
}
