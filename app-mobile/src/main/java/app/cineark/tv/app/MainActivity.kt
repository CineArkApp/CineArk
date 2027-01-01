package app.cineark.tv.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.cineark.tv.core.ui.platform.android.applyPlaybackSystemBars
import androidx.lifecycle.Lifecycle
import app.cineark.tv.BuildConfig
import app.cineark.tv.core.crash.RecoveryActivity
import app.cineark.tv.core.crash.StartupGuard
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkRawInputEvent
import app.cineark.tv.core.ui.adaptive.resolveInputModeTransition
import app.cineark.tv.core.ui.platform.android.classifyAndroidKeyEvent
import app.cineark.tv.core.ui.theme.CineArkTheme
import app.cineark.tv.feature.main.MainViewModel
import app.cineark.tv.feature.player.ACTION_PIP_NEXT_EPISODE
import app.cineark.tv.feature.player.ACTION_PIP_SEEK_BACK
import app.cineark.tv.feature.player.ACTION_PIP_SEEK_FORWARD
import app.cineark.tv.feature.player.ACTION_PIP_TOGGLE_PLAY_PAUSE
import app.cineark.tv.feature.player.LocalMobilePlayerBridge
import app.cineark.tv.feature.player.MobilePlayerBridge
import app.cineark.tv.feature.player.buildMobilePipParams
import app.cineark.tv.feature.player.isDevicePipSupported
import app.cineark.tv.feature.player.shouldAutoEnterPipOnLeave
import app.cineark.tv.feature.player.shouldKeepPlaybackAliveInBackground
import app.cineark.tv.feature.player.shouldKeepPlaybackOnWindowFocusLoss
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.settings.MobileSettingsStore
import app.cineark.tv.feature.settings.rememberMobileSettings
import app.cineark.tv.feature.state.DashboardTab

/**
 * 移动端主 Activity 生命周期外壳：负责系统栏沉浸、输入模式监听、深链入口与崩溃恢复守卫，
 * 路由与界面渲染分别委托给 [AppNavigationController] 与 [CineArkAppHost]。
 */
