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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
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
import app.cineark.tv.BuildConfig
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
 * 设置页 TV D-Pad 左右焦点切换与根容器 focusGroup 隔离回归测试：
 * - 复现并防护 MainActivity 根容器 focusProperties 覆盖 verticalScroll/CategoryRailItem canFocus 导致无法 ←/→ 切焦点的回归；
 * - 覆盖左栏分类 ↔ 中栏设置项双向切换、SettingStepperRow ←/→ 步进与首项回左栏、并排按钮左右移动及子页左键不逃逸。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class SettingsTvFocusRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tv = BuildConfig.IS_TV_FLAVOR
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
                    Checkbox(checked = LocalArkUiProfile.current.isTv == tv, onCheckedChange = null)
                    // 复刻 MainActivity 根容器的 focusGroup + enter 屏蔽包装，防止祖先 focusProperties 覆写子 ScrollableNode.canFocus。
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
            if (!tv) {
                val displayCat = hasText("界面与视觉") and hasClickAction()
                waitFor(displayCat)
                compose.onAllNodes(displayCat).onFirst().performTouchInput { click() }
                waitFor(hasText("启动页面"))
                assertFalse("手机端不应展示卡片光晕", exists(hasText("卡片光晕")))
                assertFalse("手机端不应展示焦点边框呼吸", exists(hasText("焦点边框呼吸")))
                assertFalse("手机端不应展示焦点自由移动", exists(hasText("焦点自由移动")))
                back()
                waitFor(displayCat)

                val playbackCat = hasText("播放与解码") and hasClickAction()
                waitFor(playbackCat)
                compose.onAllNodes(playbackCat).onFirst().performTouchInput { click() }
                waitFor(hasText("默认视频版本"))
                assertFalse("手机端不应展示 IEC 源码直通", exists(hasText("IEC 源码直通")))
                assertFalse("手机端不应展示 IEC 直通", exists(hasText("IEC 直通")))
                assertFalse("手机端不应展示显示与刷新率分组", exists(hasText("显示与刷新率")))
                assertFalse("手机端不应展示自动匹配视频帧率", exists(hasText("自动匹配视频帧率")))
                assertFalse("手机端不应展示切换黑屏延迟起播", exists(hasText("切换黑屏延迟起播")))
                back()
                waitFor(displayCat)

                val controlsCat = hasText("播控与跳过") and hasClickAction()
                waitFor(controlsCat)
                compose.onAllNodes(controlsCat).onFirst().performTouchInput { click() }
                waitFor(hasText("返回键二次确认退出"))
                assertFalse("手机端不应展示快进 / 快退步长", exists(hasText("快进 / 快退步长")))
                assertFalse("手机端不应展示跳转确认延迟", exists(hasText("跳转确认延迟")))
                back()
                waitFor(displayCat)
                return
            }

            val displayRail = hasText("界面与视觉") and hasClickAction()
            val playbackRail = hasText("播放与解码") and hasClickAction()
            val libraryRail = hasText("媒体库与服务") and hasClickAction()
            val dataRail = hasText("数据与关于") and hasClickAction()

            // 1. 初始落焦于左侧「界面与视觉」
            waitFor(displayRail and isFocused())
            compose.onAllNodes(displayRail).onFirst().assertIsFocused()

            // 2. 按 → 必须直接进入中栏设置项「启动页面」（绝不落空或卡在不可见 ScrollView 容器上）
            key(Key.DirectionRight)
            val startupRow = hasText("启动页面") and hasClickAction()
            waitFor(startupRow and isFocused())
            compose.onAllNodes(displayRail).onFirst().assertIsNotFocused()

            // 3. 在分档步进器上按 → 调档（首页推荐 -> 谁在看），按 ← 退回（谁在看 -> 首页推荐），首项再按 ← 返回左栏「界面与视觉」
            key(Key.DirectionRight)
            compose.waitUntil(3_000) { store.state.value.startupPage == "谁在看" }
            compose.onAllNodes(startupRow).onFirst().assertIsFocused()

            key(Key.DirectionLeft)
            compose.waitUntil(3_000) { store.state.value.startupPage == "首页推荐" }
            compose.onAllNodes(startupRow).onFirst().assertIsFocused()

            key(Key.DirectionLeft)
            waitFor(displayRail and isFocused())
            compose.onAllNodes(displayRail).onFirst().assertIsFocused()

            // 4. 切换到「播放与解码」：按 → 进入中栏真实设置行，按 ← 精准回到「播放与解码」（绝不跳到「弹幕体验」）
            key(Key.DirectionDown)
            waitFor(playbackRail and isFocused())
            key(Key.DirectionRight)
            compose.waitUntil(3_000) {
                exists(isFocused() and hasClickAction()) && !exists(playbackRail and isFocused())
            }
            // 当前落在「默认视频版本」或「音频输出模式」等非首项步进器行，按 ← 直接回「播放与解码」
            key(Key.DirectionLeft)
            waitFor(playbackRail and isFocused())
            compose.onAllNodes(playbackRail).onFirst().assertIsFocused()

            // 5. 切到「媒体库与服务」：按 → 进入中栏，验证并排按钮「保存 API Key」↔「测试连接」左右切换及回左栏
            key(Key.DirectionDown) // 播控与跳过
            key(Key.DirectionDown) // 弹幕体验
            key(Key.DirectionDown) // 媒体库与服务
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

            // 6. 切到末类「数据与关于」：按 → 进入中栏，按 ← 精准回到「数据与关于」
            key(Key.DirectionDown)
            waitFor(dataRail and isFocused())
            key(Key.DirectionRight)
            compose.waitUntil(3_000) {
                exists(isFocused() and hasClickAction()) && !exists(dataRail and isFocused())
            }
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
        if (!tv) {
            val displayCat = hasText("界面与视觉") and hasClickAction()
            waitFor(displayCat)
            compose.onAllNodes(displayCat).onFirst().performTouchInput { click() }
            val ratingRow = hasText("评分来源") and hasClickAction()
            waitFor(ratingRow)
            compose.onAllNodes(ratingRow).onFirst().performScrollTo()
            compose.onAllNodes(ratingRow).onFirst().performTouchInput { click() }
            waitFor(hasText("豆瓣"))
            back()
            waitFor(ratingRow)
            return
        }

        val displayRail = hasText("界面与视觉") and hasClickAction()
        waitFor(displayRail and isFocused())

        // 打开「评分来源」子页
        val ratingRow = hasText("评分来源") and hasClickAction()
        waitFor(ratingRow)
        compose.onAllNodes(ratingRow).onFirst().performScrollTo()
        compose.onAllNodes(ratingRow).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(ratingRow and isFocused())
        key(Key.Enter)

        val doubanRow = hasText("豆瓣") and hasClickAction()
        waitFor(doubanRow and isFocused())

        // 子页开启时左栏已禁用（canFocus = false），按 ← 不得逃逸到禁用左栏（防护 MainActivity focusProperties 覆写 canFocus）
        key(Key.DirectionLeft)
        assertFalse("禁用左栏不得获焦", exists(displayRail and isFocused()))
        compose.onAllNodes(doubanRow).onFirst().assertIsFocused()
        assertTrue("子页内按 ← 焦点仍应留在子页内", exists(isFocused() and hasClickAction()))

        // 返回后精准还原到「评分来源」，此时再按 ← 应顺畅返回「界面与视觉」
        back()
        waitFor(ratingRow and isFocused())
        key(Key.DirectionLeft)
        waitFor(displayRail and isFocused())
    }
}
