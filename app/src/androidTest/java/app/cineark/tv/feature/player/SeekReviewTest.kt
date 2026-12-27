package app.cineark.tv.feature.player

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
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

class SeekReviewTest {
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
    fun selectedThirtySecondsIsActuallyThirty() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val data = buildSilentWav(100)
        val http = wavClient(data)
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(30_000L)
            graph.settingsStore.setSeekDelaySec(0)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 90000L } }
            val delta = compose.runOnUiThread {
                val exo = ctrl.player!!
                val before = exo.currentPosition
                val prefs = graph.settingsStore.state.value
                assertEquals(30000L, prefs.seekStepMs)
                PlayerOverlayUiState(false).triggerSeekStep(1, ctrl, prefs)
                exo.currentPosition - before
            }
            assertEquals("remote seek step in ms", 30000L, delta)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun pendingSeekCannotJumpNextEpisode() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val data = buildSilentWav(100)
        val http = wavClient(data)
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(10_000L)
            graph.settingsStore.setSeekDelaySec(5)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = active.value,
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(epA, epB),
                        onBack = {},
                        onSelectEpisode = { next ->
                            check(ctrl.transitionToPreloadedNextEpisode(next.id, "srv", 100000L, 1000L))
                            ctrl.player!!.pause()
                            active.value = PlayerSession(item = next)
                        },
                    )
                }
            }
            compose.waitUntil(12000) { compose.runOnUiThread { ctrl.player!!.duration > 90000L } }
            compose.runOnIdle {
                assertTrue("preload B", ctrl.preloadNextEpisode("b", PlaySource("b", "https://example.test/b.wav", "wav", true)))
            }
            compose.onAllNodes(isFocusable()).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.MediaFastForward) }
            compose.waitUntil(3000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.MediaNext) }
            compose.runOnIdle {
                assertEquals("b", active.value.item.id)
                assertTrue("B starts near 1 second", ctrl.player!!.currentPosition in 800L..1200L)
            }
            compose.mainClock.advanceTimeBy(5500)
            compose.waitForIdle()
            val after = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("B paused at 1000ms, got ${after}ms after A timer", after in 800L..1200L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun episodeBNormalSeekConfirmAndCancelWorkAfterSwitch() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(15_000L)
            graph.settingsStore.setSeekDelaySec(5)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = active.value,
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(epA, epB),
                        onBack = {},
                        onSelectEpisode = { next ->
                            check(ctrl.transitionToPreloadedNextEpisode(next.id, "srv", 100000L, 20000L))
                            ctrl.player!!.pause()
                            active.value = PlayerSession(item = next)
                        },
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 90_000L } }
            compose.runOnIdle {
                assertTrue(ctrl.preloadNextEpisode("b", PlaySource("b", "https://example.test/b.wav", "wav", true)))
            }
            // Enable page-level HUD on A, start seek preview, then switch to B
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput {
                    pressKey(Key.Info)
                    pressKey(Key.MediaFastForward)
                }
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.MediaNext) }
            compose.waitUntil(3_000) {
                compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isEmpty()
            }
            compose.runOnIdle {
                assertEquals("b", active.value.item.id)
                assertTrue(ctrl.player!!.currentPosition in 19_500L..20_500L)
            }
            // Page-level HUD persists across switch
            assertTrue(compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().isNotEmpty())

            // 1) Normal delayed seek on B (+15s -> ~35s)
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.DirectionRight) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.mainClock.advanceTimeBy(5_500)
            compose.waitForIdle()
            val afterDelayed = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("B delayed seek expected ~35000ms, got ${afterDelayed}ms", afterDelayed in 34_500L..35_500L)

            // 2) Confirm key immediate seek on B (+15s -> ~50s)
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.DirectionRight) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isEmpty() }
            val afterConfirm = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("B confirm seek expected ~50000ms, got ${afterConfirm}ms", afterConfirm in 49_500L..50_500L)

            // 3) Cancel preview on B with Back (first back closes info HUD, second cancels seek preview)
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.DirectionLeft) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("播放信息").fetchSemanticsNodes().isEmpty() }
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isEmpty() }
            compose.mainClock.advanceTimeBy(5_500)
            compose.waitForIdle()
            val afterCancel = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("B cancelled seek should remain ~50000ms, got ${afterCancel}ms", afterCancel in 49_500L..50_500L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun autoPlayNextDuringDelayedSeekDoesNotJumpNextEpisode() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(30_000L)
            graph.settingsStore.setSeekDelaySec(5)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.setOnPlaybackEnded {
                if (ctrl.transitionToPreloadedNextEpisode(epB.id, "srv", 100_000L, 1_000L)) {
                    ctrl.player?.pause()
                    active.value = PlayerSession(item = epB)
                }
            }
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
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
            // Start delayed rewind preview on A (from 20s -> 0s) or forward from 60s -> 90s before ending
            compose.runOnUiThread { ctrl.player!!.seekTo(60_000L) }
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.MediaFastForward) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
            // Jump close to end and let ExoPlayer naturally finish A to trigger auto-next transition
            compose.runOnUiThread {
                ctrl.player!!.seekTo(99_300L)
                ctrl.player!!.play()
            }
            compose.waitUntil(6_000) { compose.runOnUiThread { active.value.item.id == "b" } }
            compose.mainClock.advanceTimeBy(5_500)
            compose.waitForIdle()
            val after = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("B auto-played at 1000ms must not receive A seek, got ${after}ms", after in 800L..1_500L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun sameEpisodeRebuildCancelsPendingSeek() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(30_000L)
            graph.settingsStore.setSeekDelaySec(5)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = active.value,
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(epA),
                        onBack = {},
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 90_000L } }
            val oldToken = compose.runOnUiThread { ctrl.playbackMediaToken }
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.MediaFastForward) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }

            instrumentation.runOnMainSync {
                ctrl.retryLast()
                ctrl.player!!.pause()
            }
            compose.waitUntil(12_000) {
                compose.runOnUiThread {
                    val p = ctrl.player
                    p != null && p.duration > 90_000L && ctrl.playbackMediaToken > oldToken
                }
            }
            compose.runOnUiThread {
                ctrl.player!!.seekTo(1_000L)
                ctrl.player!!.pause()
            }
            compose.mainClock.advanceTimeBy(5_500)
            compose.waitForIdle()
            val after = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("Rebuilt episode paused at 1000ms must not jump, got ${after}ms", after in 800L..1_200L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun rapidSwitchesAndAtoBtoAPreserveNewEpisodePreview() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(15_000L)
            graph.settingsStore.setSeekDelaySec(5)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = active.value,
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(epA, epB),
                        onBack = {},
                        onSelectEpisode = { next ->
                            val targetPos = if (next.id == "b") 10_000L else 2_000L
                            check(ctrl.transitionToPreloadedNextEpisode(next.id, "srv", 100_000L, targetPos))
                            ctrl.player!!.pause()
                            active.value = PlayerSession(item = next)
                        },
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 90_000L } }
            val tokenA1 = compose.runOnUiThread { ctrl.playbackMediaToken }
            compose.runOnIdle {
                assertTrue(ctrl.preloadNextEpisode("b", PlaySource("b", "https://example.test/b.wav", "wav", true)))
            }
            // Start seek on A1, switch A1 -> B, preload A2, switch B -> A2
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.MediaFastForward) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.MediaNext) }
            compose.runOnIdle {
                assertEquals("b", active.value.item.id)
                assertTrue(ctrl.preloadNextEpisode("a", PlaySource("a", "https://example.test/a.wav", "wav", true)))
            }
            // Immediately trigger a preview on B before switching back to A2
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.MediaFastForward) }
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.MediaPrevious) }
            val tokenA2 = compose.runOnUiThread { ctrl.playbackMediaToken }
            assertTrue("A2 token must exceed A1 token", tokenA2 > tokenA1)
            compose.runOnIdle {
                assertEquals("a", active.value.item.id)
                assertTrue(ctrl.player!!.currentPosition in 1_800L..2_200L)
            }
            // Start a fresh seek preview on A2 (+15s -> 17s) and ensure old A1/B timers never overwrite or clear it
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.DirectionRight) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
            compose.mainClock.advanceTimeBy(3_000)
            compose.waitForIdle()
            assertTrue("A2 preview must still be active at 3s", compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty())
            val midPos = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("A2 must not jump early, got ${midPos}ms", midPos in 1_800L..2_200L)
            compose.mainClock.advanceTimeBy(2_500)
            compose.waitForIdle()
            val finalPos = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("A2 own preview should commit to ~17000ms, got ${finalPos}ms", finalPos in 16_500L..17_500L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun sameItemVersionSwitchCancelsPendingSeek() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val active = mutableStateOf(PlayerSession(item = epA, activeVersionId = "v1"))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(30_000L)
            graph.settingsStore.setSeekDelaySec(5)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("a", "https://example.test/a_v1.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = active.value,
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(epA),
                        onBack = {},
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 90_000L } }
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.MediaFastForward) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }

            // Switch version of the same itemId while keeping the same player instance paused at 2s
            compose.runOnIdle {
                ctrl.player!!.seekTo(2_000L)
                active.value = PlayerSession(item = epA, activeVersionId = "v2")
            }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isEmpty() }
            compose.mainClock.advanceTimeBy(5_500)
            compose.waitForIdle()
            val after = compose.runOnUiThread { ctrl.player!!.currentPosition }
            assertTrue("Version switch must cancel pending seek, expected ~2000ms got ${after}ms", after in 1_800L..2_200L)
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun allFourSeekStepsForwardAndRewindImmediateAndDelayed() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(200))
        val ep = LibraryItem(id = "s", name = "Step", type = ItemType.MOVIE)
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("s", "https://example.test/s.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = PlayerSession(item = ep),
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(ep),
                        onBack = {},
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 190_000L } }
            val focusNode = compose.onAllNodes(isFocusable()).onFirst()
            focusNode.performSemanticsAction(SemanticsActions.RequestFocus)

            val steps = listOf(10_000L, 15_000L, 30_000L, 60_000L)
            for (stepMs in steps) {
                // Immediate forward & rewind
                compose.runOnUiThread {
                    graph.settingsStore.setSeekStepMs(stepMs)
                    graph.settingsStore.setSeekDelaySec(0)
                    ctrl.player!!.seekTo(80_000L)
                }
                compose.waitForIdle()
                focusNode.performKeyInput { pressKey(Key.MediaFastForward) }
                compose.waitForIdle()
                val fwdImm = compose.runOnUiThread { ctrl.player!!.currentPosition }
                assertEquals("immediate forward step=$stepMs", 80_000L + stepMs, fwdImm)

                focusNode.performKeyInput { pressKey(Key.MediaRewind) }
                compose.waitForIdle()
                val rewImm = compose.runOnUiThread { ctrl.player!!.currentPosition }
                assertEquals("immediate rewind step=$stepMs", 80_000L, rewImm)

                // Delayed (2s) forward & rewind
                compose.runOnUiThread {
                    graph.settingsStore.setSeekDelaySec(2)
                    ctrl.player!!.seekTo(80_000L)
                }
                compose.waitForIdle()
                focusNode.performKeyInput { pressKey(Key.MediaFastForward) }
                compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
                assertEquals("delayed forward holds before timer step=$stepMs", 80_000L, compose.runOnUiThread { ctrl.player!!.currentPosition })
                compose.mainClock.advanceTimeBy(2_500)
                compose.waitForIdle()
                assertEquals("delayed forward step=$stepMs", 80_000L + stepMs, compose.runOnUiThread { ctrl.player!!.currentPosition })

                focusNode.performKeyInput { pressKey(Key.MediaRewind) }
                compose.waitUntil(3_000) { compose.onAllNodesWithText("自动跳", substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.mainClock.advanceTimeBy(2_500)
                compose.waitForIdle()
                assertEquals("delayed rewind step=$stepMs", 80_000L, compose.runOnUiThread { ctrl.player!!.currentPosition })
            }
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun focusedProgressBarAndLongPressAndShortVideoBounds() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val wavLong = buildSilentWav(600)
        val wavShort = buildSilentWav(20)
        val http = wavClientByPath(mapOf("/long.wav" to wavLong, "/short.wav" to wavShort))
        val ep = LibraryItem(id = "p", name = "Progress", type = ItemType.MOVIE)
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(30_000L)
            graph.settingsStore.setSeekDelaySec(0)
            ctrl = PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = http)
            ctrl.prepare(PlaySource("p", "https://example.test/long.wav", "wav", true))
            ctrl.player!!.pause()
        }
        try {
            val profile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
            compose.setContent {
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides backHost) {
                    PlayerScreen(
                        session = PlayerSession(item = ep),
                        controller = ctrl,
                        settingsStore = graph.settingsStore,
                        episodes = listOf(ep),
                        onBack = {},
                    )
                }
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration > 590_000L } }

            // 1) Focused OSD progress bar respects all four configured steps (10/15/30/60s) forward and rewind
            compose.onAllNodes(isFocusable()).onFirst()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitUntil(3_000) { compose.onAllNodesWithText("设置").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(isFocusable()).onFirst().performKeyInput { pressKey(Key.DirectionUp) }
            compose.waitForIdle()
            for (stepMs in listOf(10_000L, 15_000L, 30_000L, 60_000L)) {
                compose.runOnUiThread {
                    graph.settingsStore.setSeekStepMs(stepMs)
                    ctrl.player!!.seekTo(100_000L)
                }
                compose.waitForIdle()
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                compose.waitForIdle()
                assertEquals(
                    "OSD progress bar forward step=$stepMs",
                    100_000L + stepMs,
                    compose.runOnUiThread { ctrl.player!!.currentPosition },
                )
                compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
                compose.waitForIdle()
                assertEquals(
                    "OSD progress bar rewind step=$stepMs",
                    100_000L,
                    compose.runOnUiThread { ctrl.player!!.currentPosition },
                )
            }
            compose.runOnUiThread { graph.settingsStore.setSeekStepMs(30_000L) }
            compose.waitForIdle()

            // 2) Rapid repeated press acceleration (30s -> 60s -> 120s capped)
            val ui = PlayerOverlayUiState(isMobileTouch = false)
            compose.runOnUiThread {
                val prefs = graph.settingsStore.state.value
                ctrl.player!!.seekTo(0L)
                val baseNow = SystemClock.elapsedRealtime()
                val deltas = mutableListOf<Long>()
                repeat(9) { idx ->
                    val before = ctrl.player!!.currentPosition
                    ui.triggerSeekStep(1, ctrl, prefs, nowMs = baseNow + idx * 100L)
                    deltas += (ctrl.player!!.currentPosition - before)
                }
                assertEquals(
                    listOf(30_000L, 30_000L, 30_000L, 60_000L, 60_000L, 60_000L, 60_000L, 120_000L, 120_000L),
                    deltas,
                )
            }

            // 3) Short video (20s) clamps at duration (forward) and 0ms (rewind)
            instrumentation.runOnMainSync {
                graph.settingsStore.setSeekStepMs(60_000L)
                ctrl.prepare(PlaySource("short", "https://example.test/short.wav", "wav", true))
                ctrl.player!!.pause()
            }
            compose.waitUntil(12_000) { compose.runOnUiThread { ctrl.player!!.duration in 18_000L..22_000L } }
            compose.runOnUiThread {
                val dur = ctrl.player!!.duration
                val prefs = graph.settingsStore.state.value
                ctrl.player!!.seekTo(5_000L)
                PlayerOverlayUiState(false).triggerSeekStep(1, ctrl, prefs)
                val clampedPos = ctrl.player!!.currentPosition
                assertTrue("short video forward clamps to duration $dur, got $clampedPos", clampedPos in (dur - 1L)..dur)
                PlayerOverlayUiState(false).triggerSeekStep(-1, ctrl, prefs)
                assertEquals("short video rewind clamps to 0ms", 0L, ctrl.player!!.currentPosition)
            }
        } finally {
            instrumentation.runOnMainSync { ctrl.release() }
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @Test
    fun mobileTouchDoubleTapRemainsTenSecondsAndTouchScrubIsScoped() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(60_000L)
            graph.settingsStore.setSeekDelaySec(5)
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
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }

    @Test
    fun mobileOsdScrubBarDragAcrossPreloadedSwitchDoesNotJumpNextEpisode() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val old = graph.settingsStore.state.value
        val http = wavClient(buildSilentWav(100))
        val epA = LibraryItem(id = "a", name = "A", type = ItemType.EPISODE, seriesId = "series", indexNumber = 1)
        val epB = epA.copy(id = "b", name = "B", indexNumber = 2)
        val active = mutableStateOf(PlayerSession(item = epA))
        lateinit var ctrl: PlayerController
        instrumentation.runOnMainSync {
            graph.settingsStore.setSeekStepMs(30_000L)
            graph.settingsStore.setSeekDelaySec(5)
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
            graph.settingsStore.setSeekStepMs(old.seekStepMs)
            graph.settingsStore.setSeekDelaySec(old.seekDelaySec)
        }
    }
}
