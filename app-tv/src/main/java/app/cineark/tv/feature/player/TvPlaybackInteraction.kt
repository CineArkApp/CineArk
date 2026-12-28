package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong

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
) {
    AnimatedVisibility(
        visible = isPaused && seekPreviewMs == null && !osdVisible && !hasModalOverlay,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.5.dp, CineArkGlassBorderStrong, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = "已暂停",
                    tint = Color.White,
                    modifier = Modifier.size(40.dp),
                )
            }
            MinimalPauseBar(
                title = displayTitle,
                positionMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L,
                durationMs = player?.duration?.coerceAtLeast(0L) ?: 0L,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