class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels {
        MainViewModel.factory(
            app = application,
            graph = (application as CineArkApplication).graph,
        )
    }
    private var lastInputMode by mutableStateOf<ArkInputMode?>(null)
    private var inPipModeState by mutableStateOf(false)
    private var wasInPipBeforeStop = false
    private var pipReceiverRegistered = false
    private val nav by lazy { AppNavigationController(vm) }

    @androidx.annotation.VisibleForTesting
    internal val vmForTest: MainViewModel get() = vm

    @androidx.annotation.VisibleForTesting
    internal val navForTest: AppNavigationController get() = nav

    @androidx.annotation.VisibleForTesting
    internal val isInPipBridgeModeForTest: Boolean get() = inPipModeState
    private fun resolveNextEpisodeForPip(): app.cineark.tv.feature.server.LibraryItem? {
        val curId = vm.currentSession.value?.item?.id ?: return null
        val eps = vm.detailsState.value.episodes
        val idx = eps.indexOfFirst { it.id == curId }
        return if (idx >= 0 && idx + 1 < eps.size) eps[idx + 1] else null
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_TOGGLE_PLAY_PAUSE -> {
                    val player = vm.controller.value?.player ?: return
                    if (player.playWhenReady) {
                        player.pause()
                        vm.flushPlaybackProgress()
                    } else {
                        player.play()
                    }
                    refreshPipParamsFromCurrentState()
                }
                ACTION_PIP_SEEK_BACK -> {
                    val player = vm.controller.value?.player ?: return
                    if (player.duration > 0L) {
                        player.seekTo((player.currentPosition.coerceAtLeast(0L) - 10_000L).coerceIn(0L, player.duration))
                    }
                }
                ACTION_PIP_SEEK_FORWARD -> {
                    val player = vm.controller.value?.player ?: return
                    if (player.duration > 0L) {
                        player.seekTo((player.currentPosition.coerceAtLeast(0L) + 10_000L).coerceIn(0L, player.duration))
                    }
                }
                ACTION_PIP_NEXT_EPISODE -> {
                    val nextEp = resolveNextEpisodeForPip() ?: return
                    vm.play(nextEp)
                    refreshPipParamsFromCurrentState()
                }
            }
        }
    }

    private fun refreshPipParamsFromCurrentState() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isDevicePipSupported(this)) return
        val ctrl = vm.controller.value
        val session = vm.currentSession.value
        val mobileSettings = MobileSettingsStore.read(vm.settingsStore)
        val livePlayWhenReady = ctrl?.player?.playWhenReady ?: (ctrl?.playWhenReady == true)
        val hasError = ctrl?.playerError != null || session?.setupError != null
        val isPlaying = livePlayWhenReady && !hasError
        val autoEnter = shouldAutoEnterPipOnLeave(
            isOnPlayerRoute = nav.isCurrentlyOnPlayerRoute(),
            hasActiveSession = session != null && ctrl != null,
            playWhenReady = livePlayWhenReady,
            hasError = hasError,
            autoEnterPipEnabled = mobileSettings.autoEnterPip,
        )
        val stats = ctrl?.mediaStats
        val hasNextEp = resolveNextEpisodeForPip() != null
        runCatching {
            setPictureInPictureParams(
                buildMobilePipParams(
                    context = this,
                    videoWidth = stats?.videoWidth ?: 0,
                    videoHeight = stats?.videoHeight ?: 0,
                    isPlaying = isPlaying,
                    autoEnterEnabled = autoEnter,
                    hasNextEpisode = hasNextEp,
                ),
            )
        }
    }

    private fun disablePipAutoEnterImmediately() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isDevicePipSupported(this)) return
        val stats = vm.controller.value?.mediaStats
        runCatching {
            setPictureInPictureParams(
                buildMobilePipParams(
                    context = this,
                    videoWidth = stats?.videoWidth ?: 0,
                    videoHeight = stats?.videoHeight ?: 0,
                    isPlaying = false,
                    autoEnterEnabled = false,
                ),
            )
        }
    }

    private fun dismissPipWindowIfActive() {
        disablePipAutoEnterImmediately()
        if (isInPictureInPictureMode || inPipModeState) {
            wasInPipBeforeStop = false
            inPipModeState = false
            runCatching { moveTaskToBack(true) }
        }
    }

    private fun tryEnterPipModeNow(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isDevicePipSupported(this)) return false
        if (isFinishing || isDestroyed || !nav.isCurrentlyOnPlayerRoute()) return false
        val ctrl = vm.controller.value ?: return false
        val session = vm.currentSession.value ?: return false
        val mobileSettings = MobileSettingsStore.read(vm.settingsStore)
        val livePlayWhenReady = ctrl.player?.playWhenReady ?: ctrl.playWhenReady
        val hasError = ctrl.playerError != null || session.setupError != null
        val isPlaying = livePlayWhenReady && !hasError
        val autoEnter = shouldAutoEnterPipOnLeave(
            isOnPlayerRoute = true,
            hasActiveSession = true,
            playWhenReady = livePlayWhenReady,
            hasError = hasError,
            autoEnterPipEnabled = mobileSettings.autoEnterPip,
        )
        val params = buildMobilePipParams(
            context = this,
            videoWidth = ctrl.mediaStats.videoWidth,
            videoHeight = ctrl.mediaStats.videoHeight,
            isPlaying = isPlaying,
            autoEnterEnabled = autoEnter,
            hasNextEpisode = resolveNextEpisodeForPip() != null,
        )
        val entered = runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)
        if (entered) {
            inPipModeState = true
            wasInPipBeforeStop = true
        }
        return entered
    }

    private fun recordInputEvent(raw: ArkRawInputEvent) {
        val current = lastInputMode ?: ArkInputMode.TOUCH
        val next = resolveInputModeTransition(ArkFormFactor.PHONE, current, raw)
        if (next != lastInputMode) lastInputMode = next
    }

    private fun applyMobileSystemBars(playing: Boolean) {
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
            window.applyPlaybackSystemBars(playing)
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
        StartupGuard.write(this, StartupGuard.recoveryCount, BuildConfig.VERSION_NAME)
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = 0xFF0B0D12.toInt()
            window.navigationBarColor = 0xFF0B0D12.toInt()
        }
        applyMobileSystemBars(playing = false)
        inPipModeState = isInPictureInPictureMode
        if (!pipReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                pipActionReceiver,
                IntentFilter().apply {
                    addAction(ACTION_PIP_SEEK_BACK)
                    addAction(ACTION_PIP_TOGGLE_PLAY_PAUSE)
                    addAction(ACTION_PIP_SEEK_FORWARD)
                    addAction(ACTION_PIP_NEXT_EPISODE)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            pipReceiverRegistered = true
        }
        val pipSupported = isDevicePipSupported(this)
        setContent {
            val session by vm.currentSession.collectAsState()
            val controller by vm.controller.collectAsState()
            val detailsState by vm.detailsState.collectAsState()
            val mobileSettings = rememberMobileSettings(vm.settingsStore)
            val isOnPlayer = nav.isCurrentlyOnPlayerRoute()
            val playWhenReady = controller?.playWhenReady == true
            val hasError = controller?.playerError != null || session?.setupError != null
            val videoW = controller?.mediaStats?.videoWidth ?: 0
            val videoH = controller?.mediaStats?.videoHeight ?: 0
            val nextPipEpisodeId = remember(session?.item?.id, detailsState.episodes) {
                resolveNextEpisodeForPip()?.id
            }
            LaunchedEffect(isOnPlayer, session?.item?.id, nextPipEpisodeId, controller != null, playWhenReady, hasError, videoW, videoH, mobileSettings.autoEnterPip) {
                refreshPipParamsFromCurrentState()
            }
            val bridge = remember(pipSupported, inPipModeState) {
                MobilePlayerBridge(
                    isPipSupported = pipSupported,
                    isInPipMode = inPipModeState,
                    enterPip = ::tryEnterPipModeNow,
                    dismissPipIfActive = ::dismissPipWindowIfActive,
                )
            }
            CineArkTheme(lastInputMode = lastInputMode) {
                CompositionLocalProvider(LocalMobilePlayerBridge provides bridge) {
                    CineArkAppHost(
                        context = this@MainActivity,
                        vm = vm,
                        nav = nav,
                        onStartExternalIntent = ::startActivity,
                    )
                }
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
        // Activity 回到可交互前台态（绝非 PiP 暂停态）：无论 OEM 先后触发 onResume 还是 onPictureInPictureModeChanged(false)，均清除 PiP 标记。
        wasInPipBeforeStop = false
        inPipModeState = isInPictureInPictureMode
        if (!inPipModeState) {
            applyMobileSystemBars(playing = nav.isCurrentlyOnPlayerRoute())
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O..Build.VERSION_CODES.R) {
            val ctrl = vm.controller.value
            val session = vm.currentSession.value
            val mobileSettings = MobileSettingsStore.read(vm.settingsStore)
            val livePlayWhenReady = ctrl?.player?.playWhenReady ?: (ctrl?.playWhenReady == true)
            val shouldAuto = shouldAutoEnterPipOnLeave(
                isOnPlayerRoute = nav.isCurrentlyOnPlayerRoute(),
                hasActiveSession = session != null && ctrl != null,
                playWhenReady = livePlayWhenReady,
                hasError = ctrl?.playerError != null || session?.setupError != null,
                autoEnterPipEnabled = mobileSettings.autoEnterPip,
            )
            if (shouldAuto) {
                tryEnterPipModeNow()
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipModeState = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            wasInPipBeforeStop = true
            vm.resumeIfPausedByWindowFocus()
            vm.flushPlaybackProgress()
            refreshPipParamsFromCurrentState()
        } else {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                // 用户在小窗上点击了关闭 (X)，而非展开回主界面：立即暂停并落盘进度。
                wasInPipBeforeStop = false
                vm.onActivityStop()
            } else {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    wasInPipBeforeStop = false
                }
                applyMobileSystemBars(playing = nav.isCurrentlyOnPlayerRoute())
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val currentlyInPip = isInPictureInPictureMode
        if (hasFocus) {
            if (!currentlyInPip) {
                applyMobileSystemBars(playing = nav.isCurrentlyOnPlayerRoute())
            }
            vm.onWindowFocus(true)
            return
        }
        val mobileSettings = MobileSettingsStore.read(vm.settingsStore)
        val keepAlive = shouldKeepPlaybackOnWindowFocusLoss(
            isInPipMode = currentlyInPip || inPipModeState,
            isFinishing = isFinishing,
            isOnPlayerRoute = nav.isCurrentlyOnPlayerRoute(),
            hasActiveSession = vm.currentSession.value != null && vm.controller.value != null,
            isPipSupported = isDevicePipSupported(this),
            autoEnterPipEnabled = mobileSettings.autoEnterPip,
        )
        if (keepAlive) {
            vm.flushPlaybackProgress()
        } else {
            vm.onWindowFocus(false)
        }
    }

    override fun onStop() {
        super.onStop()
        val currentlyInPip = isInPictureInPictureMode
        val dismissedFromPip = !currentlyInPip && wasInPipBeforeStop
        if (!currentlyInPip) {
            wasInPipBeforeStop = false
        }
        val keepAlive = shouldKeepPlaybackAliveInBackground(
            isInPipMode = currentlyInPip,
            isFinishing = isFinishing,
            dismissedFromPip = dismissedFromPip,
        )
        if (keepAlive) {
            vm.flushPlaybackProgress()
        } else {
            vm.onActivityStop()
        }
    }

    override fun onDestroy() {
        if (pipReceiverRegistered) {
            runCatching { unregisterReceiver(pipActionReceiver) }
            pipReceiverRegistered = false
        }
        super.onDestroy()
    }

    companion object {
        internal fun postLoginRoute(): Route = app.cineark.tv.app.postLoginRoute()
        internal fun startupRoute(startupPage: String): Route = app.cineark.tv.app.startupRoute(startupPage)
        internal fun startupDashboardTab(startupPage: String): DashboardTab = app.cineark.tv.app.startupDashboardTab(startupPage)
        internal fun displayUserName(server: MediaServer): String = app.cineark.tv.app.displayUserName(server)
        fun itemId(intent: Intent?): String? = extractIntentItemId(intent)
    }
}
