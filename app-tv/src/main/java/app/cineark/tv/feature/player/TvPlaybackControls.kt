package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun BoxScope.PlaybackControls(
    session: PlayerSession,
    controller: PlayerController,
    displayTitle: String,
    profile: ArkUiProfile,
    windowChrome: ArkWindowChrome,
    settings: AppSettingsStore.Settings,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    episodes: List<LibraryItem>,
    nextEpisode: LibraryItem?,
    osdRestoreFocusTarget: OsdPillTarget?,
    onBumpOsdHide: () -> Unit,
    onSetTouchScrubbing: (Boolean) -> Unit,
    onSetOsdVisible: (Boolean) -> Unit,
    onSetEpisodeDrawerVisible: (Boolean) -> Unit,
    onSetReturnToOsd: (Boolean) -> Unit,
    onSetOsdRestoreFocusTarget: (OsdPillTarget?) -> Unit,
    onSetShowInfoHud: (Boolean) -> Unit,
    onSetScreenLocked: (Boolean) -> Unit,
    onSetLockOverlayVisible: (Boolean) -> Unit,
    onBumpLockOverlay: () -> Unit,
    onOpenPanel: (OsdPanel, PlaybackSubPanel?, Boolean, OsdPillTarget?) -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onBack: () -> Unit,
    activeIntroPrompt: IntroSegment?,
) {
    OsdBottomBarV2(
        session = session, title = displayTitle, controller = controller, aspectMode = aspectMode,
        seekStepMs = resolveEffectiveSeekStepMs(settings.seekStepMs),
        markIntroOnBar = settings.markIntroOnBar, hasEpisodes = episodes.size > 1,
        danmakuSourceSetting = settings.danmakuSource, initialFocusTarget = osdRestoreFocusTarget,
        activeIntroPrompt = activeIntroPrompt,
        onUserInteraction = onBumpOsdHide,
        onTogglePlayPause = {
            val p = controller.player ?: return@OsdBottomBarV2
            if (p.playWhenReady) p.pause() else p.play()
            onBumpOsdHide()
        },
        onOpenEpisodes = {
            if (episodes.isNotEmpty()) {
                onSetOsdRestoreFocusTarget(OsdPillTarget.EPISODES)
                onSetReturnToOsd(true); onSetOsdVisible(false); onSetEpisodeDrawerVisible(true)
            } else {
                onSetOsdVisible(false); onSetOsdRestoreFocusTarget(null)
            }
        },
        onSkipIntro = { seg -> controller.player?.seekTo(seg.endMs); onBumpOsdHide() },
        onOpenPanelTab = { target, sub, pill -> onOpenPanel(target, sub, true, pill) },
        onDismissOsd = {
            onSetOsdVisible(false); onSetReturnToOsd(false); onSetOsdRestoreFocusTarget(null)
        },
        modifier = Modifier.align(Alignment.BottomCenter),
    )
}
