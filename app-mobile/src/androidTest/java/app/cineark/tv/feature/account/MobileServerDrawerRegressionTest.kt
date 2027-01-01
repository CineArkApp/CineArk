package app.cineark.tv.feature.account

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.home.HubServerLibrariesSection
import app.cineark.tv.feature.settings.SettingsScreenV2
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.LibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 移动端「服务器与媒体库」抽屉默认折叠与触控导航回归测试。 */
class MobileServerDrawerRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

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

    private val libraryViews = listOf(
        MediaLibraryView(id = "v-1", name = "动画电影", collectionType = "movies"),
        MediaLibraryView(id = "v-2", name = "华语电影", collectionType = "movies"),
        MediaLibraryView(id = "v-3", name = "外语电影", collectionType = "movies"),
        MediaLibraryView(id = "v-4", name = "国产剧", collectionType = "tvshows"),
        MediaLibraryView(id = "v-5", name = "日韩剧", collectionType = "tvshows"),
        MediaLibraryView(id = "v-6", name = "欧美剧", collectionType = "tvshows"),
        MediaLibraryView(id = "v-7", name = "纪录片", collectionType = "movies"),
    )

    private val sampleLibraryItems = listOf(
        LibraryItem(id = "lib-1", name = "千与千寻", type = ItemType.MOVIE, year = 2001),
        LibraryItem(id = "lib-2", name = "铃芽之旅", type = ItemType.MOVIE, year = 2022),
    )

    private enum class TestScreen {
        DASHBOARD,
        SETTINGS,
        LIBRARY,
        WHO_IS_WATCHING,
        ADD_ACCOUNT,
    }

    private fun setAppContent(content: @Composable () -> Unit) {
        compose.setContent {
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(
                isTvDevice = false,
                windowWidthDp = config.screenWidthDp,
                windowHeightDp = config.screenHeightDp,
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

    private fun tapNode(matcher: SemanticsMatcher) {
        waitFor(matcher)
        compose.onAllNodes(matcher).onFirst().performTouchInput { click() }
        compose.waitForIdle()
    }

    @Test
    fun mobileHubOpensChosenLibraryAndSettingsOpensAccounts() {
        var tab by mutableStateOf(DashboardTab.HOME)
        var screen by mutableStateOf(TestScreen.DASHBOARD)
        var opened by mutableStateOf<Pair<MediaServer, MediaLibraryView>?>(null)
        setAppContent {
            when (screen) {
                TestScreen.DASHBOARD -> DashboardScreen(
                    items = sampleLibraryItems,
                    selectedTab = tab,
                    onTabSelected = { tab = it },
                    onItemClick = {},
                    hubServers = listOf(server),
                    activeServerId = server.id,
                    hubServerLibraries = listOf(HubServerLibrariesSection(server, libraryViews)),
                    onOpenServerLibraryView = { srv, view ->
                        opened = srv to view
                        screen = TestScreen.LIBRARY
                    },
                    onSettingsClick = { screen = TestScreen.SETTINGS },
                )
                TestScreen.LIBRARY -> {
                    val (srv, view) = checkNotNull(opened)
                    BackHandler { screen = TestScreen.DASHBOARD }
                    LibraryScreen(
                        libraryState = LibraryUiState(libraryViewItems = sampleLibraryItems),
                        activeServer = srv,
                        loading = false,
                        onItemClicked = {},
                        onBack = { screen = TestScreen.DASHBOARD },
                        titleOverride = view.name,
                        activeLibraryViewId = view.id,
                    )
                }
                TestScreen.SETTINGS -> SettingsScreenV2(
                    onBack = { screen = TestScreen.DASHBOARD },
                    activeServerLabel = server.name,
                    activeAccountLabel = server.username,
                    onSwitchServerClick = { screen = TestScreen.WHO_IS_WATCHING },
                )
                TestScreen.WHO_IS_WATCHING -> WhoIsWatchingScreen(
                    accounts = listOf(
                        WatchAccount(
                            id = server.id,
                            userName = requireNotNull(server.username),
                            serverName = server.name,
                            serverType = server.type,
                        ),
                    ),
                    onAccountChosen = {},
                    onAddAccount = {},
                )
                else -> error("意外页面 $screen")
            }
        }

        tapNode(hasText("影库") and hasClickAction())
        tapNode(hasText("媒体库") and hasClickAction())
        tapNode(hasText("动画电影") and hasClickAction())
        waitFor(hasText("千与千寻"))
        compose.runOnIdle { assertEquals(server to libraryViews.first(), opened) }
        back()
        waitFor(hasText("动画电影"))
        tapNode(hasText("设置") and hasClickAction())
        tapNode(hasContentDescription("切换服务器") and hasClickAction())
        waitFor(hasText("谁在看？"))
    }

    @Test
    fun tabletSettingsMultiPaneShowsBackAndSwitchServerEntry() {
        var switched = false
        var backed = false
        compose.setContent {
            val tabletProfile = resolveArkUiProfile(
                isTvDevice = false,
                windowWidthDp = 1024,
                windowHeightDp = 768,
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
                CineArkTheme(profile = tabletProfile) {
                    SettingsScreenV2(
                        onBack = { backed = true },
                        activeServerLabel = server.name,
                        activeAccountLabel = server.username,
                        onSwitchServerClick = { switched = true },
                    )
                }
            }
        }

        waitFor(hasContentDescription("返回") and hasClickAction())
        tapNode(hasContentDescription("切换服务器") and hasClickAction())
        compose.runOnIdle { assertTrue("平板设置页应可直接点击切换服务器", switched) }

        tapNode(hasContentDescription("返回") and hasClickAction())
        compose.runOnIdle { assertTrue("平板设置页左上角应展示返回键并响应返回", backed) }
    }

    @Test
    fun mobileHubLibrariesShowsPerServerManageAction() {
        val serverB = server.copy(id = "srv-2", name = "星空影院", baseUrl = "http://127.0.0.1:8097")
        var managedServer by mutableStateOf<MediaServer?>(null)
        setAppContent {
            DashboardScreen(
                items = sampleLibraryItems,
                selectedTab = DashboardTab.LIBRARY,
                onTabSelected = {},
                onItemClick = {},
                hubServers = listOf(server, serverB),
                activeServerId = server.id,
                hubServerLibraries = listOf(
                    HubServerLibrariesSection(server, libraryViews.take(2), rawViewsCount = 2),
                    HubServerLibrariesSection(serverB, libraryViews.drop(2).take(2), rawViewsCount = 2),
                ),
                onManageServerLibraries = { managedServer = it },
            )
        }

        waitFor(hasText("墨云阁"))
        tapNode(hasText("管理") and hasClickAction())
        compose.runOnIdle { assertEquals(server.id, managedServer?.id) }
    }
}
