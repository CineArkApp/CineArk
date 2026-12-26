package app.cineark.tv.feature.player

import android.os.SystemClock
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

    fun clearSeekPreview() {
        seekPreviewMs = null
        seekOriginMs = null
        consecutiveSeekCount = 0
    }

    fun resetPanelState() {
        panel = null
        panelSubRoute = null
        panelOpenedDirectlyToSub = false
        returnToOsdOnOverlayClose = false
        osdRestoreFocusTarget = null
    }

    fun showOsdFromVideo() {
        seekPreviewMs = null
        seekOriginMs = null
        osdVisible = true
        osdHideTick += 1
    }

    fun openPanel(target: OsdPanel, sub: PlaybackSubPanel?, fromOsd: Boolean, restorePill: OsdPillTarget?) {
        osdVisible = false
        episodeDrawerVisible = false
        isTouchScrubbing = false
        seekPreviewMs = null
        seekOriginMs = null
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
    fun triggerSeekStep(dir: Int, controller: PlayerController?, settings: AppSettingsStore.Settings) {
        val p = controller?.player ?: return
        if (p.duration <= 0) return
        val now = SystemClock.elapsedRealtime()
        if (dir == lastSeekDir && (now - lastSeekKeyAtMs) < 650L) {
            consecutiveSeekCount += 1
        } else {
            consecutiveSeekCount = 0
        }
        lastSeekDir = dir
        lastSeekKeyAtMs = now
        val baseStep = if (settings.seekStepMs == 30_000L) 15_000L else settings.seekStepMs.coerceAtLeast(5_000L)
        val step = computeAcceleratedSeekStepMs(baseStep, consecutiveSeekCount)
        if (settings.seekDelaySec <= 0) {
            val target = (p.currentPosition.coerceAtLeast(0L) + dir * step).coerceIn(0L, p.duration)
            p.seekTo(target)
            seekPreviewMs = null
            seekOriginMs = null
        } else {
            if (seekPreviewMs == null) seekOriginMs = p.currentPosition.coerceAtLeast(0L)
            val cur = seekPreviewMs ?: p.currentPosition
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
    ) {
        executePlayerBackAction(
            action = resolvePlayerBackAction(
                hasPanelSub = panel != null && panelSubRoute != null,
                hasPanel = panel != null,
                episodeDrawerVisible = episodeDrawerVisible,
                infoHudVisible = showInfoHud,
                seekPreviewActive = seekPreviewMs != null,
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
                showToast("已锁屏，点击左侧解锁")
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
