package app.cineark.tv.feature.player

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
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
    bentoPanelOpen: Boolean = false,
    hasModalOverlay: Boolean,
    isPaused: Boolean,
    seekPreviewMs: Long?,
    videoFocusRequester: FocusRequester,
    onTryCommitSeekPreview: () -> Boolean,
    onShowOsdFromVideo: () -> Unit,
    onToggleInfoHud: () -> Unit,
    onTriggerSeekStep: (Int) -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val density = LocalDensity.current
    val bentoEndInsetPx = if (bentoPanelOpen && profile.isTv) {
        with(density) { BENTO_TV_SUBTITLE_END_INSET_DP.dp.roundToPx() }
    } else {
        0
    }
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
                val latestController by rememberUpdatedState(controller)
                val surfaceRecoveryRef = remember {
                    arrayOfNulls<Pair<SurfaceView, SurfaceHolder.Callback>>(1)
                }
                val detachSurfaceRecovery: () -> Unit = {
                    surfaceRecoveryRef[0]?.let { (sv, cb) ->
                        runCatching { sv.holder.removeCallback(cb) }
                    }
                    surfaceRecoveryRef[0] = null
                }
                val attachSurfaceRecovery: (PlayerView) -> Unit = { view ->
                    val sv = view.videoSurfaceView as? SurfaceView
                    if (sv == null) {
                        detachSurfaceRecovery()
                    } else if (surfaceRecoveryRef[0]?.first !== sv) {
                        detachSurfaceRecovery()
                        var surfaceWasDestroyed = false
                        val cb = object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) {
                                if (!surfaceWasDestroyed) return
                                surfaceWasDestroyed = false
                                sv.post {
                                    latestController?.onVideoSurfaceRecreatedAfterDestroy(player)
                                }
                            }

                            override fun surfaceChanged(
                                holder: SurfaceHolder,
                                format: Int,
                                width: Int,
                                height: Int,
                            ) = Unit

                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                surfaceWasDestroyed = true
                            }
                        }
                        sv.holder.addCallback(cb)
                        surfaceRecoveryRef[0] = sv to cb
                    }
                }
                DisposableEffect(Unit) {
                    onDispose {
                        detachSurfaceRecovery()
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
                            attachSurfaceRecovery(this)
                        }
                    },
                    update = { view ->
                        if (view.player !== player) view.player = player
                        if (view.resizeMode != aspectMode.resizeMode) {
                            view.resizeMode = aspectMode.resizeMode
                        }
                        view.keepScreenOn = !isPaused
                        displayRateController?.attachPlayerView(view)
                        attachSurfaceRecovery(view)
                        val subKey = "${settings.subtitleSize}|${settings.subtitleColor}|${settings.subtitlePosition}|$subtitleBottomMode|$assActive|$bentoEndInsetPx"
                        if (lastAppliedSubKey != subKey) {
                            lastAppliedSubKey = subKey
                            applySubtitleViewStyle(view, settings, subtitleBottomMode, assActive, bentoEndInsetPx)
                        }
                        assHostRef[0]?.bind(currentAssHandler, assActive)
                    },
                    onRelease = { view ->
                        detachSurfaceRecovery()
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
