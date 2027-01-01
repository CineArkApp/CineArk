package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.settings.TvSettings
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun BoxScope.PlaybackControls(
    session: PlayerSession,
    controller: PlayerController,
    displayTitle: String,
    settings: AppSettingsStore.Settings,
    tvSettings: TvSettings,
    aspectMode: PlayerAspectMode,
    episodes: List<LibraryItem>,
    osdRestoreFocusTarget: OsdPillTarget?,
    onBumpOsdHide: () -> Unit,
    onSetOsdVisible: (Boolean) -> Unit,
    onSetEpisodeDrawerVisible: (Boolean) -> Unit,
    onSetChapterDrawerVisible: (Boolean) -> Unit = {},
    onSetReturnToOsd: (Boolean) -> Unit,
    onSetOsdRestoreFocusTarget: (OsdPillTarget?) -> Unit,
    onOpenPanel: (OsdPanel, PlaybackSubPanel?, Boolean, OsdPillTarget?) -> Unit,
    activeIntroPrompt: IntroSegment?,
    seekThumbnailSession: SeekThumbnailSession? = null,
) {
    OsdBottomBarV2(
        session = session, title = displayTitle, controller = controller, aspectMode = aspectMode,
        seekStepMs = resolveEffectiveSeekStepMs(tvSettings.seekStepMs),
        markIntroOnBar = settings.markIntroOnBar, hasEpisodes = episodes.size > 1,
        danmakuSourceSetting = settings.danmakuSource, initialFocusTarget = osdRestoreFocusTarget,
        activeIntroPrompt = activeIntroPrompt,
        seekThumbnailSession = seekThumbnailSession,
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
        onOpenChapters = {
            if (hasNavigableChapters(session.item.chapters)) {
                onSetOsdRestoreFocusTarget(OsdPillTarget.CHAPTERS)
                onSetReturnToOsd(true); onSetOsdVisible(false); onSetChapterDrawerVisible(true)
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
