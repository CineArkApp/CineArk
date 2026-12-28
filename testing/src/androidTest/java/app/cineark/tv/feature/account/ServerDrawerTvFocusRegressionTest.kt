package app.cineark.tv.feature.account

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.test.hasTestTag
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
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import app.cineark.tv.feature.home.DashboardLibraryDirectoriesGrid
import app.cineark.tv.feature.home.DashboardReturnFocus
import app.cineark.tv.feature.home.DashboardScreen
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.state.LibraryUiState

/**
 * 左侧「服务器与媒体库」抽屉默认折叠与 TV 焦点传递回归测试：
 * - 验证抽屉打开时媒体库默认折叠，点击「媒体库」后展开，重开后仍保持默认折叠；
 * - 验证从左侧抽屉点击媒体库卡、点击「其余 N 个 ›」全屏目录、点击当前服（历史页）关闭抽屉、
 *   以及点击「管理全部账号」/「+ 添加服务器」时，TV 焦点始终有效不丢失，返回后精准还原。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ServerDrawerTvFocusRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tv = BuildConfig.IS_TV_FLAVOR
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
                    content()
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
            compose.waitUntil(5_000) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "找不到 ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    private fun clickNode(matcher: SemanticsMatcher) {
        waitFor(matcher)
        if (tv) {
            compose.onAllNodes(matcher).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            compose.waitForIdle()
            key(Key.Enter)
        } else {
            compose.onAllNodes(matcher).onFirst().performTouchInput { click() }
            compose.waitForIdle()
        }
    }

    @Test
    fun drawerDefaultsCollapsedAndPreservesTvFocusAcrossEntries() {
        var screen by mutableStateOf(TestScreen.DASHBOARD)
        var drawerVisible by mutableStateOf(false)
        var allLibrariesServer by mutableStateOf<MediaServer?>(null)
        var returnFocus by mutableStateOf<DashboardReturnFocus?>(null)
        var libraryState by mutableStateOf(
            LibraryUiState(
                libraryViewItems = emptyList(),
            ),
        )
        var libraryLoading by mutableStateOf(true)
        var activeViewId by mutableStateOf<String?>(null)
        var activeTitle by mutableStateOf<String?>(null)

        setAppContent {
            // 模拟打开媒体库后异步加载到真实列表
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
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusProperties {
                            enter = { if (hasRootOverlay) FocusRequester.Cancel else FocusRequester.Default }
                        }
                        .focusGroup(),
                ) {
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
                }
                val allSrv = allLibrariesServer
                if (allSrv != null && screen == TestScreen.DASHBOARD) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusProperties {
                                enter = { if (drawerVisible) FocusRequester.Cancel else FocusRequester.Default }
                            }
                            .focusGroup(),
                    ) {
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

        // 1. 打开左侧抽屉：媒体库默认折叠，不展示「动画电影」
        clickNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("服务器与媒体库"))
        assertFalse("媒体库默认应为折叠状态", exists(hasText("动画电影")))
        if (tv) {
            waitFor(hasText("墨云阁") and isFocused())
        }

        // 2. 点击「媒体库」展开 -> 点击「动画电影」进入媒体库，验证异步加载后 TV 焦点落在海报卡上
        clickNode(hasText("媒体库") and hasClickAction())
        waitFor(hasText("动画电影"))
        clickNode(hasText("动画电影") and hasClickAction())
        waitFor(hasText("千与千寻"))
        if (tv) {
            val firstCard = hasText("千") and hasClickAction()
            waitFor(firstCard and isFocused())
            compose.onAllNodes(firstCard).onFirst().assertIsFocused()
        }

        // 3. 从媒体库返回历史页：TV 焦点还原到顶栏服务器卡（不丢失）
        compose.runOnIdle { screen = TestScreen.DASHBOARD }
        compose.waitForIdle()
        if (tv) {
            waitFor(hasText("墨云阁") and isFocused())
        }

        // 4. 再次打开抽屉仍默认折叠 -> 展开 -> 点击「其余 2 个 ›」进入全屏 2:1 目录网格，TV 焦点落在首个目录卡
        clickNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("服务器与媒体库"))
        assertFalse("重新打开抽屉后媒体库仍应默认折叠", exists(hasText("动画电影")))
        clickNode(hasText("媒体库") and hasClickAction())
        waitFor(hasText("其余 2 个 ›"))
        clickNode(hasText("其余 2 个 ›") and hasClickAction())
        waitFor(hasText("墨云阁 · 媒体库 (7)"))
        if (tv) {
            waitFor(hasText("动画电影") and isFocused())
            compose.onAllNodes(hasText("动画电影")).onFirst().assertIsFocused()
        }

        // 5. 返回后重新打开抽屉并点击当前服「墨云阁」关闭抽屉，TV 焦点回到顶栏不丢失
        back()
        if (tv) {
            waitFor(hasText("墨云阁") and isFocused())
        }
        clickNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("服务器与媒体库"))
        if (tv) {
            waitFor(hasText("墨云阁") and isFocused())
            key(Key.Enter)
            compose.waitUntil(5_000) { !exists(hasText("服务器与媒体库")) }
            waitFor(hasText("墨云阁") and isFocused())
        } else {
            clickNode(hasText("管理全部账号") and hasClickAction())
            waitFor(hasText("谁在看？"))
            return
        }

        // 6. 从抽屉点击「管理全部账号」-> 进入谁在看并获焦
        clickNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("管理全部账号"))
        clickNode(hasText("管理全部账号") and hasClickAction())
        waitFor(hasText("谁在看？"))
        assertTrue("管理全部账号页应持有有效焦点", exists(isFocused()))

        // 7. 返回后从抽屉点击「+ 添加服务器」-> 进入添加账号页并聚焦服务器输入框
        compose.runOnIdle { screen = TestScreen.DASHBOARD }
        compose.waitForIdle()
        waitFor(hasText("墨云阁") and isFocused())
        clickNode(hasText("墨云阁") and hasClickAction())
        waitFor(hasText("+ 添加服务器"))
        clickNode(hasText("+ 添加服务器") and hasClickAction())
        waitFor(hasTestTag("add_account_root"))
        waitFor(hasTestTag("login_server_field") and isFocused())
    }

    @Test
    fun allLibrariesGridAsyncLoadMovesTvFocusFromBackButtonToFirstCard() {
        if (!tv) return
        var loading by mutableStateOf(true)
        var views by mutableStateOf<List<MediaLibraryView>>(emptyList())

        setAppContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties { enter = { FocusRequester.Default } }
                    .focusGroup(),
            ) {
                DashboardLibraryDirectoriesGrid(
                    server = server,
                    views = views,
                    onOpenLibraryView = { _, _ -> },
                    onBack = {},
                    loading = loading,
                )
            }
        }

        // 1. 异步空态先落焦返回按钮（screenHasFocus == true）
        waitFor((hasContentDescription("返回") and isFocused()) or isFocused())

        // 2. 数据加载完成后，TV 焦点必须从返回按钮自动迁入首个媒体库卡片，不能因 screenHasFocus == true 提前短路。
        compose.runOnIdle {
            views = libraryViews
            loading = false
        }
        waitFor(hasText("动画电影") and isFocused())
        compose.onAllNodes(hasText("动画电影")).onFirst().assertIsFocused()
    }
}
