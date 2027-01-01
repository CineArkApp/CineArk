package app.cineark.tv.feature.account

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.auth.model.ServerRoute
import app.cineark.tv.core.auth.store.db.ServerType
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.feature.library.LibraryScreen
import app.cineark.tv.feature.library.LibrarySortBy
import app.cineark.tv.feature.library.LibraryStatusFilter
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.LibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
class TvFormReviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val backHost = object : ArkBackHandlerHost {
        @androidx.compose.runtime.Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
        }
    }

    private fun pressKey(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 5_000L) {
        compose.waitUntil(timeoutMs) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun tvAddAccountKeepsTwoColumnQrLayout() {
        val tvProfile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
        compose.setContent {
            CompositionLocalProvider(LocalArkUiProfile provides tvProfile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(960.dp, 540.dp)) {
                    AddAccountScreen(
                        loginLoading = false,
                        loginError = null,
                        onAdd = { _, _, _ -> },
                        onLogin = { _, _, _, _, _ -> },
                        onDone = {},
                    )
                }
            }
        }
        assertTrue(
            "TV AddAccountScreen should preserve QR two-column login layout",
            compose.onAllNodesWithText("用手机扫码登录").fetchSemanticsNodes().isNotEmpty(),
        )
    }

    @Test
    fun tvAddAccountProtocolRespondsToPureDpad() {
        val tvProfile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
        compose.setContent {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            CompositionLocalProvider(LocalArkUiProfile provides tvProfile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(960.dp, 540.dp)) {
                    AddAccountScreen(
                        loginLoading = false,
                        loginError = null,
                        onAdd = { _, _, _ -> },
                        onLogin = { _, _, _, _, _ -> },
                        onDone = {},
                    )
                }
            }
        }
        // Single-step DPAD_DOWN traversal: URL -> Username -> Password -> Protocol Accordion
        waitFor(isFocused())
        repeat(3) { pressKey(Key.DirectionDown) }
        waitFor(hasText("服务器协议类型") and isFocused())
        pressKey(Key.Enter)
        waitFor(hasText("Emby") and hasClickAction())
        pressKey(Key.DirectionDown)
        waitFor(hasText("Emby") and isFocused())
        pressKey(Key.Enter)
        waitFor(hasText("当前：Emby（反代误判时可指定）"))
        pressKey(Key.DirectionRight)
        waitFor(hasText("Jellyfin") and isFocused())
        pressKey(Key.Enter)
        waitFor(hasText("当前：Jellyfin（反代误判时可指定）"))
    }

    @Test
    fun tvAccountMenuRespondsToPureDpad() {
        val tvProfile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
        var pickedAction by mutableStateOf<AccountMenuAction?>(null)
        val account = WatchAccount(
            id = "srv-1",
            userName = "阿明",
            serverName = "墨云影院",
            serverType = ServerType.EMBY,
            baseUrl = "http://192.168.1.2:8096",
        )
        compose.setContent {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            CompositionLocalProvider(LocalArkUiProfile provides tvProfile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(960.dp, 540.dp)) {
                    AccountMenuOverlay(
                        account = account,
                        onAction = { pickedAction = it },
                        onDismiss = {},
                    )
                }
            }
        }
        waitFor(hasText("编辑资料") and isFocused())
        // 3 single DPAD_DOWN presses should land directly on 服务器线路 without double-stepping
        repeat(3) { pressKey(Key.DirectionDown) }
        waitFor(hasText("服务器线路") and isFocused())
        pressKey(Key.Enter)
        compose.runOnIdle {
            assertEquals(AccountMenuAction.SERVER_ROUTE, pickedAction)
        }
    }

    @Test
    fun tvLibraryOptionsPanelRespondsToPureDpad() {
        val tvProfile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
        val server = MediaServer("srv-1", "墨云影院", "http://192.168.1.2:8096", type = ServerType.EMBY)
        val sampleItems = listOf(
            LibraryItem("m1", "星际穿越", ItemType.MOVIE, year = 2014, communityRating = 9.3, userDataPlayed = true),
            LibraryItem("m2", "千与千寻", ItemType.MOVIE, year = 2001, communityRating = 9.4, userDataPlayed = false),
        )
        var lastSort by mutableStateOf<LibrarySortBy?>(null)
        var lastCollapse by mutableStateOf(false)
        compose.setContent {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            CompositionLocalProvider(LocalArkUiProfile provides tvProfile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(960.dp, 540.dp)) {
                    LibraryScreen(
                        libraryState = LibraryUiState(libraryViewItems = sampleItems, libraryTotalCount = sampleItems.size),
                        activeServer = server,
                        onItemClicked = {},
                        onBack = {},
                        onOptionsChanged = { sort, _, _, _, collapse ->
                            lastSort = sort
                            lastCollapse = collapse
                        },
                    )
                }
            }
        }
        // Wait for initial grid focus, move up to header, open Options panel via Enter
        waitFor(isFocused())
        pressKey(Key.DirectionUp)
        // Move right from 筛选 -> 排序 -> 媒体库选项
        pressKey(Key.DirectionRight)
        pressKey(Key.DirectionRight)
        pressKey(Key.Enter)
        waitFor(hasText("合并合集"))
        // Move down twice from 排序 -> 筛选 -> 合并合集 (single step each, Switch must not steal focus)
        pressKey(Key.DirectionDown)
        pressKey(Key.DirectionDown)
        waitFor(hasText("合并合集") and isFocused())
        pressKey(Key.Enter)
        compose.runOnIdle {
            assertTrue("合并合集 should toggle on a single Enter press", lastCollapse)
        }
        // Move back up to 排序 nav row and enter Sort tab
        pressKey(Key.DirectionUp)
        pressKey(Key.DirectionUp)
        pressKey(Key.Enter)
        waitFor(hasText("排序方向"))
        pressKey(Key.DirectionDown)
        pressKey(Key.DirectionDown)
        pressKey(Key.Enter)
        compose.runOnIdle {
            assertTrue("Sort option should update via Enter", lastSort != null)
        }
        // Navigate up to 重置 chip and activate it; panel must NOT lose focus when 重置 disappears!
        repeat(6) {
            if (compose.onAllNodes(hasText("重置") and isFocused()).fetchSemanticsNodes().isNotEmpty()) return@repeat
            pressKey(Key.DirectionUp)
        }
        waitFor(hasText("重置") and isFocused())
        pressKey(Key.Enter)
        waitFor(hasText("降序") and isFocused())
        compose.runOnIdle {
            assertTrue("Reset should clear collapseCollections", !lastCollapse)
        }
    }

    @Test
    fun tvLibraryEmptyFilterRestoreReturnsFocusToHeader() {
        val tvProfile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
        val server = MediaServer("srv-1", "墨云影院", "http://192.168.1.2:8096", type = ServerType.EMBY)
        val sampleItems = listOf(
            LibraryItem("m1", "星际穿越", ItemType.MOVIE, year = 2014, communityRating = 9.3, userDataPlayed = true),
            LibraryItem("m2", "千与千寻", ItemType.MOVIE, year = 2001, communityRating = 9.4, userDataPlayed = false),
        )
        compose.setContent {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            CompositionLocalProvider(LocalArkUiProfile provides tvProfile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(960.dp, 540.dp)) {
                    LibraryScreen(
                        libraryState = LibraryUiState(libraryViewItems = sampleItems, libraryTotalCount = sampleItems.size),
                        activeServer = server,
                        onItemClicked = {},
                        onBack = {},
                    )
                }
            }
        }
        waitFor(isFocused())
        // Move to header 筛选 pill and open Filter panel
        pressKey(Key.DirectionUp)
        waitFor(hasText("筛选") and isFocused())
        pressKey(Key.Enter)
        waitFor(hasText("已播放") and isFocused())
        // Select 未看完 (0 matching items) and close panel -> shows 无匹配内容 & focuses header 筛选：未看完
        repeat(4) {
            if (compose.onAllNodes(hasText("未看完") and isFocused()).fetchSemanticsNodes().isNotEmpty()) return@repeat
            pressKey(Key.DirectionDown)
        }
        waitFor(hasText("未看完") and isFocused())
        pressKey(Key.Enter)
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        waitFor(hasText("无匹配内容"))
        waitFor(hasText("筛选：未看完") and isFocused())
        // Reopen Filter panel from header, toggle 未看完 OFF -> grid remounts, Back MUST keep focus on header 筛选 (not stolen by grid!)
        pressKey(Key.Enter)
        waitFor(hasText("已播放") and isFocused())
        repeat(4) {
            if (compose.onAllNodes(hasText("未看完") and isFocused()).fetchSemanticsNodes().isNotEmpty()) return@repeat
            pressKey(Key.DirectionDown)
        }
        waitFor(hasText("未看完") and isFocused())
        pressKey(Key.Enter)
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        waitFor(hasText("2 项"))
        waitFor(hasText("筛选") and isFocused())
    }

    @Test
    fun tvServerRouteDeleteAndCancelRestoreFocus() {
        val tvProfile = resolveArkUiProfile(true, windowWidthDp = 960, windowHeightDp = 540)
        var routes by mutableStateOf(
            listOf(ServerRoute(id = "r1", name = "LineA", url = "http://127.0.0.1:18096")),
        )
        var pendingDeleteId by mutableStateOf<String?>(null)
        compose.setContent {
            LocalInputModeManager.current.requestInputMode(InputMode.Keyboard)
            androidx.compose.runtime.LaunchedEffect(pendingDeleteId) {
                val id = pendingDeleteId ?: return@LaunchedEffect
                kotlinx.coroutines.delay(60)
                routes = routes.filterNot { it.id == id }
                pendingDeleteId = null
            }
            val account = WatchAccount(
                id = "srv-1",
                userName = "阿明",
                serverName = "墨云影院",
                serverType = ServerType.EMBY,
                baseUrl = "http://127.0.0.1:18096",
                routes = routes,
            )
            CompositionLocalProvider(LocalArkUiProfile provides tvProfile, LocalArkBackHandlerHost provides backHost) {
                Box(Modifier.requiredSize(960.dp, 540.dp)) {
                    AccountServerRouteOverlay(
                        account = account,
                        onSelectRoute = {},
                        onAddRoute = { _, _ -> },
                        onUpdateRoute = { _, _, _ -> },
                        onDeleteRoute = { id -> pendingDeleteId = id },
                        onDismiss = {},
                    )
                }
            }
        }
        waitFor(hasText("默认线路") and isFocused())
        // Move down to LineA and press Menu -> opens modal with 编辑 focused
        pressKey(Key.DirectionDown)
        waitFor(hasText("LineA") and isFocused())
        pressKey(Key.Menu)
        waitFor(hasText("编辑") and isFocused())
        // Cancel modal -> focus must return to LineA
        pressKey(Key.DirectionDown)
        pressKey(Key.DirectionDown)
        waitFor(hasText("取消") and isFocused())
        pressKey(Key.Enter)
        waitFor(hasText("LineA") and isFocused())
        // Reopen modal and Delete LineA asynchronously -> focus MUST recover to 默认线路 (not lost!)
        pressKey(Key.Menu)
        waitFor(hasText("编辑") and isFocused())
        pressKey(Key.DirectionDown)
        waitFor(hasText("删除") and isFocused())
        pressKey(Key.Enter)
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText("LineA").fetchSemanticsNodes().isEmpty()
        }
        waitFor(hasText("默认线路") and isFocused())
    }
}
