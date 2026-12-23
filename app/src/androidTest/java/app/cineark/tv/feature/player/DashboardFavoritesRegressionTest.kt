package app.cineark.tv.feature.player

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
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
import androidx.compose.ui.test.swipeUp
import app.cineark.tv.BuildConfig
import app.cineark.tv.app.MainActivity.NavState
import app.cineark.tv.app.MainActivity.Route
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 收藏分支双端回归：TV 验证焦点落点与跳行稳定性，手机验证列表滚动位置与触摸可达。 */
@OptIn(ExperimentalTestApi::class)
class DashboardFavoritesRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val tv = BuildConfig.IS_TV_FLAVOR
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
    fun emptyFavoritesWaitsForLoadingThenConsumesReturnFocusToTopBar() {
        var loading by mutableStateOf(true)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(DashboardReturnFocus("fav_MOVIE", "gone", 0))
        var consumedCount = 0
        var selectedTab by mutableStateOf(DashboardTab.FAVORITES)

        screen {
            DashboardScreen(
                items = emptyList(),
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it },
                onItemClick = {},
                loading = loading,
                returnFocus = returnFocus,
                onReturnFocusConsumed = {
                    consumedCount++
                    returnFocus = null
                },
            )
        }

        waitFor(hasText("暂无收藏"))
        assertFalse(exists(hasText("暂无内容")))
        compose.runOnIdle {
            assertEquals(0, consumedCount)
            assertNotNull(returnFocus)
        }

        loading = false
        compose.waitUntil(5000) { consumedCount == 1 && returnFocus == null }
        waitFor(hasText("暂无收藏"))
        if (tv) {
            waitFor(hasText("收藏") and isFocused())
        } else {
            val homeTab = hasText("推荐") and hasClickAction()
            waitFor(homeTab)
            compose.onAllNodes(homeTab).onFirst().performTouchInput { click() }
            compose.waitUntil(5000) { selectedTab == DashboardTab.HOME }
        }
    }

    @Test
    fun favoritesGroupNavigationAndSwitchingWorksAcrossGroups() {
        val items = listOf(
            favOther("fo1", "庚其他一"),
            favSeries("fs1", "丁剧集一"),
            favSeries("fs2", "戊剧集二"),
            favEpisode("fe1", "丙分集一", "丙分集剧"),
            favMovie("fm1", "甲电影一"),
            favMovie("fm2", "乙电影二"),
            favMusic("fmu1", "己音乐一"),
        )
        val favListState = LazyListState()
        val clicked = mutableListOf<String>()
        var savedFocus: DashboardReturnFocus? = null

        screen {
            DashboardScreen(
                items = items,
                selectedTab = DashboardTab.FAVORITES,
                onTabSelected = {},
                onItemClick = { clicked += it.id },
                favoritesListState = favListState,
                onSaveReturnFocus = { savedFocus = it },
            )
        }

        waitFor(hasText("电影"))
        waitFor(hasText("收藏的剧"))
        if (tv) {
            val firstMovie = cardMatcher("甲")
            waitFor(firstMovie)
            compose.onAllNodes(firstMovie).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            compose.onAllNodes(firstMovie).onFirst().assertIsFocused()

            // 按 FAVORITES_TYPE_ORDER 依次跨组向下跳转：MOVIE → EPISODE → SERIES → MUSIC → OTHER。
            key(Key.DirectionDown)
            waitFor(cardMatcher("丙") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("己") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("庚") and isFocused())

            // 反向回到首行再上移至顶栏「收藏」，随后下移回首卡。
            key(Key.DirectionUp)
            waitFor(cardMatcher("己") and isFocused())
            key(Key.DirectionUp)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.DirectionUp)
            waitFor(cardMatcher("丙") and isFocused())
            key(Key.DirectionUp)
            waitFor(cardMatcher("甲") and isFocused())
            key(Key.DirectionUp)
            waitFor(hasText("收藏") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("甲") and isFocused())
        } else {
            val lastCard = cardMatcher("庚")
            scrollMobileUntil(lastCard)
            compose.waitUntil(5000) {
                favListState.firstVisibleItemIndex > 0 || favListState.firstVisibleItemScrollOffset > 0
            }
            compose.onAllNodes(lastCard).onFirst().performTouchInput { click() }
            compose.runOnIdle {
                assertEquals(listOf("fo1"), clicked)
                assertEquals(DashboardReturnFocus("fav_OTHER", "fo1", 0), savedFocus)
            }
        }
    }

    @Test
    fun openFavoriteDetailAndReturnRestoresTargetCardAndListPosition() {
        val m1 = favMovie("fm1", "甲电影一")
        val m2 = favMovie("fm2", "乙电影二")
        val e1 = favEpisode("fe1", "丙分集一", "丙分集剧")
        val s1 = favSeries("fs1", "丁剧集一")
        val s2 = favSeries("fs2", "戊剧集二")
        val allFavorites = listOf(m1, m2, e1, s1, s2)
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
                    state = MainUiState(currentItem = currentDetail ?: s2),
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
            key(Key.DirectionDown)
            waitFor(cardMatcher("丙") and isFocused())
            key(Key.DirectionDown)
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
        compose.runOnIdle {
            assertEquals(Route.Details, nav.current)
            assertEquals(DashboardReturnFocus("fav_SERIES", "fs2", 1), returnFocus)
        }

        back()
        compose.waitUntil(5000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        compose.waitUntil(5000) {
            favListState.layoutInfo.visibleItemsInfo.any { it.key == ItemType.SERIES.name }
        }
        compose.runOnIdle {
            val seriesRow = rowListStates["fav_SERIES"]
            assertNotNull(seriesRow)
            assertTrue(seriesRow!!.layoutInfo.visibleItemsInfo.any { it.index == 1 })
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
                    state = MainUiState(currentItem = currentDetail ?: s2),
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
            key(Key.DirectionDown)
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
        // 模拟在详情页取消收藏当前条目后返回收藏列表。
        favorites = listOf(m1, s1)
        back()

        compose.waitUntil(5000) { nav.active(true) == Route.Dashboard && returnFocus == null }
        assertNull(returnFocus)
        if (tv) {
            waitFor(cardMatcher("丁") and isFocused())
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
                    state = MainUiState(currentItem = currentDetail ?: s1),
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
            key(Key.DirectionDown)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.Enter)
        } else {
            val targetCard = cardMatcher("丁")
            scrollMobileUntil(targetCard)
            compose.onAllNodes(targetCard).onFirst().performTouchInput { click() }
        }

        waitFor(hasText("丁剧集一"))
        // 模拟整组剧集收藏被清空，仅剩电影分组。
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
}
