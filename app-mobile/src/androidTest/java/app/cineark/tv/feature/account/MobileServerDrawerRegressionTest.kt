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
import app.cineark.tv.feature.home.DashboardLibraryDirectoriesGrid
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.state.LibraryUiState
import kotlinx.coroutines.delay
import org.junit.Assert.assertFalse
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
    fun mobileDrawerDefaultsCollapsedAndNavigatesAcrossEntries() {
        var screen by mutableStateOf(TestScreen.DASHBOARD)
        var drawerVisible by mutableStateOf(false)
        var allLibrariesServer by mutableStateOf<MediaServer?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        var libraryState by mutableStateOf(LibraryUiState(libraryViewItems = emptyList()))
        var libraryLoading by mutableStateOf(true)
        var activeViewId by mutableStateOf<String?>(null)
        var activeTitle by mutableStateOf<String?>(null)

        setAppContent {
            LaunchedEffect(screen, activeViewId) {
                if (screen == TestScreen.LIBRARY && activeViewId != null) {
                    libraryLoading = true
                    libraryState = libraryState.copy(libraryViewItems = emptyList())
                    delay(80)
                    libraryLoading = false
                    libraryState = libraryState.copy(libraryViewItems = sampleLibraryItems)
                }
            }
            val hasRootOverlay = screen == TestScreen.DASHBOARD && (drawerVisible || allLibrariesServer != null)
            Box(Modifier.fillMaxSize()) {
                when (screen) {
                    TestScreen.DASHBOARD -> DashboardScreen(
                        items = sampleLibraryItems,
                        selectedTab = DashboardTab.HISTORY,
                        onTabSelected = {},
                        onItemClick = {},
                        onAccountClick = { drawerVisible = true },
                        accountLabel = server.name,
                        hasExternalOverlay = hasRootOverlay,
                        returnFocus = returnFocus,
                        onSaveReturnFocus = { returnFocus = it },
                        onReturnFocusConsumed = { returnFocus = null },
                    )
                    TestScreen.LIBRARY -> LibraryScreen(
                        libraryState = libraryState,
                        activeServer = server,
                        loading = libraryLoading,
                        onItemClicked = {},
                        onBack = { screen = TestScreen.DASHBOARD },
                        titleOverride = activeTitle,
                        activeLibraryViewId = activeViewId,
                    )
                    TestScreen.WHO_IS_WATCHING -> WhoIsWatchingScreen(
                        accounts = listOf(
                            WatchAccount(
                                id = server.id,
                                userName = server.username ?: "jacker",
                                serverName = server.name,
                                serverType = server.type,
                            ),
                        ),
                        onAccountChosen = { screen = TestScreen.DASHBOARD },
                        onAddAccount = { screen = TestScreen.ADD_ACCOUNT },
                    )
                    TestScreen.ADD_ACCOUNT -> AddAccountScreen(
                        loginLoading = false,
                        loginError = null,
                        onAdd = { _, _, _ -> },
                        onLogin = { _, _, _, _, _ -> },
                        onDone = { screen = TestScreen.DASHBOARD },
                        onBack = { screen = TestScreen.DASHBOARD },
                    )
                }
                val allSrv = allLibrariesServer
                if (allSrv != null && screen == TestScreen.DASHBOARD) {
                    DashboardLibraryDirectoriesGrid(
                        server = allSrv,
                        views = libraryViews,
                        onOpenLibraryView = { _, view ->
                            allLibrariesServer = null
                            activeViewId = view.id
                            activeTitle = view.name
                            screen = TestScreen.LIBRARY
                        },
                        onBack = { allLibrariesServer = null },
                    )
                }
                if (screen == TestScreen.DASHBOARD) {
                    ServerLibraryDrawerOverlay(
                        visible = drawerVisible,
                        servers = listOf(server),
                        activeServerId = server.id,
                        librariesForServer = { DrawerServerLibraries(views = libraryViews) },
                        onSelectServer = { drawerVisible = false },
                        onSelectRoute = { _, _ -> },
                        onOpenLibraryView = { _, view ->
                            drawerVisible = false
                            activeViewId = view.id
                            activeTitle = view.name
                            screen = TestScreen.LIBRARY
                        },
                        onOpenAllLibraries = { srv ->
                            drawerVisible = false
                            allLibrariesServer = srv
                        },
                        onRetryServerLibraries = {},
                        onAddServer = {
                            drawerVisible = false
                            screen = TestScreen.ADD_ACCOUNT
                        },
                        onManageAccounts = {
                            drawerVisible = false
                            screen = TestScreen.WHO_IS_WATCHING
                        },
                        onDismiss = { drawerVisible = false },
                    )
                }
            }
        }

        tapNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("服务器与媒体库"))
        assertFalse("媒体库默认应为折叠状态", exists(hasText("动画电影")))

        tapNode(hasText("媒体库") and hasClickAction())
        waitFor(hasText("动画电影"))
        tapNode(hasText("动画电影") and hasClickAction())
        waitFor(hasText("千与千寻"))

        compose.runOnIdle { screen = TestScreen.DASHBOARD }
        compose.waitForIdle()

        tapNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("服务器与媒体库"))
        assertFalse("重新打开抽屉后媒体库仍应默认折叠", exists(hasText("动画电影")))
        tapNode(hasText("媒体库") and hasClickAction())
        waitFor(hasText("其余 2 个 ›"))
        tapNode(hasText("其余 2 个 ›") and hasClickAction())
        waitFor(hasText("墨云阁 · 媒体库 (7)"))

        back()
        tapNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("服务器与媒体库"))
        tapNode(hasText("管理全部账号") and hasClickAction())
        waitFor(hasText("谁在看？"))
    }
}
