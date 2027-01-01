package app.cineark.tv.feature.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test

/**
 * 设置页 TV D-Pad 左右焦点切换与根容器 focusGroup 隔离回归测试。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class SettingsTvFocusRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val host = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private fun screen(
        hasRootOverlay: () -> Boolean = { false },
        content: @Composable () -> Unit,
    ) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        compose.setContent {
            val inputModeManager = LocalInputModeManager.current
            LaunchedEffect(Unit) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
            }
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(
                isTvDevice = true,
                windowWidthDp = config.screenWidthDp,
                windowHeightDp = config.screenHeightDp,
            )
            CompositionLocalProvider(LocalArkBackHandlerHost provides host) {
                CineArkTheme(profile = profile) {
                    Checkbox(checked = LocalArkUiProfile.current.isTv, onCheckedChange = null)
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

    @Test
    fun settingsLeftRightDpadMovesBetweenRailContentSteppersAndSideBySideButtons() {
        val store = (context.applicationContext as CineArkApplication).graph.settingsStore
        val originalStartupPage = store.state.value.startupPage
        store.setStartupPage("首页推荐")
        try {
            screen {
                SettingsScreenV2(
                    onBack = { fail("设置页内左右移动不应触发退出") },
                    store = store,
                )
            }

            val displayRail = hasText("界面与视觉") and hasClickAction()
            val playbackRail = hasText("播放与解码") and hasClickAction()
            val libraryRail = hasText("媒体库与服务") and hasClickAction()
            val dataRail = hasText("数据与关于") and hasClickAction()

            waitFor(displayRail and isFocused())
            compose.onAllNodes(displayRail).onFirst().assertIsFocused()

            key(Key.DirectionRight)
            val startupRow = hasText("启动页面") and hasClickAction()
            waitFor(startupRow and isFocused())
            compose.onAllNodes(displayRail).onFirst().assertIsNotFocused()

            key(Key.DirectionRight)
            compose.waitUntil(3_000) { store.state.value.startupPage == "谁在看" }
            compose.onAllNodes(startupRow).onFirst().assertIsFocused()

            key(Key.DirectionLeft)
            compose.waitUntil(3_000) { store.state.value.startupPage == "首页推荐" }
            compose.onAllNodes(startupRow).onFirst().assertIsFocused()

            key(Key.DirectionLeft)
            waitFor(displayRail and isFocused())
            compose.onAllNodes(displayRail).onFirst().assertIsFocused()

            key(Key.DirectionDown)
            waitFor(playbackRail and isFocused())
            key(Key.DirectionRight)
            compose.waitUntil(3_000) {
                exists(isFocused() and hasClickAction()) && !exists(playbackRail and isFocused())
            }
            key(Key.DirectionLeft)
            waitFor(playbackRail and isFocused())
            compose.onAllNodes(playbackRail).onFirst().assertIsFocused()

            key(Key.DirectionDown)
            key(Key.DirectionDown)
            key(Key.DirectionDown)
            waitFor(libraryRail and isFocused())
            key(Key.DirectionRight)
            compose.waitUntil(3_000) {
                exists(isFocused() and hasClickAction()) && !exists(libraryRail and isFocused())
            }
            val saveApiBtn = hasText("保存 API Key") and hasClickAction()
            val testApiBtn = hasText("测试连接") and hasClickAction()
            waitFor(saveApiBtn)
            compose.onAllNodes(saveApiBtn).onFirst().performScrollTo()
            compose.onAllNodes(saveApiBtn).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(saveApiBtn and isFocused())

            key(Key.DirectionRight)
            waitFor(testApiBtn and isFocused())

            key(Key.DirectionLeft)
            waitFor(saveApiBtn and isFocused())

            key(Key.DirectionLeft)
            waitFor(libraryRail and isFocused())

            key(Key.DirectionDown)
            waitFor(dataRail and isFocused())
            key(Key.DirectionRight)
            val exportQrRow = hasText("扫码导出备份") and hasClickAction()
            waitFor(exportQrRow and isFocused())
            compose.onAllNodes(dataRail).onFirst().assertIsNotFocused()

            val crashLogRow = hasText("最近崩溃日志") and hasClickAction()
            waitFor(crashLogRow)
            compose.onAllNodes(crashLogRow).onFirst().performScrollTo()
            compose.onAllNodes(crashLogRow).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
            waitFor(crashLogRow and isFocused())
            key(Key.DirectionDown)
            assertFalse("末行按 ↓ 不得逃逸回左栏", exists(dataRail and isFocused()))
            compose.onAllNodes(crashLogRow).onFirst().assertIsFocused()

            key(Key.DirectionLeft)
            waitFor(dataRail and isFocused())
            assertEquals("首页推荐", store.state.value.startupPage)
        } finally {
            store.setStartupPage(originalStartupPage)
        }
    }

    @Test
    fun settingsSubPageBlocksLeftEscapeToDisabledRailAndRestoresParentFocus() {
        var blocked by mutableStateOf(false)
        screen(hasRootOverlay = { blocked }) {
            SettingsScreenV2(onBack = { fail("子页内按键不应退出设置页") })
        }

        val displayRail = hasText("界面与视觉") and hasClickAction()
        waitFor(displayRail and isFocused())

        val ratingRow = hasText("评分来源") and hasClickAction()
        waitFor(ratingRow)
        compose.onAllNodes(ratingRow).onFirst().performScrollTo()
        compose.onAllNodes(ratingRow).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(ratingRow and isFocused())
        key(Key.Enter)

        val doubanRow = hasText("豆瓣") and hasClickAction()
        waitFor(doubanRow and isFocused())

        key(Key.DirectionLeft)
        assertFalse("禁用左栏不得获焦", exists(displayRail and isFocused()))
        compose.onAllNodes(doubanRow).onFirst().assertIsFocused()
        assertTrue("子页内按 ← 焦点仍应留在子页内", exists(isFocused() and hasClickAction()))

        back()
        waitFor(ratingRow and isFocused())
        key(Key.DirectionLeft)
        waitFor(displayRail and isFocused())
    }
}
