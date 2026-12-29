package app.cineark.tv.feature.details

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.account.AccountMenuOverlay
import app.cineark.tv.feature.account.AccountServerRouteOverlay
import app.cineark.tv.feature.account.WatchAccount
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.search.SearchScreen
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.settings.SettingsScreenV2
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.LibraryUiState
import app.cineark.tv.feature.state.PersonDetailsState
import app.cineark.tv.feature.state.SearchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 手机端与平板端关键交互/层级/回退 Bug 实机回归测试。 */
class MobileBugFixesRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val host = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private val server = MediaServer(
        id = "srv-m1",
        name = "移动主服",
        type = ServerType.JELLYFIN,
        baseUrl = "http://127.0.0.1:8096",
        userId = "u1",
        accessToken = "tok",
    )

    private fun screen(
        widthDp: Int = 390,
        heightDp: Int = 844,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            val profile = resolveArkUiProfile(
                isTvDevice = false,
                windowWidthDp = widthDp,
                windowHeightDp = heightDp,
                lastInputMode = ArkInputMode.TOUCH,
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
                CineArkTheme(profile = profile) {
                    content()
                }
            }
        }
    }

    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher) {
        try {
            compose.waitUntil(5_000) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "找不到 ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    private fun movie(id: String, name: String, rating: Double? = null) = LibraryItem(
        id = id,
        name = name,
        type = ItemType.MOVIE,
        year = 2025,
        communityRating = rating,
    )

    @Test
    fun episodeOverviewDrawsAboveBottomSheetAndBackClosesInOrder() {
        val series = LibraryItem(
            id = "ser-1",
            name = "三体剧集",
            type = ItemType.SERIES,
            year = 2024,
            overview = "剧集总简介",
        )
        val ep1 = LibraryItem(
            id = "ep-1",
            name = "科学边界",
            type = ItemType.EPISODE,
            seriesId = series.id,
            seriesName = series.name,
            indexNumber = 1,
            parentIndexNumber = 1,
            overview = "第一集专属超详细单集简介文案用于验证层级覆盖。",
        )
        var favToggled = false
        screen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    currentItem = series,
                    episodes = listOf(ep1),
                    loading = false,
                ),
                servers = listOf(server),
                activeServer = server,
                favorites = emptyList(),
                onPlay = { _, _ -> },
                onPlayEpisode = {},
                onSelectSeason = {},
                onToggleFavorite = {},
                onTogglePlayed = {},
                onToggleEpisodeFavorite = { favToggled = true },
                onToggleEpisodePlayed = {},
                onLoadExternal = {},
                onPlayExternal = {},
                onFetchSeasons = {},
                onSimilarClick = {},
                onPersonClick = {},
                onBack = {},
            )
        }

        val epCard = SemanticsMatcher("episodeLongClick") { SemanticsActions.OnLongClick in it.config }
        waitFor(epCard)
        compose.onAllNodes(epCard).onFirst().performScrollTo()
        compose.onAllNodes(epCard).onFirst().performTouchInput { longClick() }

        val viewOverviewRow = hasText("查看简介") and hasClickAction()
        waitFor(viewOverviewRow)
        compose.onAllNodes(viewOverviewRow).onFirst().performTouchInput { click() }

        // 简介浮层必须显示在底部抽屉之上（标题「第 1 集 · 科学边界」仅存在于全屏简介浮层），点击不得穿透底部抽屉
        val epOverviewTitle = hasText("第 1 集 · 科学边界")
        waitFor(epOverviewTitle)
        compose.onAllNodes(epOverviewTitle).onFirst().assertIsDisplayed()
        compose.onRoot().performTouchInput { click(Offset(centerX, height * 0.72f)) }
        compose.waitForIdle()
        assertFalse("点击简介浮层不得穿透触发底层加入收藏", favToggled)

        // 第一次返回仅关闭简介，保留单集菜单抽屉；第二次返回才关闭单集菜单
        back()
        compose.waitUntil(5_000) { !exists(epOverviewTitle) }
        waitFor(viewOverviewRow)
        back()
        compose.waitUntil(5_000) { !exists(viewOverviewRow) }
    }

    @Test
    fun personBioOverlayBlocksClickThroughToUnderlyingWork() {
        var openedWork by mutableStateOf<String?>(null)
        val person = CastMember(name = "刘慈欣", character = "原著")
        val work = movie("w-1", "流浪地球")
        screen {
            PersonDetailsScreen(
                personState = PersonDetailsState(
                    member = person,
                    biography = "测试传记正文，打开后点击任意位置都不应穿透触发底层影视作品卡片。",
                    works = listOf(work),
                    loading = false,
                ),
                onItemClick = { openedWork = it.id },
                onChartWorkClick = {},
                onBack = {},
            )
        }

        val bioTrigger = hasText("测试传记正文", substring = true) and hasClickAction()
        waitFor(bioTrigger)
        compose.onAllNodes(bioTrigger).onFirst().performTouchInput { click() }
        compose.waitForIdle()

        // 点击覆盖层中部与下部（底层作品卡片区域），不得触发作品点击
        compose.onRoot().performTouchInput { click(Offset(centerX, height * 0.65f)) }
        compose.waitForIdle()
        assertNull("点击人物传记浮层不应穿透打开底层作品", openedWork)

        back()
        compose.waitForIdle()
    }

    @Test
    fun accountMenuConfirmBackAndRouteDialogScrimBehaveCorrectly() {
        val route1 = ServerRoute(id = "r1", name = "备用线路", url = "http://192.168.1.99:8096")
        val account = WatchAccount(
            id = "acc-m1",
            userName = "测试用户",
            serverName = "移动主服",
            serverType = ServerType.JELLYFIN,
            baseUrl = server.baseUrl,
            defaultBaseUrl = server.baseUrl,
            routes = listOf(route1),
        )
        var step by mutableIntStateOf(0)
        var menuDismissed by mutableStateOf(false)
        var selectedRoute by mutableStateOf<String?>(null)

        screen {
            when (step) {
                0 -> {
                    ArkBackHandler(enabled = !menuDismissed) { menuDismissed = true }
                    if (!menuDismissed) {
                        AccountMenuOverlay(
                            account = account,
                            onAction = {},
                            onDismiss = { menuDismissed = true },
                        )
                    }
                }
                else -> {
                    AccountServerRouteOverlay(
                        account = account,
                        onSelectRoute = { selectedRoute = it ?: "DEFAULT" },
                        onAddRoute = { _, _ -> },
                        onUpdateRoute = { _, _, _ -> },
                        onDeleteRoute = {},
                        onDismiss = {},
                    )
                }
            }
        }

        // 1. 账号菜单二次确认按返回：仅关闭确认页，不关闭整个账号菜单
        val removeBtn = hasText("移除账号") and hasClickAction()
        waitFor(removeBtn)
        compose.onAllNodes(removeBtn).onFirst().performTouchInput { click() }
        waitFor(hasText("确认移除"))
        back()
        compose.waitUntil(5_000) { !exists(hasText("确认移除")) }
        assertFalse("取消移除确认不应关闭账号菜单", menuDismissed)
        waitFor(removeBtn)

        // 2. 服务器线路长按子菜单：点击蒙层外部关闭子菜单，且不穿透选中线路
        compose.runOnIdle { step = 1 }
        val backupRouteBtn = hasText("备用线路") and hasClickAction()
        waitFor(backupRouteBtn)
        compose.onAllNodes(backupRouteBtn).onFirst().performTouchInput { longClick() }
        waitFor(hasText("编辑"))
        compose.onRoot().performTouchInput { click(Offset(24f, 24f)) }
        compose.waitUntil(5_000) { !exists(hasText("编辑")) }
        assertNull("点击线路弹窗蒙层外部不得穿透切换线路", selectedRoute)
    }

    @Test
    fun searchRemountSkipsSpuriousReSearchAndTabletSettingsBackExitsInTouchMode() {
        var queryEditedCount by mutableIntStateOf(0)
        var settingsExited by mutableStateOf(false)
        var stage by mutableIntStateOf(0)
        val store = (context.applicationContext as CineArkApplication).graph.settingsStore
        val hit = movie("hit-1", "三体动画")

        screen(widthDp = 800, heightDp = 1280) {
            if (stage == 0) {
                SearchScreen(
                    searchState = SearchUiState(
                        lastSearchQuery = "三体",
                        serverSearchResults = listOf(hit),
                        searchLoading = false,
                    ),
                    accountState = AccountUiState(servers = listOf(server), activeServer = server),
                    onSearch = {},
                    onQueryEdited = { queryEditedCount++ },
                    onCancelSearch = {},
                    onPick = {},
                    onBack = {},
                    externalQuery = "三体",
                )
            } else {
                ArkBackHandler(enabled = !settingsExited) { settingsExited = true }
                SettingsScreenV2(
                    onBack = { settingsExited = true },
                    store = store,
                )
            }
        }

        waitFor(hasText("三体动画"))
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("搜索页带结果返回重建不应重复触发 onQueryEdited", 0, queryEditedCount)

        // 平板双栏触控模式：点击中间栏输入框后按返回应直接退出设置页，不被 TV 焦点回栏规则拦截
        compose.runOnIdle { stage = 1 }
        val libCat = hasText("媒体库与服务") and hasClickAction()
        waitFor(libCat)
        compose.onAllNodes(libCat).onFirst().performTouchInput { click() }
        val textField = hasSetTextAction()
        waitFor(textField)
        compose.onAllNodes(textField).onFirst().performScrollTo()
        compose.onAllNodes(textField).onFirst().performTouchInput { click() }
        compose.waitForIdle()
        back()
        compose.waitUntil(5_000) { settingsExited }
        assertTrue("平板触控模式下按返回应直接退出设置页", settingsExited)
    }

    @Test
    fun libraryChangingSortResetsGridToTop() {
        val items = (1..36).map { i -> movie("lib-$i", "影片 $i", rating = (i % 10).toDouble()) }
        val gridState = LazyGridState(firstVisibleItemIndex = 18)
        screen {
            LibraryScreen(
                libraryState = LibraryUiState(libraryViewItems = items, loading = false),
                activeServer = server,
                fallbackItems = emptyList(),
                loading = false,
                error = null,
                onItemClicked = {},
                onBack = {},
                externalGridState = gridState,
            )
        }

        val sortPill = hasText("排序：", substring = true) and hasClickAction()
        waitFor(sortPill)
        assertTrue("初始应停留在滚动后的位置（保留返回浏览位）", gridState.firstVisibleItemIndex >= 12)
        compose.onAllNodes(sortPill).onFirst().performTouchInput { click() }

        val nameSort = hasText("名称") and hasClickAction()
        waitFor(nameSort)
        compose.onAllNodes(nameSort).onFirst().performTouchInput { click() }
        compose.waitUntil(5_000) { gridState.firstVisibleItemIndex == 0 }
        assertEquals("切换排序后媒体库网格应自动滚回顶部", 0, gridState.firstVisibleItemIndex)
    }
}
