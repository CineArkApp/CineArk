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
import app.cineark.tv.feature.settings.TvSettings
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
internal class PlayerOverlayUiState {
    var osdVisible by mutableStateOf(false)
    var panel by mutableStateOf<OsdPanel?>(null)
    var panelSubRoute by mutableStateOf<PlaybackSubPanel?>(null)
    var returnToOsdOnOverlayClose by mutableStateOf(false)
    var osdRestoreFocusTarget by mutableStateOf<OsdPillTarget?>(null)
    var panelOpenedDirectlyToSub by mutableStateOf(false)
    var episodeDrawerVisible by mutableStateOf(false)
    var chapterDrawerVisible by mutableStateOf(false)
    var episodeViewMode by mutableStateOf(EpisodeViewMode.CARDS)
    var showInfoHud by mutableStateOf(false)
    var aspectMode by mutableStateOf(PlayerAspectMode.FIT)
    var statusToast by mutableStateOf<String?>(null)
    var statusToastTick by mutableIntStateOf(0)
    var osdHideTick by mutableIntStateOf(0)
    var exitHintVisible by mutableStateOf(false)
    var exitHintTick by mutableIntStateOf(0)
    var canvasSize by mutableStateOf(IntSize.Zero)

    var seekPreviewMs by mutableStateOf<Long?>(null)
    var seekOriginMs by mutableStateOf<Long?>(null)
    var seekPreviewIdentity by mutableStateOf<PlaybackSeekIdentity?>(null)
    var lastSeekIdentity by mutableStateOf<PlaybackSeekIdentity?>(null)
    var seekPreviewTick by mutableIntStateOf(0)
    var lastSeekKeyAtMs by mutableLongStateOf(0L)
    var lastSeekDir by mutableIntStateOf(0)
    var consecutiveSeekCount by mutableIntStateOf(0)

    val doubleBackGuard = DoubleBackExitGuard(2_000L)

    val hasModalOverlay: Boolean
        get() = panel != null || episodeDrawerVisible || chapterDrawerVisible

    fun showToast(msg: String) {
        statusToast = msg
        statusToastTick += 1
    }

    fun activeSeekPreviewMs(currentIdentity: PlaybackSeekIdentity?): Long? =
        seekPreviewMs.takeIf { currentIdentity != null && seekPreviewIdentity == currentIdentity }

    fun activeSeekOriginMs(currentIdentity: PlaybackSeekIdentity?): Long? =
        seekOriginMs.takeIf { currentIdentity != null && seekPreviewIdentity == currentIdentity }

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
        if (lastSeekIdentity != currentIdentity) {
            resetSeekStreak()
        }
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
        chapterDrawerVisible = false
        clearSeekPreview()
        doubleBackGuard.reset()
        returnToOsdOnOverlayClose = fromOsd
        if (fromOsd && restorePill != null) {
            osdRestoreFocusTarget = restorePill
        } else if (!fromOsd) {
            osdRestoreFocusTarget = null
        }
        panelOpenedDirectlyToSub = fromOsd && sub != null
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

    fun closeChapterDrawer() {
        chapterDrawerVisible = false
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
        tvSettings: TvSettings,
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
        val baseStep = resolveEffectiveSeekStepMs(tvSettings.seekStepMs)
        val step = computeAcceleratedSeekStepMs(baseStep, consecutiveSeekCount)
        if (tvSettings.seekDelaySec <= 0) {
            val target = (p.currentPosition.coerceAtLeast(0L) + dir * step).coerceIn(0L, p.duration)
            p.seekTo(target)
            seekPreviewMs = null
            seekOriginMs = null
            seekPreviewIdentity = null
        } else {
            // OSD 展开态触发硬件快进/快退时同步收起 OSD，避免卸载 PlaybackControls 后 TvVideoInput 仍 canFocus=false 导致黑焦。
            osdVisible = false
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
        showAutoNextCard: Boolean = false,
        onDismissAutoNext: () -> Unit = {},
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
                screenLocked = false,
                chapterDrawerVisible = chapterDrawerVisible,
                autoNextCardVisible = showAutoNextCard,
            ),
            doubleBackGuard = doubleBackGuard,
            doubleBackToExitPlayer = settings.doubleBackToExitPlayer,
            promptSegKey = promptSegKey,
            returnToOsdOnOverlayClose = returnToOsdOnOverlayClose,
            videoFocusRequester = videoFocusRequester,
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
            onCloseChapters = ::closeChapterDrawer,
            onCloseInfoHud = { showInfoHud = false },
            onCancelSeekPreview = ::clearSeekPreview,
            onHideOsd = {
                osdVisible = false
                returnToOsdOnOverlayClose = false
                osdRestoreFocusTarget = null
            },
            onDismissAutoNext = onDismissAutoNext,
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
