package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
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
    displayRateController: PlayerDisplaySync?,
    episodeDrawerVisible: Boolean,
    osdVisible: Boolean,
    hasModalOverlay: Boolean,
    isPaused: Boolean,
    seekPreviewMs: Long?,
    videoFocusRequester: FocusRequester,
    onTryCommitSeekPreview: () -> Boolean,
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
    LaunchedEffect(controller, settings.subtitleSize) {
        controller?.setAssFontScaleForLabel(settings.subtitleSize)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .deviceVideoInput(
                controller, player, displayRateController, osdVisible, hasModalOverlay,
                videoFocusRequester, onTryCommitSeekPreview, onShowOsdFromVideo, onToggleInfoHud, onTriggerSeekStep,
            ),
    ) {
        // 按 ExoPlayer 实例生命周期重建 PlayerView/SurfaceView：
        // 切源、切集（非预载）或解码/DV 模式重建时先卸载旧 Surface，确保电视盒子 HWC 下电视频层并释放旧 V4L2/DV 上下文，
        // 避免新旧解码器在同一 SurfaceView 上热切换触发冲突的 HDR10 DRM + DV VSIF 黑屏。
        if (player != null) {
            key(player) {
                var lastAppliedSubKey by remember { mutableStateOf<String?>(null) }
                val assHostRef = remember { arrayOfNulls<CineArkAssOverlayHost>(1) }
                DisposableEffect(Unit) {
                    onDispose {
                        assHostRef[0]?.release()
                        assHostRef[0] = null
                    }
                }
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            this.player = player
                            resizeMode = aspectMode.resizeMode
                            useController = false
                            keepScreenOn = !isPaused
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
                    onRelease = { view ->
                        view.player = null
                        assHostRef[0]?.release()
                        assHostRef[0] = null
                        displayRateController?.detachPlayerView(view)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
