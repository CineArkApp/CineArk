package app.cineark.tv.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.cineark.tv.core.crash.RecoveryActivity
import app.cineark.tv.core.crash.StartupGuard
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.resolveInputModeTransition
import app.cineark.tv.core.ui.platform.android.classifyAndroidKeyEvent
import app.cineark.tv.core.ui.platform.android.detectIsAndroidTv
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.core.ui.theme.GlobalTvLongPressKeyGuard
import app.cineark.tv.feature.state.DashboardTab
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.main.TvKeyState
import app.cineark.tv.feature.server.MediaServer

/**
 * 主 Activity 纯生命周期外壳：负责系统栏、输入模式监听、深链入口与崩溃恢复守卫，
 * 路由、扫码会话与界面渲染分别委托给 [AppNavigationController]、[QrLoginSessionController] 与 [CineArkAppHost]。
 */
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()
    private val keyState = TvKeyState()
    private val isTvDevice by lazy { detectIsAndroidTv(this) }
    private var lastInputMode by mutableStateOf<ArkInputMode?>(null)
    private val nav by lazy { AppNavigationController(vm) }
    private val qrLoginLazy = lazy {
        QrLoginSessionController(
            context = this,
            vm = vm,
            isActivityAlive = { !isDestroyed && !isFinishing },
            runOnUiThread = { action -> runOnUiThread(action) },
            isOnAddAccountRoute = {
                val hasServers = vm.accountState.value.servers.isNotEmpty()
                val configuredStart = startupRoute(vm.settingsStore.state.value.startupPage)
                nav.navState.active(hasServers, configuredStart) == Route.AddAccount
            },
            onLoginSuccess = { logged ->
                vm.openServer(logged)
                nav.resetTo(postLoginRoute())
            },
        )
    }

    private fun recordInputEvent(raw: ArkRawInputEvent) {
        val formFactor = if (isTvDevice) ArkFormFactor.TV else ArkFormFactor.PHONE
        val current = lastInputMode ?: if (isTvDevice) ArkInputMode.DPAD else ArkInputMode.TOUCH
        val next = resolveInputModeTransition(formFactor, current, raw)
        if (next != lastInputMode) lastInputMode = next
    }

    private fun applyNonTvSystemBars(hideNavigationBar: Boolean) {
        if (isTvDevice) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                window.attributes = attrs
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
                if (hideNavigationBar) {
                    hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    hide(WindowInsetsCompat.Type.statusBars())
                    show(WindowInsetsCompat.Type.navigationBars())
                }
            }
        }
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
        StartupGuard.write(this, StartupGuard.recoveryCount)
        if (!isTvDevice) {
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            @Suppress("DEPRECATION")
            run {
                window.statusBarColor = 0xFF0B0D12.toInt()
                window.navigationBarColor = 0xFF0B0D12.toInt()
            }
            applyNonTvSystemBars(hideNavigationBar = false)
        }
        setContent {
            CineArkTheme(lastInputMode = lastInputMode) {
                CineArkAppHost(
                    context = this@MainActivity,
                    vm = vm,
                    nav = nav,
                    qrLoginLazy = qrLoginLazy,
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

    override fun onResume() {
        super.onResume()
        applyNonTvSystemBars(hideNavigationBar = nav.isCurrentlyOnPlayerRoute())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyNonTvSystemBars(hideNavigationBar = nav.isCurrentlyOnPlayerRoute())
        } else {
            keyState.clear()
            GlobalTvLongPressKeyGuard.guard.clear()
        }
        vm.onWindowFocus(hasFocus)
    }

    override fun onStop() {
        super.onStop()
        vm.onActivityStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (qrLoginLazy.isInitialized()) qrLoginLazy.value.shutdown()
    }

    companion object {
        @JvmField val K: Int = 0

        internal fun postLoginRoute(): Route = app.cineark.tv.app.postLoginRoute()
        internal fun startupRoute(startupPage: String): Route = app.cineark.tv.app.startupRoute(startupPage)
        internal fun startupDashboardTab(startupPage: String): DashboardTab = app.cineark.tv.app.startupDashboardTab(startupPage)
        internal fun displayUserName(server: MediaServer): String = app.cineark.tv.app.displayUserName(server)
        fun itemId(intent: Intent?): String? = extractIntentItemId(intent)
    }
}
