package app.cineark.tv.feature.home

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.account.AccountMenuOverlay
import app.cineark.tv.feature.account.AccountServerRouteOverlay
import app.cineark.tv.feature.account.WatchAccount
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.player.OsdBottomBarV2
import app.cineark.tv.feature.player.OsdPanel
import app.cineark.tv.feature.player.OsdPillTarget
import app.cineark.tv.feature.player.PlaybackSubPanel
import app.cineark.tv.feature.player.PlayerAspectMode
import app.cineark.tv.feature.player.PlayerBentoOsdPanel
import app.cineark.tv.feature.player.PlayerController
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.settings.SettingsScreenV2
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.LibraryUiState
import app.cineark.tv.feature.state.PendingRouteConfirmation
import app.cineark.tv.feature.state.PendingRouteConfirmationKind
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import app.cineark.tv.feature.state.PersonalHistoryShelf
import app.cineark.tv.feature.state.PlayerSession
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test

/**
 * 全端浮窗关闭 / 子层切换「帧级零闪烁回焦」回归测试。
 *
 * 与仅检查最终态的 `waitFor(target and isFocused())` 不同，本套件在关闭/切换触发瞬间暂停
 * `mainClock.autoAdvance`，从 Frame 0（`onEndApplyChanges` 后、`LaunchedEffect` 的
 * `withFrameNanos` 尚未恢复前）起逐帧采集当前焦点语义标签，严格断言禁止项（顶栏、首卡、首行、
 * 顶标签栏等）在任意中间帧均不得短暂抢焦。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class OverlayZeroFlickerFocusRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val backHost = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private val serverA = MediaServer(
        id = "srv-a",
        name = "家庭影院",
        baseUrl = "http://127.0.0.1:8096",
        type = ServerType.EMBY,
        userId = "u-a",
        username = "jacker",
        accessToken = "tok-a",
    )

    private val serverB = MediaServer(
        id = "srv-b",
        name = "备选影院",
        baseUrl = "http://127.0.0.1:8097",
        type = ServerType.JELLYFIN,
        userId = "u-b",
        username = "guest",
        accessToken = "tok-b",
    )

    private fun tvScreen(content: @Composable () -> Unit) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(
                isTvDevice = true,
                windowWidthDp = config.screenWidthDp.coerceAtLeast(960),
                windowHeightDp = config.screenHeightDp.coerceAtLeast(540),
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides backHost) {
                CineArkTheme(profile = profile) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusProperties { enter = { FocusRequester.Default } }
                            .focusGroup(),
                    ) {
                        content()
                    }
                }
            }
        }
    }

    private fun key(k: Key) {
        compose.onRoot().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 6_000L) {
        try {
            compose.waitUntil(timeoutMs) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "等待超时: ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    private fun snapshotFocusedLabels(): List<String> =
        compose.onAllNodes(isFocused(), useUnmergedTree = false)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
            .map { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text)
                    ?.joinToString(" ") { it.text }
                    .orEmpty()
                val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.joinToString(" ")
                    .orEmpty()
                val tag = node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
                listOf(text, desc, tag).filter { it.isNotBlank() }.joinToString(" | ")
            }

    /**
     * 在 `autoAdvance = false` 下执行触发动作，从动作提交后的首个重组帧（`onEndApplyChanges`
     * 后、`LaunchedEffect` 的 `withFrameNanos` 尚未恢复前）起逐帧采集焦点轨迹，随后恢复自动时钟
     * 并记录稳态帧。
     */
    private fun recordFocusTimeline(
        frameCount: Int = 12,
        action: () -> Unit,
    ): List<List<String>> {
        val timeline = mutableListOf<List<String>>()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            action()
            repeat(frameCount) {
                compose.mainClock.advanceTimeByFrame()
                timeline += snapshotFocusedLabels()
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        timeline += snapshotFocusedLabels()
        return timeline
    }

    private fun assertNoForbiddenFocusInTimeline(
        scenario: String,
        timeline: List<List<String>>,
        forbiddenSubstrings: List<String>,
    ) {
        val violations = buildList {
            timeline.forEachIndexed { frameIdx, focusedLabels ->
                focusedLabels.forEach { label ->
                    val hit = forbiddenSubstrings.firstOrNull { bad -> label.contains(bad) }
                    if (hit != null) {
                        add("Frame $frameIdx 误落焦到禁止项「$hit」（节点: $label）")
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            val trace = timeline.mapIndexed { i, labels -> "F$i=$labels" }.joinToString("\n")
            fail("$scenario 发生中间帧焦点闪烁:\n${violations.joinToString("\n")}\n完整帧轨迹:\n$trace")
        }
    }

    @Test
    fun hubServerPopoverDismissNeverFlickersTopBar() {
        var selectedTab by mutableStateOf(DashboardTab.HISTORY)
        var hubFilterId by mutableStateOf<String?>(null)
        val itemA = LibraryItem(id = "h-1", name = "星际漫游", type = ItemType.MOVIE, year = 2024)
        val itemB = LibraryItem(id = "h-2", name = "银翼旅人", type = ItemType.MOVIE, year = 2025)
        val historyShelf = PersonalHistoryShelf(
            servers = listOf(serverA, serverB),
            sections = listOf(
                PersonalHistoryServerSection(
                    server = serverA,
                    cards = listOf(PersonalCard(server = serverA, item = itemA)),
                ),
                PersonalHistoryServerSection(
                    server = serverB,
                    cards = listOf(PersonalCard(server = serverB, item = itemB)),
                ),
            ),
            loading = false,
            isMultiServer = true,
        )

        tvScreen {
            DashboardScreen(
                items = listOf(itemA),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                onItemClick = {},
                personalHistoryShelf = historyShelf,
                hubServers = listOf(serverA, serverB),
                activeServerId = serverA.id,
                hubServerFilterId = hubFilterId,
                onSelectHubServerFilterId = { hubFilterId = it },
            )
        }

        val filterBtn = hasText("全部") and hasClickAction()
        waitFor(filterBtn)
        compose.onAllNodes(filterBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(filterBtn and isFocused())

        // 打开 Hub 服务器筛选浮层
        key(Key.Enter)
        val allServersOption = hasText("共 2 个服务器") and hasClickAction()
        waitFor(allServersOption and isFocused())

        // 1) 按返回关闭筛选浮层：任意帧均不得闪到顶栏
        val backTimeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "Hub 服务器筛选浮层 Back 关闭",
            timeline = backTimeline,
            forbiddenSubstrings = listOf("账号", "首页", "影库", "历史", "收藏", "搜索", "设置", "家庭影院"),
        )
        waitFor(filterBtn and isFocused())

        // 2) 重新打开并选择「备选影院」关闭：同样不得闪到顶栏，且直接回落筛选胶囊
        key(Key.Enter)
        val pickServerB = hasText("备选影院") and hasClickAction()
        waitFor(allServersOption and isFocused())
        waitFor(pickServerB)
        val selectTimeline = recordFocusTimeline {
            compose.onAllNodes(pickServerB).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "Hub 服务器筛选浮层选择服务器关闭",
            timeline = selectTimeline,
            forbiddenSubstrings = listOf("账号", "首页", "影库", "历史", "收藏", "搜索", "设置", "家庭影院"),
        )
        waitFor(hasText("备选影院") and hasClickAction() and isFocused())
    }

    @Test
    fun libraryGridCardSidePanelDismissNeverFlickersFirstCard() {
        val prefixes = listOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛")
        val items = prefixes.mapIndexed { idx, p ->
            LibraryItem(id = "lib-${idx + 1}", name = "${p}电影项${idx + 1}", type = ItemType.MOVIE, year = 2020 + idx)
        }

        tvScreen {
            LibraryScreen(
                libraryState = LibraryUiState(libraryViewItems = items, libraryTotalCount = items.size),
                activeServer = serverA,
                onItemClicked = {},
                onBack = {},
                titleOverride = "电影库",
            )
        }

        val card1 = hasText("甲") and hasClickAction()
        val card4 = hasText("丁") and hasClickAction()
        waitFor(card1 and isFocused())
        compose.onAllNodes(card4).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(card4 and isFocused())

        // 在第 4 张卡片按 Menu 打开侧栏
        key(Key.Menu)
        waitFor(hasText("媒体库选项"))

        // 按返回关闭侧栏：任意帧不得被网格首卡（甲）或顶栏抢焦
        val timeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "媒体库网格第 4 卡关闭侧栏",
            timeline = timeline,
            forbiddenSubstrings = listOf("甲", "筛选", "排序", "媒体库选项"),
        )
        waitFor(card4 and isFocused())
        compose.onAllNodes(card4).onFirst().assertIsFocused()
    }

    @Test
    fun settingsSubPageDismissNeverFlickersFirstRowOrRail() {
        tvScreen {
            SettingsScreenV2(onBack = { fail("子页关闭不应触发设置页退出") })
        }

        val displayRail = hasText("界面与视觉") and hasClickAction()
        waitFor(displayRail and isFocused())

        val ratingRow = hasText("评分来源") and hasClickAction()
        waitFor(ratingRow)
        compose.onAllNodes(ratingRow).onFirst().performScrollTo()
        compose.onAllNodes(ratingRow).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(ratingRow and isFocused())

        key(Key.Enter)
        val doubanRow = hasText("豆瓣") and hasClickAction()
        waitFor(doubanRow and isFocused())

        val timeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "设置子页「评分来源」返回主内容",
            timeline = timeline,
            forbiddenSubstrings = listOf("启动页面", "界面与视觉", "播放与解码", "媒体库与服务", "数据与关于"),
        )
        waitFor(ratingRow and isFocused())
        compose.onAllNodes(ratingRow).onFirst().assertIsFocused()
    }

    @Test
    fun accountMenuConfirmRemovalDismissNeverFlickersFirstCapsule() {
        val account = WatchAccount(
            id = "srv-a",
            userName = "阿明",
            serverName = "墨云影院",
            serverType = ServerType.EMBY,
            baseUrl = "http://192.168.1.2:8096",
        )

        tvScreen {
            Box(Modifier.requiredSize(960.dp, 540.dp)) {
                AccountMenuOverlay(
                    account = account,
                    onAction = {},
                    onDismiss = {},
                )
            }
        }

        val editRow = hasText("编辑资料") and hasClickAction()
        val removeRow = hasText("移除账号") and hasClickAction()
        waitFor(editRow and isFocused())

        compose.onAllNodes(removeRow).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(removeRow and isFocused())

        // 打开移除二次确认弹窗
        key(Key.Enter)
        val cancelBtn = hasText("取消") and hasClickAction()
        waitFor(cancelBtn and isFocused())

        // 1) Back 关闭确认弹窗：任意帧不得闪回顶部「编辑资料」
        val backTimeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "账号菜单移除确认弹窗 Back 关闭",
            timeline = backTimeline,
            forbiddenSubstrings = listOf("编辑资料", "编辑服务器连接", "移动", "服务器线路"),
        )
        waitFor(removeRow and isFocused())

        // 2) 再次打开并点击「取消」关闭：同样零闪烁回到「移除账号」
        key(Key.Enter)
        waitFor(cancelBtn and isFocused())
        val cancelClickTimeline = recordFocusTimeline {
            compose.onAllNodes(cancelBtn).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "账号菜单移除确认弹窗点击取消关闭",
            timeline = cancelClickTimeline,
            forbiddenSubstrings = listOf("编辑资料", "编辑服务器连接", "移动", "服务器线路"),
        )
        waitFor(removeRow and isFocused())
    }

    @Test
    fun accountServerRouteAddEditAndPendingConfirmationNeverFlicker() {
        val routes = listOf(ServerRoute(id = "r1", name = "LineA", url = "http://127.0.0.1:18096"))
        var pendingConfirm by mutableStateOf<PendingRouteConfirmation?>(null)
        val account = WatchAccount(
            id = "srv-a",
            userName = "阿明",
            serverName = "墨云影院",
            serverType = ServerType.EMBY,
            baseUrl = "http://127.0.0.1:8096",
            routes = routes,
        )

        tvScreen {
            Box(Modifier.requiredSize(960.dp, 540.dp)) {
                AccountServerRouteOverlay(
                    account = account,
                    onSelectRoute = {},
                    onAddRoute = { _, _ -> },
                    onUpdateRoute = { _, _, _ -> },
                    onDeleteRoute = {},
                    onDismiss = {},
                    pendingRouteConfirmation = pendingConfirm,
                    onConfirmPendingRoute = { pendingConfirm = null },
                    onDismissPendingRouteConfirmation = { pendingConfirm = null },
                )
            }
        }

        val defaultRow = hasText("默认线路") and hasClickAction()
        val lineARow = hasText("LineA") and hasClickAction()
        val addBtn = hasText("添加线路") and hasClickAction()
        waitFor(defaultRow and isFocused())

        // A) 点击「添加线路」→ Back 返回：不得闪到「一键测速」或「默认线路」
        compose.onAllNodes(addBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(addBtn and isFocused())
        key(Key.Enter)
        val urlField = hasTestTag("add_route_url_field")
        waitFor(urlField and isFocused())
        val addBackTimeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "服务器线路「添加线路」浮层 Back 关闭",
            timeline = addBackTimeline,
            forbiddenSubstrings = listOf("一键测速", "默认线路", "LineA"),
        )
        waitFor(addBtn and isFocused())

        // B) LineA 长按/Menu → 点击「编辑」进入编辑浮层 → Back 关闭：交接门控不断链，零闪烁回 LineA
        compose.onAllNodes(lineARow).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(lineARow and isFocused())
        key(Key.Menu)
        val editMenuRow = hasText("编辑") and hasClickAction()
        waitFor(editMenuRow and isFocused())
        key(Key.Enter)
        waitFor(urlField and isFocused())
        val editBackTimeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "服务器线路操作菜单→编辑浮层 Back 关闭",
            timeline = editBackTimeline,
            forbiddenSubstrings = listOf("一键测速", "默认线路", "添加线路"),
        )
        waitFor(lineARow and isFocused())

        // C) 紧接着触发未核验线路二次确认弹窗 → 打开时直落「取消」（不闪「确认并保存」），关闭时直落「默认线路」（不闪旧 LineA）
        val openPendingTimeline = recordFocusTimeline {
            compose.runOnUiThread {
                pendingConfirm = PendingRouteConfirmation(
                    serverId = account.id,
                    kind = PendingRouteConfirmationKind.UPDATE_BASE,
                    routeUrl = "https://unverified.example.test",
                    reason = "无法校验服务器身份",
                    reachable = false,
                )
            }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "未核验线路二次确认弹窗首帧打开",
            timeline = openPendingTimeline,
            forbiddenSubstrings = listOf("确认并保存"),
        )
        waitFor(hasText("取消") and hasClickAction() and isFocused())

        val dismissPendingTimeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "未核验线路二次确认弹窗关闭（存在历史 lastActionRouteId）",
            timeline = dismissPendingTimeline,
            forbiddenSubstrings = listOf("一键测速", "LineA", "添加线路"),
        )
        waitFor(defaultRow and isFocused())
    }

    @Test
    fun detailsOverviewReaderDismissAndEpisodeSortToggleNeverFlicker() {
        val episodes = (1..10).map { i ->
            LibraryItem(
                id = "ep-$i",
                name = "第${i}集",
                seriesId = "ser-1",
                seriesName = "零闪烁测试剧",
                type = ItemType.EPISODE,
                parentIndexNumber = 1,
                indexNumber = i,
            )
        }
        val series = LibraryItem(
            id = "ser-1",
            name = "零闪烁测试剧",
            type = ItemType.SERIES,
            overview = "这是一段用于验证详情页剧情简介全文弹窗关闭零闪烁与选集排序切换零闪烁的长简介文本。".repeat(6),
        )
        val detailsState = DetailsUiState(
            detailServer = serverA,
            currentItem = series,
            episodes = episodes,
            loading = false,
        )

        tvScreen {
            MediaDetailsScreen(
                detailsState = detailsState,
                loading = false,
                onPlay = { _, _ -> },
                onBack = {},
            )
        }

        val playBtn = (hasText("继续播放", substring = true) or hasText("立即观看", substring = true)) and hasClickAction()
        val overviewBox = hasText("展开全文", substring = true) and hasClickAction()
        waitFor(playBtn and isFocused())

        // A) 打开剧情简介全文弹窗 → Back 关闭：零闪烁直回简介框，且门控解防后可继续 ↓ 回到播放按钮
        compose.onAllNodes(overviewBox).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(overviewBox and isFocused())
        key(Key.Enter)
        compose.waitUntil(6_000L) {
            compose.onAllNodes(hasText(series.overview!!)).fetchSemanticsNodes().size >= 2
        }

        val overviewBackTimeline = recordFocusTimeline {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "详情页剧情简介全文弹窗关闭",
            timeline = overviewBackTimeline,
            forbiddenSubstrings = listOf("立即观看", "继续播放", "E1"),
        )
        waitFor(overviewBox and isFocused())
        key(Key.DirectionDown)
        waitFor(playBtn and isFocused())

        // B) 进入选集第 1 集 → Menu 打开选集菜单 → 点击「切换为倒序」：不得闪回顶部播放按钮或简介
        key(Key.DirectionDown)
        val ep1 = hasText("E1") and hasClickAction()
        waitFor(ep1 and isFocused())
        key(Key.Menu)
        val toggleSort = hasText("切换为倒序") and hasClickAction()
        waitFor(toggleSort)
        val sortTimeline = recordFocusTimeline {
            compose.onAllNodes(toggleSort).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        }
        assertNoForbiddenFocusInTimeline(
            scenario = "详情页选集长按菜单切换倒序",
            timeline = sortTimeline,
            forbiddenSubstrings = listOf("展开全文", "立即观看", "继续播放"),
        )
        waitFor(isFocused() and hasClickAction())
        assertTrue(
            "切倒序后焦点应保持在选集区域",
            !exists(playBtn and isFocused()) && !exists(overviewBox and isFocused()),
        )
    }

    @Test
    fun playerOsdRestoreNeverFlickersProgressBarOrEarlierPills() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val v1 = MediaVersion(id = "v1", name = "4K HDR", resolution = "4K", videoRange = "HDR10")
        val v2 = MediaVersion(id = "v2", name = "1080P SDR", resolution = "1080p")
        val episode = LibraryItem(
            id = "p-ep-1",
            name = "第1集",
            seriesId = "p-ser-1",
            seriesName = "播放器测试剧",
            type = ItemType.EPISODE,
            parentIndexNumber = 1,
            indexNumber = 1,
            mediaVersions = listOf(v1, v2),
        )
        val session = PlayerSession(item = episode, server = serverA, activeVersionId = v1.id)
        lateinit var controller: PlayerController
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            controller = PlayerController(context, graph.danmakuRepository, graph.introRepository)
        }

        try {
            var showOsd by mutableStateOf(false)
            tvScreen {
                if (showOsd) {
                    OsdBottomBarV2(
                        session = session,
                        title = "播放器测试剧 · 第1集",
                        controller = controller,
                        aspectMode = PlayerAspectMode.FIT,
                        seekStepMs = 10_000L,
                        markIntroOnBar = false,
                        hasEpisodes = true,
                        initialFocusTarget = OsdPillTarget.SETTINGS,
                        activeIntroPrompt = null,
                        onUserInteraction = {},
                        onTogglePlayPause = {},
                        onOpenEpisodes = {},
                        onSkipIntro = {},
                        onOpenPanelTab = { _, _, _ -> },
                        onDismissOsd = {},
                    )
                } else {
                    androidx.compose.material3.Button(onClick = { showOsd = true }) {
                        Text("关闭右侧面板")
                    }
                }
            }

            val closePanelBtn = hasText("关闭右侧面板") and hasClickAction()
            waitFor(closePanelBtn)
            compose.onAllNodes(closePanelBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(closePanelBtn and isFocused())

            // 模拟右侧 Bento 面板 unmount 同时切回底部 OSD（initialFocusTarget = SETTINGS）
            val osdRestoreTimeline = recordFocusTimeline(frameCount = 14) {
                compose.onAllNodes(closePanelBtn).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            }
            // 自首个重组帧起 OSD 挂载后绝不允许落焦到进度条或前序胶囊
            val unexpectedFrames = osdRestoreTimeline.mapIndexedNotNull { idx, labels ->
                val bad = labels.filterNot { it.contains("设置") }
                if (bad.isNotEmpty()) "Frame $idx 误落焦到非「设置」节点: $bad" else null
            }
            if (unexpectedFrames.isNotEmpty()) {
                val trace = osdRestoreTimeline.mapIndexed { i, labels -> "F$i=$labels" }.joinToString("\n")
                fail("播放器底部 OSD 恢复到「设置」胶囊发生中间帧闪烁:\n${unexpectedFrames.joinToString("\n")}\n完整帧轨迹:\n$trace")
            }
            val settingsPill = hasText("设置") and hasClickAction()
            waitFor(settingsPill and isFocused())
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                controller.release()
            }
        }
    }

    @Test
    fun playerBentoSubPanelBackNeverFlickersTabBarOrFirstTile() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val v1 = MediaVersion(id = "v1", name = "4K HDR", resolution = "4K", videoRange = "HDR10")
        val v2 = MediaVersion(id = "v2", name = "1080P SDR", resolution = "1080p")
        val episode = LibraryItem(
            id = "p-ep-2",
            name = "第1集",
            seriesId = "p-ser-2",
            seriesName = "播放器测试剧",
            type = ItemType.EPISODE,
            parentIndexNumber = 1,
            indexNumber = 1,
            mediaVersions = listOf(v1, v2),
        )
        val session = PlayerSession(item = episode, server = serverA, activeVersionId = v1.id)
        lateinit var controller: PlayerController
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            controller = PlayerController(context, graph.danmakuRepository, graph.introRepository)
        }

        try {
            var activeTab by mutableStateOf(OsdPanel.PLAYBACK)
            var subRoute by mutableStateOf<PlaybackSubPanel?>(null)
            tvScreen {
                PlayerBentoOsdPanel(
                    activeTab = activeTab,
                    onTabChange = { activeTab = it },
                    subRoute = subRoute,
                    onSubRouteChange = { subRoute = it },
                    session = session,
                    controller = controller,
                    settings = AppSettingsStore.Settings(),
                    settingsStore = null,
                    aspectMode = PlayerAspectMode.FIT,
                    onAspectModeChange = {},
                    showInfoHud = false,
                    onToggleInfoHud = {},
                    onSwitchVersion = {},
                    onClosePanel = {},
                )
            }

            val speedTile = hasText("倍速") and hasClickAction()
            val versionTile = hasText("片源") and hasClickAction()
            waitFor(speedTile and isFocused())
            compose.onAllNodes(versionTile).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(versionTile and isFocused())

            // 打开片源子面板
            key(Key.Enter)
            waitFor(hasText("4K HDR", substring = true) and hasClickAction() and isFocused())

            // 从子面板返回播放页主面板：零闪烁直回「片源」磁贴
            val bentoBackTimeline = recordFocusTimeline {
                compose.runOnUiThread { subRoute = null }
            }
            assertNoForbiddenFocusInTimeline(
                scenario = "播放器 Bento 面板从「片源」子面板返回",
                timeline = bentoBackTimeline,
                forbiddenSubstrings = listOf("倍速", "字幕", "音轨", "弹幕", "画面"),
            )
            waitFor(versionTile and isFocused())
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                controller.release()
            }
        }
    }
}
