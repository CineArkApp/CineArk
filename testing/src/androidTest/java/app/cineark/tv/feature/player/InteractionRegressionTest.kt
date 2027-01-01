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
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.app.NavState
import app.cineark.tv.app.Route
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.danmaku.DanmakuCandidateEpisode
import app.cineark.tv.feature.danmaku.DanmakuRepository
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.SettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveSettingsBackAction
import app.cineark.tv.core.ui.adaptive.resolveSettingsLayoutMode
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
    private val tv = clientPlatform.isTv
    private var singlePaneSettings = false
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
            singlePaneSettings = resolveSettingsBackAction(
                mode = resolveSettingsLayoutMode(profile),
                hasSubPage = false,
                compactDetailOpen = true,
                middlePaneFocused = false,
            ) == SettingsBackAction.BACK_TO_CATEGORY_LIST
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
        if (singlePaneSettings) activate(hasText("界面与视觉") and hasClickAction())
        val rating = hasText("评分来源") and hasClickAction()
        activate(rating)
        waitFor(hasText("豆瓣") and hasClickAction())
        back()
        waitFor(rating)
        if (tv) compose.onNode(rating).assertIsFocused() else if (singlePaneSettings) back()
        activate(hasText("数据与关于") and hasClickAction())
        waitFor(hasText(if (tv) "扫码导出备份" else "导出备份"))
        assertFalse(exists(hasText(if (tv) "选择 JSON / GZ 备份文件" else "扫码恢复备份")))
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
                detailsState = DetailsUiState(
                    currentItem = movie.copy(
                        // 手机只有摘要实际截断时才提供展开入口。
                        overview = "回归影片完整剧情简介".repeat(if (tv) 1 else 50),
                        mediaVersions = versions,
                    ),
                ),
                onPlay = { _, _ -> fail("面板不应触发播放") },
                onBack = { fail("仍有面板时不应退出") },
                onSearchCrossServerVersions = { searches++ },
            )
        }
        val panels = buildList {
            if (tv) {
                add((hasText("蓝光甲") or hasText("蓝光乙")) to hasText("选择片源"))
            } else {
                add(hasContentDescription("选择片源") to (hasText("蓝光乙") and hasClickAction()))
            }
            if (tv) {
                add(hasText(formatAudioTrackCapsuleLabel(audio.first())) to hasText("选择音轨"))
            } else {
                add(hasContentDescription("选择音轨") to (hasText("粤语") and hasClickAction()))
            }
            add(hasContentDescription(if (tv) "搜索其它片源" else "其它片源") to hasText("搜索其它片源"))
        }
        for ((control, titleMatcher) in panels) {
            activate(control and hasClickAction())
            waitFor(titleMatcher)
            back()
            compose.waitUntil(4000) { !exists(titleMatcher) }
        }
        // 全文简介浮层开启时正文节点增加，返回关闭后恢复原数量（底层 Hero 仍保留摘要节点）。
        val overviewText = hasText("回归影片完整剧情简介", substring = true)
        val baselineOverviewNodes = compose.onAllNodes(overviewText).fetchSemanticsNodes().size
        activate(hasText("展开全文 ›", substring = true) and hasClickAction())
        compose.waitUntil(4000) { compose.onAllNodes(overviewText).fetchSemanticsNodes().size > baselineOverviewNodes }
        back()
        compose.waitUntil(4000) { compose.onAllNodes(overviewText).fetchSemanticsNodes().size == baselineOverviewNodes }
        assertEquals(1, searches)
    }

    @Test
    fun mobileShortOverviewHidesExpandButton() {
        if (tv) return
        screen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    currentItem = movie.copy(overview = "简短单行简介"),
                ),
                onPlay = { _, _ -> },
                onBack = {},
            )
        }
        waitFor(hasText("简短单行简介"))
        assertFalse("未发生视觉截断的短简介不应展示「展开全文 ›」", exists(hasText("展开全文 ›", substring = true)))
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
        val episode = if (tv) hasAnyAncestor(hasScrollAction()) else hasText("E1")
        longPress(episode)
        val overview = hasText("查看简介")
        activate(overview and hasClickAction())
        val title = hasText("第 1 集 · 首集")
        if (!tv) waitFor(title)
        waitFor(hasText("第一集的完整简介", substring = true))
        back()
        if (tv) {
            waitFor(overview)
        } else {
            // 手机的长按菜单在选中操作时收起，阅读器返回后应直接回到分集列表。
            compose.waitUntil(4000) { !exists(title) && !exists(overview) }
            compose.onNode(episode and hasClickAction()).assertIsDisplayed()
            longPress(episode)
            waitFor(overview)
        }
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
}
