package app.cineark.tv.feature.home

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.app.NavState
import app.cineark.tv.app.Route
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowHeroThumbStrip
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.state.DashboardTab

/** 首页列表分支双端回归：覆盖隐藏推荐首行、TV 初始落焦/顶栏往返/多行上下跳转与回顶、手机滚动与底栏切换及返原卡。 */
@OptIn(ExperimentalTestApi::class)
class DashboardHomeRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val tv = clientPlatform.isTv
    private var showHeroThumbStrip = false
    private val host = object : ArkBackHandlerHost {
        @Composable override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun screen(content: @Composable () -> Unit) {
        if (tv) {
            InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        }
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(tv) {
                if (tv) inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(tv, windowWidthDp = config.screenWidthDp, windowHeightDp = config.screenHeightDp)
            showHeroThumbStrip = resolveShouldShowHeroThumbStrip(profile)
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
            throw AssertionError(
                "找不到 ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    /** 最后一行可能已预加载却仍在屏幕外。滑到列表底部，避开底部导航再点卡片。 */
    private fun tapLastSectionCard(state: LazyListState, card: SemanticsMatcher) {
        var swipes = 0
        while (state.canScrollForward && swipes++ < 6) {
            compose.onRoot().performTouchInput {
                swipe(Offset(center.x, height * 0.72f), Offset(center.x, height * 0.22f), 450)
            }
            compose.waitUntil(5000) { !state.isScrollInProgress }
        }
        waitFor(card)
        compose.onNode(card).assertIsDisplayed().performTouchInput { click() }
    }

    private fun cardMatcher(prefix: String): SemanticsMatcher = hasText(prefix) and hasClickAction()

    private fun scrollMobileUntil(matcher: SemanticsMatcher, maxSwipes: Int = 10) {
        repeat(maxSwipes) {
            if (exists(matcher)) return
            compose.onRoot().performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        waitFor(matcher)
    }

    private fun movie(id: String, name: String) = LibraryItem(id = id, name = name, type = ItemType.MOVIE)

    private fun series(id: String, name: String) = LibraryItem(id = id, name = name, type = ItemType.SERIES)

    @Test
    fun hiddenRecommendationsFocusesFirstBodyRowAndReturnsToOriginalCard() {
        val m1 = movie("m1", "甲电影一")
        val m2 = movie("m2", "乙电影二")
        val s1 = series("s1", "丙剧集一")
        val s2 = series("s2", "丁剧集二")
        val sections = listOf(
            HomeLibrarySection(MediaLibraryView("v1", "电影库"), listOf(m1, m2)),
            HomeLibrarySection(MediaLibraryView("v2", "剧集库"), listOf(s1, s2)),
        )
        var nav by mutableStateOf(NavState())
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        val listState = LazyListState()
        val rowListStates = mutableMapOf<String, LazyListState>()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        screen {
            BackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = emptyList(),
                    heroItems = listOf(m1),
                    hideHomeRecommendations = true,
                    librarySections = sections,
                    selectedTab = DashboardTab.HOME,
                    onTabSelected = {},
                    listState = listState,
                    rowListStates = rowListStates,
                    returnFocus = returnFocus,
                    onSaveReturnFocus = { returnFocus = it },
                    onReturnFocusConsumed = { returnFocus = null },
                    onItemClick = { item ->
                        currentDetail = item
                        nav = nav.push(Route.Details, true)
                    },
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(currentItem = currentDetail ?: s2),
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                else -> error("意外路由")
            }
        }

        waitFor(hasText("电影库"))
        compose.runOnIdle {
            assertEquals("sec_v1", listState.layoutInfo.visibleItemsInfo.first().key)
        }

        if (tv) {
            val homeTab = hasText("首页") and hasClickAction()
            waitFor(homeTab)
            compose.onAllNodes(homeTab).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            compose.onAllNodes(homeTab).onFirst().assertIsFocused()

            // 隐藏推荐时，顶栏下移直接落焦到首个正文分区的第 1 张卡，上移回到顶栏。
            key(Key.DirectionDown)
            waitFor(cardMatcher("甲") and isFocused())
            key(Key.DirectionUp)
            waitFor(hasText("首页") and isFocused())

            // 从首行跨行进入第 2 分区第 2 张卡并打开详情。
            key(Key.DirectionDown)
            waitFor(cardMatcher("甲") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("丙") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.Enter)
        } else {
            val targetCard = cardMatcher("丁")
            scrollMobileUntil(targetCard)
            compose.onAllNodes(targetCard).onFirst().performTouchInput { click() }
        }

        waitFor(hasText("丁剧集二"))
        compose.runOnIdle {
            assertEquals(Route.Details, nav.current)
            assertEquals(DashboardReturnFocus("sec_v2", "s2", 1), returnFocus)
        }

        back()
        compose.waitUntil(5000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        compose.waitUntil(5000) {
            listState.layoutInfo.visibleItemsInfo.any { it.key == "sec_v2" }
        }
        compose.runOnIdle {
            val secRow = rowListStates["sec_v2"]
            assertNotNull(secRow)
            assertTrue(secRow!!.layoutInfo.visibleItemsInfo.any { it.index == 1 })
        }

        if (tv) {
            waitFor(cardMatcher("丁") and isFocused())
        } else {
            val restoredCard = cardMatcher("丁")
            waitFor(restoredCard)
            compose.onAllNodes(restoredCard).onFirst().performTouchInput { click() }
            waitFor(hasText("丁剧集二"))
            compose.runOnIdle { assertEquals("s2", currentDetail?.id) }
        }
    }

    @Test
    fun homeHeroInitialFocusTopBarRoundTripMultiRowNavAndBackToHero() {
        val h1 = movie("h1", "推荐首片")
        val h2 = movie("h2", "精选次片")
        val r1 = movie("r1", "续播影片")
        val v1 = MediaLibraryView("lv1", "影视库")
        val m1 = movie("m1", "甲电影一")
        val s1 = series("s1", "丙剧集一")
        val sections = listOf(
            HomeLibrarySection(MediaLibraryView("v1", "电影库"), listOf(m1)),
            HomeLibrarySection(MediaLibraryView("v2", "剧集库"), listOf(s1)),
        )
        val listState = LazyListState()
        var heroIndex by mutableIntStateOf(0)
        var initialLanded by mutableStateOf(false)
        var savedFocus: DashboardReturnFocus? = null
        var restoring by mutableStateOf<DashboardReturnFocus?>(null)
        var settingsOpen by mutableStateOf(false)
        val clicked = mutableListOf<String>()

        screen {
            if (settingsOpen) {
                BackHandler {
                    restoring = savedFocus
                    settingsOpen = false
                }
                androidx.compose.material3.Text("设置测试页")
                return@screen
            }
            DashboardScreen(
                items = listOf(h1, h2),
                heroItems = listOf(h1, h2),
                accountLabel = "家庭影院",
                onSettingsClick = { settingsOpen = true },
                returnFocus = restoring,
                onReturnFocusConsumed = { restoring = null },
                resumeItems = listOf(r1),
                libraryViews = listOf(v1),
                librarySections = sections,
                selectedTab = DashboardTab.HOME,
                onTabSelected = {},
                listState = listState,
                externalHeroIndex = heroIndex,
                onHeroIndexChange = { heroIndex = it },
                initialHeroLandedExternal = initialLanded,
                onInitialHeroLanded = { initialLanded = true },
                onSaveReturnFocus = { savedFocus = it },
                onItemClick = { clicked += it.id },
            )
        }

        compose.waitUntil(5000) {
            listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key == DASHBOARD_RETURN_HERO_SECTION
        }

        val resumeCard = SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        if (tv) {
            compose.waitUntil(5000) { initialLanded }
            waitFor(isFocused())

            // Hero ↔ 顶栏往返。
            key(Key.DirectionUp)
            waitFor(hasText("首页") and isFocused())
            key(Key.DirectionDown)
            waitFor(isFocused())
            compose.runOnIdle { assertEquals(0, listState.firstVisibleItemIndex) }

            // 连续向下贯穿全部正文行：Hero → 续播 → 媒体库入口 → 电影库 → 剧集库。
            key(Key.DirectionDown)
            waitFor(resumeCard and isFocused())
            key(Key.DirectionDown)
            waitFor(hasText("影视库") and hasClickAction() and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("甲") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("丙") and isFocused())

            // 连续向上回到 Hero（验证 navigateUpToHero 任务启动与回顶焦点）。
            key(Key.DirectionUp)
            waitFor(cardMatcher("甲") and isFocused())
            key(Key.DirectionUp)
            waitFor(hasText("影视库") and hasClickAction() and isFocused())
            key(Key.DirectionUp)
            waitFor(resumeCard and isFocused())
            key(Key.DirectionUp)
            compose.waitUntil(5000) { listState.firstVisibleItemIndex == 0 }
            waitFor(isFocused())

            // 再次下移到正文后按返回键，二段式回顶至 Hero。
            key(Key.DirectionDown)
            waitFor(resumeCard and isFocused())
            back()
            compose.waitUntil(5000) { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
            waitFor(isFocused())
        } else {
            val hub = hasText("影库") and hasClickAction()
            val settings = hasText("设置") and hasClickAction()
            waitFor(hub)
            waitFor(settings)
            val second = if (showHeroThumbStrip) cardMatcher("精") else hasContentDescription("推荐海报 2/2")
            waitFor(second)
            compose.onNode(second).performTouchInput { click() }
            compose.waitUntil(5000) { heroIndex == 1 }
            if (showHeroThumbStrip) {
                waitFor(hasText("精选次片"))
            } else {
                compose.onNode(second).assertIsSelected()
            }

            // 首页顶栏已移除。滚动后底部导航仍可打开设置，返回时保留正文位置。
            compose.onRoot().performTouchInput {
                swipe(center, center - Offset(0f, height * 0.28f), durationMillis = 600)
            }
            compose.onNode(hub).assertIsDisplayed()
            compose.onNode(settings).assertIsDisplayed()
            compose.waitUntil(5000) { !listState.isScrollInProgress }
            val position = compose.runOnIdle {
                assertTrue(listState.canScrollBackward)
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }
            compose.onNode(settings).performTouchInput { click() }
            waitFor(hasText("设置测试页"))
            back()
            waitFor(hub)
            compose.runOnIdle {
                assertEquals(null, restoring)
                assertEquals(position, listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset)
            }
            tapLastSectionCard(listState, cardMatcher("丙"))
            compose.runOnIdle {
                assertEquals(listOf("s1"), clicked)
                assertEquals(DashboardReturnFocus("sec_v2", "s1", 0), savedFocus)
            }
            back()
            compose.waitUntil(5000) { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
            waitFor(hub)
            compose.onNode(second).assertIsDisplayed()
        }
    }

    @Test
    fun homeAndFavoritesTabSwitchWorksAcrossTopBarAndMobileBottomBar() {
        val homeMovie = movie("hm1", "首推荐片")
        val secMovie = movie("sm1", "乙首页片")
        val favMovie = movie("fm1", "甲收藏片")
        val homeSections = listOf(HomeLibrarySection(MediaLibraryView("v1", "电影库"), listOf(secMovie)))
        var selectedTab by mutableStateOf(DashboardTab.HOME)
        val homeListState = LazyListState()
        val favListState = LazyListState()
        var initialLanded by mutableStateOf(false)

        screen {
            DashboardScreen(
                items = if (selectedTab == DashboardTab.FAVORITES) listOf(favMovie) else listOf(homeMovie),
                heroItems = listOf(homeMovie),
                librarySections = homeSections,
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                onItemClick = {},
                listState = homeListState,
                favoritesListState = favListState,
                initialHeroLandedExternal = initialLanded,
                onInitialHeroLanded = { initialLanded = true },
            )
        }

        if (tv) {
            compose.waitUntil(5000) { initialLanded }
            key(Key.DirectionUp)
            waitFor(hasText("首页") and isFocused())
            key(Key.DirectionRight)
            waitFor(hasText("影库") and isFocused())
            key(Key.Enter)
            compose.waitUntil(5000) { selectedTab == DashboardTab.HISTORY }

            // 影库二级子栏：观看记录 → 媒体库 → 收藏
            key(Key.DirectionDown)
            waitFor(hasText("观看记录") and isFocused())
            key(Key.DirectionRight)
            waitFor(hasText("媒体库") and isFocused())
            key(Key.DirectionRight)
            waitFor(hasText("收藏") and isFocused())
            key(Key.Enter)
            compose.waitUntil(5000) { selectedTab == DashboardTab.FAVORITES }
            waitFor(cardMatcher("甲"))

            key(Key.DirectionDown)
            waitFor(cardMatcher("甲") and isFocused())
            key(Key.DirectionUp)
            waitFor(hasText("收藏") and isFocused())
            key(Key.DirectionUp)
            waitFor(hasText("影库") and isFocused())
            key(Key.DirectionLeft)
            waitFor(hasText("首页") and isFocused())
            key(Key.Enter)
            compose.waitUntil(5000) { selectedTab == DashboardTab.HOME }
            compose.waitUntil(5000) {
                homeListState.layoutInfo.visibleItemsInfo.firstOrNull()?.key == DASHBOARD_RETURN_HERO_SECTION
            }
        } else {
            val hub = hasText("影库") and hasClickAction()
            waitFor(hub)
            compose.onNode(hub).performTouchInput { click() }
            compose.waitUntil(5000) { selectedTab == DashboardTab.HISTORY }
            waitFor(hasText("观看记录") and hasClickAction())
            val favTab = hasText("收藏") and hasClickAction()
            waitFor(favTab)
            compose.onAllNodes(favTab).onFirst().performTouchInput { click() }
            compose.waitUntil(5000) { selectedTab == DashboardTab.FAVORITES }
            waitFor(cardMatcher("甲"))

            val homeTab = hasText("首页") and hasClickAction()
            waitFor(homeTab)
            compose.onAllNodes(homeTab).onFirst().performTouchInput { click() }
            compose.waitUntil(5000) { selectedTab == DashboardTab.HOME }
            scrollMobileUntil(cardMatcher("乙"))
        }
    }

    @Test
    fun homeReturnToNonHeroSectionAfterDetailPreservesScrollPositionAndCardFocus() {
        val h1 = movie("h1", "推荐首片")
        val r1 = movie("r1", "续播影片")
        val m1 = movie("m1", "甲电影一")
        val m2 = movie("m2", "乙电影二")
        val s1 = series("s1", "丙剧集一")
        val s2 = series("s2", "丁剧集二")
        val sections = listOf(
            HomeLibrarySection(MediaLibraryView("v1", "电影库"), listOf(m1, m2)),
            HomeLibrarySection(MediaLibraryView("v2", "剧集库"), listOf(s1, s2)),
        )
        var nav by mutableStateOf(NavState())
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        var initialLanded by mutableStateOf(false)
        val listState = LazyListState()
        val rowListStates = mutableMapOf<String, LazyListState>()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        screen {
            BackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = listOf(h1),
                    heroItems = listOf(h1),
                    resumeItems = listOf(r1),
                    librarySections = sections,
                    selectedTab = DashboardTab.HOME,
                    onTabSelected = {},
                    listState = listState,
                    rowListStates = rowListStates,
                    initialHeroLandedExternal = initialLanded,
                    onInitialHeroLanded = { initialLanded = true },
                    returnFocus = returnFocus,
                    onSaveReturnFocus = { returnFocus = it },
                    onReturnFocusConsumed = { returnFocus = null },
                    onItemClick = { item ->
                        currentDetail = item
                        nav = nav.push(Route.Details, true)
                    },
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(currentItem = currentDetail ?: s2),
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                else -> error("意外路由")
            }
        }

        if (tv) {
            compose.waitUntil(5000) { initialLanded }
            key(Key.DirectionDown)
            waitFor(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("甲") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("丙") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.Enter)
        } else {
            tapLastSectionCard(listState, cardMatcher("丁"))
            compose.runOnIdle { assertEquals(s2.id, currentDetail?.id) }
        }

        waitFor(hasText("丁剧集二"))
        compose.runOnIdle {
            assertEquals(DashboardReturnFocus("sec_v2", "s2", 1), returnFocus)
        }

        back()
        compose.waitUntil(5000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        compose.waitUntil(5000) {
            listState.layoutInfo.visibleItemsInfo.any { it.key == "sec_v2" }
        }
        compose.runOnIdle {
            assertTrue(listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
            val secRow = rowListStates["sec_v2"]
            assertNotNull(secRow)
            assertTrue(secRow!!.layoutInfo.visibleItemsInfo.any { it.index == 1 })
        }

        if (tv) {
            waitFor(cardMatcher("丁") and isFocused())
        } else {
            val restoredCard = cardMatcher("丁")
            waitFor(restoredCard)
            compose.onAllNodes(restoredCard).onFirst().performTouchInput { click() }
            waitFor(hasText("丁剧集二"))
            compose.runOnIdle { assertEquals("s2", currentDetail?.id) }
        }
    }

    @Test
    fun continueWatchingRightEdgeDoesNotEscapeToTopBarSearchOrSettings() {
        if (!tv) return
        val h1 = movie("h1", "推荐首片")
        val r1 = movie("r1", "甲续播一")
        val r2 = movie("r2", "乙续播二")
        val r3 = movie("r3", "丙续播三")
        val v1 = MediaLibraryView("lv1", "动画电影")
        var hideRecs by mutableStateOf(false)
        var initialLanded by mutableStateOf(false)
        val listState = LazyListState()

        screen {
            DashboardScreen(
                items = listOf(h1),
                heroItems = listOf(h1),
                resumeItems = listOf(r1, r2, r3),
                libraryViews = listOf(v1),
                selectedTab = DashboardTab.HOME,
                hideHomeRecommendations = hideRecs,
                onTabSelected = {},
                onItemClick = {},
                listState = listState,
                initialHeroLandedExternal = initialLanded,
                onInitialHeroLanded = { initialLanded = true },
            )
        }

        // 1. 开启 Hero 时下移到 3 卡「继续观看」，连续按右到达末卡后再按右不得跳入顶栏搜索或设置。
        compose.waitUntil(5000) { initialLanded }
        key(Key.DirectionDown)
        waitFor(cardMatcher("甲") and isFocused())
        key(Key.DirectionRight)
        waitFor(cardMatcher("乙") and isFocused())
        key(Key.DirectionRight)
        waitFor(cardMatcher("丙") and isFocused())
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        compose.waitForIdle()
        waitFor(cardMatcher("丙") and isFocused())
        assertTrue(compose.onAllNodes(hasText("搜索") and isFocused()).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription("设置") and isFocused()).fetchSemanticsNodes().isEmpty())

        // 2. 隐藏每日推荐时顶栏处于可见态，末卡按右同样被横向行边界拦截，按上仍可正常回到顶栏。
        hideRecs = true
        compose.waitForIdle()
        compose.onAllNodes(cardMatcher("丙")).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(cardMatcher("丙") and isFocused())
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        compose.waitForIdle()
        waitFor(cardMatcher("丙") and isFocused())
        assertTrue(compose.onAllNodes(hasText("搜索") and isFocused()).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription("设置") and isFocused()).fetchSemanticsNodes().isEmpty())
        key(Key.DirectionUp)
        waitFor(hasText("首页") and isFocused())
    }

    @Test
    fun homeDisplaysAllLibrarySectionsAndDpadDownReachesLastLibrary() {
        val h1 = movie("h1", "推荐首片")
        val r1 = movie("r1", "续播影片")
        val prefixes = listOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸")
        val views = (1..10).map { i -> MediaLibraryView("v$i", "媒体库$i") }
        val sections = views.mapIndexed { idx, v ->
            val num = idx + 1
            HomeLibrarySection(v, listOf(movie("item_$num", "${prefixes[idx]}库首片")))
        }
        val listState = LazyListState()
        var initialLanded by mutableStateOf(false)

        screen {
            DashboardScreen(
                items = listOf(h1),
                heroItems = listOf(h1),
                resumeItems = listOf(r1),
                libraryViews = views,
                librarySections = sections,
                selectedTab = DashboardTab.HOME,
                onTabSelected = {},
                onItemClick = {},
                listState = listState,
                initialHeroLandedExternal = initialLanded,
                onInitialHeroLanded = { initialLanded = true },
            )
        }

        if (tv) {
            compose.waitUntil(5000) { initialLanded }
            waitFor(isFocused())
            // Hero -> 续播 -> 媒体库入口 -> 第 1..10 个媒体库，连续按 ↓ 必须可直达最后一个媒体库。
            key(Key.DirectionDown)
            waitFor(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and isFocused())
            key(Key.DirectionDown)
            waitFor(hasText("媒体库1") and hasClickAction() and isFocused())
            for (i in 1..10) {
                key(Key.DirectionDown)
                waitFor(cardMatcher(prefixes[i - 1]) and isFocused())
            }
            waitFor(hasText("媒体库10"))
            compose.runOnIdle {
                assertTrue(listState.layoutInfo.visibleItemsInfo.any { it.key == "sec_v10" })
            }
            // 从最后一个媒体库连续按 ↑ 应可顺利回到第 1 个媒体库。
            for (i in 9 downTo 1) {
                key(Key.DirectionUp)
                waitFor(cardMatcher(prefixes[i - 1]) and isFocused())
            }
        } else {
            val lastCard = cardMatcher(prefixes.last())
            scrollMobileUntil(lastCard, maxSwipes = 24)
            waitFor(hasText("媒体库10"))
            waitFor(lastCard)
        }
    }
}
