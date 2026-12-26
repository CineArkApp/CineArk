package app.cineark.tv.feature.player

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.player.ass.CineArkAssOverlayHost

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun PlayerVideoSurfaceHost(
    controller: PlayerController?,
    player: ExoPlayer?,
    settings: AppSettingsStore.Settings,
    aspectMode: PlayerAspectMode,
    displayRateController: DisplayRefreshRateController?,
    episodeDrawerVisible: Boolean,
    osdVisible: Boolean,
    hasModalOverlay: Boolean,
    isPaused: Boolean,
    seekPreviewMs: Long?,
    videoFocusRequester: FocusRequester,
    onCommitSeekPreview: (Long) -> Unit,
    onShowOsdFromVideo: () -> Unit,
    onToggleInfoHud: () -> Unit,
    onTriggerSeekStep: (Int) -> Unit,
) {
    val assActive = controller?.isAssActive ?: false
    val currentAssHandler = controller?.assHandler
    val subtitleBottomMode = when {
        episodeDrawerVisible -> SubtitleBottomMode.EPISODE_DRAWER
        osdVisible -> SubtitleBottomMode.OSD
        seekPreviewMs != null || isPaused -> SubtitleBottomMode.SEEK_BAR
        else -> SubtitleBottomMode.NORMAL
    }
    var lastAppliedSubKey by remember { mutableStateOf<String?>(null) }
    val assHostRef = remember { arrayOfNulls<CineArkAssOverlayHost>(1) }
    DisposableEffect(Unit) {
        onDispose {
            assHostRef[0]?.release()
            assHostRef[0] = null
        }
    }
    LaunchedEffect(controller, settings.subtitleSize) {
        controller?.setAssFontScaleForLabel(settings.subtitleSize)
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                resizeMode = aspectMode.resizeMode
                useController = false
                keepScreenOn = true
                isFocusable = false
                isFocusableInTouchMode = false
                assHostRef[0] = CineArkAssOverlayHost(this)
                displayRateController?.attachPlayerView(this)
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
            if (view.resizeMode != aspectMode.resizeMode) {
                view.resizeMode = aspectMode.resizeMode
            }
            view.keepScreenOn = !isPaused
            displayRateController?.attachPlayerView(view)
            val subKey = "${settings.subtitleSize}|${settings.subtitleColor}|${settings.subtitlePosition}|$subtitleBottomMode|$assActive"
            if (lastAppliedSubKey != subKey) {
                lastAppliedSubKey = subKey
                applySubtitleViewStyle(view, settings, subtitleBottomMode, assActive)
            }
            assHostRef[0]?.bind(currentAssHandler, assActive)
        },
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(videoFocusRequester)
            .focusProperties { canFocus = !osdVisible && !hasModalOverlay }
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (osdVisible || hasModalOverlay) return@onPreviewKeyEvent false
                when (event.key) {
                    // 纯净播放/暂停：绝不弹出 6 颗按钮底栏、绝不抢焦点！
                    Key.DirectionCenter, Key.Enter -> {
                        if (controller?.isWaitingForDisplaySync == true) {
                            displayRateController?.cancelSyncHoldAndPlay()
                            return@onPreviewKeyEvent true
                        }
                        val p = player
                        val preview = seekPreviewMs
                        if (p != null && preview != null) {
                            p.seekTo(preview)
                            onCommitSeekPreview(preview)
                        } else if (p != null) {
                            if (p.playWhenReady) p.pause() else p.play()
                        }
                        true
                    }
                    // ↓ 下键（第 1 下）：呼出底部 6 颗图文胶囊控制栏；再按 ↓ 进入分段选集抽屉。
                    Key.DirectionDown -> {
                        onShowOsdFromVideo()
                        true
                    }
                    // ↑ 上键（净画面）：开关左上角播放信息 HUD。
                    Key.DirectionUp -> {
                        onToggleInfoHud()
                        true
                    }
                    Key.DirectionLeft -> {
                        onTriggerSeekStep(-1)
                        true
                    }
                    Key.DirectionRight -> {
                        onTriggerSeekStep(1)
                        true
                    }
                    else -> false
                }
            },
    )
}
