package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.feature.details.EpisodeViewMode
import app.cineark.tv.feature.details.SegmentedEpisodePicker
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.delay

@Composable
internal fun BoxScope.PlayerEpisodeDrawerOverlay(
    session: PlayerSession,
    isMobileTouch: Boolean,
    settings: AppSettingsStore.Settings,
    episodes: List<LibraryItem>,
    seasons: List<LibraryItem>,
    selectedSeasonId: String?,
    episodeDrawerVisible: Boolean,
    episodeViewMode: EpisodeViewMode,
    returnToOsdOnOverlayClose: Boolean,
    onSelectSeason: (String) -> Unit,
    onSetEpisodeViewMode: (EpisodeViewMode) -> Unit,
    onSetReturnToOsd: (Boolean) -> Unit,
    onSetOsdRestoreFocusTarget: (OsdPillTarget?) -> Unit,
    onSetEpisodeDrawerVisible: (Boolean) -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onCloseEpisodeDrawer: () -> Unit,
) {
    val drawerBody: @Composable BoxScope.() -> Unit = {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(PlayerDrawerScrimBrush)
                .then(
                    if (isMobileTouch) {
                        Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            )
                            .displayCutoutPadding()
                            .navigationBarsPadding()
                    } else Modifier,
                )
                .padding(top = if (isMobileTouch) 18.dp else 52.dp, bottom = if (isMobileTouch) 14.dp else 22.dp),
        ) {
            SegmentedEpisodePicker(
                episodes = episodes,
                currentItemId = session.item.id,
                seasons = seasons,
                selectedSeasonId = selectedSeasonId,
                onSelectSeason = onSelectSeason,
                viewMode = episodeViewMode,
                onViewModeChange = onSetEpisodeViewMode,
                onSelectEpisode = { ep ->
                    onSetReturnToOsd(false)
                    onSetOsdRestoreFocusTarget(null)
                    onSetEpisodeDrawerVisible(false)
                    if (ep.id != session.item.id) onSelectEpisode(ep)
                },
                horizontalPadding = if (isMobileTouch) 16.dp else 48.dp,
                badgeTextForCurrent = "当前播放",
                hintText = when {
                    isMobileTouch -> null
                    episodes.size > 15 -> "CH± 翻段 · ↑ 切分段"
                    returnToOsdOnOverlayClose -> "↑ 返回控制栏"
                    else -> "↑ 关闭"
                },
                compactDrawerStyle = true,
                unpinLeftFocus = settings.expUnpinLeftFocus,
                initialFocusOnCurrent = !isMobileTouch,
                initialFocusTrigger = episodeDrawerVisible to episodeViewMode,
                onMoveUpOut = onCloseEpisodeDrawer,
            )
        }
    }
    if (isMobileTouch) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onCloseEpisodeDrawer,
                ),
        ) {
            drawerBody()
        }
    } else {
        drawerBody()
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun BoxScope.PlayerBentoOrSheetOverlay(
    panelKind: OsdPanel,
    session: PlayerSession,
    controller: PlayerController,
    player: androidx.media3.exoplayer.ExoPlayer?,
    profile: ArkUiProfile,
    isMobileTouch: Boolean,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    panelSubRoute: PlaybackSubPanel?,
    panelOpenedDirectlyToSub: Boolean,
    returnToOsdOnOverlayClose: Boolean,
    onSetPanel: (OsdPanel?) -> Unit,
    onSetPanelSubRoute: (PlaybackSubPanel?) -> Unit,
    onSetPanelOpenedDirectlyToSub: (Boolean) -> Unit,
    onSetReturnToOsd: (Boolean) -> Unit,
    onSetOsdRestoreFocusTarget: (OsdPillTarget?) -> Unit,
    onSetShowInfoHud: (Boolean) -> Unit,
    onSetAspectMode: (PlayerAspectMode) -> Unit,
    onShowToast: (String) -> Unit,
    onCloseSidePanelOneStep: () -> Unit,
    onSwitchVersion: (MediaVersion) -> Unit,
    onOpenItemDetails: (() -> Unit)?,
    onMarkIntroStart: (LibraryItem, Long, Long) -> Unit,
    onMarkIntroEnd: (LibraryItem, Long, Long) -> Unit,
    onMarkOutroStart: (LibraryItem, Long, Long) -> Unit,
    onClearIntroMark: (LibraryItem, Long) -> Unit,
) {
    val panelProgress by produceState(initialValue = 0L to 0L, player) {
        if (player == null) return@produceState
        while (true) {
            value = player.currentPosition.coerceAtLeast(0L) to player.duration.coerceAtLeast(0L)
            delay(500)
        }
    }
    val onTabChange: (OsdPanel) -> Unit = { next ->
        onSetPanel(next)
        onSetPanelSubRoute(null)
        onSetPanelOpenedDirectlyToSub(false)
    }
    val onAspectModeChange: (PlayerAspectMode) -> Unit = { next ->
        onSetAspectMode(next)
        onShowToast("画面比例：${next.label}")
    }
    val onSpeedChanged: (Float) -> Unit = { sp -> onShowToast("播放速度：${formatSpeedLabel(sp)}") }
    val onDoSwitchVersion: (MediaVersion) -> Unit = { ver ->
        onSetPanel(null)
        onSetPanelSubRoute(null)
        onSetPanelOpenedDirectlyToSub(false)
        onSetReturnToOsd(false)
        onSetOsdRestoreFocusTarget(null)
        onSwitchVersion(ver)
    }
    val onDoMarkIntroStart: (Long, Long) -> Unit = { pos, dur ->
        onMarkIntroStart(session.item, pos, dur)
        onShowToast(if (session.item.seriesId != null) "本季片头起点 ${fmtMs(pos)}" else "片头起点 ${fmtMs(pos)}")
    }
    val onDoMarkIntroEnd: (Long, Long) -> Unit = { pos, dur ->
        onMarkIntroEnd(session.item, pos, dur)
        onShowToast(if (session.item.seriesId != null) "本季片头结束 ${fmtMs(pos)}" else "片头结束 ${fmtMs(pos)}")
    }
    val onDoMarkOutroStart: (Long, Long) -> Unit = { pos, dur ->
        onMarkOutroStart(session.item, pos, dur)
        onShowToast(if (session.item.seriesId != null) "本季片尾开始 ${fmtMs(pos)}" else "片尾开始 ${fmtMs(pos)}")
    }
    val onDoClearIntroMark: (Long) -> Unit = { dur ->
        onClearIntroMark(session.item, dur)
        onShowToast("已清除手动标记")
    }
    val panelOverlay: @Composable BoxScope.() -> Unit = {
        if (isMobileTouch) {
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
                onClosePanel = onCloseSidePanelOneStep,
                modifier = Modifier.align(if (profile.isLandscape) Alignment.CenterEnd else Alignment.BottomCenter),
            )
        } else {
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
                onClosePanel = onCloseSidePanelOneStep,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
    if (isMobileTouch) {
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
            panelOverlay()
        }
    } else {
        panelOverlay()
    }
}
