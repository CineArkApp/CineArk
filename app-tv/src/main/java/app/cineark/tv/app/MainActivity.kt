package app.cineark.tv.app

import android.content.Intent
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.crash.RecoveryActivity
import app.cineark.tv.core.crash.StartupGuard
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.resolveInputModeTransition
import app.cineark.tv.core.ui.platform.android.classifyAndroidKeyEvent
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.core.ui.theme.GlobalTvLongPressKeyGuard
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.main.TvKeyState
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.settings.TvSettingsStore

/**
 * TV 主 Activity 生命周期外壳：负责遥控输入模式监听、长按按键守卫、深链入口与崩溃恢复守卫，
 * 路由与界面渲染分别委托给 [AppNavigationController] 与 [CineArkAppHost]。
 */
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels {
        val graph = (application as CineArkApplication).graph
        MainViewModel.factory(
            app = application,
            graph = graph,
            disableExoFrameRateSwitching = { TvSettingsStore.read(graph.settingsStore).autoMatchFrameRate },
            autoPlayHeroTrailerProvider = { TvSettingsStore.read(graph.settingsStore).autoPlayHeroTrailer },
        )
    }
    private val keyState = TvKeyState()
    private var lastInputMode by mutableStateOf<ArkInputMode?>(null)
    private val nav by lazy { AppNavigationController(vm) }
    private fun recordInputEvent(raw: ArkRawInputEvent) {
        val current = lastInputMode ?: ArkInputMode.DPAD
        val next = resolveInputModeTransition(ArkFormFactor.TV, current, raw)
        if (next != lastInputMode) lastInputMode = next
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (StartupGuard.recoveryMode) {
            startActivity(
                Intent(this, RecoveryActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
            finish()
            return
        }
        StartupGuard.write(this, StartupGuard.recoveryCount, BuildConfig.VERSION_NAME)
        setContent {
            CineArkTheme(lastInputMode = lastInputMode) {
                CineArkAppHost(
                    context = this@MainActivity,
                    vm = vm,
                    nav = nav,
                    onStartExternalIntent = ::startActivity,
                )
            }
        }
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                StartupGuard.markOk(applicationContext)
            }
        }
        if (savedInstanceState == null) {
            itemId(intent)?.let(vm::deepLinkOpen)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        itemId(intent)?.let(vm::deepLinkOpen)
    }

    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            classifyAndroidKeyEvent(event.keyCode)?.let(::recordInputEvent)
        }
        val nowMs = event.eventTime.takeIf { it > 0L } ?: android.os.SystemClock.uptimeMillis()
        if (GlobalTvLongPressKeyGuard.guard.shouldSwallowKeyEvent(
                keyCode = event.keyCode,
                isKeyDown = event.action == KeyEvent.ACTION_DOWN,
                isKeyUp = event.action == KeyEvent.ACTION_UP,
                repeatCount = event.repeatCount,
                nowMs = nowMs,
            )
        ) {
            if (event.action == KeyEvent.ACTION_UP) keyState.onKey(event.keyCode, false)
            return true
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> keyState.onKey(event.keyCode, true)
            KeyEvent.ACTION_UP -> keyState.onKey(event.keyCode, false)
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val isMouse = ev.pointerCount > 0 && ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
            recordInputEvent(if (isMouse) ArkRawInputEvent.MOUSE_POINTER else ArkRawInputEvent.TOUCH)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_HOVER_MOVE || ev.actionMasked == MotionEvent.ACTION_SCROLL) {
            val fromMouse = ev.isFromSource(InputDevice.SOURCE_MOUSE) ||
                (ev.pointerCount > 0 && ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE)
            if (fromMouse) recordInputEvent(ArkRawInputEvent.MOUSE_POINTER)
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            keyState.clear()
            GlobalTvLongPressKeyGuard.guard.clear()
        }
        vm.onWindowFocus(hasFocus)
    }

    override fun onStart() {
        super.onStart()
        vm.onActivityStart()
    }

    override fun onStop() {
        super.onStop()
        vm.onActivityStop()
    }

    companion object {
        internal fun postLoginRoute(): Route = app.cineark.tv.app.postLoginRoute()
        internal fun startupRoute(startupPage: String): Route = app.cineark.tv.app.startupRoute(startupPage)
        internal fun startupDashboardTab(startupPage: String): DashboardTab = app.cineark.tv.app.startupDashboardTab(startupPage)
        internal fun displayUserName(server: MediaServer): String = app.cineark.tv.app.displayUserName(server)
        fun itemId(intent: Intent?): String? = extractIntentItemId(intent)
    }
}
