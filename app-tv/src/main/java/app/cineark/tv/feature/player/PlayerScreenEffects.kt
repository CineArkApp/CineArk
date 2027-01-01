package app.cineark.tv.feature.player

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient

@Composable
internal fun rememberSeekThumbnailSession(
    session: PlayerSession?,
    httpClient: OkHttpClient?,
): SeekThumbnailSession? {
    val context = LocalContext.current
    val bifDiskCache = remember(context) {
        (context.applicationContext as? CineArkApplication)?.graph?.bifDiskCache
    }
    val thumbnailSession = remember(
        session?.server,
        session?.item?.id,
        session?.playSource?.mediaSourceId,
        httpClient,
        bifDiskCache,
    ) {
        val srv = session?.server
        val it = session?.item
        if (srv != null && it != null && httpClient != null) {
            SeekThumbnailSession(
                server = srv,
                item = it,
                mediaSourceId = session.playSource?.mediaSourceId,
                http = httpClient,
                bifCache = bifDiskCache,
            )
        } else null
    }
    DisposableEffect(thumbnailSession) {
        onDispose { thumbnailSession?.release() }
    }
    return thumbnailSession
}

@Composable
internal fun rememberSeekPreviewBitmap(
    thumbnailSession: SeekThumbnailSession?,
    seekPreviewMs: Long?,
): ImageBitmap? {
    var previewBitmap by remember(thumbnailSession) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(seekPreviewMs, thumbnailSession) {
        val target = seekPreviewMs
        if (target == null || thumbnailSession == null) {
            previewBitmap = null
            return@LaunchedEffect
        }
        // 快速连按时只加载最后停留的预览。
        delay(90L)
        val bmp = thumbnailSession.thumbnailAt(target)?.asImageBitmap()
        if (seekPreviewMs == target) {
            previewBitmap = bmp
        }
    }
    return previewBitmap
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun rememberAutoNextCountdownSec(
    player: androidx.media3.exoplayer.ExoPlayer?,
    nextEpisode: LibraryItem?,
    autoNextCancelledForId: Boolean,
    isPaused: Boolean,
    osdVisible: Boolean,
    hasModalOverlay: Boolean,
    seekPreviewMs: Long?,
): State<Int?> = produceState<Int?>(
    initialValue = null,
    player,
    nextEpisode?.id,
    autoNextCancelledForId,
    isPaused,
    osdVisible,
    hasModalOverlay,
    seekPreviewMs,
) {
    if (player == null || nextEpisode == null || autoNextCancelledForId ||
        isPaused || osdVisible || hasModalOverlay || seekPreviewMs != null
    ) {
        value = null
        return@produceState
    }
    while (true) {
        val dur = player.duration.coerceAtLeast(0L)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val rem = if (dur > 60_000L) (dur - pos).coerceAtLeast(0L) else 0L
        value = if (dur > 60_000L && rem in 1_000L..15_000L) {
            ((rem + 999L) / 1000L).toInt().coerceIn(1, 15)
        } else {
            null
        }
        delay(if (value != null) 500L else 1_000L)
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun PlayerTimersAndChromeEffects(
    session: PlayerSession?,
    windowChrome: ArkWindowChrome,
    isPaused: Boolean,
    isBuffering: Boolean,
    osdVisible: Boolean,
    osdHideTick: Int,
    hasModalOverlay: Boolean,
    currentPlaybackIdentity: PlaybackSeekIdentity?,
    seekPreviewIdentity: PlaybackSeekIdentity?,
    seekPreviewMs: Long?,
    seekPreviewTick: Int,
    seekDelaySec: Int,
    statusToast: String?,
    statusToastTick: Int,
    exitHintVisible: Boolean,
    exitHintTick: Int,
    showSkipPill: Boolean,
    promptSegKey: String?,
    showAutoNextCard: Boolean,
    skipIntroFocusRequester: FocusRequester,
    videoFocusRequester: FocusRequester,
    onCommitSeekPreview: (PlaybackSeekIdentity, Long) -> Unit,
    onClearStatusToast: () -> Unit,
    onHideExitHint: () -> Unit,
    onHideOsd: () -> Unit,
) {
    val latestOnCommitSeekPreview by rememberUpdatedState(onCommitSeekPreview)
    LaunchedEffect(currentPlaybackIdentity, seekPreviewIdentity, seekPreviewMs, seekPreviewTick, seekDelaySec) {
        val pending = seekPreviewMs ?: return@LaunchedEffect
        val capturedIdentity = seekPreviewIdentity ?: return@LaunchedEffect
        if (currentPlaybackIdentity == null || capturedIdentity != currentPlaybackIdentity) return@LaunchedEffect
        val autoCommitMs = resolveSeekAutoCommitDelayMs(seekDelaySec)
        if (autoCommitMs > 0L) {
            delay(autoCommitMs)
            latestOnCommitSeekPreview(capturedIdentity, pending)
        }
    }
    LaunchedEffect(statusToastTick) {
        if (statusToast != null) {
            delay(2000)
            onClearStatusToast()
        }
    }
    LaunchedEffect(exitHintTick) {
        if (exitHintVisible) {
            delay(2000)
            onHideExitHint()
        }
    }
    LaunchedEffect(osdVisible, osdHideTick, isPaused, hasModalOverlay) {
        if (osdVisible && !isPaused && !hasModalOverlay) {
            delay(5000)
            onHideOsd()
        }
    }
    LaunchedEffect(session?.item?.id, osdVisible, hasModalOverlay, showSkipPill, promptSegKey, showAutoNextCard, isBuffering) {
        if (session != null && !osdVisible && !hasModalOverlay) {
            if (showSkipPill) {
                for (attempt in 0 until 8) {
                    yield()
                    if (runCatching { skipIntroFocusRequester.requestFocus() }.isSuccess) break
                    delay(32)
                }
            } else if (!showAutoNextCard) {
                runCatching { videoFocusRequester.requestFocus() }
            }
        }
    }
    DisposableEffect(windowChrome, isPaused) {
        windowChrome.setKeepScreenOn(!isPaused)
        onDispose { windowChrome.setKeepScreenOn(false) }
    }
}

internal fun executePlayerBackAction(
    action: PlayerBackAction,
    doubleBackGuard: DoubleBackExitGuard,
    doubleBackToExitPlayer: Boolean,
    promptSegKey: String?,
    returnToOsdOnOverlayClose: Boolean,
    videoFocusRequester: FocusRequester,
    onPopPanelSub: () -> Unit,
    onClosePanel: (reopenOsd: Boolean) -> Unit,
    onCloseEpisodes: () -> Unit,
    onCloseChapters: () -> Unit = {},
    onCloseInfoHud: () -> Unit,
    onCancelSeekPreview: () -> Unit,
    onHideOsd: () -> Unit,
    onDismissAutoNext: () -> Unit = {},
    onDismissSkipPrompt: (String?) -> Unit,
    onShowExitHint: () -> Unit,
    onClearExitHintAndExit: () -> Unit,
) {
    when (action) {
        PlayerBackAction.BLOCKED_BY_LOCK -> Unit
        PlayerBackAction.POP_PANEL_SUB -> {
            onPopPanelSub()
            doubleBackGuard.reset()
        }
        PlayerBackAction.CLOSE_PANEL -> {
            onClosePanel(returnToOsdOnOverlayClose)
            doubleBackGuard.reset()
        }
        PlayerBackAction.CLOSE_EPISODES -> onCloseEpisodes()
        PlayerBackAction.CLOSE_CHAPTERS -> {
            onCloseChapters()
            doubleBackGuard.reset()
        }
        PlayerBackAction.CLOSE_INFO_HUD -> {
            onCloseInfoHud()
            doubleBackGuard.reset()
        }
        PlayerBackAction.CANCEL_SEEK_PREVIEW -> {
            onCancelSeekPreview()
            doubleBackGuard.reset()
        }
        PlayerBackAction.HIDE_OSD -> {
            onHideOsd()
            doubleBackGuard.reset()
        }
        PlayerBackAction.DISMISS_AUTO_NEXT -> {
            onDismissAutoNext()
            doubleBackGuard.reset()
            runCatching { videoFocusRequester.requestFocus() }
        }
        PlayerBackAction.DISMISS_SKIP_PROMPT -> {
            onDismissSkipPrompt(promptSegKey)
            doubleBackGuard.reset()
            runCatching { videoFocusRequester.requestFocus() }
        }
        PlayerBackAction.EXIT_PLAYER -> {
            if (doubleBackGuard.onBackPressed(SystemClock.elapsedRealtime(), doubleBackToExitPlayer)) {
                onClearExitHintAndExit()
            } else {
                onShowExitHint()
            }
        }
    }
}
