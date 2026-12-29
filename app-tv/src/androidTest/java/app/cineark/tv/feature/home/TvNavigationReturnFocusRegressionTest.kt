package app.cineark.tv.feature.home

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import app.cineark.tv.app.NavState
import app.cineark.tv.app.Route
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.account.AccountMenuOverlay
import app.cineark.tv.feature.account.AccountServerRouteOverlay
import app.cineark.tv.feature.account.AddAccountScreen
import app.cineark.tv.feature.account.ServerPickerScreen
import app.cineark.tv.feature.account.WatchAccount
import app.cineark.tv.feature.account.WhoIsWatchingScreen
import app.cineark.tv.feature.details.DetailsReturnFocus
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.details.PersonDetailsScreen
import app.cineark.tv.feature.details.PersonReturnFocus
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.search.SearchReturnFocus
import app.cineark.tv.feature.search.SearchScreen
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.settings.SettingsScreenV2
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.LibraryUiState
import app.cineark.tv.feature.state.PersonDetailsState
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalExpandedGridTarget
import app.cineark.tv.feature.state.PersonalFavoriteTypeRow
import app.cineark.tv.feature.state.PersonalFavoritesServerSection
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import app.cineark.tv.feature.state.PersonalHistoryShelf
import app.cineark.tv.feature.state.SearchUiState
import androidx.compose.ui.test.performScrollTo
import app.cineark.tv.core.data.backup.BackupManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * TV 端跨页跳转与浮层关闭返回原焦点位置的全链路实机回归测试。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class TvNavigationReturnFocusRegressionTest {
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

    private fun movie(id: String, name: String) = LibraryItem(id = id, name = name, type = ItemType.MOVIE)

    @Test
    fun homeTopBarSettingsAndResumeLongPressReturnToExactOrigin() {
        val h1 = movie("h1", "推荐首片")
        val r1 = movie("r1", "甲续播一")
        val r2 = movie("r2", "乙续播二")
        val sections = listOf(HomeLibrarySection(MediaLibraryView("v1", "电影库"), listOf(movie("m1", "丙电影一"))))
        var nav by mutableStateOf(NavState())
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        var initialLanded by mutableStateOf(false)
        val listState = LazyListState()
        val rowStates = mutableMapOf<String, LazyListState>()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = false) }

        tvScreen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = listOf(h1),
                    heroItems = listOf(h1),
                    resumeItems = listOf(r1, r2),
                    librarySections = sections,
                    accountLabel = server.name,
                    selectedTab = DashboardTab.HOME,
                    onTabSelected = {},
                    onItemClick = {},
                    onSettingsClick = { nav = nav.push(Route.Settings, true) },
                    listState = listState,
                    rowListStates = rowStates,
                    initialHeroLandedExternal = initialLanded,
                    onInitialHeroLanded = { initialLanded = true },
                    returnFocus = returnFocus,
                    onSaveReturnFocus = { returnFocus = it },
                    onReturnFocusConsumed = { returnFocus = null },
                )
                Route.Settings -> SettingsScreenV2(onBack = pop)
                else -> error("意外路由: ${nav.active(true)}")
            }
        }

        compose.waitUntil(6_000) { initialLanded }
        // 1. Hero → 顶栏 → 设置按钮 → 进入设置页 → 返回后必须精确回到「设置」按钮（不是账号卡也不是 Hero）
        val settingsBtn = hasContentDescription("设置") and hasClickAction()
        key(Key.DirectionUp)
        waitFor(hasText("首页") and isFocused())
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        waitFor(settingsBtn and isFocused())
        key(Key.Enter)
        waitFor(hasText("界面与视觉"))
        assertEquals(Route.Settings, nav.active(true))

        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        waitFor(settingsBtn and isFocused())
        compose.onAllNodes(settingsBtn).onFirst().assertIsFocused()

        // 2. 下移到「继续观看」第 2 张卡 → 长按弹起操作面板 → 返回关闭面板后必须精确回到第 2 张卡
        key(Key.DirectionDown)
        waitFor(isFocused())
        key(Key.DirectionDown)
        waitFor(hasText("甲") and hasClickAction() and isFocused())
        key(Key.DirectionRight)
        val secondResume = hasText("乙") and hasClickAction()
        waitFor(secondResume and isFocused())
        key(Key.Menu)
        waitFor(hasText("移出继续观看") and isFocused())
        back()
        compose.waitUntil(6_000) { !exists(hasText("移出继续观看")) }
        waitFor(secondResume and isFocused())
        compose.onAllNodes(secondResume).onFirst().assertIsFocused()
    }

    @Test
    fun libraryGridDetailsAndSidePanelDismissReturnToExactTrigger() {
        val prefixes = listOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸", "子", "丑")
        val items = prefixes.mapIndexed { idx, p -> movie("lib-${idx + 1}", "${p}电影项${idx + 1}") }
        var nav by mutableStateOf(NavState(current = Route.Library, backStack = listOf(Route.Dashboard)))
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var returnItemId by mutableStateOf<String?>(null)
        val gridState = LazyGridState()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        tvScreen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Library -> LibraryScreen(
                    libraryState = LibraryUiState(libraryViewItems = items),
                    activeServer = server,
                    externalGridState = gridState,
                    returnFocusItemId = returnItemId,
                    onReturnFocusConsumed = { returnItemId = null },
                    onItemClicked = { item ->
                        returnItemId = item.id
                        currentDetail = item
                        nav = nav.push(Route.Details, true)
                    },
                    onBack = pop,
                    titleOverride = "电影库",
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(currentItem = currentDetail ?: items[7]),
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                else -> Text("Home")
            }
        }

        // 1. 移动到第 2 行卡片（辛电影项8）→ 进详情 → 返回后精确回到辛电影项8
        val card1 = hasText("甲") and hasClickAction()
        val card8 = hasText("辛") and hasClickAction()
        waitFor(card1 and isFocused())
        compose.onAllNodes(card8).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(card8 and isFocused())
        key(Key.Enter)
        waitFor(hasText("立即观看") and isFocused())
        assertEquals(Route.Details, nav.active(true))

        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Library && returnItemId == null }
        waitFor(card8 and isFocused())
        compose.onAllNodes(card8).onFirst().assertIsFocused()

        // 2. 长按电影项8打开选项面板 → 返回关闭后回到电影项8（而不是顶栏「筛选」）
        key(Key.Menu)
        waitFor(hasText("媒体库选项"))
        back()
        compose.waitUntil(6_000) { !exists(hasText("媒体库选项")) }
        waitFor(card8 and isFocused())
        compose.onAllNodes(card8).onFirst().assertIsFocused()

        // 3. 点击顶栏「排序」打开排序面板 → 返回关闭后回到「排序」按钮（而不是「筛选」）
        val sortPill = hasText("排序：", substring = true) and hasClickAction()
        compose.onAllNodes(sortPill).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(sortPill and isFocused())
        key(Key.Enter)
        waitFor(hasText("排序方向"))
        back()
        compose.waitUntil(6_000) { !exists(hasText("排序方向")) }
        waitFor(sortPill and isFocused())
        compose.onAllNodes(sortPill).onFirst().assertIsFocused()
    }

    @Test
    fun searchResultCardAndTopBarSettingsReturnWithoutSpuriousResearch() {
        val m1 = movie("sm1", "甲搜索片")
        val m2 = movie("sm2", "乙搜索片")
        var nav by mutableStateOf(NavState(current = Route.Search, backStack = listOf(Route.Dashboard)))
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var query by mutableStateOf("搜索")
        var searchReturn by mutableStateOf<SearchReturnFocus?>(null)
        var scheduleCalls by mutableIntStateOf(0)
        val resultsListState = LazyListState()
        val rowStates = mutableMapOf<String, LazyListState>()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        tvScreen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Search -> SearchScreen(
                    searchState = SearchUiState(
                        serverSearchResults = listOf(m1, m2),
                        lastSearchQuery = "", // 模拟离开前 onCancelSearch 清空 lastSearchQuery 的真实场景
                    ),
                    accountState = AccountUiState(activeServer = server, servers = listOf(server)),
                    onSearch = {},
                    onQueryEdited = { scheduleCalls += 1 },
                    onCancelSearch = {},
                    onPick = {},
                    onPickLibraryItem = { item ->
                        currentDetail = item
                        nav = nav.push(Route.Details, true)
                    },
                    onSettingsClick = { nav = nav.push(Route.Settings, true) },
                    onBack = pop,
                    externalQuery = query,
                    onQueryChange = { query = it },
                    resultsListState = resultsListState,
                    rowListStates = rowStates,
                    returnFocus = searchReturn,
                    onSaveReturnFocus = { searchReturn = it },
                    onReturnFocusConsumed = { searchReturn = null },
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(currentItem = currentDetail ?: m2),
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                Route.Settings -> SettingsScreenV2(onBack = pop)
                else -> Text("Home")
            }
        }

        // 1. 聚焦第 2 张搜索结果卡 → 进详情 → 返回后焦点稳驻第 2 张卡且未触发误重搜
        val card2 = hasText("乙") and hasClickAction()
        waitFor(card2)
        compose.onAllNodes(card2).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(card2 and isFocused())
        val callsBeforeLeave = scheduleCalls
        key(Key.Enter)
        waitFor(hasText("立即观看") and isFocused())

        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Search && searchReturn == null }
        waitFor(card2 and isFocused())
        compose.onAllNodes(card2).onFirst().assertIsFocused()
        assertEquals("返回已有结果搜索页不应误触发 scheduleSearch", callsBeforeLeave, scheduleCalls)

        // 2. 点击搜索页顶栏「设置」→ 进设置页 → 返回后焦点回到顶栏「设置」按钮
        val settingsBtn = hasContentDescription("设置") and hasClickAction()
        compose.onAllNodes(settingsBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(settingsBtn and isFocused())
        key(Key.Enter)
        waitFor(hasText("界面与视觉"))

        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Search && searchReturn == null }
        waitFor(settingsBtn and isFocused())
        compose.onAllNodes(settingsBtn).onFirst().assertIsFocused()
    }

    @Test
    fun detailsSimilarSameRouteAndCastPersonRoundTripRestoreExactCard() {
        val actor1 = CastMember(name = "张一", character = "主角甲")
        val actor2 = CastMember(name = "李二", character = "主角乙")
        val sim1 = movie("sim-1", "甲相似片")
        val sim2 = movie("sim-2", "乙相似片")
        val rootMovie = movie("root-m", "主详情片").copy(castMembers = listOf(actor1, actor2))
        val personWork1 = movie("pw-1", "丙代表作")
        val personWork2 = movie("pw-2", "丁代表作")

        var nav by mutableStateOf(NavState(current = Route.Details, backStack = listOf(Route.Dashboard)))
        val detailStack = ArrayDeque<DetailsUiState>()
        val detailReturnStack = ArrayDeque<DetailsReturnFocus?>()
        var detailsState by mutableStateOf(
            DetailsUiState(
                currentItem = rootMovie,
                similarItems = listOf(sim1, sim2),
            ),
        )
        var detailsReturn by mutableStateOf<DetailsReturnFocus?>(null)
        var personState by mutableStateOf<PersonDetailsState?>(null)
        var personReturn by mutableStateOf<PersonReturnFocus?>(null)

        val pop = {
            when (nav.active(true)) {
                Route.Details -> {
                    detailStack.removeLastOrNull()?.let { detailsState = it }
                    detailsReturn = detailReturnStack.removeLastOrNull()
                }
                else -> Unit
            }
            nav = nav.pop(hasServers = true, hasCurrentItem = true)
        }

        tvScreen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Details -> MediaDetailsScreen(
                    detailsState = detailsState,
                    onPlay = { _, _ -> },
                    onBack = pop,
                    onSimilarClick = { sim ->
                        detailStack.addLast(detailsState)
                        detailReturnStack.addLast(detailsReturn)
                        detailsReturn = null
                        detailsState = DetailsUiState(currentItem = sim)
                        nav = nav.push(Route.Details, true, allowSameRoute = true)
                    },
                    onPersonClick = { member ->
                        personState = PersonDetailsState(
                            member = member,
                            works = listOf(personWork1, personWork2),
                            loading = false,
                        )
                        nav = nav.push(Route.PersonDetails, true)
                    },
                    returnFocus = detailsReturn,
                    onSaveReturnFocus = { detailsReturn = it },
                    onReturnFocusConsumed = { detailsReturn = null },
                )
                Route.PersonDetails -> PersonDetailsScreen(
                    personState = personState,
                    onItemClick = { work ->
                        detailStack.addLast(detailsState)
                        detailReturnStack.addLast(detailsReturn)
                        detailsReturn = null
                        detailsState = DetailsUiState(currentItem = work)
                        nav = nav.push(Route.Details, true, allowSameRoute = true)
                    },
                    onChartWorkClick = {},
                    onBack = pop,
                    returnFocus = personReturn,
                    onSaveReturnFocus = { personReturn = it },
                    onReturnFocusConsumed = { personReturn = null },
                )
                else -> Text("Home")
            }
        }

        // 1. 同路由跳转：主详情片 → 相似影片「乙相似片」→ 返回后必须精确落焦到「乙相似片」（不得因旧 focusedRowTarget 残留停在顶部立即观看）
        waitFor(hasText("立即观看") and isFocused())
        val sim2Card = hasText("乙") and hasClickAction()
        waitFor(sim2Card)
        compose.onAllNodes(sim2Card).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(sim2Card and isFocused())
        key(Key.Enter)
        waitFor(hasText("乙相似片"))
        waitFor(hasText("立即观看") and isFocused())

        back()
        compose.waitUntil(6_000) { detailsState.currentItem?.id == rootMovie.id && detailsReturn == null }
        waitFor(sim2Card and isFocused())
        compose.onAllNodes(sim2Card).onFirst().assertIsFocused()

        // 2. 多级跳转：主详情片 → 演职员「李二」→ 代表作「丁代表作」→ 返回人物页落焦「丁代表作」→ 返回详情页落焦「李二」
        val actor2Card = hasText("李二") and hasClickAction()
        waitFor(actor2Card)
        compose.onAllNodes(actor2Card).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(actor2Card and isFocused())
        key(Key.Enter)
        assertEquals(Route.PersonDetails, nav.active(true))

        val work2Card = hasText("丁") and hasClickAction()
        waitFor(work2Card)
        compose.onAllNodes(work2Card).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(work2Card and isFocused())
        key(Key.Enter)
        assertEquals(Route.Details, nav.active(true))
        waitFor(hasText("立即观看") and isFocused())

        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.PersonDetails && personReturn == null }
        waitFor(work2Card and isFocused())
        compose.onAllNodes(work2Card).onFirst().assertIsFocused()

        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Details && detailsReturn == null }
        waitFor(actor2Card and isFocused())
        compose.onAllNodes(actor2Card).onFirst().assertIsFocused()
    }

    @Test
    fun whoIsWatchingOverlayDismissAndAddAccountReturnRestoreExactCard() {
        val acc1 = WatchAccount(id = "a1", userName = "甲账号", serverName = "客厅服")
        val acc2 = WatchAccount(id = "a2", userName = "乙账号", serverName = "书房服")
        var nav by mutableStateOf(NavState(current = Route.WhoIsWatching))
        var menuAccount by mutableStateOf<WatchAccount?>(null)
        var returnKey by mutableStateOf<String?>(null)
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = false) }

        tvScreen {
            ArkBackHandler(enabled = menuAccount != null) { menuAccount = null }
            ArkBackHandler(enabled = menuAccount == null && nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.WhoIsWatching -> {
                    WhoIsWatchingScreen(
                        accounts = listOf(acc1, acc2),
                        onAccountChosen = {},
                        onAddAccount = { nav = nav.push(Route.AddAccount, true) },
                        onAccountLongPress = { menuAccount = it },
                        hasOverlay = menuAccount != null,
                        returnFocusKey = returnKey,
                        onSaveReturnFocusKey = { returnKey = it },
                        onReturnFocusConsumed = { returnKey = null },
                    )
                    menuAccount?.let { target ->
                        AccountMenuOverlay(
                            account = target,
                            onAction = { menuAccount = null },
                            onDismiss = { menuAccount = null },
                        )
                    }
                }
                Route.AddAccount -> Text("添加账号测试页")
                else -> Text("Home")
            }
        }

        // 1. 长按第 2 个账号打开管理菜单 → 返回关闭后精确回到第 2 个账号
        val acc1Node = hasText("甲") and hasClickAction()
        val acc2Node = hasText("乙") and hasClickAction()
        waitFor(acc1Node and isFocused())
        key(Key.DirectionRight)
        waitFor(acc2Node and isFocused())
        key(Key.Menu)
        waitFor(hasText("编辑资料"))
        back()
        compose.waitUntil(6_000) { menuAccount == null }
        waitFor(acc2Node and isFocused())
        compose.onAllNodes(acc2Node).onFirst().assertIsFocused()

        // 2. 右移到「添加账号」→ 进入添加页 → 返回后精确回到「添加账号」
        val addNode = hasContentDescription("添加账号") and hasClickAction()
        key(Key.DirectionRight)
        waitFor(addNode and isFocused())
        key(Key.Enter)
        waitFor(hasText("添加账号测试页"))
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.WhoIsWatching && returnKey == null }
        waitFor(addNode and isFocused())
        compose.onAllNodes(addNode).onFirst().assertIsFocused()
        assertTrue(exists(addNode and isFocused()))
    }

    @Test
    fun homeHeroThumbResumeLibraryViewAndViewAllReturnToExactCards() {
        val heroItems = listOf(
            movie("h1", "甲推荐一"),
            movie("h2", "乙推荐二"),
            movie("h3", "丙推荐三"),
        )
        val resumeItems = listOf(movie("r1", "丁续播一"), movie("r2", "戊续播二"))
        val views = listOf(MediaLibraryView("v1", "电影库"), MediaLibraryView("v2", "动画库"))
        val sections = listOf(
            HomeLibrarySection(views[0], listOf(movie("m1", "己电影一"), movie("m2", "庚电影二"))),
        )
        var nav by mutableStateOf(NavState())
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        var heroIndex by mutableIntStateOf(0)
        var initialLanded by mutableStateOf(false)
        val listState = LazyListState()
        val rowStates = mutableMapOf<String, LazyListState>()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        tvScreen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = heroItems,
                    heroItems = heroItems,
                    resumeItems = resumeItems,
                    libraryViews = views,
                    librarySections = sections,
                    selectedTab = DashboardTab.HOME,
                    onTabSelected = {},
                    onItemClick = { item ->
                        currentDetail = item
                        nav = nav.push(Route.Details, true)
                    },
                    onLibraryViewClick = { nav = nav.push(Route.Library, true) },
                    listState = listState,
                    rowListStates = rowStates,
                    externalHeroIndex = heroIndex,
                    onHeroIndexChange = { heroIndex = it },
                    initialHeroLandedExternal = initialLanded,
                    onInitialHeroLanded = { initialLanded = true },
                    returnFocus = returnFocus,
                    onSaveReturnFocus = { returnFocus = it },
                    onReturnFocusConsumed = { returnFocus = null },
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(currentItem = currentDetail ?: heroItems[2]),
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                Route.Library -> Text("媒体库测试页")
                else -> error("意外路由: ${nav.active(true)}")
            }
        }

        // 1. Hero 第 3 张缩略图 → 进详情 → 返回后必须精确回到第 3 张（heroIndex == 2）
        compose.waitUntil(6_000) { initialLanded }
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        compose.waitUntil(6_000) { heroIndex == 2 }
        key(Key.Enter)
        waitFor(hasText("立即观看") and isFocused())
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        compose.waitUntil(6_000) { heroIndex == 2 }
        waitFor(hasText("丙") and hasClickAction() and isFocused())

        // 2. 下移到「继续观看」第 2 张卡（此时 Hero 仍半露在顶部）→ 进详情 → 返回后不得被 Hero 抢焦回顶，必须留在第 2 张续播卡
        key(Key.DirectionDown)
        waitFor(hasText("丁") and hasClickAction() and isFocused())
        key(Key.DirectionRight)
        val resume2 = hasText("戊") and hasClickAction()
        waitFor(resume2 and isFocused())
        key(Key.Enter)
        waitFor(hasText("立即观看") and isFocused())
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        waitFor(resume2 and isFocused())
        compose.onAllNodes(resume2).onFirst().assertIsFocused()

        // 3. 下移到「媒体库」第 2 张目录卡（动画库）→ 进媒体库 → 返回后精确回到「动画库」
        key(Key.DirectionDown)
        waitFor(hasText("电影库") and hasClickAction() and isFocused())
        key(Key.DirectionRight)
        val animeView = hasText("动画库") and hasClickAction()
        waitFor(animeView and isFocused())
        key(Key.Enter)
        waitFor(hasText("媒体库测试页"))
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        waitFor(animeView and isFocused())
        compose.onAllNodes(animeView).onFirst().assertIsFocused()

        // 4. 下移到分库书架并右移至末尾「查看全部」卡 → 进媒体库 → 返回后精确回到「查看全部」
        key(Key.DirectionDown)
        waitFor(hasText("己") and hasClickAction() and isFocused())
        key(Key.DirectionRight)
        waitFor(hasText("庚") and hasClickAction() and isFocused())
        key(Key.DirectionRight)
        val viewAll = hasText("查看全部") and hasClickAction()
        waitFor(viewAll and isFocused())
        key(Key.Enter)
        waitFor(hasText("媒体库测试页"))
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        waitFor(viewAll and isFocused())
        compose.onAllNodes(viewAll).onFirst().assertIsFocused()
    }

    @Test
    fun expandedGridLongPressDetailsAndDetailsEpisodeAndCrossServerReturnFocus() {
        // 1. 收藏页「全部」全屏网格 → 长按第 4 张卡 → 「进入详情页」→ 返回网格精确回到第 4 张卡 → 返回收藏页回到「全部 ›」卡
        val prefixes = listOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸", "子", "丑", "寅", "卯")
        val favCards = prefixes.mapIndexed { idx, p ->
            PersonalCard(server, movie("fav-${idx + 1}", "${p}收藏${idx + 1}"))
        }
        val favShelf = PersonalFavoritesShelf(
            servers = listOf(server),
            sections = listOf(
                PersonalFavoritesServerSection(
                    server = server,
                    rows = listOf(PersonalFavoriteTypeRow(ItemType.MOVIE, "电影", favCards)),
                ),
            ),
            loading = false,
            isMultiServer = false,
        )
        val episodes = (1..14).map { idx ->
            LibraryItem(
                id = "ep-$idx",
                name = "第${idx}集故事",
                type = ItemType.EPISODE,
                seriesId = "ser-1",
                seriesName = "测试长剧",
                parentIndexNumber = 1,
                indexNumber = idx,
            )
        }
        val seriesItem = LibraryItem(id = "ser-1", name = "测试长剧", type = ItemType.SERIES)
        val crossCandidate = CrossServerVersionCandidate(
            key = "cand-1",
            server = server,
            item = seriesItem,
            version = null,
            serverLabel = server.name,
            displayName = "4K 备选源",
            resolutionSpec = "4K",
            detailSpec = "HEVC",
        )

        var nav by mutableStateOf(NavState())
        var expandedGrid by mutableStateOf<PersonalExpandedGridTarget?>(null)
        var expandedReturnKey by mutableStateOf<String?>(null)
        var dashboardReturn by mutableStateOf<DashboardReturnFocus?>(null)
        var detailsReturn by mutableStateOf<DetailsReturnFocus?>(null)
        val favListState = LazyListState()
        val rowStates = mutableMapOf<String, LazyListState>()
        val expandedGridState = LazyGridState()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        tvScreen {
            ArkBackHandler(enabled = nav.active(true) == Route.Dashboard && expandedGrid != null) {
                expandedReturnKey = null
                expandedGrid = null
            }
            ArkBackHandler(enabled = (nav.active(true) != Route.Dashboard || expandedGrid == null) && nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = emptyList(),
                    selectedTab = DashboardTab.FAVORITES,
                    onTabSelected = {},
                    onItemClick = {},
                    personalFavoritesShelf = favShelf,
                    onPersonalClick = { nav = nav.push(Route.Details, true) },
                    personalExpandedGrid = expandedGrid,
                    personalExpandedGridCards = if (expandedGrid != null) favCards else emptyList(),
                    personalExpandedGridState = expandedGridState,
                    personalExpandedReturnCardKey = expandedReturnKey,
                    onPersonalExpandedItemClick = { card ->
                        expandedReturnKey = card.key
                        nav = nav.push(Route.Details, true)
                    },
                    onSavePersonalExpandedReturnCardKey = { expandedReturnKey = it },
                    onPersonalExpandedReturnFocusConsumed = { expandedReturnKey = null },
                    onOpenPersonalExpandedGrid = { srv, feed, type, title ->
                        expandedReturnKey = null
                        expandedGrid = PersonalExpandedGridTarget(srv, feed, type, title)
                    },
                    onClosePersonalExpandedGrid = {
                        expandedReturnKey = null
                        expandedGrid = null
                    },
                    favoritesListState = favListState,
                    rowListStates = rowStates,
                    returnFocus = dashboardReturn,
                    onSaveReturnFocus = { dashboardReturn = it },
                    onReturnFocusConsumed = { dashboardReturn = null },
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(
                        detailServer = server,
                        currentItem = seriesItem,
                        episodes = episodes,
                        crossServerVersions = listOf(crossCandidate),
                        crossServerServerCount = 1,
                    ),
                    servers = listOf(server),
                    activeServer = server,
                    onPlay = { _, _ -> nav = nav.push(Route.Player, true) },
                    onPlayEpisode = { nav = nav.push(Route.Player, true) },
                    onPlayCrossServerCandidate = { nav = nav.push(Route.Player, true) },
                    onBack = pop,
                    returnFocus = detailsReturn,
                    onSaveReturnFocus = { detailsReturn = it },
                    onReturnFocusConsumed = { detailsReturn = null },
                )
                Route.Player -> Text("播放器测试页")
                else -> error("意外路由: ${nav.active(true)}")
            }
        }

        // 在收藏页打开行末「全部 ›」
        val firstFav = hasText("甲") and hasClickAction()
        waitFor(firstFav)
        compose.onAllNodes(firstFav).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        repeat(12) { key(Key.DirectionRight) }
        val viewAllCard = hasText("全部 ›") and hasClickAction()
        waitFor(viewAllCard and isFocused())
        key(Key.Enter)
        waitFor(hasText("电影"))

        // 全屏网格内长按第 4 张卡（丁）→ 进入详情页 → 在详情页内验证选集第 5 集起播返回 + 跨服版本起播返回
        val card4 = hasText("丁") and hasClickAction()
        waitFor(firstFav and isFocused())
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        waitFor(card4 and isFocused())
        key(Key.Menu)
        waitFor(hasText("立即观看") and hasClickAction() and isFocused())
        key(Key.DirectionDown)
        val openDetailsRow = hasText("进入详情页") and hasClickAction()
        waitFor(openDetailsRow and isFocused())
        key(Key.Enter)
        waitFor(hasText("立即观看") and isFocused())

        // 2. 详情页选集第 5 集起播 → 播放器 → 返回后精确落焦第 5 集（E5）
        val ep5Card = hasText("E5") and hasClickAction()
        key(Key.DirectionDown)
        waitFor(hasText("E1") and hasClickAction() and isFocused())
        repeat(4) { key(Key.DirectionRight) }
        waitFor(ep5Card and isFocused())
        key(Key.Enter)
        waitFor(hasText("播放器测试页"))
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Details && detailsReturn == null }
        waitFor(ep5Card and isFocused())
        compose.onAllNodes(ep5Card).onFirst().assertIsFocused()

        // 3. 详情页点击「搜索其它版本」→ 选候选源起播 → 返回后精确落焦「搜索其它版本」按钮
        val crossBtn = hasContentDescription("搜索其它版本") and hasClickAction()
        compose.onAllNodes(crossBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(crossBtn and isFocused())
        key(Key.Enter)
        val candRow = hasText(server.name) and hasClickAction()
        waitFor(candRow and isFocused())
        key(Key.Enter)
        waitFor(hasText("播放器测试页"))
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Details && detailsReturn == null }
        waitFor(crossBtn and isFocused())
        compose.onAllNodes(crossBtn).onFirst().assertIsFocused()

        // 4. 从详情页返回全屏网格：必须回到长按的第 4 张卡（丁），再按返回关闭网格：必须回到「全部 ›」
        back()
        compose.waitUntil(6_000) { nav.active(true) == Route.Dashboard && expandedReturnKey == null }
        waitFor(card4 and isFocused())
        compose.onAllNodes(card4).onFirst().assertIsFocused()

        back()
        compose.waitUntil(6_000) { expandedGrid == null && dashboardReturn == null }
        waitFor(viewAllCard and isFocused())
        compose.onAllNodes(viewAllCard).onFirst().assertIsFocused()
    }

    @Test
    fun settingsBackupQrOverlayAndServerPickerReturnRestoreExactTrigger() {
        // 1. 设置页「扫码导出备份」弹窗关闭后精确回到「扫码导出备份」行
        var pickerNav by mutableStateOf(NavState(current = Route.Settings))
        var pickerReturnKey by mutableStateOf<String?>(null)
        val pop = { pickerNav = pickerNav.pop(hasServers = true, hasCurrentItem = false) }

        tvScreen {
            ArkBackHandler(enabled = pickerNav.canHandleBack(true), onBack = pop)
            when (pickerNav.active(true)) {
                Route.Settings -> SettingsScreenV2(
                    onBack = pop,
                    onProvideExportSnapshot = { "{}" },
                    onConfirmRestoreData = { Result.success(BackupManager.BackupResult("ok", 0, 0)) },
                )
                Route.ServerPicker -> ServerPickerScreen(
                    servers = listOf(server),
                    onServerPicked = {},
                    onOpenSettings = { pickerNav = pickerNav.push(Route.Settings, true) },
                    returnFocusKey = pickerReturnKey,
                    onSaveReturnFocusKey = { pickerReturnKey = it },
                    onReturnFocusConsumed = { pickerReturnKey = null },
                )
                Route.AddAccount -> AddAccountScreen(
                    loginLoading = false,
                    loginError = null,
                    onAdd = { _, _, _ -> },
                    onLogin = { _, _, _, _, _ -> },
                    onDone = {},
                    onConfirmRestoreData = { Result.success(BackupManager.BackupResult("ok", 0, 0)) },
                )
                else -> Text("Other")
            }
        }

        val dataRail = hasText("数据与关于") and hasClickAction()
        waitFor(dataRail)
        compose.onAllNodes(dataRail).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(dataRail and isFocused())
        val exportQrRow = hasText("扫码导出备份") and hasClickAction()
        waitFor(exportQrRow)
        compose.onAllNodes(exportQrRow).onFirst().performScrollTo()
        compose.onAllNodes(exportQrRow).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(exportQrRow and isFocused())
        key(Key.Enter)
        waitFor(hasText("下载备份"))
        back()
        compose.waitUntil(6_000) { !exists(hasText("下载备份")) }
        waitFor(exportQrRow and isFocused())
        compose.onAllNodes(exportQrRow).onFirst().assertIsFocused()

        // 2. 服务器选择页点击右上角「设置」→ 进设置页 → 返回后精确回到「设置」按钮（而非底部「添加服务器」）
        compose.runOnIdle { pickerNav = NavState(current = Route.ServerPicker) }
        val pickerSettingsBtn = hasText("设置") and hasClickAction()
        waitFor(pickerSettingsBtn)
        compose.onAllNodes(pickerSettingsBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(pickerSettingsBtn and isFocused())
        key(Key.Enter)
        waitFor(hasText("界面与视觉"))
        back()
        compose.waitUntil(6_000) { pickerNav.active(true) == Route.ServerPicker && pickerReturnKey == null }
        waitFor(pickerSettingsBtn and isFocused())
        compose.onAllNodes(pickerSettingsBtn).onFirst().assertIsFocused()

        // 3. 添加账号页点击「恢复备份」打开二维码弹窗 → 返回关闭后精确回到「恢复备份」按钮（而非顶部服务器地址框）
        compose.runOnIdle { pickerNav = NavState(current = Route.AddAccount) }
        val addRestoreBtn = hasText("恢复备份") and hasClickAction()
        waitFor(addRestoreBtn)
        compose.onAllNodes(addRestoreBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(addRestoreBtn and isFocused())
        key(Key.Enter)
        waitFor(hasText("手机扫码上传备份"))
        back()
        compose.waitUntil(6_000) { !exists(hasText("手机扫码上传备份")) }
        waitFor(addRestoreBtn and isFocused())
        compose.onAllNodes(addRestoreBtn).onFirst().assertIsFocused()
    }

    @Test
    fun tvOverlaysFocusIsolationAndBackHandling() {
        val route1 = ServerRoute(id = "r1", name = "备用线路", url = "http://192.168.1.99:8096")
        val testAccount = WatchAccount(
            id = "acc-1",
            userName = "测试员",
            serverName = "主服",
            serverType = ServerType.JELLYFIN,
            baseUrl = server.baseUrl,
            defaultBaseUrl = server.baseUrl,
            routes = listOf(route1),
        )
        var mode by mutableIntStateOf(0) // 0=AccountMenu, 1=ServerRoute, 2=PersonBio
        var menuDismissed by mutableStateOf(false)
        var routeOverlayDismissed by mutableStateOf(false)
        var openedFilmographyWork by mutableStateOf<String?>(null)

        val person = CastMember(name = "张译", character = "主演")
        val work1 = movie("w-bio-1", "隐藏作品一")
        val personState = PersonDetailsState(
            member = person,
            biography = "这是一段用于测试 TV 端演职员全屏传记弹窗焦点隔离与遥控器上下键滚动的超长简介文本。".repeat(16),
            works = listOf(work1),
            loading = false,
        )

        tvScreen {
            when (mode) {
                0 -> {
                    ArkBackHandler(enabled = !menuDismissed) { menuDismissed = true }
                    if (!menuDismissed) {
                        AccountMenuOverlay(
                            account = testAccount,
                            onAction = {},
                            onDismiss = { menuDismissed = true },
                        )
                    }
                }
                1 -> {
                    ArkBackHandler(enabled = !routeOverlayDismissed) { routeOverlayDismissed = true }
                    if (!routeOverlayDismissed) {
                        AccountServerRouteOverlay(
                            account = testAccount,
                            onSelectRoute = {},
                            onAddRoute = { _, _ -> },
                            onUpdateRoute = { _, _, _ -> },
                            onDeleteRoute = {},
                            onDismiss = { routeOverlayDismissed = true },
                        )
                    }
                }
                else -> PersonDetailsScreen(
                    personState = personState,
                    onItemClick = { openedFilmographyWork = it.id },
                    onChartWorkClick = {},
                    onBack = {},
                )
            }
        }

        // 1. 账号操作菜单：点「移除账号」进二次确认 → 按返回仅取消确认并回到「移除账号」，不关闭整页菜单
        val removeBtn = hasText("移除账号") and hasClickAction()
        waitFor(removeBtn)
        compose.onAllNodes(removeBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(removeBtn and isFocused())
        key(Key.Enter)
        waitFor(hasText("确认移除"))
        back()
        compose.waitUntil(6_000) { !exists(hasText("确认移除")) }
        assertEquals("取消移除确认不应直接关闭账号菜单", false, menuDismissed)
        waitFor(removeBtn and isFocused())
        compose.onAllNodes(removeBtn).onFirst().assertIsFocused()

        // 2. 服务器线路浮层：长按「备用线路」打开子菜单 → 方向键不穿透底层 → 按返回仅关子菜单且回焦「备用线路」
        compose.runOnIdle { mode = 1 }
        val backupRouteBtn = hasText("备用线路") and hasClickAction()
        waitFor(backupRouteBtn)
        compose.onAllNodes(backupRouteBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(backupRouteBtn and isFocused())
        compose.onAllNodes(backupRouteBtn).onFirst().performSemanticsAction(SemanticsActions.OnLongClick)
        val editRouteRow = hasText("编辑") and hasClickAction()
        waitFor(editRouteRow and isFocused())
        key(Key.DirectionLeft)
        key(Key.DirectionUp)
        compose.waitForIdle()
        // 焦点仍被隔离在子菜单内（编辑行保持焦点）
        compose.onAllNodes(editRouteRow).onFirst().assertIsFocused()
        back()
        compose.waitUntil(6_000) { !exists(hasText("编辑")) }
        assertEquals("关闭线路子菜单不应退出整页线路管理", false, routeOverlayDismissed)
        waitFor(backupRouteBtn and isFocused())
        compose.onAllNodes(backupRouteBtn).onFirst().assertIsFocused()

        // 3. 演职员全屏传记浮层：打开后按方向键与确认键绝不可触发底层作品卡片，返回后正常恢复
        compose.runOnIdle { mode = 2 }
        val bioPreview = hasText("这是一段用于测试", substring = true) and hasClickAction()
        waitFor(bioPreview)
        compose.onAllNodes(bioPreview).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(bioPreview and isFocused())
        key(Key.Enter)
        compose.waitForIdle()
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        key(Key.Enter)
        compose.waitForIdle()
        assertEquals("传记浮层打开期间方向键/确认键不应误触底层作品", null, openedFilmographyWork)
        back()
        waitFor(bioPreview and isFocused())
    }

    @Test
    fun tvMultiServerHistoryAndFavoritesTitlesStayUnclippedAndRetryKeepsFocus() {
        val srv1 = MediaServer(id = "h1", name = "家庭NAS", baseUrl = "http://nas1.local:8096", type = ServerType.JELLYFIN)
        val srv2 = MediaServer(id = "h2", name = "云端Emby", baseUrl = "http://emby2.local:8096", type = ServerType.EMBY)
        val srv3 = MediaServer(id = "h3", name = "朋友媒体库", baseUrl = "http://friend3.local:8096", type = ServerType.JELLYFIN)
        val srv4 = MediaServer(id = "h4", name = "离线节点", baseUrl = "http://offline4.local:8096", type = ServerType.JELLYFIN)
        val now = System.currentTimeMillis()
        fun resumeMovie(id: String, name: String, offsetMs: Long) = LibraryItem(
            id = id,
            name = name,
            type = ItemType.MOVIE,
            year = 2025,
            runTicks = 60_000_000_000L,
            playbackPositionTicks = 24_000_000_000L,
            lastPlayedMs = now - offsetMs,
        )

        var selectedTab by mutableStateOf(DashboardTab.HISTORY)
        var retryingSrv4 by mutableStateOf(false)
        var retryClicks by mutableIntStateOf(0)
        val historyListState = LazyListState()
        val favListState = LazyListState()

        val favShelf = PersonalFavoritesShelf(
            servers = listOf(srv1, srv2),
            sections = listOf(
                PersonalFavoritesServerSection(
                    server = srv1,
                    rows = listOf(
                        PersonalFavoriteTypeRow(ItemType.MOVIE, "电影", listOf(PersonalCard(srv1, movie("fm1", "甲星际")))),
                        PersonalFavoriteTypeRow(ItemType.SERIES, "剧集", listOf(PersonalCard(srv1, LibraryItem("fs1", "乙剧集", ItemType.SERIES)))),
                    ),
                ),
                PersonalFavoritesServerSection(
                    server = srv2,
                    rows = listOf(
                        PersonalFavoriteTypeRow(ItemType.MOVIE, "电影", listOf(PersonalCard(srv2, movie("fm2", "丙星际")))),
                        PersonalFavoriteTypeRow(ItemType.SERIES, "剧集", listOf(PersonalCard(srv2, LibraryItem("fs2", "丁剧集", ItemType.SERIES)))),
                    ),
                ),
            ),
            loading = false,
            isMultiServer = true,
        )

        tvScreen {
            val historyShelf = PersonalHistoryShelf(
                servers = listOf(srv1, srv2, srv3, srv4),
                sections = listOf(
                    PersonalHistoryServerSection(srv1, listOf(PersonalCard(srv1, resumeMovie("r1", "甲续播", 0L)), PersonalCard(srv1, resumeMovie("r1b", "乙续播", 1000L)))),
                    PersonalHistoryServerSection(srv2, listOf(PersonalCard(srv2, resumeMovie("r2", "丙续播", 2000L)), PersonalCard(srv2, resumeMovie("r2b", "丁续播", 3000L)))),
                    PersonalHistoryServerSection(srv3, listOf(PersonalCard(srv3, resumeMovie("r3", "戊续播", 4000L)), PersonalCard(srv3, resumeMovie("r3b", "己续播", 5000L)))),
                    PersonalHistoryServerSection(srv4, errorMessage = "连接超时", retrying = retryingSrv4),
                ),
                loading = false,
                isMultiServer = true,
            )
            DashboardScreen(
                items = emptyList(),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                onItemClick = {},
                personalHistoryShelf = historyShelf,
                personalFavoritesShelf = favShelf,
                onRetryHistoryServer = {
                    retryClicks++
                    retryingSrv4 = true
                },
                historyListState = historyListState,
                favoritesListState = favListState,
            )
        }

        fun assertHeaderUnclipped(label: String, topBarBottom: Float, minYExclusive: Float? = null): Float {
            waitFor(hasText(label))
            val nodes = compose.onAllNodes(hasText(label)).fetchSemanticsNodes()
            val node = if (minYExclusive != null) {
                nodes.firstOrNull { it.positionInRoot.y > minYExclusive }
                    ?: error("在 y>$minYExclusive 下未找到标题「$label」: ${nodes.map { it.positionInRoot.y }}")
            } else {
                nodes.first()
            }
            val posTop = node.positionInRoot.y
            val bounds = node.boundsInRoot
            val fullHeight = node.size.height.toFloat()
            assertTrue(
                "标题「$label」应完整位于顶栏下方，实测 posTop=$posTop topBarBottom=$topBarBottom",
                posTop >= topBarBottom + 4f,
            )
            assertTrue(
                "标题「$label」顶部被列表容器裁切，实测 posTop=$posTop boundsTop=${bounds.top}",
                bounds.top - posTop <= 1.5f,
            )
            assertTrue(
                "标题「$label」可视高度被裁切，实测 visibleH=${bounds.height} fullH=$fullHeight",
                bounds.height >= fullHeight - 2f && fullHeight > 0f,
            )
            return posTop
        }

        fun waitListSettled(state: LazyListState) {
            compose.waitUntil(5_000) { !state.isScrollInProgress }
            compose.waitForIdle()
            compose.waitUntil(5_000) { !state.isScrollInProgress }
        }

        val topBarHistory = hasText("历史") and hasClickAction()
        waitFor(topBarHistory)
        val topBarBottom = compose.onAllNodes(topBarHistory).onFirst().fetchSemanticsNode().boundsInRoot.bottom

        // 1. 多服历史：依次向下翻页 4 个服务器，每一行标题必须完整展示且不被顶栏/列表裁切
        val card1 = hasText("甲") and hasClickAction()
        val card2 = hasText("丙") and hasClickAction()
        val card3 = hasText("戊") and hasClickAction()
        val retryBtn = hasText("重试") and hasClickAction()
        val retryingBtn = hasText("重试中…") and hasClickAction()

        waitFor(card1)
        compose.onAllNodes(card1).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(card1 and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("家庭NAS", topBarBottom)

        key(Key.DirectionDown)
        waitFor(card2 and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("云端Emby", topBarBottom)

        key(Key.DirectionDown)
        waitFor(card3 and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("朋友媒体库", topBarBottom)

        key(Key.DirectionDown)
        waitFor(retryBtn and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("离线节点", topBarBottom)

        // 2. 超时服重试按钮：左右键不得逃逸到顶栏；点击进入 retrying 状态后焦点不丢失
        key(Key.DirectionLeft)
        compose.waitForIdle()
        compose.onAllNodes(retryBtn).onFirst().assertIsFocused()
        key(Key.DirectionRight)
        compose.waitForIdle()
        compose.onAllNodes(retryBtn).onFirst().assertIsFocused()
        key(Key.Enter)
        waitFor(retryingBtn and isFocused())
        assertEquals(1, retryClicks)
        compose.runOnIdle { retryingSrv4 = false }
        waitFor(retryBtn and isFocused())

        // 3. 反向向上翻页回到第 3 → 第 2 → 第 1 个服务器，标题同样不得被遮挡或裁切
        key(Key.DirectionUp)
        waitFor(card3 and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("朋友媒体库", topBarBottom)

        key(Key.DirectionUp)
        waitFor(card2 and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("云端Emby", topBarBottom)

        key(Key.DirectionUp)
        waitFor(card1 and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("家庭NAS", topBarBottom)

        // 4. 滚离首行后回到顶栏，按向下键必须自动滚回首行并正确落焦且标题完整
        key(Key.DirectionDown)
        waitFor(card2 and isFocused())
        key(Key.DirectionDown)
        waitFor(card3 and isFocused())
        waitListSettled(historyListState)
        compose.onAllNodes(topBarHistory).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(topBarHistory and isFocused())
        key(Key.DirectionDown)
        waitFor(card1 and isFocused())
        waitListSettled(historyListState)
        assertHeaderUnclipped("家庭NAS", topBarBottom)

        // 5. 多服收藏：上下翻页跨服务器与子类型，服务器名 + 「电影/剧集」子标题均不得被遮挡或裁切
        compose.runOnIdle { selectedTab = DashboardTab.FAVORITES }
        val fav1 = hasText("甲") and hasClickAction()
        val fav2 = hasText("乙") and hasClickAction()
        val fav3 = hasText("丙") and hasClickAction()
        val fav4 = hasText("丁") and hasClickAction()

        waitFor(fav1)
        compose.onAllNodes(fav1).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(fav1 and isFocused())
        waitListSettled(favListState)
        val srv1FavY = assertHeaderUnclipped("家庭NAS", topBarBottom)
        assertHeaderUnclipped("电影", topBarBottom, minYExclusive = srv1FavY)

        key(Key.DirectionDown)
        waitFor(fav2 and isFocused())
        waitListSettled(favListState)
        assertHeaderUnclipped("剧集", topBarBottom)

        key(Key.DirectionDown)
        waitFor(fav3 and isFocused())
        waitListSettled(favListState)
        val srv2FavY = assertHeaderUnclipped("云端Emby", topBarBottom)
        assertHeaderUnclipped("电影", topBarBottom, minYExclusive = srv2FavY)

        key(Key.DirectionDown)
        waitFor(fav4 and isFocused())
        waitListSettled(favListState)
        assertHeaderUnclipped("剧集", topBarBottom)

        key(Key.DirectionUp)
        waitFor(fav3 and isFocused())
        waitListSettled(favListState)
        val srv2FavBackY = assertHeaderUnclipped("云端Emby", topBarBottom)
        assertHeaderUnclipped("电影", topBarBottom, minYExclusive = srv2FavBackY)

        key(Key.DirectionUp)
        waitFor(fav2 and isFocused())
        waitListSettled(favListState)
        assertHeaderUnclipped("剧集", topBarBottom)

        key(Key.DirectionUp)
        waitFor(fav1 and isFocused())
        waitListSettled(favListState)
        val srv1FavBackY = assertHeaderUnclipped("家庭NAS", topBarBottom)
        assertHeaderUnclipped("电影", topBarBottom, minYExclusive = srv1FavBackY)
    }
}
