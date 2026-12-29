package app.cineark.tv.feature.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.PlayerSession

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun BoxScope.PlaybackPanel(
    panelKind: OsdPanel,
    session: PlayerSession,
    controller: PlayerController,
    profile: ArkUiProfile,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    panelSubRoute: PlaybackSubPanel?,
    panelOpenedDirectlyToSub: Boolean,
    returnToOsdOnOverlayClose: Boolean,
    onSetPanelSubRoute: (PlaybackSubPanel?) -> Unit,
    onSetPanelOpenedDirectlyToSub: (Boolean) -> Unit,
    onSetShowInfoHud: (Boolean) -> Unit,
    onCloseSidePanelOneStep: () -> Unit,
    onOpenItemDetails: (() -> Unit)?,
    onTabChange: (OsdPanel) -> Unit,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    onDoSwitchVersion: (MediaVersion) -> Unit,
    panelProgress: Pair<Long, Long>,
    onDoMarkIntroStart: (Long, Long) -> Unit,
    onDoMarkIntroEnd: (Long, Long) -> Unit,
    onDoMarkOutroStart: (Long, Long) -> Unit,
    onDoClearIntroMark: (Long) -> Unit,
    onDoSeekChapter: (DisplayChapter) -> Unit = {},
) {
    PlayerBentoOsdPanel(
        activeTab = panelKind, onTabChange = onTabChange,
        subRoute = panelSubRoute,
        onSubRouteChange = { next ->
            onSetPanelSubRoute(next)
            if (next == null) onSetPanelOpenedDirectlyToSub(false)
        },
        openedDirectlyToSub = panelOpenedDirectlyToSub, returnToOsd = returnToOsdOnOverlayClose,
        session = session, controller = controller, settings = settings, settingsStore = settingsStore,
        aspectMode = aspectMode, onAspectModeChange = onAspectModeChange, onSpeedChanged = onSpeedChanged,
        showInfoHud = showInfoHud, onToggleInfoHud = { onSetShowInfoHud(!showInfoHud) },
        onSwitchVersion = onDoSwitchVersion,
        livePosMs = panelProgress.first, liveDurMs = panelProgress.second,
        onMarkIntroStart = onDoMarkIntroStart, onMarkIntroEnd = onDoMarkIntroEnd,
        onMarkOutroStart = onDoMarkOutroStart, onClearIntroMark = onDoClearIntroMark,
        onSeekChapter = onDoSeekChapter,
        onClosePanel = onCloseSidePanelOneStep,
        modifier = Modifier.align(Alignment.BottomEnd),
    )
}
