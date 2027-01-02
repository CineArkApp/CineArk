package app.cineark.tv.feature.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkWindowChrome
import app.cineark.tv.core.ui.platform.NoOpArkWindowChrome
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalTestApi::class)
class MobilePlayerInfoHudVerificationTest {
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

    private fun ensureOrientation(targetOrientation: Int, activityOrientation: Int) {
        if (compose.activity.resources.configuration.orientation != targetOrientation) {
            instrumentation.runOnMainSync {
                compose.activity.requestedOrientation = activityOrientation
            }
            val deadline = SystemClock.elapsedRealtime() + 5_000L
            while (SystemClock.elapsedRealtime() < deadline) {
                instrumentation.waitForIdleSync()
                if (compose.activity.resources.configuration.orientation == targetOrientation) break
                SystemClock.sleep(100L)
            }
            SystemClock.sleep(300L)
        }
    }

    private fun createRichSession(): Pair<PlayerSession, OkHttpClient> {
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
            id = "v-hdr",
            name = "4K HDR10",
            container = "mkv",
            bitrate = 48_200_000L,
            sizeBytes = (34.6 * 1024 * 1024 * 1024).toLong(),
            resolution = "4K",
            videoCodec = "HEVC",
            videoRange = "HDR10",
            videoProfile = "Main 10",
            videoLevel = "5.1",
            videoBitDepth = 10,
            videoBitrate = 44_500_000L,
            videoColorSpace = "bt2020nc",
            fileName = "Interstellar.2014.2160p.UHD.BluRay.HEVC.mkv",
            audioTracks = listOf(
                MediaAudioTrack(
                    streamIndex = 1,
                    audioOrderIndex = 0,
                    language = "eng",
                    title = "English TrueHD Atmos 7.1",
                    codec = "TrueHD",
                    channels = 8,
                    sampleRate = 48_000,
                    bitrate = 3_700_000L,
                ),
            ),
        )
        val item = LibraryItem(
            id = "m1",
            name = "星际穿越",
            type = ItemType.MOVIE,
            runTicks = 1_200_000_000L,
            mediaVersions = listOf(ver),
        )
        val src = PlaySource("m1", "https://nas.home.test/Videos/m1/stream", "mkv", true)
        val srv = MediaServer(
            id = "srv1",
            name = "家里 Emby",
            baseUrl = "https://nas.home.test",
            type = ServerType.EMBY,
        )
        return PlayerSession(item = item, activeVersionId = ver.id, playSource = src, server = srv) to http
    }

    @Test
    fun mobileLandscapeHudFlushAndOsdAvoidanceWork() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val (session, http) = createRichSession()
        ensureOrientation(Configuration.ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(session.playSource!!)
            ctrl.player!!.pause()
        }
        try {
            compose.setContent {
                val cfg = LocalConfiguration.current
                val profile = resolveArkUiProfile(
                    isTvDevice = false,
                    windowWidthDp = cfg.screenWidthDp.coerceAtLeast(cfg.screenHeightDp),
                    windowHeightDp = cfg.screenHeightDp.coerceAtMost(cfg.screenWidthDp),
                )
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    CineArkTheme(profile = profile) {
                        CompositionLocalProvider(LocalArkWindowChrome provides NoOpArkWindowChrome) {
                            PlayerScreen(
                                session = session,
                                controller = ctrl,
                                settingsStore = graph.settingsStore,
                                onBack = {},
                            )
                        }
                    }
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 60_000L } }

            // 1) 横屏点击屏幕呼出顶栏 -> 点击 ⓘ 开启播放信息 -> 顶栏自动收起且浮层真正 0dp 紧贴左上角（无左侧黑缝）
            val infoBtn = hasContentDescription("播放信息与详情")
            val exitBtn = hasContentDescription("退出播放")
            compose.onRoot().performTouchInput { click() }
            compose.waitUntil(5_000) { compose.onAllNodes(infoBtn).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(infoBtn).performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodes(exitBtn).fetchSemanticsNodes().isEmpty()
            }
            val flushBounds = compose.onNodeWithTag("player_info_hud").getUnclippedBoundsInRoot()
            assertTrue("Expected mobile landscape flush left == 0dp, got ${flushBounds.left}", flushBounds.left.value <= 1f)
            assertTrue("Expected mobile landscape flush top == 0dp, got ${flushBounds.top}", flushBounds.top.value <= 1f)
            for (expectedLabel in listOf("视频", "色彩", "解码", "显示", "音频", "输出", "片源", "文件", "来源", "缓冲")) {
                assertTrue("Expected row '$expectedLabel'", compose.onAllNodesWithText(expectedLabel).fetchSemanticsNodes().isNotEmpty())
            }
            saveScreenshot("mobile_landscape_hud_flush.png")

            // 2) 再次轻触屏幕右侧空区呼出顶栏 -> 浮层平滑下移至顶栏下方避让，不遮挡返回按钮且左侧依然 0dp 贴边
            compose.onRoot().performTouchInput {
                click(androidx.compose.ui.geometry.Offset(width * 0.85f, height * 0.5f))
            }
            compose.waitUntil(5_000) { compose.onAllNodes(exitBtn).fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(3_000) {
                val moved = compose.onNodeWithTag("player_info_hud").getUnclippedBoundsInRoot()
                moved.top.value >= 55f
            }
            val movedBounds = compose.onNodeWithTag("player_info_hud").getUnclippedBoundsInRoot()
            val backBounds = compose.onNode(exitBtn).getUnclippedBoundsInRoot()
            assertTrue("HUD left must remain flush 0dp, got ${movedBounds.left}", movedBounds.left.value <= 1f)
            assertTrue(
                "HUD top (${movedBounds.top}) must sit below back button bottom (${backBounds.bottom})",
                movedBounds.top.value >= backBounds.bottom.value - 4f,
            )
            saveScreenshot("mobile_landscape_hud_with_osd.png")

            // 3) 点击浮层本身收起
            compose.onNodeWithTag("player_info_hud").performClick()
            compose.waitUntil(3_000) { compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().isEmpty() }
        } finally {
            instrumentation.runOnMainSync {
                ctrl.release()
            }
        }
    }

    @Test
    fun mobilePortraitHudOpensFromMoreSheetFlushTopLeft() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val (session, http) = createRichSession()
        ensureOrientation(Configuration.ORIENTATION_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(session.playSource!!)
            ctrl.player!!.pause()
        }
        try {
            compose.setContent {
                val cfg = LocalConfiguration.current
                val profile = resolveArkUiProfile(
                    isTvDevice = false,
                    windowWidthDp = cfg.screenWidthDp.coerceAtMost(cfg.screenHeightDp),
                    windowHeightDp = cfg.screenHeightDp.coerceAtLeast(cfg.screenWidthDp),
                )
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    CineArkTheme(profile = profile) {
                        CompositionLocalProvider(LocalArkWindowChrome provides NoOpArkWindowChrome) {
                            PlayerScreen(
                                session = session,
                                controller = ctrl,
                                settingsStore = graph.settingsStore,
                                onBack = {},
                            )
                        }
                    }
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 60_000L } }

            // 竖屏呼出顶栏 -> 点「更多」-> 点「播放信息」-> 面板自动关闭且浮层 0dp 贴左上角
            val moreBtn = hasContentDescription("更多选项与详情")
            compose.onRoot().performTouchInput { click() }
            compose.waitUntil(5_000) { compose.onAllNodes(moreBtn).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(moreBtn).performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("播放信息").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("视频").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("画面比例").fetchSemanticsNodes().isEmpty()
            }
            val bounds = compose.onNodeWithTag("player_info_hud").getUnclippedBoundsInRoot()
            assertTrue("Portrait HUD left must be flush 0dp, got ${bounds.left}", bounds.left.value <= 1f)
            assertTrue("Portrait HUD top must be flush 0dp, got ${bounds.top}", bounds.top.value <= 1f)
            saveScreenshot("mobile_portrait_hud_flush.png")
        } finally {
            instrumentation.runOnMainSync {
                ctrl.release()
            }
        }
    }
}
