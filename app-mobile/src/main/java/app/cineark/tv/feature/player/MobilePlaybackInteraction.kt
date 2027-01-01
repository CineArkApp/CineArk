package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.cineark.tv.core.ui.platform.ArkWindowChrome

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun BoxScope.PlaybackInteraction(
    controller: PlayerController?,
    player: androidx.media3.exoplayer.ExoPlayer?,
    displayTitle: String,
    windowChrome: ArkWindowChrome,
    hasModalOverlay: Boolean,
    hasError: Boolean,
    isPaused: Boolean,
    osdVisible: Boolean,
    screenLocked: Boolean,
    lockOverlayVisible: Boolean,
    preBoostSpeed: Float?,
    playbackIdentity: PlaybackSeekIdentity?,
    seekPreviewMs: Long?,
    onSetOsdVisible: (Boolean) -> Unit,
    onBumpOsdHide: () -> Unit,
    onSetLockOverlayVisible: (Boolean) -> Unit,
    onBumpLockOverlay: () -> Unit,
    onSetPreBoostSpeed: (Float?) -> Unit,
    onTouchSeekPreview: (PlaybackSeekIdentity?, Long, Long) -> Unit,
    onTouchSeekCommit: (PlaybackSeekIdentity?, Long) -> Unit,
    onTouchSeekCancel: (PlaybackSeekIdentity?) -> Unit,
    onSetScreenLocked: (Boolean) -> Unit,
    onShowToast: (String) -> Unit,
    aspectMode: PlayerAspectMode = PlayerAspectMode.FIT,
    onPinchAspectMode: ((PlayerAspectMode) -> Unit)? = null,
    onCenterGestureHudActiveChange: (Boolean) -> Unit = {},
) {
    if (!hasModalOverlay && !hasError && controller != null) {
        PlayerTouchGestureLayer(
            screenLocked = screenLocked,
            playbackIdentity = playbackIdentity,
            aspectMode = aspectMode,
            onPinchAspectMode = onPinchAspectMode,
            onCenterGestureHudActiveChange = onCenterGestureHudActiveChange,
            isPlaying = controller.playWhenReady && controller.playerError == null,
            positionMsProvider = { controller.player?.currentPosition?.coerceAtLeast(0L) ?: 0L },
            durationMsProvider = { controller.player?.duration?.coerceAtLeast(0L) ?: 0L },
            windowChrome = windowChrome,
            onToggleOsd = {
                if (osdVisible) {
                    onSetOsdVisible(false)
                } else {
                    onSetOsdVisible(true)
                    onBumpOsdHide()
                }
            },
            onTapWhileLocked = {
                onSetLockOverlayVisible(!lockOverlayVisible)
                if (lockOverlayVisible) onBumpLockOverlay()
            },
            onTogglePlayPause = {
                val p = controller.player ?: return@PlayerTouchGestureLayer
                if (p.playWhenReady) p.pause() else p.play()
            },
            onQuickSeekDelta = { deltaMs ->
                val p = controller.player ?: return@PlayerTouchGestureLayer
                if (p.duration > 0L) {
                    val target = (p.currentPosition.coerceAtLeast(0L) + deltaMs).coerceIn(0L, p.duration)
                    p.seekTo(target)
                }
            },
            onStartSpeedBoost = {
                val cur = controller.playbackSpeed
                onSetPreBoostSpeed(cur)
                val boost = resolveTouchLongPressBoostSpeed(cur)
                controller.setPlaybackSpeed(boost, persistPreference = false)
                boost
            },
            onEndSpeedBoost = {
                val prev = preBoostSpeed
                onSetPreBoostSpeed(null)
                if (prev != null) {
                    controller.setPlaybackSpeed(prev, persistPreference = false)
                }
            },
            onTouchSeekPreview = onTouchSeekPreview,
            onTouchSeekCommit = onTouchSeekCommit,
            onTouchSeekCancel = onTouchSeekCancel,
        )
    }

    if (screenLocked) {
        MobilePlayerLockOverlay(
            visible = lockOverlayVisible,
            onUnlock = {
                onSetScreenLocked(false)
                onSetLockOverlayVisible(false)
                onShowToast("已解锁屏幕")
            },
            modifier = Modifier.align(Alignment.TopStart),
        )
    }
}
