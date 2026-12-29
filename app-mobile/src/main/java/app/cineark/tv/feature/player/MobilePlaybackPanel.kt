package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    onShowToast: (String) -> Unit = {},
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCloseSidePanelOneStep,
            ),
    ) {
        MobilePlayerSheetPanel(
            activeTab = panelKind, onTabChange = onTabChange,
            subRoute = panelSubRoute,
            onSubRouteChange = { next ->
                onSetPanelSubRoute(next)
                onSetPanelOpenedDirectlyToSub(next == PlaybackSubPanel.SPEED)
            },
            session = session, controller = controller, settings = settings, settingsStore = settingsStore,
            isLandscape = profile.isLandscape, aspectMode = aspectMode,
            onAspectModeChange = onAspectModeChange, onSpeedChanged = onSpeedChanged,
            showInfoHud = showInfoHud, onToggleInfoHud = { onSetShowInfoHud(!showInfoHud) },
            onOpenItemDetails = onOpenItemDetails, onSwitchVersion = onDoSwitchVersion,
            livePosMs = panelProgress.first, liveDurMs = panelProgress.second,
            onMarkIntroStart = onDoMarkIntroStart, onMarkIntroEnd = onDoMarkIntroEnd,
            onMarkOutroStart = onDoMarkOutroStart, onClearIntroMark = onDoClearIntroMark,
            onSeekChapter = onDoSeekChapter,
            onShowToast = onShowToast,
            onClosePanel = onCloseSidePanelOneStep,
            modifier = Modifier.align(if (profile.isLandscape) Alignment.CenterEnd else Alignment.BottomCenter),
        )
    }
}
