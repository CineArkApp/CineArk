package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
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
    previewBitmap: ImageBitmap? = null,
    onSetBarScrubPreview: (Long?) -> Unit = {},
    onSetChapterDrawerVisible: (Boolean) -> Unit = {},
    onOpenItemDetails: (() -> Unit)? = null,
) {
    MobilePlayerOsdOverlay(
        session = session, title = displayTitle, controller = controller,
        isLandscape = profile.isLandscape, showInfoHud = showInfoHud,
        markIntroOnBar = settings.markIntroOnBar, hasEpisodes = episodes.size > 1,
        hasNextEpisode = nextEpisode != null, danmakuSourceSetting = settings.danmakuSource,
        activeIntroPrompt = activeIntroPrompt,
        previewBitmap = previewBitmap,
        onUserInteraction = onBumpOsdHide,
        onScrubStateChange = { scrubbing -> onSetTouchScrubbing(scrubbing); if (scrubbing) onBumpOsdHide() },
        onScrubPreviewChange = onSetBarScrubPreview,
        onExitPlayer = onBack,
        onOpenItemDetails = onOpenItemDetails?.takeIf { session.item.id != "ext" },
        onTogglePlayPause = {
            val p = controller.player ?: return@MobilePlayerOsdOverlay
            if (p.playWhenReady) p.pause() else p.play()
            onBumpOsdHide()
        },
        onQuickSeekDelta = { deltaMs ->
            val p = controller.player ?: return@MobilePlayerOsdOverlay
            if (p.duration > 0L) p.seekTo((p.currentPosition.coerceAtLeast(0L) + deltaMs).coerceIn(0L, p.duration))
            onBumpOsdHide()
        },
        onNextEpisode = { nextEpisode?.let(onSelectEpisode) },
        onOpenEpisodes = {
            if (episodes.isNotEmpty()) {
                onSetOsdRestoreFocusTarget(OsdPillTarget.EPISODES)
                onSetReturnToOsd(true); onSetOsdVisible(false); onSetEpisodeDrawerVisible(true)
            }
        },
        onOpenChapters = {
            if (hasNavigableChapters(session.item.chapters)) {
                onSetOsdRestoreFocusTarget(OsdPillTarget.CHAPTERS)
                onSetReturnToOsd(true); onSetOsdVisible(false); onSetChapterDrawerVisible(true)
            }
        },
        onSkipIntro = { seg -> controller.player?.seekTo(seg.endMs); onBumpOsdHide() },
        onOpenPanelTab = { target, sub -> onOpenPanel(target, sub, true, null) },
        onToggleInfoHud = {
            val next = !showInfoHud
            onSetShowInfoHud(next)
            if (next) onSetOsdVisible(false)
        },
        onLockScreen = {
            onSetScreenLocked(true); onSetOsdVisible(false); onSetLockOverlayVisible(true); onBumpLockOverlay()
        },
        onToggleOrientation = { windowChrome.requestOrientation(resolveNextPlayerLandscapeTarget(profile.isLandscape)) },
    )
}
