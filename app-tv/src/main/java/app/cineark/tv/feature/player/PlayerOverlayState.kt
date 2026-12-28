package app.cineark.tv.feature.player

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.IntSize
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.details.EpisodeViewMode
import app.cineark.tv.feature.state.PlayerSession

@Immutable
internal data class PlaybackSeekIdentity(
    val playbackMediaToken: Long,
    val itemId: String?,
    val activeVersionId: String?,
    val mediaSourceId: String?,
    val streamUrl: String?,
)

internal fun resolvePlaybackSeekIdentity(
    session: PlayerSession?,
    controller: PlayerController?,
): PlaybackSeekIdentity? {
    val token = controller?.playbackMediaToken ?: 0L
    if (token <= 0L || controller?.player == null) return null
    return PlaybackSeekIdentity(
        playbackMediaToken = token,
        itemId = session?.item?.id,
        activeVersionId = session?.activeVersionId,
        mediaSourceId = session?.playSource?.mediaSourceId,
        streamUrl = session?.playSource?.streamUrl,
    )
}

@Stable
internal class PlayerOverlayUiState(
    var isMobileTouch: Boolean,
) {
    var osdVisible by mutableStateOf(false)
    var panel by mutableStateOf<OsdPanel?>(null)
    var panelSubRoute by mutableStateOf<PlaybackSubPanel?>(null)
    var returnToOsdOnOverlayClose by mutableStateOf(false)
    var osdRestoreFocusTarget by mutableStateOf<OsdPillTarget?>(null)
    var panelOpenedDirectlyToSub by mutableStateOf(false)
    var episodeDrawerVisible by mutableStateOf(false)
    var episodeViewMode by mutableStateOf(EpisodeViewMode.CARDS)
    var showInfoHud by mutableStateOf(false)
    var aspectMode by mutableStateOf(PlayerAspectMode.FIT)
    var screenLocked by mutableStateOf(false)
    var lockOverlayVisible by mutableStateOf(false)
    var lockOverlayTick by mutableIntStateOf(0)
    var isTouchScrubbing by mutableStateOf(false)
    var preBoostSpeed by mutableStateOf<Float?>(null)
    var statusToast by mutableStateOf<String?>(null)
    var statusToastTick by mutableIntStateOf(0)
    var osdHideTick by mutableIntStateOf(0)
    var exitHintVisible by mutableStateOf(false)
    var exitHintTick by mutableIntStateOf(0)
    var canvasSize by mutableStateOf(IntSize.Zero)

    var seekPreviewMs by mutableStateOf<Long?>(null)
    var seekOriginMs by mutableStateOf<Long?>(null)
    var seekPreviewIdentity by mutableStateOf<PlaybackSeekIdentity?>(null)
    var touchScrubbingIdentity by mutableStateOf<PlaybackSeekIdentity?>(null)
    var lastSeekIdentity by mutableStateOf<PlaybackSeekIdentity?>(null)
    var seekPreviewTick by mutableIntStateOf(0)
    var lastSeekKeyAtMs by mutableLongStateOf(0L)
    var lastSeekDir by mutableIntStateOf(0)
    var consecutiveSeekCount by mutableIntStateOf(0)

    val doubleBackGuard = DoubleBackExitGuard(2_000L)

    val hasModalOverlay: Boolean
        get() = panel != null || episodeDrawerVisible

    fun showToast(msg: String) {
        statusToast = msg
        statusToastTick += 1
    }

    fun activeSeekPreviewMs(currentIdentity: PlaybackSeekIdentity?): Long? =
        seekPreviewMs.takeIf { currentIdentity != null && seekPreviewIdentity == currentIdentity }

    fun activeSeekOriginMs(currentIdentity: PlaybackSeekIdentity?): Long? =
        seekOriginMs.takeIf { currentIdentity != null && seekPreviewIdentity == currentIdentity }

    fun activeTouchScrubbing(currentIdentity: PlaybackSeekIdentity?): Boolean =
        isTouchScrubbing && (touchScrubbingIdentity == null || touchScrubbingIdentity == currentIdentity)

    fun resetSeekStreak() {
        consecutiveSeekCount = 0
        lastSeekDir = 0
        lastSeekKeyAtMs = 0L
        lastSeekIdentity = null
    }

    fun clearSeekPreview() {
        seekPreviewMs = null
        seekOriginMs = null
        seekPreviewIdentity = null
        resetSeekStreak()
    }

    fun clearSeekPreviewForIdentity(expectedIdentity: PlaybackSeekIdentity) {
        if (seekPreviewIdentity == expectedIdentity) {
            seekPreviewMs = null
            seekOriginMs = null
            seekPreviewIdentity = null
        }
        if (lastSeekIdentity == expectedIdentity) {
            resetSeekStreak()
        }
    }

    fun resetSeekStateForIdentityChange(currentIdentity: PlaybackSeekIdentity?) {
        if (seekPreviewIdentity != currentIdentity) {
            seekPreviewMs = null
            seekOriginMs = null
            seekPreviewIdentity = null
        }
        if (touchScrubbingIdentity != currentIdentity) {
            isTouchScrubbing = false
            touchScrubbingIdentity = null
        }
        if (lastSeekIdentity != currentIdentity) {
            resetSeekStreak()
        }
    }

    fun setTouchScrubbing(scrubbing: Boolean, identity: PlaybackSeekIdentity?) {
        if (scrubbing) {
            isTouchScrubbing = true
            touchScrubbingIdentity = identity
        } else if (identity == null || touchScrubbingIdentity == null || touchScrubbingIdentity == identity) {
            isTouchScrubbing = false
            touchScrubbingIdentity = null
        }
    }

    fun updateTouchSeekPreview(identity: PlaybackSeekIdentity?, originMs: Long, targetMs: Long) {
        if (identity == null) return
        isTouchScrubbing = true
        touchScrubbingIdentity = identity
        osdVisible = false
        seekOriginMs = originMs
        seekPreviewMs = targetMs
        seekPreviewIdentity = identity
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun commitTouchSeekIfValid(
        expectedIdentity: PlaybackSeekIdentity?,
        targetMs: Long,
        currentIdentityProvider: () -> PlaybackSeekIdentity?,
        controller: PlayerController?,
    ): Boolean {
        val liveIdentity = currentIdentityProvider()
        if (expectedIdentity == null || liveIdentity == null || liveIdentity != expectedIdentity) {
            cancelTouchSeek(expectedIdentity)
            return false
        }
        val p = controller?.player ?: run {
            cancelTouchSeek(expectedIdentity)
            return false
        }
        if (p.duration <= 0L) {
            cancelTouchSeek(expectedIdentity)
            return false
        }
        p.seekTo(targetMs.coerceIn(0L, p.duration))
        cancelTouchSeek(expectedIdentity)
        return true
    }

    fun cancelTouchSeek(expectedIdentity: PlaybackSeekIdentity?) {
        if (expectedIdentity == null) {
            isTouchScrubbing = false
            touchScrubbingIdentity = null
            clearSeekPreview()
            return
        }
        if (touchScrubbingIdentity == expectedIdentity) {
            isTouchScrubbing = false
            touchScrubbingIdentity = null
        }
        clearSeekPreviewForIdentity(expectedIdentity)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun commitPendingSeekIfValid(
        expectedIdentity: PlaybackSeekIdentity?,
        expectedTargetMs: Long? = null,
        currentIdentityProvider: () -> PlaybackSeekIdentity?,
        controller: PlayerController?,
    ): Boolean {
        val pendingIdentity = seekPreviewIdentity ?: return false
        val pendingTarget = seekPreviewMs ?: return false
        if (expectedIdentity != null && pendingIdentity != expectedIdentity) return false
        if (expectedTargetMs != null && pendingTarget != expectedTargetMs) return false
        val liveIdentity = currentIdentityProvider()
        if (liveIdentity == null || liveIdentity != pendingIdentity) {
            clearSeekPreviewForIdentity(pendingIdentity)
            return false
        }
        val p = controller?.player ?: return false
        if (p.duration <= 0L) return false
        p.seekTo(pendingTarget.coerceIn(0L, p.duration))
        clearSeekPreview()
        return true
    }

    fun resetPanelState() {
        panel = null
        panelSubRoute = null
        panelOpenedDirectlyToSub = false
        returnToOsdOnOverlayClose = false
        osdRestoreFocusTarget = null
    }

    fun showOsdFromVideo() {
        clearSeekPreview()
        osdVisible = true
        osdHideTick += 1
    }

    fun openPanel(target: OsdPanel, sub: PlaybackSubPanel?, fromOsd: Boolean, restorePill: OsdPillTarget?) {
        osdVisible = false
        episodeDrawerVisible = false
        isTouchScrubbing = false
        touchScrubbingIdentity = null
        clearSeekPreview()
        doubleBackGuard.reset()
        returnToOsdOnOverlayClose = fromOsd
        if (fromOsd && restorePill != null) {
            osdRestoreFocusTarget = restorePill
        } else if (!fromOsd) {
            osdRestoreFocusTarget = null
        }
        panelOpenedDirectlyToSub = (fromOsd || isMobileTouch) && sub != null
        panel = target
        panelSubRoute = sub
    }

    fun closeSidePanelOneStep() {
        if (panelSubRoute != null && !panelOpenedDirectlyToSub) {
            panelSubRoute = null
        } else {
            panel = null
            panelSubRoute = null
            panelOpenedDirectlyToSub = false
            if (returnToOsdOnOverlayClose) {
                returnToOsdOnOverlayClose = false
                osdVisible = true
                osdHideTick += 1
            }
        }
        doubleBackGuard.reset()
    }

    fun closeEpisodeDrawer() {
        episodeDrawerVisible = false
        if (returnToOsdOnOverlayClose) {
            returnToOsdOnOverlayClose = false
            osdVisible = true
            osdHideTick += 1
        }
        doubleBackGuard.reset()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun triggerSeekStep(
        dir: Int,
        controller: PlayerController?,
        settings: AppSettingsStore.Settings,
        playbackIdentity: PlaybackSeekIdentity? = resolvePlaybackSeekIdentity(session = null, controller = controller),
        nowMs: Long = SystemClock.elapsedRealtime(),
    ) {
        val p = controller?.player ?: return
        if (p.duration <= 0L) return
        val resolvedIdentity = playbackIdentity ?: resolvePlaybackSeekIdentity(session = null, controller = controller) ?: return
        resetSeekStateForIdentityChange(resolvedIdentity)
        if (lastSeekIdentity == resolvedIdentity && dir == lastSeekDir && (nowMs - lastSeekKeyAtMs) in 0L until 650L) {
            consecutiveSeekCount += 1
        } else {
            consecutiveSeekCount = 0
        }
        lastSeekIdentity = resolvedIdentity
        lastSeekDir = dir
        lastSeekKeyAtMs = nowMs
        val baseStep = resolveEffectiveSeekStepMs(settings.seekStepMs)
        val step = computeAcceleratedSeekStepMs(baseStep, consecutiveSeekCount)
        if (settings.seekDelaySec <= 0) {
            val target = (p.currentPosition.coerceAtLeast(0L) + dir * step).coerceIn(0L, p.duration)
            p.seekTo(target)
            seekPreviewMs = null
            seekOriginMs = null
            seekPreviewIdentity = null
        } else {
            if (seekPreviewIdentity != resolvedIdentity || seekPreviewMs == null) {
                seekOriginMs = p.currentPosition.coerceAtLeast(0L)
            }
            val cur = if (seekPreviewIdentity == resolvedIdentity) {
                seekPreviewMs ?: p.currentPosition.coerceAtLeast(0L)
            } else {
                p.currentPosition.coerceAtLeast(0L)
            }
            seekPreviewIdentity = resolvedIdentity
            seekPreviewMs = (cur + dir * step).coerceIn(0L, p.duration)
            seekPreviewTick += 1
        }
    }

    fun handleBack(
        settings: AppSettingsStore.Settings,
        showSkipPill: Boolean,
        promptSegKey: String?,
        videoFocusRequester: FocusRequester,
        onDismissSkipPrompt: (String?) -> Unit,
        onBack: () -> Unit,
        currentPlaybackIdentity: PlaybackSeekIdentity? = seekPreviewIdentity,
    ) {
        executePlayerBackAction(
            action = resolvePlayerBackAction(
                hasPanelSub = panel != null && panelSubRoute != null,
                hasPanel = panel != null,
                episodeDrawerVisible = episodeDrawerVisible,
                infoHudVisible = showInfoHud,
                seekPreviewActive = activeSeekPreviewMs(currentPlaybackIdentity) != null,
                osdVisible = osdVisible,
                panelOpenedDirectlyToSub = panelOpenedDirectlyToSub,
                skipPromptVisible = showSkipPill,
                screenLocked = isMobileTouch && screenLocked,
            ),
            doubleBackGuard = doubleBackGuard,
            doubleBackToExitPlayer = settings.doubleBackToExitPlayer,
            promptSegKey = promptSegKey,
            returnToOsdOnOverlayClose = returnToOsdOnOverlayClose,
            videoFocusRequester = videoFocusRequester,
            onShowLockBlocked = {
                lockOverlayVisible = true
                lockOverlayTick += 1
                showToast("屏幕已锁，点击左上角解锁")
            },
            onPopPanelSub = { panelSubRoute = null },
            onClosePanel = { reopenOsd ->
                panel = null
                panelSubRoute = null
                panelOpenedDirectlyToSub = false
                if (reopenOsd) {
                    returnToOsdOnOverlayClose = false
                    osdVisible = true
                    osdHideTick += 1
                }
            },
            onCloseEpisodes = ::closeEpisodeDrawer,
            onCloseInfoHud = { showInfoHud = false },
            onCancelSeekPreview = {
                isTouchScrubbing = false
                touchScrubbingIdentity = null
                clearSeekPreview()
            },
            onHideOsd = {
                osdVisible = false
                returnToOsdOnOverlayClose = false
                osdRestoreFocusTarget = null
            },
            onDismissSkipPrompt = onDismissSkipPrompt,
            onShowExitHint = {
                exitHintVisible = true
                exitHintTick += 1
            },
            onClearExitHintAndExit = {
                exitHintVisible = false
                onBack()
            },
        )
    }
}
