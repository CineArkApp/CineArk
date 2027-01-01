package app.cineark.tv.feature.home

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.app.NavState
import app.cineark.tv.app.Route
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.details.MediaDetailsScreen
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalHistoryServerSection
import app.cineark.tv.feature.state.PersonalHistoryShelf
import app.cineark.tv.feature.state.PersonalFavoriteTypeRow
import app.cineark.tv.feature.state.PersonalFavoritesServerSection
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalExpandedGridTarget

/** 收藏与历史分支双端回归：TV 验证焦点落点与跳行稳定性，手机验证列表滚动位置、多服纯文本分组与行末「全部」网格。 */
@OptIn(ExperimentalTestApi::class)
class DashboardFavoritesRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val tv = clientPlatform.isTv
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

    private fun cardMatcher(prefix: String): SemanticsMatcher = hasText(prefix) and hasClickAction()

    private fun scrollMobileUntil(matcher: SemanticsMatcher, maxSwipes: Int = 8) {
        repeat(maxSwipes) {
            if (exists(matcher)) return
            compose.onRoot().performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        waitFor(matcher)
    }

    private fun favMovie(id: String, name: String) = LibraryItem(id = id, name = name, type = ItemType.MOVIE)

    private fun favEpisode(id: String, name: String, series: String) = LibraryItem(
        id = id,
        name = name,
        type = ItemType.EPISODE,
        seriesId = "ser_$id",
        seriesName = series,
        parentIndexNumber = 1,
        indexNumber = 1,
    )

    private fun favSeries(id: String, name: String) = LibraryItem(id = id, name = name, type = ItemType.SERIES)

    private fun favMusic(id: String, name: String) = LibraryItem(id = id, name = name, type = ItemType.MUSIC)

    private fun favOther(id: String, name: String) = LibraryItem(id = id, name = name, type = ItemType.OTHER)

    @Test
    fun multiServerHistoryAndFavoritesRenderPureHeadersAndOpenRightServerCard() {
        val srvA = MediaServer(id = "a", name = "家庭影院", baseUrl = "http://nas.local", type = ServerType.JELLYFIN)
        val srvB = MediaServer(id = "b", name = "客厅云盘", baseUrl = "http://cloud.local", type = ServerType.EMBY)
        val srvC = MediaServer(id = "c", name = "离线节点", baseUrl = "http://offline.local", type = ServerType.JELLYFIN)
        val now = System.currentTimeMillis()
        val movieA = favMovie("m1", "远山来信").copy(
            year = 2025,
            runTicks = 60_000_000_000L,
            playbackPositionTicks = 25_000_000_000L,
            lastPlayedMs = now,
        )
        val movieB = favMovie("m2", "海风回响").copy(
            year = 2024,
            runTicks = 60_000_000_000L,
            playbackPositionTicks = 40_000_000_000L,
            lastPlayedMs = now - 60_000L,
        )
        val cardA = PersonalCard(srvA, movieA)
        val cardB = PersonalCard(srvB, movieB)
        val historyShelf = PersonalHistoryShelf(
            servers = listOf(srvA, srvB, srvC),
            sections = listOf(
                PersonalHistoryServerSection(srvA, listOf(cardA)),
                PersonalHistoryServerSection(srvB, listOf(cardB)),
                PersonalHistoryServerSection(srvC, errorMessage = "连接超时"),
            ),
            loading = false,
            isMultiServer = true,
        )
        val favCardsMany = (1..14).map { idx ->
            PersonalCard(srvA, favMovie("f$idx", "星辰电影$idx"))
        }
        val favoritesShelf = PersonalFavoritesShelf(
            servers = listOf(srvA, srvC),
            sections = listOf(
                PersonalFavoritesServerSection(
                    server = srvA,
                    rows = listOf(PersonalFavoriteTypeRow(ItemType.MOVIE, "电影", favCardsMany)),
                ),
                PersonalFavoritesServerSection(server = srvC, errorMessage = "连接超时"),
            ),
            loading = false,
            isMultiServer = true,
        )
        var selectedTab by mutableStateOf(DashboardTab.HISTORY)
        var opened: PersonalCard? = null
        var retriedServerId: String? = null
        var expandedTarget by mutableStateOf<PersonalExpandedGridTarget?>(null)

        screen {
            DashboardScreen(
                items = emptyList(),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                onItemClick = { error("不应走当前服默认入口") },
                personalHistoryShelf = historyShelf,
                personalFavoritesShelf = favoritesShelf,
                onPersonalClick = { opened = it },
                onRetryFavoritesServer = { retriedServerId = it },
                personalExpandedGrid = expandedTarget,
                personalExpandedGridCards = if (expandedTarget != null) favCardsMany else emptyList(),
                onOpenPersonalExpandedGrid = { srv, feed, type, title ->
                    expandedTarget = PersonalExpandedGridTarget(srv, feed, type, title)
                },
                onClosePersonalExpandedGrid = { expandedTarget = null },
            )
        }

        // 服务器标题和卡片归属应一致。
        waitFor(hasText("家庭影院"))
        waitFor(hasText("客厅云盘"))
        assertFalse(exists(hasText("全部服务器")))
        assertFalse(exists(hasText("我的收藏")))

        val cardBMatcher = cardMatcher("海")
        if (tv) {
            compose.onAllNodes(cardMatcher("远")).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionDown)
            waitFor(cardBMatcher and isFocused())
            key(Key.Enter)
        } else {
            scrollMobileUntil(cardBMatcher)
            compose.onAllNodes(cardBMatcher).onFirst().performTouchInput { click() }
        }
        compose.runOnIdle { assertEquals(cardB, opened) }

        // 切换至收藏页：验证多服分组展示、超时重试与全屏「全部」网格打开/返回。
        if (tv) {
            selectedTab = DashboardTab.FAVORITES
        } else {
            compose.onNode(hasText("收藏") and hasClickAction()).performTouchInput { click() }
            compose.waitUntil(5_000) { selectedTab == DashboardTab.FAVORITES }
        }
        waitFor(hasText("家庭影院"))
        if (tv) {
            waitFor(cardMatcher("星"))
            // 家庭影院有 14 张 5 列收藏卡（3 行），连续向下滚至底部离线节点验证超时重试。
            compose.onAllNodes(cardMatcher("星")).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            repeat(4) { key(Key.DirectionDown) }
            waitFor(hasText("离线节点"))
        } else {
            waitFor(cardMatcher("星"))
            compose.onAllNodes(cardMatcher("星")).onFirst().performTouchInput { click() }
            compose.runOnIdle { assertEquals(favCardsMany.first(), opened) }
        }
        assertFalse(exists(hasText("全部服务器")))
        val retryBtn = hasText("重试") and hasClickAction()
        if (!tv) {
            scrollMobileUntil(retryBtn)
            compose.onNode(retryBtn).performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.runOnIdle { assertEquals("c", retriedServerId) }
        }
        if (tv) {
            compose.runOnIdle {
                expandedTarget = PersonalExpandedGridTarget(srvA, PersonalFeed.FAVORITES, ItemType.MOVIE, "家庭影院 · 电影")
            }
            waitFor(hasText("家庭影院 · 电影"))
            back()
            compose.waitUntil(5000) { expandedTarget == null }
        }
    }

    @Test
    fun emptyFavoritesWaitsForLoadingThenConsumesReturnFocusToTopBar() {
        var loading by mutableStateOf(true)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(
            if (tv) DashboardReturnFocus("hub_favorites", "gone", 0) else null,
        )
        var consumedCount = 0
        var selectedTab by mutableStateOf(DashboardTab.FAVORITES)
        var settingsOpen by mutableStateOf(false)
        var saved: DashboardReturnFocus? = null

        screen {
            if (settingsOpen) {
                BackHandler {
                    returnFocus = saved
                    settingsOpen = false
                }
                androidx.compose.material3.Text("设置测试页")
                return@screen
            }
            DashboardScreen(
                items = emptyList(),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                onItemClick = {},
                loading = loading,
                returnFocus = returnFocus,
                onSaveReturnFocus = { saved = it },
                onSettingsClick = { settingsOpen = true },
                onReturnFocusConsumed = {
                    consumedCount++
                    returnFocus = null
                },
            )
        }

        waitFor(hasText("正在加载", substring = true))
        assertFalse(exists(hasText("暂无内容")))
        compose.runOnIdle {
            assertEquals(0, consumedCount)
            if (tv) assertNotNull(returnFocus)
        }

        assertFalse(exists(hasText("暂无收藏")))
        compose.runOnIdle { loading = false }
        // 手机网格没有 TV 的焦点恢复请求，检查加载结束和底栏导航。
        if (tv) compose.waitUntil(5000) { consumedCount == 1 && returnFocus == null }
        waitFor(hasText("暂无收藏"))
        assertFalse(exists(hasText("正在加载", substring = true)))
        if (tv) {
            waitFor(hasText("收藏") and isFocused())
        } else {
            // 验证底栏真实产生的返回请求被消费一次，空态保持可操作。
            compose.onNode(hasText("设置") and hasClickAction()).performTouchInput { click() }
            waitFor(hasText("设置测试页"))
            compose.runOnIdle { assertNotNull(saved) }
            back()
            waitFor(hasText("暂无收藏"))
            compose.waitUntil(5000) { consumedCount == 1 && returnFocus == null }
            val homeTab = hasText("首页") and hasClickAction()
            waitFor(homeTab)
            compose.onAllNodes(homeTab).onFirst().performTouchInput { click() }
            compose.waitUntil(5000) { selectedTab == DashboardTab.HOME }
        }
    }

    @Test
    fun favoritesGroupNavigationAndSwitchingWorksAcrossGroups() {
        val items = buildList {
            add(favOther("fo1", "庚其他一"))
            add(favSeries("fs1", "丁剧集一"))
            add(favSeries("fs2", "戊剧集二"))
            add(favEpisode("fe1", "丙分集一", "丙分集剧"))
            add(favMovie("fm1", "甲电影一"))
            add(favMovie("fm2", "乙电影二"))
            if (tv) add(favMovie("fm3", "辛电影三"))
            add(favMusic("fmu1", "己音乐一"))
        }
        val grid = LazyGridState()
        val clicked = mutableListOf<String>()

        screen {
            DashboardScreen(
                items = items,
                selectedTab = DashboardTab.FAVORITES,
                onTabSelected = {},
                onItemClick = { clicked += it.id },
                hubFavoritesGridState = grid,
            )
        }

        if (tv) {
            // TV 影库收藏采用 6 列海报网格（单集已过滤）：首行 甲/乙/辛/丁/戊/己，次行 庚。
            val firstMovie = cardMatcher("甲")
            waitFor(firstMovie)
            compose.onAllNodes(firstMovie).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            compose.onAllNodes(firstMovie).onFirst().assertIsFocused()

            key(Key.DirectionRight)
            waitFor(cardMatcher("乙") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("辛") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("戊") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("己") and isFocused())
            repeat(5) { key(Key.DirectionLeft) }
            waitFor(firstMovie and isFocused())

            // 跨行跳至次行「庚」，再反向回到首行 → 影库子栏「收藏」→ 顶栏「影库」→ 下移回首卡。
            key(Key.DirectionDown)
            waitFor(cardMatcher("庚") and isFocused())
            key(Key.DirectionUp)
            waitFor(firstMovie and isFocused())
            key(Key.DirectionUp)
            waitFor(hasText("收藏") and isFocused())
            key(Key.DirectionUp)
            waitFor(hasText("影库") and isFocused())
            key(Key.DirectionDown)
            waitFor(hasText("收藏") and isFocused())
            key(Key.DirectionDown)
            waitFor(firstMovie and isFocused())
        } else {
            // 各类型铺在同一网格，单集不应占位。
            waitFor(cardMatcher("甲"))
            compose.runOnIdle { assertEquals(6, grid.layoutInfo.totalItemsCount) }
            assertFalse(exists(cardMatcher("丙")))
            for (prefix in listOf("甲", "丁", "己", "庚")) {
                val card = cardMatcher(prefix)
                scrollMobileUntil(card)
                compose.onNode(card).performScrollTo().assertIsDisplayed().performTouchInput { click() }
            }
            compose.runOnIdle { assertEquals(listOf("fm1", "fs1", "fmu1", "fo1"), clicked) }
        }
    }

    @Test
    fun openFavoriteDetailAndReturnRestoresTargetCardAndListPosition() {
        val m1 = favMovie("fm1", "甲电影一")
        val m2 = favMovie("fm2", "乙电影二")
        val e1 = favEpisode("fe1", "丙分集一", "丙分集剧")
        val s1 = favSeries("fs1", "丁剧集一")
        val s2 = favSeries("fs2", "戊剧集二")
        // 超过一屏，确保返回顶部不会被误判为已恢复。
        val allFavorites = if (tv) listOf(m1, m2, e1, s1, s2) else
            List(24) { favMovie("extra$it", "补充电影$it") } + listOf(m1, m2, e1, s1, s2)
        val grid = LazyGridState()
        var before: Pair<Int, Int>? = null
        var nav by mutableStateOf(NavState())
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        val favListState = LazyListState()
        val rowListStates = mutableMapOf<String, LazyListState>()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        screen {
            BackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = allFavorites,
                    selectedTab = DashboardTab.FAVORITES,
                    onTabSelected = {},
                    favoritesListState = favListState,
                    hubFavoritesGridState = grid,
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

        if (tv) {
            val firstMovie = cardMatcher("甲")
            waitFor(firstMovie)
            compose.onAllNodes(firstMovie).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            compose.onAllNodes(firstMovie).onFirst().assertIsFocused()
            // 5 列网格首行依次为 甲/乙/丁/戊
            key(Key.DirectionRight)
            waitFor(cardMatcher("乙") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("戊") and isFocused())
            key(Key.Enter)
        } else {
            val targetCard = cardMatcher("戊")
            scrollMobileUntil(targetCard)
            compose.onNode(targetCard).performScrollTo().assertIsDisplayed()
            compose.waitUntil(5000) { !grid.isScrollInProgress && grid.firstVisibleItemIndex > 0 }
            before = compose.runOnIdle { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }
            compose.onNode(targetCard).performTouchInput { click() }
        }

        waitFor(hasText("戊剧集二"))
        compose.runOnIdle {
            assertEquals(Route.Details, nav.current)
            if (tv) {
                assertEquals("hub_favorites", returnFocus?.sectionKey)
                assertEquals(3, returnFocus?.fallbackIndex)
            } else {
                assertEquals(s2.id, currentDetail?.id)
            }
        }

        back()
        compose.waitUntil(5000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        if (!tv) {
            waitFor(cardMatcher("戊"))
            compose.onNode(cardMatcher("戊")).assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(before, grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset)
            }
        }

        if (tv) {
            waitFor(cardMatcher("戊") and isFocused())
        } else {
            val restoredCard = cardMatcher("戊")
            waitFor(restoredCard)
            compose.onAllNodes(restoredCard).onFirst().performTouchInput { click() }
            waitFor(hasText("戊剧集二"))
            compose.runOnIdle { assertEquals("fs2", currentDetail?.id) }
        }
    }

    @Test
    fun removedFavoriteItemFallsBackToRemainingItemInSameGroup() {
        val m1 = favMovie("fm1", "甲电影一")
        val s1 = favSeries("fs1", "丁剧集一")
        val s2 = favSeries("fs2", "戊剧集二")
        var favorites by mutableStateOf(listOf(m1, s1, s2))
        var nav by mutableStateOf(NavState())
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        val favListState = LazyListState()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        screen {
            BackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = favorites,
                    selectedTab = DashboardTab.FAVORITES,
                    onTabSelected = {},
                    favoritesListState = favListState,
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
            val firstMovie = cardMatcher("甲")
            waitFor(firstMovie)
            compose.onAllNodes(firstMovie).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionRight)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.DirectionRight)
            waitFor(cardMatcher("戊") and isFocused())
            key(Key.Enter)
        } else {
            val targetCard = cardMatcher("戊")
            scrollMobileUntil(targetCard)
            compose.onAllNodes(targetCard).onFirst().performTouchInput { click() }
        }

        waitFor(hasText("戊剧集二"))
        favorites = listOf(m1, s1)
        back()

        compose.waitUntil(5000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        assertNull(returnFocus)
        if (tv) {
            waitFor((cardMatcher("甲") or cardMatcher("丁")) and isFocused())
        } else {
            val fallbackCard = cardMatcher("丁")
            waitFor(fallbackCard)
            compose.onAllNodes(fallbackCard).onFirst().performTouchInput { click() }
            waitFor(hasText("丁剧集一"))
            compose.runOnIdle { assertEquals("fs1", currentDetail?.id) }
        }
    }

    @Test
    fun removedFavoriteGroupFallsBackToFirstRemainingGroup() {
        val m1 = favMovie("fm1", "甲电影一")
        val s1 = favSeries("fs1", "丁剧集一")
        var favorites by mutableStateOf(listOf(m1, s1))
        var nav by mutableStateOf(NavState())
        var currentDetail by mutableStateOf<LibraryItem?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        val favListState = LazyListState()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        screen {
            BackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = favorites,
                    selectedTab = DashboardTab.FAVORITES,
                    onTabSelected = {},
                    favoritesListState = favListState,
                    returnFocus = returnFocus,
                    onSaveReturnFocus = { returnFocus = it },
                    onReturnFocusConsumed = { returnFocus = null },
                    onItemClick = { item ->
                        currentDetail = item
                        nav = nav.push(Route.Details, true)
                    },
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(currentItem = currentDetail ?: s1),
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                else -> error("意外路由")
            }
        }

        if (tv) {
            val firstMovie = cardMatcher("甲")
            waitFor(firstMovie)
            compose.onAllNodes(firstMovie).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionRight)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.Enter)
        } else {
            val targetCard = cardMatcher("丁")
            scrollMobileUntil(targetCard)
            compose.onAllNodes(targetCard).onFirst().performTouchInput { click() }
        }

        waitFor(hasText("丁剧集一"))
        favorites = listOf(m1)
        back()

        compose.waitUntil(5000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        assertNull(returnFocus)
        if (tv) {
            waitFor(cardMatcher("甲") and isFocused())
        } else {
            val fallbackCard = cardMatcher("甲")
            waitFor(fallbackCard)
            compose.onAllNodes(fallbackCard).onFirst().performTouchInput { click() }
            waitFor(hasText("甲电影一"))
            compose.runOnIdle { assertEquals("fm1", currentDetail?.id) }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun favoriteActionSheetFocusesFirstRowTrapsDpadAndDeduplicatesSeriesPlay() {
        val srv = MediaServer(id = "s1", name = "墨云阁", baseUrl = "http://nas.local", type = ServerType.JELLYFIN)
        val movie = favMovie("m1", "星辰电影")
        val series = favSeries("s1", "数字积木")
        val shelf = PersonalFavoritesShelf(
            servers = listOf(srv),
            sections = listOf(
                PersonalFavoritesServerSection(
                    server = srv,
                    rows = listOf(
                        PersonalFavoriteTypeRow(ItemType.MOVIE, "电影", listOf(PersonalCard(srv, movie))),
                        PersonalFavoriteTypeRow(ItemType.SERIES, "剧集", listOf(PersonalCard(srv, series))),
                    ),
                ),
            ),
            loading = false,
            isMultiServer = false,
        )
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        var played: PersonalCard? = null
        var openedDetails: PersonalCard? = null
        var marked: PersonalCard? = null
        var removed: PersonalCard? = null

        screen {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { enter = { FocusRequester.Default } }
                    .focusGroup(),
            ) {
                DashboardScreen(
                    items = listOf(movie, series),
                    selectedTab = DashboardTab.FAVORITES,
                    onTabSelected = {},
                    onItemClick = {},
                    personalFavoritesShelf = shelf,
                    onPersonalClick = { openedDetails = it },
                    onPersonalPlay = { played = it },
                    onTogglePersonalPlayed = { marked = it },
                    onRemovePersonalFavorite = { removed = it },
                    returnFocus = returnFocus,
                    onSaveReturnFocus = { returnFocus = it },
                    onReturnFocusConsumed = { returnFocus = null },
                )
            }
        }

        val movieCard = cardMatcher("星")
        val seriesCard = cardMatcher("数")
        val playBtn = hasText("立即观看") and hasClickAction()

        waitFor(movieCard)
        if (tv) {
            // TV 就地精简锚定菜单：非破坏操作「标为已看」置顶自动获焦，「取消收藏」沉底，不重复「立即观看/进入详情页」。
            val markPlayedBtn = hasText("标为已看") and hasClickAction()
            val removeFavBtn = hasText("取消收藏") and hasClickAction()

            compose.onAllNodes(movieCard).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionRight)
            waitFor(seriesCard and isFocused())
            key(Key.Menu)

            waitFor(markPlayedBtn and isFocused())
            assertFalse("收藏卡片精简菜单不应重复展示「立即观看」", exists(playBtn))
            waitFor(removeFavBtn)

            key(Key.DirectionUp)
            compose.onAllNodes(markPlayedBtn).onFirst().assertIsFocused()
            key(Key.DirectionLeft)
            compose.onAllNodes(markPlayedBtn).onFirst().assertIsFocused()
            key(Key.DirectionRight)
            compose.onAllNodes(markPlayedBtn).onFirst().assertIsFocused()

            key(Key.DirectionDown)
            waitFor(removeFavBtn and isFocused())
            key(Key.DirectionDown)
            compose.onAllNodes(removeFavBtn).onFirst().assertIsFocused()

            key(Key.DirectionUp)
            waitFor(markPlayedBtn and isFocused())

            back()
            compose.waitUntil(5000) { !exists(markPlayedBtn) }
            waitFor(seriesCard and isFocused())

            // 电影卡片长按（Menu）：选底部的「取消收藏」触发移除。
            key(Key.DirectionLeft)
            waitFor(movieCard and isFocused())
            key(Key.Menu)

            waitFor(markPlayedBtn and isFocused())
            key(Key.DirectionDown)
            waitFor(removeFavBtn and isFocused())
            key(Key.Enter)

            compose.waitUntil(5000) { removed?.item?.id == movie.id }
            assertNull(openedDetails)
            assertNull(played)
        } else {
            val mark = hasText("标为已看") and hasClickAction()
            val remove = hasText("取消收藏") and hasClickAction()
            compose.onNode(seriesCard).performTouchInput { longClick() }
            waitFor(mark)
            assertFalse(exists(playBtn))
            back()
            compose.waitUntil(5000) { !exists(mark) && !exists(remove) }
            compose.onNode(seriesCard).performTouchInput { longClick() }
            waitFor(mark)
            compose.onNode(mark).performTouchInput { click() }
            compose.runOnIdle { assertEquals(PersonalCard(srv, series), marked) }
            compose.waitUntil(5000) { !exists(mark) }
            compose.onNode(movieCard).performTouchInput { longClick() }
            waitFor(remove)
            compose.onNode(remove).assertIsDisplayed().performTouchInput { click() }
            compose.runOnIdle {
                assertEquals(PersonalCard(srv, movie), removed)
                assertNull(played)
                assertNull(openedDetails)
            }
        }
    }
}
