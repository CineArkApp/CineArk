package app.cineark.tv.feature.player

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.BuildConfig
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.app.NavState
import app.cineark.tv.app.Route
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.danmaku.DanmakuCandidateEpisode
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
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
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.details.PersonDetailsScreen
import app.cineark.tv.feature.state.PersonDetailsState
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.settings.SettingsScreenV2
import app.cineark.tv.feature.server.formatAudioTrackCapsuleLabel

/** 使用真实窗口尺寸。手机在竖屏启动，电视使用遥控器焦点模式。 */
@OptIn(ExperimentalTestApi::class)
class InteractionRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val tv = BuildConfig.IS_TV_FLAVOR
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val host = object : ArkBackHandlerHost {
        @Composable override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private fun screen(content: @Composable () -> Unit) {
        compose.setContent {
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(tv, windowWidthDp = config.screenWidthDp, windowHeightDp = config.screenHeightDp)
            CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
                CineArkTheme(profile = profile) {
                    check(LocalArkUiProfile.current.isTv == tv)
                    content()
                }
            }
        }
    }

    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun key(k: Key) = compose.onRoot().performKeyInput { pressKey(k) }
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
        if (tv && exists(matcher and isFocusable())) {
            node.performSemanticsAction(SemanticsActions.RequestFocus)
            node.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        } else if (tv) {
            node.performClick()
        } else {
            node.performTouchInput { click() }
        }
    }

    @Test
    fun settingsSubpagesRestoreParentAndLicensesScroll() {
        screen { SettingsScreenV2(onBack = { fail("子页返回不应退出设置") }) }
        if (!tv) activate(hasText("界面与视觉") and hasClickAction())
        val rating = hasText("评分来源") and hasClickAction()
        activate(rating)
        waitFor(hasText("豆瓣") and hasClickAction())
        back()
        waitFor(rating)
        if (tv) compose.onNode(rating).assertIsFocused() else back()
        activate(hasText("数据与关于") and hasClickAction())
        val licenses = hasText("开源许可与声明") and hasClickAction()
        activate(licenses)
        waitFor(hasText("开源协议与版本信息"))
        val text = compose.onAllNodes(hasText("GNU General Public License", substring = true), useUnmergedTree = true).onLast()
        val before = text.getUnclippedBoundsInRoot().top
        if (tv) key(Key.DirectionDown) else text.performTouchInput { swipeUp() }
        compose.waitUntil(4000) { text.getUnclippedBoundsInRoot().top < before }
        back()
        waitFor(licenses)
        if (tv) compose.onNode(licenses).assertIsFocused()
    }

    private val movie = LibraryItem(id = "film", name = "回归电影", type = ItemType.MOVIE)
    private val ep = LibraryItem(
        id = "ep1", name = "首集", type = ItemType.EPISODE, seriesId = "show", seasonId = "s",
        seriesName = "回归剧集", parentIndexNumber = 1, indexNumber = 1, runTicks = 700_000_000L,
    )

    @Test
    fun detailsOpensOnePanelAtATimeAndBackDismissesIt() {
        val audio = listOf(MediaAudioTrack(1, 0, title = "国语", isDefault = true), MediaAudioTrack(2, 1, title = "粤语"))
        val versions = listOf(MediaVersion("v1", "蓝光甲", audioTracks = audio), MediaVersion("v2", "蓝光乙", audioTracks = audio))
        var searches = 0
        screen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(currentItem = movie.copy(mediaVersions = versions)),
                onPlay = { _, _ -> fail("面板不应触发播放") },
                onBack = { fail("仍有面板时不应退出") },
                onSearchCrossServerVersions = { searches++ },
            )
        }
        val panels = listOf(
            (hasText("蓝光甲") or hasText("蓝光乙")) to "选择视频版本",
            hasText(formatAudioTrackCapsuleLabel(audio.first())) to "选择音轨",
            hasContentDescription("搜索其它版本") to "搜索其它版本",
        )
        for ((control, title) in panels) {
            activate(control and hasClickAction())
            waitFor(hasText(title))
            back()
            compose.waitUntil(4000) { !exists(hasText(title)) }
        }
        assertEquals(1, searches)
    }

    @Test
    fun danmakuToggleDelayAndEmptyEpisodeRespectCurrentSelection() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val json = if (chain.request().url.queryParameter("episodenums") == "1") {
                """{"danmakuInfo":[{"text":"first","time":0,"mode":1}]}"""
            } else """{"danmakuInfo":[]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(json.toResponseBody()).build()
        }.build()
        val graph = (context.applicationContext as CineArkApplication).graph
        val ctrl = compose.runOnIdle { PlayerController(context, DanmakuRepository(client), graph.introRepository) }
        val one = DanmakuCandidateEpisode("1", "第一集", 1)
        val two = DanmakuCandidateEpisode("2", "第二集", 2)
        val anime = DanmakuCandidateAnime("a", "测试", "自定义", "https://test.invalid", false, episodes = listOf(one, two))
        var loads = 0
        try {
            compose.runOnIdle {
                ctrl.configureInitialDanmaku(false) {
                    loads++
                    ctrl.selectDanmakuCandidateEpisode(anime, one, 60_000L)
                }
                assertEquals(0, loads)
                ctrl.setDanmakuEnabled(true)
                ctrl.setDanmakuEnabled(false)
            }
            compose.waitUntil(5000) { !ctrl.danmakuState.loading }
            compose.runOnIdle {
                assertEquals(1, ctrl.danmakuState.count)
                assertTrue(ctrl.drawOps.isEmpty())
                ctrl.setDanmakuEnabled(true)
                assertEquals(1, loads)
                assertEquals("first", ctrl.drawOps.single().text)
                ctrl.setDanmakuOffsetMs(2_000L)
                ctrl.onFrame(1_999L, 0L, 1280, 720)
                assertTrue(ctrl.drawOps.isEmpty())
                ctrl.onFrame(2_000L, 1L, 1280, 720)
                assertEquals("first", ctrl.drawOps.single().text)
                ctrl.selectDanmakuCandidateEpisode(anime, two, 60_000L)
                assertTrue(ctrl.drawOps.isEmpty())
            }
            compose.waitUntil(5000) { !ctrl.danmakuState.loading }
            compose.runOnIdle {
                assertEquals(0, ctrl.danmakuState.count)
                ctrl.onFrame(2_100L, 100L, 1280, 720)
                assertTrue(ctrl.drawOps.isEmpty())
            }
        } finally {
            compose.runOnIdle { ctrl.release() }
        }
    }

    @Test
    fun playerControlsSeekPanelsAndExit() {
        val wav = buildSilentWav(90)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("Content-Type", "audio/wav")
                .header("Content-Length", wav.size.toString()).body(wav.toResponseBody()).build()
        }.build()
        val graph = (context.applicationContext as CineArkApplication).graph
        val controller = compose.runOnIdle {
            PlayerController(context, graph.danmakuRepository, graph.introRepository, baseHttpClient = client).apply {
                prepare(PlaySource(ep.id, "https://example.test/controls.wav", "wav", true))
            }
        }
        var exits = 0
        try {
            val next = ep.copy(id = "ep2", indexNumber = 2, name = "第二集")
            compose.setContent {
                val config = LocalConfiguration.current
                val profile = resolveArkUiProfile(tv, windowWidthDp = config.screenWidthDp, windowHeightDp = config.screenHeightDp)
                CompositionLocalProvider(LocalArkUiProfile provides profile, LocalArkBackHandlerHost provides host) {
                    PlayerScreen(
                        session = PlayerSession(item = ep), controller = controller,
                        episodes = listOf(ep, next), onBack = { exits++ },
                    )
                }
            }
            compose.waitUntil(10_000) { controller.player != null && !controller.isBuffering }
            if (tv) {
                waitFor(isFocused())
                key(Key.DirectionCenter)
            } else compose.onRoot().performTouchInput { doubleClick() }
            compose.waitUntil(5000) { !controller.playWhenReady }
            val before = compose.runOnIdle { controller.player!!.currentPosition }
            if (tv) {
                key(Key.DirectionRight)
                compose.mainClock.advanceTimeBy(1500)
            } else compose.onRoot().performTouchInput { swipeRight() }
            compose.waitUntil(5000) { compose.runOnIdle { controller.player!!.currentPosition > before + 1000 } }
            if (tv) {
                key(Key.DirectionCenter)
                key(Key.Menu)
                waitFor(hasText("设置"))
                back()
                key(Key.DirectionDown)
                waitFor(hasText("选集"))
                key(Key.DirectionDown)
                waitFor(hasText("↑ 返回控制栏", substring = true) or hasText("当前播放"))
                back()
                waitFor(hasText("选集"))
            } else {
                compose.onRoot().performTouchInput { doubleClick() }
                compose.waitUntil(5000) { controller.playWhenReady }
                compose.onRoot().performTouchInput { click() }
                activate(hasContentDescription("锁定屏幕"))
                waitFor(hasContentDescription("点击解锁屏幕"))
                back()
                assertEquals(0, exits)
                activate(hasContentDescription("点击解锁屏幕"))
                compose.onRoot().performTouchInput { click() }
                waitFor(hasContentDescription("锁定屏幕"))
            }
            compose.mainClock.advanceTimeBy(5500)
            compose.waitUntil(5000) { !exists(if (tv) hasText("选集") else hasContentDescription("锁定屏幕")) }
            back()
            assertEquals(0, exits)
            back()
            assertEquals(1, exits)
        } finally {
            instrumentation.runOnMainSync { controller.release() }
        }
    }

    @Test
    fun dashboardDetailAndNestedRoutesReturnToResumeThenHero() {
        val actor = CastMember("测试演员", serverPersonId = "actor")
        val resume = movie.copy(id = "resume", name = "续播影片", castMembers = listOf(actor))
        var nav by mutableStateOf(NavState())
        var target: DashboardReturnFocus? = null
        val list = LazyListState()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }
        screen {
            BackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = listOf(movie), heroItems = listOf(movie), resumeItems = listOf(resume),
                    selectedTab = DashboardTab.HOME, onTabSelected = {},
                    listState = list, onSaveReturnFocus = { target = it }, returnFocus = target,
                    onReturnFocusConsumed = { target = null },
                    onItemClick = {
                        assertEquals(resume.id, it.id)
                        nav = nav.push(Route.Details, true)
                    },
                )
                Route.Details -> {
                    val nested = nav.backStack.lastOrNull() == Route.Details
                    key(nested) {
                        MediaDetailsScreen(
                            detailsState = if (nested) DetailsUiState(currentItem = movie)
                                else DetailsUiState(currentItem = resume, similarItems = listOf(movie)),
                            onPlay = { _, _ -> }, onBack = pop,
                            onPersonClick = { nav = nav.push(Route.PersonDetails, true) },
                            onSimilarClick = { nav = nav.push(Route.Details, true, allowSameRoute = true) },
                        )
                    }
                }
                Route.PersonDetails -> PersonDetailsScreen(
                    personState = PersonDetailsState(member = actor, biography = "演员简介"),
                    onItemClick = {}, onChartWorkClick = {}, onBack = pop,
                )
                else -> error("意外路由")
            }
        }
        val resumeCard = SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        if (tv) {
            waitFor(isFocused())
            key(Key.DirectionUp)
            compose.mainClock.advanceTimeBy(300)
            key(Key.DirectionDown)
            compose.mainClock.advanceTimeBy(300)
            key(Key.DirectionDown)
            waitFor(resumeCard and isFocused())
            key(Key.Enter)
        } else {
            compose.onRoot().performTouchInput { swipeUp() }
            activate(resumeCard)
        }
        waitFor(hasText("更多类似的"))
        assertEquals("resume", target?.sectionKey)
        activate(hasText(actor.name))
        compose.runOnIdle { assertEquals(Route.PersonDetails, nav.current) }
        back()
        waitFor(hasText("更多类似的"))
        // 无图卡片的首字位于可交互的海报框，标题本身是框外的说明文字。
        activate(hasText(movie.name.take(1)) and hasClickAction())
        waitFor(hasText(movie.name))
        compose.runOnIdle { assertEquals(Route.Details, nav.backStack.last()) }
        back()
        waitFor(hasText("更多类似的"))
        back()
        waitFor(if (tv) resumeCard and isFocused() else resumeCard)
        compose.waitUntil(5000) { list.firstVisibleItemIndex != 0 || list.firstVisibleItemScrollOffset > 0 }
        back()
        compose.waitUntil(5000) { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 }
        assertEquals(Route.Dashboard, nav.active(true))
    }

    private fun longPress(matcher: SemanticsMatcher) {
        val target = matcher and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        waitFor(target)
        val node = compose.onAllNodes(target).onFirst()
        node.performScrollTo()
        if (tv) {
            node.performSemanticsAction(SemanticsActions.RequestFocus)
            node.assertIsFocused()
            compose.runOnIdle {
                val t = android.os.SystemClock.uptimeMillis()
                val code = android.view.KeyEvent.KEYCODE_DPAD_CENTER
                val down = android.view.KeyEvent.ACTION_DOWN
                val window = compose.activity.window
                window.superDispatchKeyEvent(android.view.KeyEvent(t, t, down, code, 0))
                window.superDispatchKeyEvent(android.view.KeyEvent(t, t + 600, down, code, 1, 0, -1, 0, android.view.KeyEvent.FLAG_LONG_PRESS))
                window.superDispatchKeyEvent(android.view.KeyEvent(t, t + 700, android.view.KeyEvent.ACTION_UP, code, 0))
            }
        } else node.performTouchInput { longClick() }
    }

    @Test
    fun episodeLongPressAndNestedOverviewReturnInOrder() {
        screen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    currentItem = LibraryItem(id = "show", name = "回归剧集", type = ItemType.SERIES),
                    selectedSeasonId = "s", episodes = listOf(ep.copy(overview = "第一集的完整简介")),
                    seasons = listOf(LibraryItem(id = "s", name = "第一季", type = ItemType.SEASON)),
                ),
                onPlay = { _, _ -> fail("长按不应起播") }, onBack = { fail("子菜单尚未关闭") },
            )
        }
        longPress(hasAnyAncestor(hasScrollAction()))
        val overview = hasText("查看简介")
        activate(overview and hasClickAction())
        waitFor(hasText("第一集的完整简介", substring = true))
        back()
        waitFor(overview)
        back()
        compose.waitUntil(4000) { !exists(overview) }
    }

    @Test
    fun homeResumeLongPressRemovesOnlySelectedItem() {
        val resume = movie.copy(id = "resume", name = "续播条目", playbackPositionTicks = 100_000_000L, runTicks = 900_000_000L)
        var removed: String? = null
        screen {
            DashboardScreen(
                items = listOf(movie), heroItems = listOf(movie), resumeItems = listOf(resume),
                selectedTab = DashboardTab.HOME, onTabSelected = {}, onItemClick = { fail("长按不应打开详情") },
                onRemoveResume = { removed = it.id },
            )
        }
        if (tv) {
            waitFor(isFocused())
            key(Key.DirectionDown)
        } else compose.onRoot().performTouchInput { swipeUp() }
        longPress(hasAnyAncestor(hasScrollAction()))
        activate(hasText("移出继续观看") and hasClickAction())
        compose.runOnIdle { assertEquals(resume.id, removed) }
    }

    @Test
    fun mobilePlayerCapsuleDeckAndSheetScaleCleanly() {
        if (tv) return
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
