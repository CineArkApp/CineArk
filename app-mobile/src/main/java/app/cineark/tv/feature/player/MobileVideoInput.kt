package app.cineark.tv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.media3.exoplayer.ExoPlayer

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun Modifier.deviceVideoInput(
    controller: PlayerController?,
    player: ExoPlayer?,
    displayRateController: PlayerDisplaySync?,
    osdVisible: Boolean,
    hasModalOverlay: Boolean,
    videoFocusRequester: FocusRequester,
    onTryCommitSeekPreview: () -> Boolean,
    onShowOsdFromVideo: () -> Unit,
    onToggleInfoHud: () -> Unit,
    onTriggerSeekStep: (Int) -> Unit,
): Modifier = this
