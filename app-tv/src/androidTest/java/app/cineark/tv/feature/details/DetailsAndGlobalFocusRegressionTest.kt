package app.cineark.tv.feature.details

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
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
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.home.TvLibraryLayoutServerOption
import app.cineark.tv.feature.home.TvServerLibraryLayoutOverlay
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.player.BentoDanmakuSearchField
import app.cineark.tv.feature.search.SearchScreen
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.settings.TvSettingsStore
import app.cineark.tv.feature.settings.setTvServerLibraryLayouts
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.PersonDetailsState
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import app.cineark.tv.feature.state.PersonalHistoryShelf
import app.cineark.tv.feature.state.SearchUiState
import kotlinx.coroutines.delay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * TV 端详情页首焦抗异步竞态、方案 A 上下主脊柱/多季侧栏/右侧工具隔离，以及全端丢焦回归测试。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class DetailsAndGlobalFocusRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val host = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private val server = MediaServer(
        id = "srv-tv",
        name = "家庭影院",
        baseUrl = "http://127.0.0.1:8096",
        type = ServerType.EMBY,
        userId = "u-1",
        username = "jacker",
        accessToken = "tok-1",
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
                windowWidthDp = config.screenWidthDp,
                windowHeightDp = config.screenHeightDp,
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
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

    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher) {
        try {
            compose.waitUntil(6_000) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "找不到 ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    @Test
    fun detailsInitialFocusSurvivesAsyncUpdatesAndLandsOnPlayButton() {
        val v1 = MediaVersion(
            id = "v1", name = "4K HDR", resolution = "4K", videoRange = "HDR10",
            audioTracks = listOf(
                MediaAudioTrack(streamIndex = 1, audioOrderIndex = 0, language = "chi", codec = "AAC", channelLayout = "5.1"),
                MediaAudioTrack(streamIndex = 2, audioOrderIndex = 1, language = "eng", codec = "EAC3", channelLayout = "5.1"),
            ),
        )
        val v2 = MediaVersion(id = "v2", name = "1080P", resolution = "1080p")
        val initialEpisode = LibraryItem(
            id = "ep-cur",
            name = "第1集",
            seriesId = "ser-1",
            seriesName = "测试热剧",
            type = ItemType.EPISODE,
            parentIndexNumber = 1,
            indexNumber = 1,
            overview = "一段很长很长的剧情简介，用于验证焦点不会先落在简介或活规格栏上。",
            mediaVersions = listOf(v1, v2),
        )
        val episodes = (1..20).map { i ->
            LibraryItem(
                id = if (i == 1) "ep-cur" else "ep-$i",
                name = "第${i}集",
                seriesId = "ser-1",
                seriesName = "测试热剧",
                type = ItemType.EPISODE,
                parentIndexNumber = 1,
                indexNumber = i,
            )
        }
        val cast = listOf(CastMember(name = "演员甲", character = "主角"))
        val similar = listOf(LibraryItem(id = "sim-1", name = "相似剧集", type = ItemType.SERIES))

        var detailsState by mutableStateOf(
            DetailsUiState(
                detailServer = server,
                currentItem = initialEpisode,
                loading = true,
            ),
        )

        tvScreen {
            // 模拟进入详情页后 1 帧内连续回包 episodes / cast / similar / loading=false
            LaunchedEffect(Unit) {
                delay(10)
                detailsState = detailsState.copy(episodes = episodes)
                delay(10)
                detailsState = detailsState.copy(
                    currentItem = initialEpisode.copy(castMembers = cast),
                    similarItems = similar,
                    loading = false,
                )
            }
            MediaDetailsScreen(
                detailsState = detailsState,
                loading = detailsState.loading,
                onPlay = { _, _ -> },
                onBack = {},
            )
        }

        val playBtn = hasText("继续播放", substring = true) or hasText("立即观看", substring = true) or hasText("播放", substring = true)
        waitFor(playBtn and hasClickAction() and isFocused())
        // 确保不是简介或版本芯片抢焦
        assertTrue(!exists(hasText("展开全文", substring = true) and isFocused()))
    }

    @Test
    fun detailsSchemeAMultiSeasonDropdownPassThroughAndRightToolIsolation() {
        val seasons = (1..6).map { s ->
            LibraryItem(id = "season-$s", name = "第 $s 季", type = ItemType.SEASON, parentIndexNumber = s, indexNumber = s)
        }
        fun makeEps(seasonNo: Int) = (1..45).map { idx ->
            LibraryItem(
                id = "s${seasonNo}-ep-$idx",
                name = "第${seasonNo}季第${idx}集",
                type = ItemType.EPISODE,
                seriesId = "ser-long",
                seriesName = "多季百集长剧",
                parentIndexNumber = seasonNo,
                indexNumber = idx,
            )
        }
        val cast = listOf(
            CastMember(name = "演员甲", character = "角色一"),
            CastMember(name = "演员乙", character = "角色二"),
        )
        val similar = listOf(LibraryItem(id = "sim-a", name = "相似长剧甲", type = ItemType.SERIES))
        val seriesItem = LibraryItem(
            id = "ser-long",
            name = "多季百集长剧",
            type = ItemType.SERIES,
            overview = "多季长剧测试简介",
            castMembers = cast,
        )

        var selectedSeasonId by mutableStateOf("season-1")
        var currentEps by mutableStateOf(makeEps(1))

        tvScreen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    detailServer = server,
                    currentItem = seriesItem,
                    seasons = seasons,
                    selectedSeasonId = selectedSeasonId,
                    episodes = currentEps,
                    similarItems = similar,
                ),
                onPlay = { _, _ -> },
                onBack = {},
                onSelectSeason = { sid ->
                    selectedSeasonId = sid
                    val no = sid.removePrefix("season-").toIntOrNull() ?: 1
                    currentEps = makeEps(no)
                },
            )
        }

        val playBtn = hasText("立即观看", substring = true) and hasClickAction()
        waitFor(playBtn and isFocused())

        // 1. 向下直达：播放 → 选集 → 演职员 → 更多类似的
        key(Key.DirectionDown)
        waitFor(hasText("E1") and hasClickAction() and isFocused())
        key(Key.DirectionDown)
        waitFor(hasText("演员甲") and hasClickAction() and isFocused())
        key(Key.DirectionDown)
        waitFor(hasText("相") and hasClickAction() and isFocused())

        // 2. 从下往上「过站直通」：更多类似的 → 演职员 → 选集（过站态）→ 一步直回播放按钮（跳过分段、季和右侧排序/网格）
        key(Key.DirectionUp)
        waitFor(hasText("演员甲") and hasClickAction() and isFocused())
        key(Key.DirectionUp)
        waitFor(hasText("E1") and hasClickAction() and isFocused())
        key(Key.DirectionUp)
        waitFor(playBtn and isFocused())
        compose.onAllNodes(playBtn).onFirst().assertIsFocused()

        // 3. 200ms 回顶防冲过头：刚回播放按钮立刻再按 ↑ 仍停在播放按钮
        key(Key.DirectionUp)
        compose.onAllNodes(playBtn).onFirst().assertIsFocused()

        // 4. 在选集内操作后按 ↑：选集 → 分段[1-20] → [第 1 季 · 共 6 季] 下拉胶囊 → 按 1 下 → 到[正序] → 再按 1 下 → 到[剧照] → 按 OK 单击直切[网格]
        key(Key.DirectionDown)
        waitFor(hasText("E1") and hasClickAction() and isFocused())
        key(Key.DirectionRight)
        waitFor(hasText("E2") and hasClickAction() and isFocused())
        key(Key.DirectionUp)
        val bucket1 = hasText("1-20") and hasClickAction()
        waitFor(bucket1 and isFocused())
        key(Key.DirectionUp)
        val seasonDrop1 = hasText("第 1 季 · 共 6 季") and hasClickAction()
        waitFor(seasonDrop1 and isFocused())

        // 打开多季侧栏并切换到第 2 季，关闭后零闪烁回焦至 [第 2 季 · 共 6 季]
        key(Key.Enter)
        waitFor(hasText("选择分季"))
        key(Key.DirectionDown)
        key(Key.Enter)
        val seasonDrop2 = hasText("第 2 季 · 共 6 季") and hasClickAction()
        waitFor(seasonDrop2 and isFocused())

        // 从季下拉胶囊按 1 下 → 直达「正序」，再按 1 下 → 直达「剧照」并单击切换为「网格」
        key(Key.DirectionRight)
        val sortPill = hasText("正序") and hasClickAction()
        waitFor(sortPill and isFocused())
        key(Key.DirectionRight)
        val cardsPill = hasText("剧照") and hasClickAction()
        waitFor(cardsPill and isFocused())
        key(Key.Enter)
        val gridPill = hasText("网格") and hasClickAction()
        waitFor(gridPill and isFocused())

        // 5. 从网格第 1 格按 PageDown（CH+ 翻段）不得丢焦，焦点应稳留在新分段网格内
        key(Key.DirectionDown)
        waitFor(hasText("1") and hasClickAction() and isFocused())
        key(Key.PageDown)
        waitFor(hasText("21") and hasClickAction() and isFocused())
    }

    @Test
    fun detailsSingleSeasonUpSkipsRightUtilityAndLongPressMenuTogglesGrid() {
        val episodes = (1..15).map { idx ->
            LibraryItem(
                id = "ep-s1-$idx",
                name = "第${idx}集",
                type = ItemType.EPISODE,
                seriesId = "ser-s1",
                seriesName = "单季中剧",
                parentIndexNumber = 1,
                indexNumber = idx,
            )
        }
        val seriesItem = LibraryItem(id = "ser-s1", name = "单季中剧", type = ItemType.SERIES)

        tvScreen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    detailServer = server,
                    currentItem = seriesItem,
                    episodes = episodes,
                ),
                onPlay = { _, _ -> },
                onBack = {},
            )
        }

        val playBtn = hasText("立即观看", substring = true) and hasClickAction()
        waitFor(playBtn and isFocused())

        // 单季 15 集：播放 ↓ 到选集 → 按 ↑ 必须直接回播放按钮，绝不落到右上角「正序」或「剧照」
        key(Key.DirectionDown)
        waitFor(hasText("E1") and hasClickAction() and isFocused())
        key(Key.DirectionUp)
        waitFor(playBtn and isFocused())
        assertTrue(!exists(hasText("正序") and isFocused()))
        assertTrue(!exists(hasText("剧照") and isFocused()))

        // 选集长按/Menu 菜单支持 1 步切换为数字网格并稳留焦点
        key(Key.DirectionDown)
        waitFor(hasText("E1") and hasClickAction() and isFocused())
        key(Key.Menu)
        val switchGrid = hasText("切换为数字网格") and hasClickAction()
        waitFor(switchGrid)
        compose.onAllNodes(switchGrid).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(switchGrid and isFocused())
        key(Key.Enter)
        waitFor(hasText("1") and hasClickAction() and isFocused())
    }

    @Test
    fun globalFocusLossFixesAcrossSearchLayoutOverlayPersonAndPlayerDanmaku() {
        // 1. PersonDetailsScreen 无作品但有简介时，首焦应自动落到简介按钮而非失焦
        tvScreen {
            PersonDetailsScreen(
                personState = PersonDetailsState(
                    member = CastMember(name = "导演甲"),
                    biography = "著名导演个人简介测试",
                    works = emptyList(),
                    loading = false,
                ),
                onItemClick = {},
                onChartWorkClick = {},
                onBack = {},
            )
        }
        waitFor(hasText("著名导演个人简介测试") and hasClickAction() and isFocused())
    }

    @Test
    fun movieDetailsCastRightCardUpReturnsDirectlyToPlayButton() {
        val cast = listOf(
            CastMember(name = "演员甲", character = "主角"),
            CastMember(name = "演员乙", character = "配角一"),
            CastMember(name = "演员丙", character = "配角二"),
            CastMember(name = "演员丁", character = "配角三"),
        )
        val movie = LibraryItem(
            id = "mov-1",
            name = "测试电影",
            type = ItemType.MOVIE,
            overview = "测试电影简介",
            castMembers = cast,
        )
        tvScreen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    detailServer = server,
                    currentItem = movie,
                ),
                onPlay = { _, _ -> },
                onBack = {},
            )
        }
        val playBtn = hasText("立即观看", substring = true) and hasClickAction()
        waitFor(playBtn and isFocused())
        key(Key.DirectionDown)
        waitFor(hasText("演员甲") and hasClickAction() and isFocused())
        // 向右滑到靠右的演员丁再按 ↑，必须精准回到左边的「立即观看」而非右侧图标
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        waitFor(hasText("演员丁") and hasClickAction() and isFocused())
        key(Key.DirectionUp)
        waitFor(playBtn and isFocused())
        compose.onAllNodes(playBtn).onFirst().assertIsFocused()
    }

    @Test
    fun searchClearButtonAndHistoryMiddleDeletePreserveFocus() {
        var query by mutableStateOf("测试词")
        var history by mutableStateOf(listOf("历史甲", "历史乙", "历史丙"))

        tvScreen {
            SearchScreen(
                searchState = SearchUiState(searchHistory = history),
                accountState = AccountUiState(activeServer = server, servers = listOf(server)),
                onSearch = {},
                onQueryEdited = {},
                onCancelSearch = {},
                onClearSearch = {},
                onRemoveSearchHistory = { term -> history = history.filterNot { it == term } },
                onPick = {},
                onBack = {},
                externalQuery = query,
                onQueryChange = { query = it },
            )
        }

        // 清空按钮 ✕ 点击后焦点必须回到搜索框而非失焦或跳顶栏
        val clearBtn = hasContentDescription("清除") and hasClickAction()
        waitFor(clearBtn)
        compose.onAllNodes(clearBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(clearBtn and isFocused())
        key(Key.Enter)
        compose.waitUntil(4_000) { query.isEmpty() }
        assertTrue("清空后历史标签应可见且界面持有有效焦点", exists(isFocused()))

        // 下移到历史词「历史乙」并按 Menu/删中间词，焦点应稳定落在相邻词「历史丙」不丢焦
        val chipB = hasText("历史乙") and hasClickAction()
        waitFor(chipB)
        compose.onAllNodes(chipB).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(chipB and isFocused())
        key(Key.Menu)
        compose.waitUntil(4_000) { "历史乙" !in history }
        waitFor(hasText("历史丙") and hasClickAction() and isFocused())
    }

    @Test
    fun hubHistoryCardRemovalRestoresAdjacentCardFocus() {
        val c1 = PersonalCard(server, LibraryItem(id = "h1", name = "甲续播", type = ItemType.MOVIE, playbackPositionTicks = 120_000_000L, runTicks = 600_000_000L))
        val c2 = PersonalCard(server, LibraryItem(id = "h2", name = "乙续播", type = ItemType.MOVIE, playbackPositionTicks = 180_000_000L, runTicks = 600_000_000L))
        val c3 = PersonalCard(server, LibraryItem(id = "h3", name = "丙续播", type = ItemType.MOVIE, playbackPositionTicks = 240_000_000L, runTicks = 600_000_000L))
        var cards by mutableStateOf(listOf(c1, c2, c3))
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        val gridState = LazyGridState()

        tvScreen {
            DashboardScreen(
                items = emptyList(),
                selectedTab = DashboardTab.HISTORY,
                onTabSelected = {},
                onItemClick = {},
                hubServers = listOf(server),
                activeServerId = server.id,
                personalHistoryShelf = PersonalHistoryShelf(
                    servers = listOf(server),
                    sections = listOf(PersonalHistoryServerSection(server, cards)),
                    loading = false,
                    isMultiServer = false,
                ),
                historyGridState = gridState,
                returnFocus = returnFocus,
                onSaveReturnFocus = { returnFocus = it },
                onReturnFocusConsumed = { returnFocus = null },
                onRemovePersonalResume = { card ->
                    cards = cards.filterNot { it.key == card.key }
                },
            )
        }

        val card2 = hasText("乙") and hasClickAction()
        waitFor(card2)
        compose.onAllNodes(card2).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(card2 and isFocused())
        // 长按/Menu 呼出菜单并选择「移出继续观看」
        key(Key.Menu)
        val removeAction = hasText("移出继续观看") and hasClickAction()
        waitFor(removeAction)
        compose.onAllNodes(removeAction).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(removeAction and isFocused())
        key(Key.Enter)
        compose.waitUntil(4_000) { cards.size == 2 }
        // 移出第 2 张卡后，焦点必须稳妥落到相邻卡（丙续播或甲续播），不得丢焦
        waitFor((hasText("丙") or hasText("甲")) and hasClickAction() and isFocused())
    }

    @Test
    fun playerBentoDanmakuSearchFieldKeepsFocusWhenEnteringEditMode() {
        val fieldFocus = FocusRequester()
        var text by mutableStateOf("")

        tvScreen {
            BentoDanmakuSearchField(
                value = text,
                onValueChange = { text = it },
                onSubmit = {},
                focusRequester = fieldFocus,
            )
        }

        compose.runOnIdle { runCatching { fieldFocus.requestFocus() } }
        waitFor(isFocused())
        // 按确定进入编辑态：焦点不得同步卸载丢焦，应继续保持有效焦点
        key(Key.Enter)
        waitFor(isFocused())
        assertTrue(exists(isFocused()))
    }

    @Test
    fun libraryLayoutOverlayResetButtonPreservesFocusOnFirstRow() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CineArkApplication
        val settingsStore = app.graph.settingsStore
        val views = listOf(
            MediaLibraryView("v1", "电影库"),
            MediaLibraryView("v2", "剧集库"),
            MediaLibraryView("v3", "动漫库"),
        )
        val srvId = "srv-layout-reset-test"
        val prevRaw = TvSettingsStore.read(settingsStore).serverLibraryLayouts
        settingsStore.setTvServerLibraryLayouts("")
        try {
            tvScreen {
                TvServerLibraryLayoutOverlay(
                    visible = true,
                    serverOptions = listOf(TvLibraryLayoutServerOption(srvId, "测试服", views)),
                    initialServerId = srvId,
                    settingsStore = settingsStore,
                    onDismiss = {},
                )
            }
            val movieRow = hasText("电影库") and hasClickAction()
            waitFor(movieRow and isFocused())
            // 先按 → 进排序模式、↓ 下移一次把「电影库」调到第 2 位，按确定退出排序，此时出现「恢复默认顺序与显示」
            key(Key.DirectionRight)
            waitFor(hasText("排序模式", substring = true))
            key(Key.DirectionDown)
            key(Key.Enter)
            val resetBtn = hasText("恢复默认顺序与显示") and hasClickAction()
            waitFor(resetBtn)
            compose.onAllNodes(resetBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(resetBtn and isFocused())
            key(Key.Enter)
            compose.waitUntil(4_000) { !exists(resetBtn) }
            // 按钮自卸载且列表按默认顺序重排后，焦点必须稳落在默认首项「电影库」
            waitFor(movieRow and isFocused())
        } finally {
            settingsStore.setTvServerLibraryLayouts(prevRaw)
        }
    }

    @Test
    fun searchTopBarFocusDwellDoesNotEjectUserFromSearch() {
        var tabSwitched = false
        val srv = MediaServer("s-search-dwell", "测试服", "https://s.test", ServerType.EMBY, "tok", "u1")
        tvScreen {
            SearchScreen(
                searchState = SearchUiState(),
                accountState = AccountUiState(servers = listOf(srv), activeServer = srv),
                onSearch = {},
                onQueryEdited = {},
                onCancelSearch = {},
                onPickLibraryItem = {},
                onPick = {},
                onBack = {},
                onTabSelected = { tabSwitched = true },
            )
        }
        val homeTab = hasText("首页") and hasClickAction()
        waitFor(homeTab)
        compose.onAllNodes(homeTab).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(homeTab and isFocused())
        // 停留超过 400ms 焦点自动切页阈值，搜索页顶栏不得擅自切走
        Thread.sleep(650L)
        compose.waitForIdle()
        assertFalse("搜索页顶栏聚焦「首页」超过 400ms 时不得自动退出搜索页", tabSwitched)
    }

    @Test
    fun externalChartDetailsPressingUpFromCastDoesNotTrapFocus() {
        val srv = MediaServer("s-chart-up", "测试服", "https://s.test", ServerType.EMBY, "tok", "u1")
        val md = AggregatedMetadata(
            title = "豆瓣榜单影片",
            overview = "简短简介。",
            cast = listOf(
                CastMember(name = "张译", character = "主演", tmdbPersonId = 1L),
                CastMember(name = "于和伟", character = "主演", tmdbPersonId = 2L),
            ),
        )
        tvScreen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    detailServer = srv,
                    currentItem = null,
                    metadata = md,
                ),
                servers = listOf(srv),
                activeServer = srv,
                onPlay = { _, _ -> },
                onBack = {},
            )
        }
        val castCard = hasText("张译", substring = true) and hasClickAction()
        waitFor(castCard)
        compose.onAllNodes(castCard).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(castCard and isFocused())
        // 按上键应安全离开演职员行回到顶部「其它片源」按钮，绝不得被禁用的主播放键死锁
        key(Key.DirectionUp)
        compose.waitUntil(4_000) {
            compose.onAllNodes(castCard and isFocused()).fetchSemanticsNodes().isEmpty() &&
                exists(isFocused())
        }
    }

    @Test
    fun libraryLayoutOverlayAsyncServerOptionsUpdatePreservesSelectedServer() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CineArkApplication
        val settingsStore = app.graph.settingsStore
        val srvA = "srv-async-a"
        val srvB = "srv-async-b"
        var serverOptions by mutableStateOf(
            listOf(
                TvLibraryLayoutServerOption(srvA, "主服A", listOf(MediaLibraryView("a1", "主服电影"))),
                TvLibraryLayoutServerOption(srvB, "备服B", listOf(MediaLibraryView("b1", "备服剧集"))),
            ),
        )
        val prevRaw = TvSettingsStore.read(settingsStore).serverLibraryLayouts
        settingsStore.setTvServerLibraryLayouts("")
        try {
            tvScreen {
                TvServerLibraryLayoutOverlay(
                    visible = true,
                    serverOptions = serverOptions,
                    initialServerId = srvA,
                    settingsStore = settingsStore,
                    onDismiss = {},
                )
            }
            val srvBTab = hasText("备服B") and hasClickAction()
            waitFor(srvBTab)
            compose.onAllNodes(srvBTab).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.Enter)
            waitFor(hasText("备服剧集"))

            // 模拟异步 loadAllServerLibraries() 完成，新增备服 B 的第二个栏目
            compose.runOnIdle {
                serverOptions = listOf(
                    TvLibraryLayoutServerOption(srvA, "主服A", listOf(MediaLibraryView("a1", "主服电影"))),
                    TvLibraryLayoutServerOption(
                        srvB,
                        "备服B",
                        listOf(MediaLibraryView("b1", "备服剧集"), MediaLibraryView("b2", "备服动漫")),
                    ),
                )
            }
            waitFor(hasText("备服动漫"))
            assertTrue("异步刷新 serverOptions 后应保持在用户选中的备服B，不得重置回主服A", exists(hasText("备服剧集")))
            assertFalse("不得被弹回主服A的栏目列表", exists(hasText("主服电影")))
        } finally {
            settingsStore.setTvServerLibraryLayouts(prevRaw)
        }
    }
}
