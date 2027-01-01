package app.cineark.tv.feature.settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.ui.adaptive.ArkSettingsLayoutMode
import app.cineark.tv.core.ui.adaptive.resolveArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveSettingsLayoutMode
import app.cineark.tv.core.ui.platform.ArkBackHandlerHost
import app.cineark.tv.core.ui.platform.LocalArkBackHandlerHost
import app.cineark.tv.core.ui.theme.CineArkTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test

/** 移动端设置页单栏钻取、子页返回与 TV 专属设置隐藏回归测试。 */
class MobileSettingsRegressionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var singlePaneDrilldown = true
    private val host = object : ArkBackHandlerHost {
        @Composable
        override fun Register(enabled: Boolean, onBack: () -> Unit) {
            BackHandler(enabled, onBack)
        }
    }

    private fun screen(content: @Composable () -> Unit) {
        compose.setContent {
            val config = LocalConfiguration.current
            val profile = resolveArkUiProfile(
                isTvDevice = false,
                windowWidthDp = config.screenWidthDp,
                windowHeightDp = config.screenHeightDp,
            )
            singlePaneDrilldown = resolveSettingsLayoutMode(profile) == ArkSettingsLayoutMode.SINGLE_PANE_DRILLDOWN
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

    @Test
    fun mobileSettingsHidesTvOnlyControlsAcrossCategories() {
        val store = (context.applicationContext as CineArkApplication).graph.settingsStore
        screen {
            SettingsScreenV2(
                onBack = { fail("设置页内分类切换不应触发退出") },
                store = store,
            )
        }

        val displayCat = hasText("界面与视觉") and hasClickAction()
        waitFor(displayCat)
        compose.onAllNodes(displayCat).onFirst().performTouchInput { click() }
        waitFor(hasText("启动页面"))
        assertFalse("手机端不应展示卡片光晕", exists(hasText("卡片光晕")))
        assertFalse("手机端不应展示焦点边框呼吸", exists(hasText("焦点边框呼吸")))
        assertFalse("手机端不应展示焦点自由移动", exists(hasText("焦点自由移动")))
        if (singlePaneDrilldown) {
            back()
            waitFor(displayCat)
        }

        val playbackCat = hasText("播放与解码") and hasClickAction()
        waitFor(playbackCat)
        compose.onAllNodes(playbackCat).onFirst().performTouchInput { click() }
        waitFor(hasText("默认片源"))
        assertFalse("手机端不应展示 IEC 源码直通", exists(hasText("IEC 源码直通")))
        assertFalse("手机端不应展示 IEC 直通", exists(hasText("IEC 直通")))
        assertFalse("手机端不应展示显示与刷新率分组", exists(hasText("显示与刷新率")))
        assertFalse("手机端不应展示自动匹配视频帧率", exists(hasText("自动匹配视频帧率")))
        assertFalse("手机端不应展示切换黑屏延迟起播", exists(hasText("切换黑屏延迟起播")))
        if (singlePaneDrilldown) {
            back()
            waitFor(displayCat)
        }

        val controlsCat = hasText("播控与跳过") and hasClickAction()
        waitFor(controlsCat)
        compose.onAllNodes(controlsCat).onFirst().performTouchInput { click() }
        waitFor(hasText("返回键二次确认退出"))
        assertFalse("手机端不应展示快进 / 快退步长", exists(hasText("快进 / 快退步长")))
        assertFalse("手机端不应展示跳转确认延迟", exists(hasText("跳转确认延迟")))
        if (singlePaneDrilldown) {
            back()
            waitFor(displayCat)
        }
    }

    @Test
    fun mobileSettingsSubPageReturnsToCategoryDetail() {
        screen {
            SettingsScreenV2(onBack = { fail("子页返回不应退出设置页") })
        }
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
    }
}
