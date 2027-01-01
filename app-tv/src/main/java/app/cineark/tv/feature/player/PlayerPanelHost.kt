package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.feature.details.EpisodeViewMode
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.settings.TvSettings
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun BoxScope.PlayerPanelHost(
    session: PlayerSession,
    controller: PlayerController?,
    player: androidx.media3.exoplayer.ExoPlayer?,
    displayTitle: String,
    profile: ArkUiProfile,
    settings: AppSettingsStore.Settings,
    tvSettings: TvSettings,
    settingsStore: AppSettingsStore?,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    osdVisible: Boolean,
    seekPreviewMs: Long?,
    hasModalOverlay: Boolean,
    episodes: List<LibraryItem>,
    seasons: List<LibraryItem>,
    selectedSeasonId: String?,
    promptSeg: IntroSegment?,
    episodeDrawerVisible: Boolean,
    chapterDrawerVisible: Boolean = false,
    seekThumbnailSession: SeekThumbnailSession? = null,
    episodeViewMode: EpisodeViewMode,
    panel: OsdPanel?,
    panelSubRoute: PlaybackSubPanel?,
    panelOpenedDirectlyToSub: Boolean,
    returnToOsdOnOverlayClose: Boolean,
    osdRestoreFocusTarget: OsdPillTarget?,
    onBumpOsdHide: () -> Unit,
    onSetOsdVisible: (Boolean) -> Unit,
    onSetEpisodeDrawerVisible: (Boolean) -> Unit,
    onSetChapterDrawerVisible: (Boolean) -> Unit = {},
    onSetEpisodeViewMode: (EpisodeViewMode) -> Unit,
    onSetPanel: (OsdPanel?) -> Unit,
    onSetPanelSubRoute: (PlaybackSubPanel?) -> Unit,
    onSetPanelOpenedDirectlyToSub: (Boolean) -> Unit,
    onSetReturnToOsd: (Boolean) -> Unit,
    onSetOsdRestoreFocusTarget: (OsdPillTarget?) -> Unit,
    onSetShowInfoHud: (Boolean) -> Unit,
    onSetAspectMode: (PlayerAspectMode) -> Unit,
    onShowToast: (String) -> Unit,
    onOpenPanel: (OsdPanel, PlaybackSubPanel?, Boolean, OsdPillTarget?) -> Unit,
    onCloseEpisodeDrawer: () -> Unit,
    onCloseChapterDrawer: () -> Unit = {},
    onCloseSidePanelOneStep: () -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onSelectSeason: (String) -> Unit,
    onSwitchVersion: (MediaVersion) -> Unit,
    onOpenItemDetails: (() -> Unit)?,
    onMarkIntroStart: (LibraryItem, Long, Long) -> Unit,
    onMarkIntroEnd: (LibraryItem, Long, Long) -> Unit,
    onMarkOutroStart: (LibraryItem, Long, Long) -> Unit,
    onClearIntroMark: (LibraryItem, Long) -> Unit,
) {
    if (osdVisible && seekPreviewMs == null && !hasModalOverlay && controller != null) {
        val activeIntroPrompt = if (promptSeg != null && settings.introSkipBehavior == "仅提示" &&
            ((promptSeg.kind == IntroKind.OP && settings.skipIntro) ||
                (promptSeg.kind == IntroKind.ED && settings.skipOutro))
        ) promptSeg else null
        PlaybackControls(
            session = session,
            controller = controller,
            displayTitle = displayTitle,
            settings = settings,
            tvSettings = tvSettings,
            aspectMode = aspectMode,
            episodes = episodes,
            osdRestoreFocusTarget = osdRestoreFocusTarget,
            onBumpOsdHide = onBumpOsdHide,
            onSetOsdVisible = onSetOsdVisible,
            onSetEpisodeDrawerVisible = onSetEpisodeDrawerVisible,
            onSetChapterDrawerVisible = onSetChapterDrawerVisible,
            onSetReturnToOsd = onSetReturnToOsd,
            onSetOsdRestoreFocusTarget = onSetOsdRestoreFocusTarget,
            onOpenPanel = onOpenPanel,
            activeIntroPrompt = activeIntroPrompt,
            seekThumbnailSession = seekThumbnailSession,
        )
    }

    LaunchedEffect(episodeDrawerVisible, episodes.isEmpty(), seasons.isEmpty()) {
        if (episodeDrawerVisible && episodes.isEmpty() && seasons.isEmpty()) {
            onCloseEpisodeDrawer()
        }
    }
    if (episodeDrawerVisible && (episodes.isNotEmpty() || seasons.isNotEmpty())) {
        PlayerEpisodeDrawerOverlay(
            session = session,
            tvSettings = tvSettings,
            episodes = episodes, seasons = seasons, selectedSeasonId = selectedSeasonId,
            episodeDrawerVisible = episodeDrawerVisible, episodeViewMode = episodeViewMode,
            returnToOsdOnOverlayClose = returnToOsdOnOverlayClose,
            onSelectSeason = onSelectSeason, onSetEpisodeViewMode = onSetEpisodeViewMode,
            onSetReturnToOsd = onSetReturnToOsd, onSetOsdRestoreFocusTarget = onSetOsdRestoreFocusTarget,
            onSetEpisodeDrawerVisible = onSetEpisodeDrawerVisible,
            onSelectEpisode = onSelectEpisode, onCloseEpisodeDrawer = onCloseEpisodeDrawer,
        )
    }

    val hasChapters = hasNavigableChapters(session.item.chapters)
    LaunchedEffect(chapterDrawerVisible, controller == null, hasChapters) {
        if (chapterDrawerVisible && (controller == null || !hasChapters)) {
            onCloseChapterDrawer()
        }
    }
    if (chapterDrawerVisible && controller != null && hasChapters) {
        PlayerChapterDrawerOverlay(
            session = session,
            controller = controller,
            returnToOsdOnOverlayClose = returnToOsdOnOverlayClose,
            sharedThumbnailSession = seekThumbnailSession,
            onSeekChapter = { ch ->
                onSetReturnToOsd(false)
                onSetOsdRestoreFocusTarget(null)
                onSetChapterDrawerVisible(false)
                onShowToast("已跳至：${ch.title} (${formatChapterTimestamp(ch.startMs)})")
            },
            onCloseChapterDrawer = onCloseChapterDrawer,
        )
    }

    val panelKind = panel
    if (panelKind != null && controller != null) {
        PlayerBentoOrSheetOverlay(
            panelKind = panelKind, session = session, controller = controller, player = player,
            profile = profile, settings = settings, settingsStore = settingsStore,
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
