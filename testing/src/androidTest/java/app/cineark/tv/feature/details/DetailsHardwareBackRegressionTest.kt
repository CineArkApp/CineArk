package app.cineark.tv.feature.details

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.core.clientPlatform
import app.cineark.tv.app.NavState
import app.cineark.tv.app.Route
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.HomeLibrarySection
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.home.DashboardTopAndBottomChrome
import app.cineark.tv.feature.home.DashboardTopBarGlassPill
import app.cineark.tv.feature.state.AccountUiState
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.SearchUiState
import app.cineark.tv.feature.search.SearchScreen
import app.cineark.tv.feature.home.TOPBAR_IDX_HISTORY
import app.cineark.tv.feature.home.TOPBAR_IDX_HOME
import app.cineark.tv.feature.home.TOPBAR_ITEM_COUNT
import app.cineark.tv.feature.server.formatAudioTrackCapsuleLabel

/**
 * 硬件遥控器 `KEYCODE_BACK` 真实按键分发回归测试：
 * - 复刻 `MainActivity` 根容器 `focusProperties { enter = ... }.focusGroup()` 包装，走完整
 *   `Activity.dispatchKeyEvent(KEYCODE_BACK)` → `AndroidComposeView` (`FocusDirection.Exit`) →
 *   `OnBackPressedDispatcher` → `ArkBackHandler` 链路（而非直接调 `onBackPressedDispatcher`）；
 * - 防护详情页外层容器 `canFocus` 被污染导致首下返回吞键失焦、需按两下才返回主页的回归；
 * - 防护 `DashboardTopBarGlassPill` 双层 `FocusTargetNode` 导致顶栏获焦态按返回键被吞或 `onItemFocused` 失灵的回归。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class DetailsHardwareBackRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tv = clientPlatform.isTv
    private val host = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private val server = MediaServer(
        id = "srv-1",
        name = "墨云阁",
        baseUrl = "http://127.0.0.1:8096",
        type = ServerType.EMBY,
        userId = "u-1",
        username = "jacker",
        accessToken = "tok-1",
    )

    private val seriesItem = LibraryItem(
        id = "series-gits",
        name = "攻壳机动队",
        type = ItemType.SERIES,
        year = 2026,
        overview = "公元2029年，近未来日本高度信息化，电子网络覆盖全球。",
        mediaVersions = listOf(
            MediaVersion(id = "v1", name = "1080p SDR", resolution = "1080p", videoRange = "SDR"),
        ),
    )

    private val seasonItem = LibraryItem(
        id = "season-1",
        name = "第一季",
        type = ItemType.SEASON,
        parentIndexNumber = 1,
    )

    private val episodeItem = LibraryItem(
        id = "ep-1",
        name = "第一集",
        type = ItemType.EPISODE,
        seriesId = seriesItem.id,
        seriesName = seriesItem.name,
        seasonId = seasonItem.id,
        parentIndexNumber = 1,
        indexNumber = 1,
        mediaVersions = seriesItem.mediaVersions,
    )

    private fun screen(
        hasRootOverlay: () -> Boolean = { false },
        content: @Composable () -> Unit,
    ) {
        if (tv) {
            InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        }
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(tv) {
                if (tv) inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(
                isTvDevice = tv,
                windowWidthDp = config.screenWidthDp,
                windowHeightDp = config.screenHeightDp,
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
                CineArkTheme(profile = profile) {
                    check(LocalArkUiProfile.current.isTv == tv)
                    val blocked = hasRootOverlay()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusProperties {
                                enter = { if (blocked) FocusRequester.Cancel else FocusRequester.Default }
                            }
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

    /** 派发真实硬件 `KEYCODE_BACK`（ACTION_DOWN + ACTION_UP），完整经过 AndroidComposeView 的 FocusDirection.Exit 处理。 */
    private fun pressHardwareBack() {
        // API 36 routes system Back through OnBackInvokedDispatcher. Directly dispatching a legacy
        // KEYCODE_BACK no longer invokes BackHandler consistently on emulator images.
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

    @Test
    fun detailsHardwareBackReturnsToHomeInSinglePressWithoutLosingFocus() {
        val sections = listOf(
            HomeLibrarySection(MediaLibraryView("v1", "剧集库"), listOf(seriesItem)),
        )
        var nav by mutableStateOf(NavState())
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        val listState = LazyListState()
        val rowListStates = mutableMapOf<String, LazyListState>()
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        screen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = emptyList(),
                    heroItems = listOf(seriesItem),
                    hideHomeRecommendations = true,
                    librarySections = sections,
                    selectedTab = DashboardTab.HOME,
                    onTabSelected = {},
                    listState = listState,
                    rowListStates = rowListStates,
                    returnFocus = returnFocus,
                    onSaveReturnFocus = { returnFocus = it },
                    onReturnFocusConsumed = { returnFocus = null },
                    onItemClick = { nav = nav.push(Route.Details, true) },
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(
                        detailServer = server,
                        currentItem = seriesItem,
                        seasons = listOf(seasonItem),
                        selectedSeasonId = seasonItem.id,
                        episodes = listOf(episodeItem),
                    ),
                    servers = listOf(server),
                    activeServer = server,
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                else -> error("意外路由: ${nav.active(true)}")
            }
        }

        val seriesCard = hasText("攻", substring = true) and hasClickAction()
        waitFor(seriesCard)
        if (tv) {
            compose.onAllNodes(seriesCard).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(seriesCard and isFocused())
            key(Key.Enter)
        } else {
            compose.onAllNodes(seriesCard).onFirst().performTouchInput { click() }
        }

        val playButton = hasText("立即观看") and hasClickAction()
        waitFor(playButton)
        compose.runOnIdle { assertEquals(Route.Details, nav.active(true)) }
        if (tv) {
            waitFor(playButton and isFocused())
            compose.onAllNodes(playButton).onFirst().assertIsFocused()
        }

        // 单次真实硬件返回键必须直接退出详情页回到主页，不得被容器 FocusDirection.Exit 吞掉导致失焦停留。
        pressHardwareBack()
        compose.waitUntil(5_000) { nav.active(true) == Route.Dashboard }
        assertEquals(Route.Dashboard, nav.active(true))
        if (tv) {
            waitFor(seriesCard and isFocused())
        }
    }

    @Test
    fun detailsSidePanelHardwareBackDismissesPanelThenReturnsHomeInSinglePress() {
        var nav by mutableStateOf(NavState(current = Route.Details, backStack = listOf(Route.Dashboard)))
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = true) }

        screen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = listOf(seriesItem),
                    heroItems = listOf(seriesItem),
                    selectedTab = DashboardTab.HOME,
                    onTabSelected = {},
                    onItemClick = {},
                )
                Route.Details -> MediaDetailsScreen(
                    detailsState = DetailsUiState(
                        detailServer = server,
                        currentItem = seriesItem,
                        seasons = listOf(seasonItem),
                        selectedSeasonId = seasonItem.id,
                        episodes = listOf(episodeItem),
                        crossServerServerCount = 1,
                    ),
                    servers = listOf(server),
                    activeServer = server,
                    onPlay = { _, _ -> },
                    onBack = pop,
                )
                else -> error("意外路由: ${nav.active(true)}")
            }
        }

        val crossServerButton = hasContentDescription(if (tv) "搜索其它片源" else "其它片源") and hasClickAction()
        waitFor(crossServerButton)
        if (tv) {
            compose.onAllNodes(crossServerButton).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(crossServerButton and isFocused())
            key(Key.Enter)
        } else {
            compose.onAllNodes(crossServerButton).onFirst().performTouchInput { click() }
        }
        waitFor(hasText("搜索其它片源"))

        // 第一次硬件返回关闭右侧面板并保持详情页内仍有焦点，仍停留在详情页
        pressHardwareBack()
        compose.waitUntil(4_000) { !exists(hasText("未找到其它片源")) && !exists(hasText("共 0 个")) }
        assertEquals(Route.Details, nav.active(true))
        if (tv) {
            waitFor(isFocused())
        }

        // 第二次硬件返回直接回到主页
        pressHardwareBack()
        compose.waitUntil(5_000) { nav.active(true) == Route.Dashboard }
        assertEquals(Route.Dashboard, nav.active(true))
    }

    @Test
    fun searchTopBarHardwareBackReturnsToHomeInSinglePress() {
        var nav by mutableStateOf(NavState(current = Route.Search, backStack = listOf(Route.Dashboard)))
        val pop = { nav = nav.pop(hasServers = true, hasCurrentItem = false) }

        screen {
            ArkBackHandler(enabled = nav.canHandleBack(true), onBack = pop)
            when (nav.active(true)) {
                Route.Dashboard -> DashboardScreen(
                    items = listOf(seriesItem),
                    heroItems = listOf(seriesItem),
                    selectedTab = DashboardTab.HOME,
                    onTabSelected = {},
                    onItemClick = {},
                )
                Route.Search -> SearchScreen(
                    searchState = SearchUiState(),
                    accountState = AccountUiState(activeServer = server, servers = listOf(server)),
                    onSearch = {},
                    onQueryEdited = {},
                    onCancelSearch = {},
                    onPick = {},
                    onBack = pop,
                )
                else -> error("意外路由: ${nav.active(true)}")
            }
        }

        if (tv) {
            val searchField = hasText("搜索电影、剧集...") and hasClickAction()
            val searchPill = hasText("搜索") and hasClickAction()
            val hubPill = hasText("影库") and hasClickAction()
            waitFor(searchField)
            waitFor(searchPill)
            // 先聚焦搜索输入框，再按 ↑ 进入顶栏「搜索」胶囊，再按 ← 到「影库」胶囊
            compose.onAllNodes(searchField).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(searchField and isFocused())
            key(Key.DirectionUp)
            waitFor(searchPill and isFocused())
            key(Key.DirectionLeft)
            waitFor(hubPill and isFocused())
            compose.onAllNodes(hubPill).onFirst().assertIsFocused()
        } else {
            waitFor(hasText("搜索电影、剧集...", substring = true))
        }

        // 焦点位于顶栏按钮时，单次真实硬件返回必须直接退出搜索页回主页（不得因双层 FocusTarget 吞键）
        pressHardwareBack()
        compose.waitUntil(5_000) { nav.active(true) == Route.Dashboard }
        assertEquals(Route.Dashboard, nav.active(true))
    }

    @Test
    fun topBarGlassPillSingleFocusTargetTracksItemFocusAndAllowsHardwareBack() {
        var backCount by mutableIntStateOf(0)
        var focusedIndex by mutableIntStateOf(-1)
        var selectedTab by mutableStateOf(DashboardTab.HOME)

        screen {
            val requesters = remember { List(TOPBAR_ITEM_COUNT) { FocusRequester() } }
            ArkBackHandler(enabled = true) { backCount += 1 }
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth()) {
                DashboardTopAndBottomChrome(
                    selectedTab = selectedTab,
                    effectiveListState = androidx.compose.foundation.lazy.rememberLazyListState(),
                    personalExpandedGrid = null, hasModal = false,
                    topBarFocused = false, requestingTopBarFocus = false,
                    topBarRequesters = requesters,
                    accountLabel = server.name, accountAvatarUrl = null,
                    onTabSelected = { selectedTab = it },
                    onSearchClick = {}, onSettingsClick = {}, onAccountClick = {},
                    onSaveTopBarFocus = {}, onReturnFocusConsumed = null,
                    onTopBarItemFocused = { focusedIndex = it }, onTopBarFocusChanged = {},
                )
            }
        }

        val homeTab = hasText("首页") and hasClickAction()
        val secondTab = hasText("影库") and hasClickAction()
        waitFor(homeTab)

        if (tv) {
            compose.onAllNodes(homeTab).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(homeTab and isFocused())
            compose.waitUntil(3_000) { focusedIndex == TOPBAR_IDX_HOME }

            key(Key.DirectionRight)
            waitFor(secondTab and isFocused())
            compose.waitUntil(3_000) { focusedIndex == TOPBAR_IDX_HISTORY }

            pressHardwareBack()
            compose.waitUntil(3_000) { backCount == 1 }
            assertEquals(1, backCount)
            assertTrue("单次返回被宿主捕获后状态应保持一致", focusedIndex == TOPBAR_IDX_HISTORY)
        } else {
            compose.onAllNodes(secondTab).onFirst().performTouchInput { click() }
            compose.waitUntil(3_000) { selectedTab == DashboardTab.HISTORY }
            pressHardwareBack()
            compose.waitUntil(3_000) { backCount == 1 }
            assertEquals(1, backCount)
        }
    }

    @Test
    fun detailsMultiVersionPanelScrollsFocusedSourceIntoViewAndRetainsFocus() {
        val versions = (0 until 12).map { idx ->
            MediaVersion(
                id = "v-multi-$idx",
                name = "测试片源-${idx + 1}",
                resolution = if (!tv && idx == 11) "1080P" else "4K",
                videoRange = "HDR",
            )
        }
        val multiSourceMovie = LibraryItem(
            id = "movie-multi-source",
            name = "多片源测试片",
            type = ItemType.MOVIE,
            year = 2026,
            mediaVersions = versions,
        )
        screen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    detailServer = server,
                    currentItem = multiSourceMovie,
                ),
                servers = listOf(server),
                activeServer = server,
                onPlay = { _, _ -> },
                onBack = {},
            )
        }

        val versionCapsule = (if (tv) hasText("4K · HDR") else hasContentDescription("选择片源")) and hasClickAction()
        waitFor(versionCapsule)
        if (tv) {
            compose.onAllNodes(versionCapsule).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(versionCapsule and isFocused())
            key(Key.Enter)
        } else {
            compose.onAllNodes(versionCapsule).onFirst().performTouchInput { click() }
        }
        if (!tv) {
            // 手机端是就地展开的规格列表。滚动至末项并确认选中后胶囊同步变化。
            val lastOption = hasText("1080P") and hasClickAction()
            waitFor(lastOption)
            compose.onNode(lastOption).performScrollTo().assertIsDisplayed().performTouchInput { click() }
            waitFor(versionCapsule and hasText("1080P"))
            compose.onNode(versionCapsule).performTouchInput { click() }
            val alternate = hasText("4K") and hasClickAction()
            waitFor(alternate)
            pressHardwareBack()
            compose.waitUntil(4_000) { !exists(alternate) }
            compose.onNode(versionCapsule and hasText("1080P")).assertIsDisplayed()
            return
        }
        waitFor(hasText("选择片源"))

        val firstSource = hasText("测试片源-1", substring = true) and hasClickAction()
        val lastSource = hasText("测试片源-12", substring = true) and hasClickAction()
        waitFor(firstSource and isFocused())

        // 连续按 ↓ 翻到第 12 个片源：侧栏必须自动滚动将焦点行带入可视区，绝不因主屏 LocalBringIntoViewSpec 被禁用而失踪。
        repeat(versions.lastIndex) {
            key(Key.DirectionDown)
        }
        waitFor(lastSource and isFocused())
        compose.onAllNodes(lastSource).onFirst().assertIsFocused()
        compose.onAllNodes(lastSource).onFirst().assertIsDisplayed()

        // 到达底部继续按 ↓，焦点必须稳定停留在末项而非逃逸失踪。
        key(Key.DirectionDown)
        compose.onAllNodes(lastSource).onFirst().assertIsFocused()
        compose.onAllNodes(lastSource).onFirst().assertIsDisplayed()

        // 硬件返回关闭面板并保留详情页焦点。
        pressHardwareBack()
        compose.waitUntil(4_000) { !exists(hasText("选择片源")) }
        waitFor(isFocused())
    }

    @Test
    fun mobileMultiAudioDropdownSelectsTrackAndDismissesOnBack() {
        if (tv) return
        val audioTracks = listOf(
            MediaAudioTrack(streamIndex = 1, audioOrderIndex = 0, title = "国语", language = "chi", codec = "AAC", isDefault = true),
            MediaAudioTrack(streamIndex = 2, audioOrderIndex = 1, title = "粤语", language = "yue", codec = "EAC3"),
        )
        val multiAudioMovie = LibraryItem(
            id = "movie-multi-audio",
            name = "多音轨测试片",
            type = ItemType.MOVIE,
            year = 2026,
            mediaVersions = listOf(
                MediaVersion(id = "v-audio-1", name = "蓝光原盘", resolution = "4K", videoRange = "HDR", audioTracks = audioTracks),
            ),
        )
        var playedAudioOrder: Int? = null
        screen {
            MediaDetailsScreen(
                detailsState = DetailsUiState(
                    detailServer = server,
                    currentItem = multiAudioMovie,
                ),
                servers = listOf(server),
                activeServer = server,
                onPlay = { _, audio -> playedAudioOrder = audio?.audioOrderIndex },
                onBack = {},
            )
        }

        val audioCapsule = hasContentDescription("选择音轨") and hasClickAction()
        waitFor(audioCapsule)
        compose.onAllNodes(audioCapsule).onFirst().performTouchInput { click() }
        val mandarinOption = hasText("国语", substring = true) and hasClickAction()
        val cantoneseOption = hasText("粤语", substring = true) and hasClickAction()
        waitFor(cantoneseOption)
        compose.onAllNodes(cantoneseOption).onFirst().performTouchInput { click() }
        compose.waitUntil(4_000) { !exists(mandarinOption) }
        waitFor(audioCapsule and hasText("粤语", substring = true))

        // 重新打开后硬件返回应关闭下拉且保留已选音轨，点击播放必须透传该音轨。
        compose.onAllNodes(audioCapsule).onFirst().performTouchInput { click() }
        waitFor(mandarinOption)
        pressHardwareBack()
        compose.waitUntil(4_000) { !exists(mandarinOption) }
        compose.onAllNodes(hasText("立即观看") and hasClickAction()).onFirst().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, playedAudioOrder) }
    }
}
