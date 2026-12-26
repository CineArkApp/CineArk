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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import app.cineark.tv.feature.details.EpisodeViewMode
import app.cineark.tv.feature.state.PlayerSession
import app.cineark.tv.feature.details.SegmentedEpisodePicker

@Composable
internal fun BoxScope.PlayerPanelHost(
    session: PlayerSession,
    controller: PlayerController?,
    player: androidx.media3.exoplayer.ExoPlayer?,
    displayTitle: String,
    profile: app.cineark.tv.core.ui.adaptive.ArkUiProfile,
    isMobileTouch: Boolean,
    windowChrome: app.cineark.tv.core.ui.platform.ArkWindowChrome,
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
        // 底部播控栏：手机/平板使用方案 B 悬浮磨砂胶囊台；TV 保持现有 6 颗图文胶囊控制栏 V2
        if (osdVisible && seekPreviewMs == null && !hasModalOverlay && controller != null) {
            if (isMobileTouch) {
                MobilePlayerOsdOverlay(
                    session = session,
                    title = displayTitle,
                    controller = controller,
                    isLandscape = profile.isLandscape,
                    showInfoHud = showInfoHud,
                    markIntroOnBar = settings.markIntroOnBar,
                    hasEpisodes = episodes.size > 1,
                    hasNextEpisode = nextEpisode != null,
                    danmakuSourceSetting = settings.danmakuSource,
                    activeIntroPrompt = if (promptSeg != null && settings.introSkipBehavior == "仅提示" &&
                        ((promptSeg.kind == IntroKind.OP && settings.skipIntro) ||
                            (promptSeg.kind == IntroKind.ED && settings.skipOutro))
                    ) promptSeg else null,
                    onUserInteraction = { onBumpOsdHide() },
                    onScrubStateChange = { scrubbing ->
                        onSetTouchScrubbing(scrubbing)
                        if (scrubbing) onBumpOsdHide()
                    },
                    onExitPlayer = onBack,
                    onTogglePlayPause = {
                        val p = controller.player ?: return@MobilePlayerOsdOverlay
                        if (p.playWhenReady) p.pause() else p.play()
                        onBumpOsdHide()
                    },
                    onQuickSeekDelta = { deltaMs ->
                        val p = controller.player ?: return@MobilePlayerOsdOverlay
                        if (p.duration > 0L) {
                            val target = (p.currentPosition.coerceAtLeast(0L) + deltaMs).coerceIn(0L, p.duration)
                            p.seekTo(target)
                        }
                        onBumpOsdHide()
                    },
                    onNextEpisode = {
                        nextEpisode?.let(onSelectEpisode)
                    },
                    onOpenEpisodes = {
                        if (episodes.isNotEmpty()) {
                            onSetOsdRestoreFocusTarget(OsdPillTarget.EPISODES)
                            onSetReturnToOsd(true)
                            onSetOsdVisible(false)
                            onSetEpisodeDrawerVisible(true)
                        }
                    },
                    onSkipIntro = { seg ->
                        controller.player?.seekTo(seg.endMs)
                        onBumpOsdHide()
                    },
                    onOpenPanelTab = { target, sub ->
                        onOpenPanel(target, sub, true, null)
                    },
                    onToggleInfoHud = { onSetShowInfoHud(!showInfoHud) },
                    onLockScreen = {
                        onSetScreenLocked(true)
                        onSetOsdVisible(false)
                        onSetLockOverlayVisible(true)
                        onBumpLockOverlay()
                    },
                    onToggleOrientation = {
                        windowChrome.requestOrientation(
                            resolveNextPlayerLandscapeTarget(profile.isLandscape),
                        )
                    },
                )
            } else {
                OsdBottomBarV2(
                    session = session,
                    title = displayTitle,
                    controller = controller,
                    aspectMode = aspectMode,
                    seekStepMs = if (settings.seekStepMs == 30_000L) 15_000L else settings.seekStepMs,
                    markIntroOnBar = settings.markIntroOnBar,
                    hasEpisodes = episodes.size > 1,
                    danmakuSourceSetting = settings.danmakuSource,
                    initialFocusTarget = osdRestoreFocusTarget,
                    activeIntroPrompt = if (promptSeg != null && settings.introSkipBehavior == "仅提示" &&
                        ((promptSeg.kind == IntroKind.OP && settings.skipIntro) ||
                            (promptSeg.kind == IntroKind.ED && settings.skipOutro))
                    ) promptSeg else null,
                    onUserInteraction = { onBumpOsdHide() },
                    onTogglePlayPause = {
                        val p = controller.player ?: return@OsdBottomBarV2
                        if (p.playWhenReady) p.pause() else p.play()
                        onBumpOsdHide()
                    },
                    onOpenEpisodes = {
                        if (episodes.isNotEmpty()) {
                            onSetOsdRestoreFocusTarget(OsdPillTarget.EPISODES)
                            onSetReturnToOsd(true)
                            onSetOsdVisible(false)
                            onSetEpisodeDrawerVisible(true)
                        } else {
                            onSetOsdVisible(false)
                            onSetOsdRestoreFocusTarget(null)
                        }
                    },
                    onSkipIntro = { seg ->
                        controller.player?.seekTo(seg.endMs)
                        onBumpOsdHide()
                    },
                    onOpenPanelTab = { target, sub, pill -> onOpenPanel(target, sub, true, pill) },
                    onDismissOsd = {
                        onSetOsdVisible(false)
                        onSetReturnToOsd(false)
                        onSetOsdRestoreFocusTarget(null)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        // 分段快翻选集抽屉 V2（触屏模式点空白视频区可关闭）
        if (episodeDrawerVisible && episodes.isNotEmpty()) {
            val drawerBody: @Composable () -> Unit = {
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
                        onViewModeChange = { onSetEpisodeViewMode(it) },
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

        // 方案 C：右下角 Bento 磨砂磁贴浮窗（字幕 | 音轨 | 弹幕 | 设置；触屏模式点空白区关闭）
        val panelKind = panel
        if (panelKind != null && controller != null) {
            val panelProgress by produceState(initialValue = 0L to 0L, player) {
                if (player == null) return@produceState
                while (true) {
                    value = player.currentPosition.coerceAtLeast(0L) to player.duration.coerceAtLeast(0L)
                    delay(500)
                }
            }
            val panelOverlay: @Composable () -> Unit = {
                if (isMobileTouch) {
                    MobilePlayerSheetPanel(
                        activeTab = panelKind,
                        onTabChange = { next ->
                            onSetPanel(next)
                            onSetPanelSubRoute(null)
                            onSetPanelOpenedDirectlyToSub(false)
                        },
                        subRoute = panelSubRoute,
                        onSubRouteChange = { next ->
                            onSetPanelSubRoute(next)
                            onSetPanelOpenedDirectlyToSub(next == PlaybackSubPanel.SPEED)
                        },
                        session = session,
                        controller = controller,
                        settings = settings,
                        settingsStore = settingsStore,
                        isLandscape = profile.isLandscape,
                        aspectMode = aspectMode,
                        onAspectModeChange = { next ->
                            onSetAspectMode(next)
                            onShowToast("画面比例：${next.label}")
                        },
                        onSpeedChanged = { sp ->
                            onShowToast("播放速度：${formatSpeedLabel(sp)}")
                        },
                        showInfoHud = showInfoHud,
                        onToggleInfoHud = { onSetShowInfoHud(!showInfoHud) },
                        onOpenItemDetails = onOpenItemDetails,
                        onSwitchVersion = { ver ->
                            onSetPanel(null)
                            onSetPanelSubRoute(null)
                            onSetPanelOpenedDirectlyToSub(false)
                            onSetReturnToOsd(false)
                            onSetOsdRestoreFocusTarget(null)
                            onSwitchVersion(ver)
                        },
                        livePosMs = panelProgress.first,
                        liveDurMs = panelProgress.second,
                        onMarkIntroStart = { pos, dur ->
                            onMarkIntroStart(session.item, pos, dur)
                            onShowToast(if (session.item.seriesId != null) {
                                "本季片头起点 ${fmtMs(pos)}"
                            } else "片头起点 ${fmtMs(pos)}")
                        },
                        onMarkIntroEnd = { pos, dur ->
                            onMarkIntroEnd(session.item, pos, dur)
                            onShowToast(if (session.item.seriesId != null) {
                                "本季片头结束 ${fmtMs(pos)}"
                            } else "片头结束 ${fmtMs(pos)}")
                        },
                        onMarkOutroStart = { pos, dur ->
                            onMarkOutroStart(session.item, pos, dur)
                            onShowToast(if (session.item.seriesId != null) {
                                "本季片尾开始 ${fmtMs(pos)}"
                            } else "片尾开始 ${fmtMs(pos)}")
                        },
                        onClearIntroMark = { dur ->
                            onClearIntroMark(session.item, dur)
                            onShowToast("已清除手动标记")
                        },
                        onClosePanel = onCloseSidePanelOneStep,
                        modifier = Modifier.align(
                            if (profile.isLandscape) Alignment.CenterEnd else Alignment.BottomCenter,
                        ),
                    )
                } else {
                    PlayerBentoOsdPanel(
                        activeTab = panelKind,
                        onTabChange = { next ->
                            onSetPanel(next)
                            onSetPanelSubRoute(null)
                            onSetPanelOpenedDirectlyToSub(false)
                        },
                        subRoute = panelSubRoute,
                        onSubRouteChange = { next ->
                            onSetPanelSubRoute(next)
                            if (next == null) onSetPanelOpenedDirectlyToSub(false)
                        },
                        openedDirectlyToSub = panelOpenedDirectlyToSub,
                        returnToOsd = returnToOsdOnOverlayClose,
                        session = session,
                        controller = controller,
                        settings = settings,
                        settingsStore = settingsStore,
                        aspectMode = aspectMode,
                        onAspectModeChange = { next ->
                            onSetAspectMode(next)
                            onShowToast("画面比例：${next.label}")
                        },
                        onSpeedChanged = { sp ->
                            onShowToast("播放速度：${formatSpeedLabel(sp)}")
                        },
                        showInfoHud = showInfoHud,
                        onToggleInfoHud = { onSetShowInfoHud(!showInfoHud) },
                        onSwitchVersion = { ver ->
                            onSetPanel(null)
                            onSetPanelSubRoute(null)
                            onSetPanelOpenedDirectlyToSub(false)
                            onSetReturnToOsd(false)
                            onSetOsdRestoreFocusTarget(null)
                            onSwitchVersion(ver)
                        },
                        livePosMs = panelProgress.first,
                        liveDurMs = panelProgress.second,
                        onMarkIntroStart = { pos, dur ->
                            onMarkIntroStart(session.item, pos, dur)
                            onShowToast(if (session.item.seriesId != null) {
                                "本季片头起点 ${fmtMs(pos)}"
                            } else "片头起点 ${fmtMs(pos)}")
                        },
                        onMarkIntroEnd = { pos, dur ->
                            onMarkIntroEnd(session.item, pos, dur)
                            onShowToast(if (session.item.seriesId != null) {
                                "本季片头结束 ${fmtMs(pos)}"
                            } else "片头结束 ${fmtMs(pos)}")
                        },
                        onMarkOutroStart = { pos, dur ->
                            onMarkOutroStart(session.item, pos, dur)
                            onShowToast(if (session.item.seriesId != null) {
                                "本季片尾开始 ${fmtMs(pos)}"
                            } else "片尾开始 ${fmtMs(pos)}")
                        },
                        onClearIntroMark = { dur ->
                            onClearIntroMark(session.item, dur)
                            onShowToast("已清除手动标记")
                        },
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

}

internal val PlayerDrawerScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.14f to CineArkScrimSolid.copy(alpha = 0.85f),
        0.42f to CineArkScrimSolid.copy(alpha = 0.95f),
        1f to CineArkScrimSolid.copy(alpha = 0.99f),
    ),
)

