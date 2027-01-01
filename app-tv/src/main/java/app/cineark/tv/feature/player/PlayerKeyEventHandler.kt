package app.cineark.tv.feature.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import app.cineark.tv.feature.server.LibraryItem

internal fun handlePlayerGlobalKeyEvent(
    event: androidx.compose.ui.input.key.KeyEvent,
    controller: PlayerController?,
    displayRateController: PlayerDisplaySync?,
    episodeDrawerVisible: Boolean,
    nextEpisode: LibraryItem?,
    episodes: List<LibraryItem>,
    currentItemId: String?,
    panelOpen: Boolean,
    hasError: Boolean = false,
    onHandleBack: () -> Unit,
    onTriggerSeekStep: (Int) -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onClosePanel: () -> Unit,
    onOpenPlaybackPanel: () -> Unit,
    onToggleInfoHud: () -> Unit,
): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    return handlePlayerGlobalKey(
        key = event.key,
        controller = controller,
        displayRateController = displayRateController,
        episodeDrawerVisible = episodeDrawerVisible,
        nextEpisode = nextEpisode,
        episodes = episodes,
        currentItemId = currentItemId,
        panelOpen = panelOpen,
        hasError = hasError,
        onHandleBack = onHandleBack,
        onTriggerSeekStep = onTriggerSeekStep,
        onSelectEpisode = onSelectEpisode,
        onClosePanel = onClosePanel,
        onOpenPlaybackPanel = onOpenPlaybackPanel,
        onToggleInfoHud = onToggleInfoHud,
    )
}

internal fun handlePlayerGlobalKey(
    key: Key,
    controller: PlayerController?,
    displayRateController: PlayerDisplaySync?,
    episodeDrawerVisible: Boolean,
    nextEpisode: LibraryItem?,
    episodes: List<LibraryItem>,
    currentItemId: String?,
    panelOpen: Boolean,
    canOpenPlaybackPanel: Boolean = controller != null,
    hasError: Boolean = false,
    onHandleBack: () -> Unit,
    onTriggerSeekStep: (Int) -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onClosePanel: () -> Unit,
    onOpenPlaybackPanel: () -> Unit,
    onToggleInfoHud: () -> Unit,
): Boolean = when (key) {
        Key.Escape -> { onHandleBack(); true }
        Key.MediaPlayPause -> {
            if (controller?.isWaitingForDisplaySync == true) {
                displayRateController?.cancelSyncHoldAndPlay()
                true
            } else {
                val p = controller?.player ?: return false
                if (p.playWhenReady) p.pause() else p.play()
                true
            }
        }
        Key.MediaPlay -> {
            if (controller?.isWaitingForDisplaySync == true) displayRateController?.cancelSyncHoldAndPlay()
            else controller?.player?.play()
            true
        }
        Key.MediaPause -> { controller?.player?.pause(); true }
        Key.MediaFastForward -> { if (!episodeDrawerVisible && !panelOpen && !hasError) { onTriggerSeekStep(1); true } else false }
        Key.MediaRewind -> { if (!episodeDrawerVisible && !panelOpen && !hasError) { onTriggerSeekStep(-1); true } else false }
        Key.MediaNext -> { if (nextEpisode != null) { onSelectEpisode(nextEpisode); true } else false }
        Key.MediaPrevious -> {
            val curIdx = episodes.indexOfFirst { it.id == currentItemId }
            if (curIdx > 0) { onSelectEpisode(episodes[curIdx - 1]); true } else false
        }
        Key.Menu -> {
            when {
                panelOpen -> { onClosePanel(); true }
                !hasError && canOpenPlaybackPanel -> { onOpenPlaybackPanel(); true }
                else -> false
            }
        }
        Key.Info -> { onToggleInfoHud(); true }
        else -> false
    }
