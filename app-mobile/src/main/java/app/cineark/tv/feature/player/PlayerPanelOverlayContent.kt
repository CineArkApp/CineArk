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
    episodes: List<LibraryItem>,
    seasons: List<LibraryItem>,
    selectedSeasonId: String?,
    episodeDrawerVisible: Boolean,
    episodeViewMode: EpisodeViewMode,
    onSelectSeason: (String) -> Unit,
    onSetEpisodeViewMode: (EpisodeViewMode) -> Unit,
    onSetReturnToOsd: (Boolean) -> Unit,
    onSetOsdRestoreFocusTarget: (OsdPillTarget?) -> Unit,
    onSetEpisodeDrawerVisible: (Boolean) -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onCloseEpisodeDrawer: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCloseEpisodeDrawer,
            ),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(PlayerDrawerScrimBrush)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .displayCutoutPadding()
                .navigationBarsPadding()
                .padding(top = 18.dp, bottom = 14.dp),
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
                horizontalPadding = 16.dp,
                badgeTextForCurrent = "当前播放",
                hintText = null,
                compactDrawerStyle = true,
                unpinLeftFocus = false,
                initialFocusOnCurrent = false,
                initialFocusTrigger = episodeDrawerVisible to episodeViewMode,
                onMoveUpOut = onCloseEpisodeDrawer,
            )
        }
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
    val initialProgress = remember(player) {
        if (player != null) {
            player.currentPosition.coerceAtLeast(0L) to player.duration.coerceAtLeast(0L)
        } else {
            0L to 0L
        }
    }
    val panelProgress by produceState(initialValue = initialProgress, player) {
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
    val onDoSeekChapter: (DisplayChapter) -> Unit = { ch ->
        onSetPanel(null)
        onSetPanelSubRoute(null)
        onSetPanelOpenedDirectlyToSub(false)
        onSetReturnToOsd(false)
        onSetOsdRestoreFocusTarget(null)
        onShowToast("已跳至：${ch.title} (${formatChapterTimestamp(ch.startMs)})")
    }
    PlaybackPanel(
        panelKind, session, controller, profile,
        settings, settingsStore, aspectMode, showInfoHud,
        panelSubRoute, panelOpenedDirectlyToSub, returnToOsdOnOverlayClose, onSetPanelSubRoute,
        onSetPanelOpenedDirectlyToSub, onSetShowInfoHud, onCloseSidePanelOneStep, onOpenItemDetails,
        onTabChange, onAspectModeChange, onSpeedChanged, onDoSwitchVersion,
        panelProgress, onDoMarkIntroStart, onDoMarkIntroEnd, onDoMarkOutroStart,
        onDoClearIntroMark, onDoSeekChapter, onShowToast,
    )
}
