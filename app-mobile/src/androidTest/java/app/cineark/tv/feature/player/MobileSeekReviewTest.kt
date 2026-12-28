package app.cineark.tv.feature.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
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

class MobileSeekReviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private val backHost = object : ArkBackHandlerHost {
        @androidx.compose.runtime.Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
        }
    }

    private fun wavClient(data: ByteArray): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", data.size.toString()).body(data.toResponseBody()).build()
        }.build()

    private fun wavClientByPath(files: Map<String, ByteArray>): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val data = files[chain.request().url.encodedPath] ?: files.values.first()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", data.size.toString()).body(data.toResponseBody()).build()
        }.build()

    @Test
    fun mobileTouchDoubleTapRemainsTenSecondsAndTouchScrubIsScoped() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val prefs = context.getSharedPreferences("cineark_settings", 0)
        val old = prefs.all
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            prefs.edit().putLong("seek_step_ms", 60_000L).putInt("seek_delay_sec", 5).apply()
            graph.settingsStore.reload()
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val mobileProfile = resolveArkUiProfile(false, windowWidthDp = 411, windowHeightDp = 914)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides mobileProfile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = active.value,
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(epA, epB),
                        onBack = {},
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 90_000L } }

            // Double-tap right & left stay fixed at 10s even when seekStepMs is 60s
            compose.runOnUiThread { ctrl.player!!.seekTo(30_000L) }
            compose.onRoot().performTouchInput {
                doubleClick(Offset(width * 0.85f, height * 0.5f))
            }
            compose.waitForIdle()
            assertEquals("mobile double-tap forward stays 10s", 40_000L, compose.runOnUiThread { ctrl.player!!.currentPosition })
            compose.onRoot().performTouchInput {
                doubleClick(Offset(width * 0.15f, height * 0.5f))
            }
            compose.waitForIdle()
            assertEquals("mobile double-tap rewind stays 10s", 30_000L, compose.runOnUiThread { ctrl.player!!.currentPosition })

            // Touch horizontal scrub across preloaded switch does not commit A's drag onto B
            compose.runOnIdle {
                assertTrue(ctrl.preloadNextEpisode("b", PlaySource("b", "https://example.test/b.wav", "wav", true)))
            }
            compose.onRoot().performTouchInput {
                down(Offset(width * 0.3f, height * 0.5f))
                moveBy(Offset(width * 0.35f, 0f))
            }
            compose.waitForIdle()
            compose.runOnIdle {
                check(ctrl.transitionToPreloadedNextEpisode(epB.id, "srv", 100_000L, 1_000L))
                ctrl.player!!.pause()
                active.value = PlayerSession(item = epB)
            }
            compose.waitForIdle()
            compose.onRoot().performTouchInput { up() }
            compose.waitForIdle()
            val after = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("B must stay near 1000ms after releasing A's drag, got ${after}ms", after in 800L..1_200L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            prefs.edit().apply {
                (old["seek_step_ms"] as? Long)?.let { putLong("seek_step_ms", it) } ?: remove("seek_step_ms")
                (old["seek_delay_sec"] as? Int)?.let { putInt("seek_delay_sec", it) } ?: remove("seek_delay_sec")
            }.apply()
            graph.settingsStore.reload()
        }
    }

    @Test
    fun mobileOsdScrubBarDragAcrossPreloadedSwitchDoesNotJumpNextEpisode() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val prefs = context.getSharedPreferences("cineark_settings", 0)
        val old = prefs.all
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            prefs.edit().putLong("seek_step_ms", 30_000L).putInt("seek_delay_sec", 5).apply()
            graph.settingsStore.reload()
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val mobileProfile = resolveArkUiProfile(false, windowWidthDp = 411, windowHeightDp = 914)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides mobileProfile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = active.value,
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(epA, epB),
                        onBack = {},
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 90_000L } }
            compose.runOnIdle {
                assertTrue(ctrl.preloadNextEpisode("b", PlaySource("b", "https://example.test/b.wav", "wav", true)))
            }
            // Tap center to reveal mobile OSD and wait for the bottom scrub bar
            compose.onRoot().performTouchInput { click(Offset(width * 0.5f, height * 0.5f)) }
            compose.waitUntil(3_000) {
                compose.onAllNodesWithTag("mobile_osd_scrub_bar", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            // Start dragging episode A's OSD scrub bar without lifting
            compose.onNodeWithTag("mobile_osd_scrub_bar", useUnmergedTree = true).performTouchInput {
                down(Offset(width * 0.25f, height * 0.5f))
                moveBy(Offset(width * 0.45f, 0f))
            }
            compose.waitForIdle()
            // Switch preloaded episode B while finger is still down
            compose.runOnIdle {
                check(ctrl.transitionToPreloadedNextEpisode(epB.id, "srv", 100_000L, 1_000L))
                ctrl.player!!.pause()
                active.value = PlayerSession(item = epB)
            }
            compose.waitForIdle()
            compose.onNodeWithTag("mobile_osd_scrub_bar", useUnmergedTree = true).performTouchInput { up() }
            compose.waitForIdle()
            val after = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("B must stay near 1000ms after releasing A's OSD scrub drag, got ${after}ms", after in 800L..1_200L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            prefs.edit().apply {
                (old["seek_step_ms"] as? Long)?.let { putLong("seek_step_ms", it) } ?: remove("seek_step_ms")
                (old["seek_delay_sec"] as? Int)?.let { putInt("seek_delay_sec", it) } ?: remove("seek_delay_sec")
            }.apply()
            graph.settingsStore.reload()
        }
    }
}
