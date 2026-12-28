package app.cineark.tv.feature.home

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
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

        // 历史页：纯文本服务器名分组，绝无顶部筛选栏或「全部服务器」胶囊。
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

        // 切换至收藏页：验证超时重试与全屏「全部」网格打开/返回。
        selectedTab = DashboardTab.FAVORITES
        waitFor(hasText("家庭影院"))
        waitFor(hasText("电影"))
        assertFalse(exists(hasText("全部服务器")))
        val retryBtn = hasText("重试") and hasClickAction()
        if (!tv) {
            scrollMobileUntil(retryBtn)
            compose.onAllNodes(retryBtn).onFirst().performTouchInput { click() }
            compose.runOnIdle { assertEquals("c", retriedServerId) }
        }
        compose.runOnIdle {
            expandedTarget = PersonalExpandedGridTarget(srvA, PersonalFeed.FAVORITES, ItemType.MOVIE, "家庭影院 · 电影")
        }
        waitFor(hasText("家庭影院 · 电影"))
        back()
        compose.waitUntil(5000) { expandedTarget == null }
    }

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

        waitFor(hasText("正在加载…"))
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
            val homeTab = hasText("首页") and hasClickAction()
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
        waitFor(hasText("剧集"))
        if (tv) {
            val firstMovie = cardMatcher("甲")
            waitFor(firstMovie)
            compose.onAllNodes(firstMovie).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            compose.onAllNodes(firstMovie).onFirst().assertIsFocused()

            // 按 PERSONAL_FAVORITES_TYPE_ORDER 依次跨组向下跳转：MOVIE → SERIES → EPISODE → MUSIC → OTHER。
            key(Key.DirectionDown)
            waitFor(cardMatcher("丁") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("丙") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("己") and isFocused())
            key(Key.DirectionDown)
            waitFor(cardMatcher("庚") and isFocused())

            // 反向回到首行再上移至顶栏「收藏」，随后下移回首卡。
            key(Key.DirectionUp)
            waitFor(cardMatcher("己") and isFocused())
            key(Key.DirectionUp)
            waitFor(cardMatcher("丙") and isFocused())
            key(Key.DirectionUp)
            waitFor(cardMatcher("丁") and isFocused())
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
                assertEquals("fav_OTHER", savedFocus?.sectionKey)
                assertEquals(0, savedFocus?.fallbackIndex)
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
            assertEquals("fav_SERIES", returnFocus?.sectionKey)
            assertEquals(1, returnFocus?.fallbackIndex)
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
            key(Key.DirectionDown)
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
        val detailBtn = hasText("进入详情页") and hasClickAction()
        val removeBtn = hasText("取消「墨云阁」收藏") and hasClickAction()

        waitFor(movieCard)
        if (tv) {
            // 1. 剧集卡片长按（Menu）：不重复展示「立即观看」，首焦自动落在「进入详情页」且方向键不逃逸。
            compose.onAllNodes(movieCard).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            key(Key.DirectionDown)
            waitFor(seriesCard and isFocused())
            key(Key.Menu)

            waitFor(detailBtn and isFocused())
            assertFalse("剧集卡片操作面板不应重复展示「立即观看」", exists(playBtn))
            waitFor(removeBtn)

            key(Key.DirectionUp)
            compose.onAllNodes(detailBtn).onFirst().assertIsFocused()
            key(Key.DirectionLeft)
            compose.onAllNodes(detailBtn).onFirst().assertIsFocused()
            key(Key.DirectionRight)
            compose.onAllNodes(detailBtn).onFirst().assertIsFocused()

            key(Key.DirectionDown)
            waitFor(removeBtn and isFocused())
            key(Key.DirectionDown)
            compose.onAllNodes(removeBtn).onFirst().assertIsFocused()

            key(Key.DirectionUp)
            waitFor(detailBtn and isFocused())

            back()
            compose.waitUntil(5000) { !exists(detailBtn) }
            waitFor(seriesCard and isFocused())

            // 2. 电影卡片长按（Menu）：首焦落在「立即观看」，上下切换 3 项，确认触发直播。
            key(Key.DirectionUp)
            waitFor(movieCard and isFocused())
            key(Key.Menu)

            waitFor(playBtn and isFocused())
            key(Key.DirectionDown)
            waitFor(detailBtn and isFocused())
            key(Key.DirectionDown)
            waitFor(removeBtn and isFocused())
            key(Key.DirectionUp)
            waitFor(detailBtn and isFocused())
            key(Key.DirectionUp)
            waitFor(playBtn and isFocused())
            key(Key.Enter)

            compose.waitUntil(5000) { played?.item?.id == movie.id }
            assertNull(openedDetails)
            assertNull(removed)
        } else {
            val moreBtn = hasContentDescription("更多操作") and hasClickAction()
            waitFor(moreBtn)
            compose.onAllNodes(moreBtn).onFirst().performTouchInput { click() }
            waitFor(playBtn)
            compose.onAllNodes(playBtn).onFirst().performTouchInput { click() }
            compose.waitUntil(5000) { played?.item?.id == movie.id }
        }
    }
}
