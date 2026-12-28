package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import app.cineark.tv.feature.state.PlayerSession

/** 使用真实窗口尺寸。手机在竖屏启动，电视使用遥控器焦点模式。 */
@OptIn(ExperimentalTestApi::class)
class MobilePlayerInteractionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val host = object : ArkBackHandlerHost {
        @Composable override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(matcher: SemanticsMatcher) {
        try {
            compose.waitUntil(5000) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("找不到 ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500), timeout)
        }
    }
    private fun activate(matcher: SemanticsMatcher) {
        waitFor(matcher)
        val node = compose.onAllNodes(matcher).onFirst()
        if (exists(matcher and hasAnyAncestor(hasScrollAction()))) node.performScrollTo()
        node.performTouchInput { click() }
    }
    private val ep = LibraryItem(
        id = "ep1", name = "首集", type = ItemType.EPISODE, seriesId = "show", seasonId = "s",
        seriesName = "回归剧集", parentIndexNumber = 1, indexNumber = 1, runTicks = 700_000_000L,
    )

    @Test
    fun mobilePlayerCapsuleDeckAndSheetScaleCleanly() {
        val wav = buildSilentWav(120)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()
        val graph = (context.applicationContext as CineArkApplication).graph
        val richEp = ep.copy(
            name = "晚宴",
            seriesName = "药屋少女的呢喃",
            indexNumber = 12,
            resolution = "4K",
            videoRange = "HDR10",
            audioSummary = "EAC3 5.1",
        )
        val controller = compose.runOnIdle {
            PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = client).apply {
                prepare(PlaySource(richEp.id, "https://example.test/capsule.wav", "wav", true))
            }
        }
        var showSheet by mutableStateOf(false)
        var sheetTab by mutableStateOf(OsdPanel.SUBTITLE)
        var sheetSubRoute by mutableStateOf<PlaybackSubPanel?>(null)
        try {
            compose.setContent {
                val config = LocalConfiguration.current
                val profile = resolveArkUiProfile(
                    isTvDevice = false,
                    windowWidthDp = config.screenWidthDp,
                    windowHeightDp = config.screenHeightDp,
                )
                val isLandscape = profile.isLandscape
                CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
                    CineArkTheme(profile = profile) {
                        androidx.compose.foundation.layout.Box(
                            modifier = androidx.compose.ui.Modifier
                                .fillMaxSize()
                                .background(androidx.compose.ui.graphics.Color(0xFF1E293B)),
                        ) {
                            if (!showSheet) {
                                MobilePlayerOsdOverlay(
                                    session = PlayerSession(item = richEp),
                                    title = formatPlayerDisplayTitle(richEp),
                                    controller = controller,
                                    isLandscape = isLandscape,
                                    showInfoHud = false,
                                    markIntroOnBar = true,
                                    hasEpisodes = true,
                                    hasNextEpisode = true,
                                    activeIntroPrompt = null,
                                    onUserInteraction = {},
                                    onScrubStateChange = {},
                                    onExitPlayer = {},
                                    onTogglePlayPause = {},
                                    onQuickSeekDelta = {},
                                    onNextEpisode = {},
                                    onOpenEpisodes = {},
                                    onSkipIntro = {},
                                    onOpenPanelTab = { _, _ -> },
                                    onToggleInfoHud = {},
                                    onLockScreen = {},
                                    onToggleOrientation = {},
                                )
                            } else {
                                MobilePlayerSheetPanel(
                                    activeTab = sheetTab,
                                    onTabChange = { sheetTab = it },
                                    subRoute = sheetSubRoute,
                                    onSubRouteChange = { sheetSubRoute = it },
                                    session = PlayerSession(item = richEp),
                                    controller = controller,
                                    settings = graph.settingsStore.state.collectAsState().value,
                                    settingsStore = graph.settingsStore,
                                    isLandscape = isLandscape,
                                    aspectMode = PlayerAspectMode.FIT,
                                    onAspectModeChange = {},
                                    onSpeedChanged = {},
                                    showInfoHud = false,
                                    onToggleInfoHud = {},
                                    onOpenItemDetails = {},
                                    onSwitchVersion = {},
                                    livePosMs = 15_000L,
                                    liveDurMs = 120_000L,
                                    onMarkIntroStart = { _, _ -> },
                                    onMarkIntroEnd = { _, _ -> },
                                    onMarkOutroStart = { _, _ -> },
                                    onClearIntroMark = {},
                                    onClosePanel = {},
                                    modifier = androidx.compose.ui.Modifier.align(
                                        if (isLandscape) androidx.compose.ui.Alignment.CenterEnd
                                        else androidx.compose.ui.Alignment.BottomCenter,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            compose.waitUntil(10_000) { controller.player != null && !controller.isBuffering }
            compose.waitForIdle()
            fun assertMinHeightDp(matcher: SemanticsMatcher, minDp: Float) {
                val b = compose.onNode(matcher).assertIsDisplayed().getUnclippedBoundsInRoot()
                val h = b.bottom.value - b.top.value
                assertTrue("${matcher.description} 高度过小: ${h}dp < ${minDp}dp", h >= minDp)
            }
            waitFor(hasContentDescription("切换横屏") or hasContentDescription("切换竖屏"))
            assertMinHeightDp(hasContentDescription("退出播放"), 38f)
            assertMinHeightDp(hasContentDescription("锁定屏幕"), 38f)
            assertMinHeightDp(hasContentDescription("更多选项与详情"), 38f)
            assertMinHeightDp(hasContentDescription("暂停") or hasContentDescription("播放"), 44f)
            assertMinHeightDp(hasContentDescription("快退 10 秒"), 40f)
            assertMinHeightDp(hasContentDescription("切换横屏") or hasContentDescription("切换竖屏"), 38f)
            // 单音轨且无字幕的测试片源自动隐藏字幕/音轨，且移除底部重复「更多」，仅保留选集/倍速/弹幕（方案 A）
            for (chip in listOf("选集", "1x", "弹幕")) {
                val node = compose.onNode(hasText(chip) and hasClickAction())
                if (exists(hasText(chip) and hasAnyAncestor(hasScrollAction()))) node.performScrollTo()
                val b = node.assertIsDisplayed().getUnclippedBoundsInRoot()
                val h = b.bottom.value - b.top.value
                assertTrue("$chip 胶囊触控高度过小: ${h}dp", h >= 36f)
            }
            for (hiddenChip in listOf("字幕", "音轨", "更多")) {
                assertTrue(
                    "无对应能力或重复入口时底栏应隐藏「$hiddenChip」",
                    !exists(hasText(hiddenChip) and hasClickAction()),
                )
            }

            compose.runOnIdle { showSheet = true }
            waitFor(hasText("关闭字幕"))
            assertMinHeightDp(hasText("字幕") and hasClickAction(), 38f)
            assertMinHeightDp(hasText("关闭字幕") and hasClickAction(), 48f)

            activate(hasText("弹幕") and hasClickAction())
            waitFor(hasText("搜片 / 选集"))
            waitFor(hasText("时间偏移"))
        } finally {
            instrumentation.runOnMainSync { controller.release() }
        }
    }
}
