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
    episodeDrawerVisible: Boolean,
    osdVisible: Boolean,
    isPaused: Boolean,
    seekPreviewMs: Long?,
    keepScreenOnEnabled: Boolean = !isPaused,
    isTouchScrubbing: Boolean = false,
) {
    val profile = LocalArkUiProfile.current
    val assActive = controller?.isAssActive ?: false
    val currentAssHandler = controller?.assHandler
    // 竖屏适应屏幕（16:9 画面居中、上下黑边充足）时底栏控制台与画面底缘完全分离，无需将字幕顶入画面中央播放键下。
    val portraitFittedVideo = !profile.isLandscape && aspectMode == PlayerAspectMode.FIT
    val subtitleBottomMode = when {
        portraitFittedVideo -> SubtitleBottomMode.NORMAL
        episodeDrawerVisible -> SubtitleBottomMode.EPISODE_DRAWER
        osdVisible -> SubtitleBottomMode.OSD
        seekPreviewMs != null || isPaused -> SubtitleBottomMode.SEEK_BAR
        else -> SubtitleBottomMode.NORMAL
    }
    LaunchedEffect(controller, settings.subtitleSize) {
        controller?.setAssFontScaleForLabel(settings.subtitleSize)
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                            keepScreenOn = keepScreenOnEnabled
                            isFocusable = false
                            isFocusableInTouchMode = false
                            assHostRef[0] = CineArkAssOverlayHost(this)
                        }
                    },
                    update = { view ->
                        if (view.player !== player) view.player = player
                        if (view.resizeMode != aspectMode.resizeMode) {
                            view.resizeMode = aspectMode.resizeMode
                        }
                        view.keepScreenOn = keepScreenOnEnabled
                        val subKey = "${settings.subtitleSize}|${settings.subtitleColor}|${settings.subtitlePosition}|$subtitleBottomMode|$assActive|$isTouchScrubbing"
                        if (lastAppliedSubKey != subKey) {
                            lastAppliedSubKey = subKey
                            applySubtitleViewStyle(view, settings, subtitleBottomMode, assActive, isTouchScrubbing)
                        }
                        assHostRef[0]?.bind(currentAssHandler, assActive)
                    },
                    onRelease = { view ->
                        view.player = null
                        assHostRef[0]?.release()
                        assHostRef[0] = null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
