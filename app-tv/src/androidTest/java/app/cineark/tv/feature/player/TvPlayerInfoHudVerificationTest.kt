package app.cineark.tv.feature.player

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.PlaySource
import app.cineark.tv.feature.state.PlayerSession
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalTestApi::class)
class TvPlayerInfoHudVerificationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private val backHost = object : ArkBackHandlerHost {
        @androidx.compose.runtime.Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
        }
    }

    private fun saveScreenshot(name: String) {
        compose.waitForIdle()
        SystemClock.sleep(250L)
        compose.waitForIdle()
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        val outDir = File(context.externalCacheDir ?: context.cacheDir, "hud_verify").apply { mkdirs() }
        FileOutputStream(File(outDir, name)).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }

    @Test
    fun tvHudIsFlushTopLeftAndStaysVisibleAcrossBentoAndEpisodeDrawer() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val wav = buildSilentWav(120)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString())
                .body(wav.toResponseBody())
                .build()
        }.build()

        val ver = MediaVersion(
            id = "v-remux",
            name = "4K Remux",
            container = "mkv",
            bitrate = 66_200_000L,
            sizeBytes = (58.4 * 1024 * 1024 * 1024).toLong(),
            resolution = "4K",
            videoCodec = "HEVC",
            videoRange = "Dolby Vision",
            dvProfile = "7.6",
            videoProfile = "Main 10",
            videoLevel = "5.1",
            videoBitDepth = 10,
            videoBitrate = 62_400_000L,
            videoColorSpace = "bt2020nc",
            fileName = "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.mkv",
            audioTracks = listOf(
                MediaAudioTrack(
                    streamIndex = 1,
                    audioOrderIndex = 0,
                    language = "chi",
                    title = "国语 TrueHD Atmos 7.1",
                    codec = "TrueHD",
                    channels = 8,
                    sampleRate = 48_000,
                    bitrate = 3_800_000L,
                ),
            ),
        )
        val ep1 = LibraryItem(
            id = "ep1",
            name = "沙丘2",
            type = ItemType.EPISODE,
            seriesId = "s1",
            seriesName = "测试剧集",
            parentIndexNumber = 1,
            indexNumber = 1,
            runTicks = 1_200_000_000L,
            mediaVersions = listOf(ver),
        )
        val ep2 = ep1.copy(id = "ep2", name = "第二集", indexNumber = 2)
        val playSource = PlaySource("ep1", "https://nas.home.test/Videos/ep1/stream", "mkv", true)
        val server = MediaServer(
            id = "srv1",
            name = "家里 Emby",
            baseUrl = "https://nas.home.test",
            type = ServerType.EMBY,
        )

        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(playSource)
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    CineArkTheme(profile = profile) {
                        PlayerScreen(
                            session = PlayerSession(item = ep1, activeVersionId = ver.id, playSource = playSource, server = server),
                            controller = ctrl,
                            settingsStore = graph.settingsStore,
                            episodes = listOf(ep1, ep2),
                            onBack = {},
                        )
                    }
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 60_000L } }

            // 1) 打开右侧「更多设置」Bento 面板 -> 点击开启「播放信息」-> 立即在左上角 0dp 贴边显示，面板不关闭
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.Menu) }
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().size == 1 &&
                    compose.onAllNodesWithText("倍速").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("播放信息").performClick()
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().size == 2 &&
                    compose.onAllNodesWithText("倍速").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("视频").fetchSemanticsNodes().isNotEmpty()
            }

            val hudBounds = compose.onNodeWithTag("player_info_hud").getUnclippedBoundsInRoot()
            assertEquals("TV HUD left must be flush 0dp", 0f, hudBounds.left.value, 0.5f)
            assertEquals("TV HUD top must be flush 0dp", 0f, hudBounds.top.value, 0.5f)

            // 核对新 10 行关键文案存在、已删旧字段不存在
            for (expectedLabel in listOf("视频", "色彩", "解码", "显示", "音频", "输出", "片源", "文件", "来源", "缓冲")) {
                assertTrue("Expected row '$expectedLabel'", compose.onAllNodesWithText(expectedLabel).fetchSemanticsNodes().isNotEmpty())
            }
            for (removedLabel in listOf("片名", "片头片尾", "倍速 / 画幅")) {
                assertTrue("Removed row '$removedLabel' must not exist", compose.onAllNodesWithText(removedLabel).fetchSemanticsNodes().isEmpty())
            }
            saveScreenshot("tv_hud_with_bento.png")

            // 2) 返回关闭右侧 Bento 面板，验证净画面 0dp 贴边状态
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText("倍速").fetchSemanticsNodes().isEmpty() &&
                    compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().size == 1
            }
            val cleanBounds = compose.onNodeWithTag("player_info_hud").getUnclippedBoundsInRoot()
            assertEquals(0f, cleanBounds.left.value, 0.5f)
            assertEquals(0f, cleanBounds.top.value, 0.5f)
            saveScreenshot("tv_hud_clean.png")

            // 3) 下键呼出底栏，再按确定键打开底部选集抽屉，验证选集抽屉展开期间左上角浮层持续常驻
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("选集").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("选集").performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText("当前播放").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("↓ 选集", substring = true).fetchSemanticsNodes().isEmpty()
            }
            assertTrue(
                "HUD must remain visible while episode drawer is open",
                compose.onAllNodesWithText("视频").fetchSemanticsNodes().isNotEmpty(),
            )
            saveScreenshot("tv_hud_with_episodes.png")
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
        }
    }
}
