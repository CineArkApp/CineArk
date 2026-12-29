package app.cineark.tv.feature.player

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.app.MainActivity
import app.cineark.tv.app.Route
import app.cineark.tv.feature.settings.MobileSettingsStore
import app.cineark.tv.feature.settings.setAutoEnterPip
import app.cineark.tv.feature.settings.setBackgroundAudioPlayback
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 移动端 MainActivity 系统级画中画（PiP）真机/模拟器运行验证：
 * 覆盖进入系统小窗、小窗 RemoteAction 广播暂停/恢复、小窗展开回全屏前台（验证 wasInPipBeforeStop 清除），
 * 以及回前台后再次切回系统桌面（CREATED / onStop）时的后台听剧保活与关闭后台听剧自动暂停。
 */
@OptIn(ExperimentalTestApi::class)
class MobilePipRuntimeVerificationTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instr.targetContext

    private fun exists(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 6_000L) {
        try {
            compose.waitUntil(timeoutMs) { exists(matcher) }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "等待节点超时: ${matcher.description}\n" + compose.onRoot().printToString().takeLast(3500),
                timeout,
            )
        }
    }

    @Test
    fun pipEnterRemoteToggleExpandToForegroundAndSubsequentBackgroundAudio() {
        val graph = (context.applicationContext as CineArkApplication).graph
        val savedSettings = MobileSettingsStore.read(graph.settingsStore)
        val wavBytes = buildSilentWav(60)
        val mockServer = MockWebServer()
        mockServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "audio/wav")
                    .setBody(Buffer().write(wavBytes))
        }
        mockServer.start()
        val wavUrl = mockServer.url("/pip_verify.wav").toString()

        val launchIntent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val act = instr.startActivitySync(launchIntent) as MainActivity

        try {
            compose.waitUntil(10_000L) {
                var loaded = false
                instr.runOnMainSync { loaded = act.vmForTest.accountState.value.serversLoaded }
                loaded
            }
            compose.waitForIdle()

            var pipSupported = false
            var activeCtrl: PlayerController? = null
            instr.runOnMainSync {
                pipSupported = isDevicePipSupported(act)
                act.vmForTest.settingsStore.setAutoEnterPip(true)
                act.vmForTest.settingsStore.setBackgroundAudioPlayback(false)
                act.vmForTest.playExternal(wavUrl)
                act.navForTest.navigateTo(Route.Player, hasServers = true)
                activeCtrl = act.vmForTest.controller.value
            }
            assertTrue("测试手机设备需支持 Picture-in-Picture", pipSupported)

            compose.waitUntil(12_000L) {
                var ready = false
                instr.runOnMainSync {
                    val ctrl = act.vmForTest.controller.value
                    activeCtrl = ctrl
                    val p = ctrl?.player
                    ready = p != null && p.duration > 50_000L && p.playWhenReady
                }
                ready
            }

            // 1. 呼出移动端顶栏并点击「小窗画中画」进入系统级 PiP
            val pipBtn = hasContentDescription("小窗画中画")
            if (!exists(pipBtn)) {
                compose.onRoot().performTouchInput { click() }
            }
            waitFor(pipBtn)
            compose.onNode(pipBtn).performTouchInput { click() }

            compose.waitUntil(10_000L) {
                var inPip = false
                instr.runOnMainSync { inPip = act.isInPictureInPictureMode }
                inPip
            }

            var playingInPip = false
            var bridgeInPip = false
            instr.runOnMainSync {
                playingInPip = act.vmForTest.controller.value?.player?.playWhenReady == true
                bridgeInPip = act.isInPipBridgeModeForTest
            }
            assertTrue("进入小窗后应继续保持播放", playingInPip)
            assertTrue("进入小窗后 MobilePlayerBridge.isInPipMode 应立即同步为 true 以隐藏全部 OSD", bridgeInPip)

            // 2. 模拟点击系统小窗 RemoteAction 播放/暂停按钮（广播切换暂停 -> 再切换恢复播放）
            context.sendBroadcast(Intent(ACTION_PIP_TOGGLE_PLAY_PAUSE).setPackage(context.packageName))
            compose.waitUntil(5_000L) {
                var paused = false
                instr.runOnMainSync { paused = act.vmForTest.controller.value?.player?.playWhenReady == false }
                paused
            }
            context.sendBroadcast(Intent(ACTION_PIP_TOGGLE_PLAY_PAUSE).setPackage(context.packageName))
            compose.waitUntil(5_000L) {
                var resumed = false
                instr.runOnMainSync { resumed = act.vmForTest.controller.value?.player?.playWhenReady == true }
                resumed
            }

            // 3. 将小窗展开恢复至全屏前台（验证 onResume + onPictureInPictureModeChanged(false) 复位 wasInPipBeforeStop）
            val bringFrontIntent = Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
            context.startActivity(bringFrontIntent)
            compose.waitUntil(10_000L) {
                var fullResumed = false
                instr.runOnMainSync {
                    fullResumed = !act.isInPictureInPictureMode &&
                        act.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                }
                fullResumed
            }
            var stillPlayingAfterExpand = false
            var bridgeExitedPip = false
            instr.runOnMainSync {
                stillPlayingAfterExpand = act.vmForTest.controller.value?.player?.playWhenReady == true
                bridgeExitedPip = !act.isInPipBridgeModeForTest
            }
            assertTrue("小窗展开回全屏前台后应继续无缝播放", stillPlayingAfterExpand)
            assertTrue("小窗展开回全屏前台后桥接状态应退出小窗纯净态", bridgeExitedPip)
            if (!exists(pipBtn)) {
                compose.onRoot().performTouchInput { click() }
            }
            waitFor(pipBtn)

            // 4. 开启「后台继续听剧」（关闭自动小窗并同步给 WindowManager），按 Home 切回真实系统桌面触发完整 onStop（CREATED）
            val homeIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            instr.runOnMainSync {
                act.vmForTest.settingsStore.setAutoEnterPip(false)
                act.vmForTest.settingsStore.setBackgroundAudioPlayback(true)
            }
            compose.waitForIdle()
            context.startActivity(homeIntent)

            val deadline1 = SystemClock.uptimeMillis() + 10_000L
            var reachedStopped1 = false
            while (SystemClock.uptimeMillis() < deadline1) {
                instr.runOnMainSync {
                    reachedStopped1 = !act.isInPictureInPictureMode &&
                        act.lifecycle.currentState == Lifecycle.State.CREATED
                }
                if (reachedStopped1) break
                SystemClock.sleep(100L)
            }
            assertTrue("切回系统桌面后 MainActivity 应进入 CREATED (onStop)", reachedStopped1)

            var aliveInBackground = false
            instr.runOnMainSync {
                aliveInBackground = activeCtrl?.player?.playWhenReady == true
            }
            assertTrue("小窗展开回前台后再切后台听剧（onStop），播放器不得被误判为关闭小窗而暂停", aliveInBackground)

            // 5. 重新切回前台 RESUMED，再关闭「后台继续听剧」按 Home 退至桌面（onStop），确认此时正常暂停
            context.startActivity(bringFrontIntent)
            compose.waitUntil(10_000L) {
                var resumedAgain = false
                instr.runOnMainSync {
                    resumedAgain = act.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                }
                resumedAgain
            }
            instr.runOnMainSync {
                act.vmForTest.settingsStore.setBackgroundAudioPlayback(false)
            }
            compose.waitForIdle()
            context.startActivity(homeIntent)

            val deadline2 = SystemClock.uptimeMillis() + 10_000L
            var reachedStopped2 = false
            while (SystemClock.uptimeMillis() < deadline2) {
                instr.runOnMainSync {
                    reachedStopped2 = !act.isInPictureInPictureMode &&
                        act.lifecycle.currentState == Lifecycle.State.CREATED
                }
                if (reachedStopped2) break
                SystemClock.sleep(100L)
            }
            assertTrue("第二次切回系统桌面后 MainActivity 应进入 CREATED (onStop)", reachedStopped2)

            var pausedWhenBgAudioOff = false
            instr.runOnMainSync {
                pausedWhenBgAudioOff = activeCtrl?.player?.playWhenReady == false
            }
            assertTrue("关闭后台听剧且未进小窗时切后台（onStop）应自动暂停", pausedWhenBgAudioOff)
        } finally {
            instr.runOnMainSync {
                runCatching { act.vmForTest.stopPlayback() }
                if (!act.isFinishing && !act.isDestroyed) {
                    act.finish()
                }
            }
            instr.waitForIdleSync()
            graph.settingsStore.setAutoEnterPip(savedSettings.autoEnterPip)
            graph.settingsStore.setBackgroundAudioPlayback(savedSettings.backgroundAudioPlayback)
            runCatching { mockServer.shutdown() }
        }
    }
}
