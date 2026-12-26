package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.feature.details.EpisodeViewMode
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun BoxScope.PlayerPanelHost(
    session: PlayerSession,
    controller: PlayerController?,
    player: androidx.media3.exoplayer.ExoPlayer?,
    displayTitle: String,
    profile: ArkUiProfile,
    isMobileTouch: Boolean,
    windowChrome: ArkWindowChrome,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    osdVisible: Boolean,
    seekPreviewMs: Long?,
    hasModalOverlay: Boolean,
    episodes: List<LibraryItem>,
    seasons: List<LibraryItem>,
    selectedSeasonId: String?,
    nextEpisode: LibraryItem?,
    promptSeg: IntroSegment?,
    episodeDrawerVisible: Boolean,
    episodeViewMode: EpisodeViewMode,
    panel: OsdPanel?,
    panelSubRoute: PlaybackSubPanel?,
    panelOpenedDirectlyToSub: Boolean,
    returnToOsdOnOverlayClose: Boolean,
    osdRestoreFocusTarget: OsdPillTarget?,
    onBumpOsdHide: () -> Unit,
    onSetTouchScrubbing: (Boolean) -> Unit,
    onSetOsdVisible: (Boolean) -> Unit,
    onSetEpisodeDrawerVisible: (Boolean) -> Unit,
    onSetEpisodeViewMode: (EpisodeViewMode) -> Unit,
    onSetPanel: (OsdPanel?) -> Unit,
    onSetPanelSubRoute: (PlaybackSubPanel?) -> Unit,
    onSetPanelOpenedDirectlyToSub: (Boolean) -> Unit,
    onSetReturnToOsd: (Boolean) -> Unit,
    onSetOsdRestoreFocusTarget: (OsdPillTarget?) -> Unit,
    onSetShowInfoHud: (Boolean) -> Unit,
    onSetScreenLocked: (Boolean) -> Unit,
    onSetLockOverlayVisible: (Boolean) -> Unit,
    onBumpLockOverlay: () -> Unit,
    onSetAspectMode: (PlayerAspectMode) -> Unit,
    onShowToast: (String) -> Unit,
    onOpenPanel: (OsdPanel, PlaybackSubPanel?, Boolean, OsdPillTarget?) -> Unit,
    onCloseEpisodeDrawer: () -> Unit,
    onCloseSidePanelOneStep: () -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onSelectSeason: (String) -> Unit,
    onSwitchVersion: (MediaVersion) -> Unit,
    onOpenItemDetails: (() -> Unit)?,
    onMarkIntroStart: (LibraryItem, Long, Long) -> Unit,
    onMarkIntroEnd: (LibraryItem, Long, Long) -> Unit,
    onMarkOutroStart: (LibraryItem, Long, Long) -> Unit,
    onClearIntroMark: (LibraryItem, Long) -> Unit,
    onBack: () -> Unit,
) {
    if (osdVisible && seekPreviewMs == null && !hasModalOverlay && controller != null) {
        val activeIntroPrompt = if (promptSeg != null && settings.introSkipBehavior == "仅提示" &&
            ((promptSeg.kind == IntroKind.OP && settings.skipIntro) ||
                (promptSeg.kind == IntroKind.ED && settings.skipOutro))
        ) promptSeg else null
        if (isMobileTouch) {
            MobilePlayerOsdOverlay(
                session = session, title = displayTitle, controller = controller,
                isLandscape = profile.isLandscape, showInfoHud = showInfoHud,
                markIntroOnBar = settings.markIntroOnBar, hasEpisodes = episodes.size > 1,
                hasNextEpisode = nextEpisode != null, danmakuSourceSetting = settings.danmakuSource,
                activeIntroPrompt = activeIntroPrompt,
                onUserInteraction = onBumpOsdHide,
                onScrubStateChange = { scrubbing -> onSetTouchScrubbing(scrubbing); if (scrubbing) onBumpOsdHide() },
                onExitPlayer = onBack,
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
                onSkipIntro = { seg -> controller.player?.seekTo(seg.endMs); onBumpOsdHide() },
                onOpenPanelTab = { target, sub -> onOpenPanel(target, sub, true, null) },
                onToggleInfoHud = { onSetShowInfoHud(!showInfoHud) },
                onLockScreen = {
                    onSetScreenLocked(true); onSetOsdVisible(false); onSetLockOverlayVisible(true); onBumpLockOverlay()
                },
                onToggleOrientation = { windowChrome.requestOrientation(resolveNextPlayerLandscapeTarget(profile.isLandscape)) },
            )
        } else {
            OsdBottomBarV2(
                session = session, title = displayTitle, controller = controller, aspectMode = aspectMode,
                seekStepMs = if (settings.seekStepMs == 30_000L) 15_000L else settings.seekStepMs,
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
    }

    if (episodeDrawerVisible && episodes.isNotEmpty()) {
        PlayerEpisodeDrawerOverlay(
            session = session, isMobileTouch = isMobileTouch, settings = settings,
            episodes = episodes, seasons = seasons, selectedSeasonId = selectedSeasonId,
            episodeDrawerVisible = episodeDrawerVisible, episodeViewMode = episodeViewMode,
            returnToOsdOnOverlayClose = returnToOsdOnOverlayClose,
            onSelectSeason = onSelectSeason, onSetEpisodeViewMode = onSetEpisodeViewMode,
            onSetReturnToOsd = onSetReturnToOsd, onSetOsdRestoreFocusTarget = onSetOsdRestoreFocusTarget,
            onSetEpisodeDrawerVisible = onSetEpisodeDrawerVisible,
            onSelectEpisode = onSelectEpisode, onCloseEpisodeDrawer = onCloseEpisodeDrawer,
        )
    }

    val panelKind = panel
    if (panelKind != null && controller != null) {
        PlayerBentoOrSheetOverlay(
            panelKind = panelKind, session = session, controller = controller, player = player,
            profile = profile, isMobileTouch = isMobileTouch, settings = settings, settingsStore = settingsStore,
            aspectMode = aspectMode, showInfoHud = showInfoHud,
            panelSubRoute = panelSubRoute, panelOpenedDirectlyToSub = panelOpenedDirectlyToSub,
            returnToOsdOnOverlayClose = returnToOsdOnOverlayClose,
            onSetPanel = onSetPanel, onSetPanelSubRoute = onSetPanelSubRoute,
            onSetPanelOpenedDirectlyToSub = onSetPanelOpenedDirectlyToSub,
            onSetReturnToOsd = onSetReturnToOsd, onSetOsdRestoreFocusTarget = onSetOsdRestoreFocusTarget,
            onSetShowInfoHud = onSetShowInfoHud, onSetAspectMode = onSetAspectMode,
            onShowToast = onShowToast, onCloseSidePanelOneStep = onCloseSidePanelOneStep,
            onSwitchVersion = onSwitchVersion, onOpenItemDetails = onOpenItemDetails,
            onMarkIntroStart = onMarkIntroStart, onMarkIntroEnd = onMarkIntroEnd,
            onMarkOutroStart = onMarkOutroStart, onClearIntroMark = onClearIntroMark,
        )
    }
}

internal val PlayerDrawerScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.14f to CineArkScrimSolid.copy(alpha = 0.85f),
        0.42f to CineArkScrimSolid.copy(alpha = 0.95f),
        1f to CineArkScrimSolid.copy(alpha = 0.99f),
    ),
)
