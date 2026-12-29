package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.PlayerSession

internal enum class MobileSheetTab(val label: String) {
    SUBTITLE("字幕"),
    AUDIO("音轨"),
    DANMAKU("弹幕"),
    SPEED("倍速"),
    MORE("更多"),
}

internal fun resolveMobileSheetTab(
    activeTab: OsdPanel,
    subRoute: PlaybackSubPanel?,
): MobileSheetTab = when {
    activeTab == OsdPanel.SUBTITLE -> MobileSheetTab.SUBTITLE
    activeTab == OsdPanel.AUDIO -> MobileSheetTab.AUDIO
    activeTab == OsdPanel.DANMAKU -> MobileSheetTab.DANMAKU
    activeTab == OsdPanel.PLAYBACK && subRoute == PlaybackSubPanel.SPEED -> MobileSheetTab.SPEED
    else -> MobileSheetTab.MORE
}

/** 方案 B 悬浮磨砂设置抽屉（与底部胶囊台同源材质）。 */
@Composable
internal fun MobilePlayerSheetPanel(
    activeTab: OsdPanel,
    onTabChange: (OsdPanel) -> Unit,
    subRoute: PlaybackSubPanel?,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    isLandscape: Boolean,
    aspectMode: PlayerAspectMode,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    showInfoHud: Boolean,
    onToggleInfoHud: () -> Unit,
    onOpenItemDetails: (() -> Unit)?,
    onSwitchVersion: (MediaVersion) -> Unit,
    livePosMs: Long,
    liveDurMs: Long,
    onMarkIntroStart: (Long, Long) -> Unit,
    onMarkIntroEnd: (Long, Long) -> Unit,
    onMarkOutroStart: (Long, Long) -> Unit,
    onClearIntroMark: (Long) -> Unit,
    onSeekChapter: (DisplayChapter) -> Unit = {},
    onShowToast: (String) -> Unit = {},
    onClosePanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedTab = resolveMobileSheetTab(activeTab, subRoute)
    val tracksRev = controller.tracksRevision
    val currentSpeed = controller.playbackSpeed
    val dmState = controller.danmakuState
    val danmakuOn = controller.isDanmakuEnabled()
    val scrollState = rememberScrollState()

    LaunchedEffect(selectedTab, subRoute) {
        if (subRoute != PlaybackSubPanel.CHAPTERS) {
            scrollState.scrollTo(0)
        }
    }

    val selectedSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() }
    val selectedAud = remember(tracksRev, controller) { controller.selectedAudioTrackIndex() }
    val subTracks = remember(tracksRev, controller) { controller.subtitleTracks() }
    val audioTracks = remember(tracksRev, controller) { controller.audioTracks() }

    val panelShape = if (isLandscape) MobileSheetSideShape else MobileSheetBottomShape
    val sizingModifier = if (isLandscape) {
        Modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
            .navigationBarsPadding()
            .imePadding()
            .padding(end = 14.dp, top = 14.dp, bottom = 14.dp)
            .width(356.dp)
            .fillMaxHeight()
    } else {
        Modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .fillMaxWidth()
            .wrapContentHeight()
            .heightIn(max = 520.dp)
    }

    Column(
        modifier = modifier
            .then(sizingModifier)
            .clip(panelShape)
            .background(MobileSheetGlassBrush)
            .border(1.dp, MobileCapsuleBorderBrush, panelShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (!isLandscape) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 10.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(MobileTrackShape)
                    .background(Color.White.copy(alpha = 0.28f)),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MobileSheetTabBarShape)
                .background(Color.Black.copy(alpha = 0.28f))
                .border(1.dp, CineArkGlassBorder.copy(alpha = 0.55f), MobileSheetTabBarShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MobileSheetTab.entries.forEach { tab ->
                val isSel = tab == selectedTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(MobileSheetTabShape)
                        .background(if (isSel) CineArkPrimary.copy(alpha = 0.22f) else Color.Transparent)
                        .border(1.dp, if (isSel) CineArkPrimary.copy(alpha = 0.55f) else Color.Transparent, MobileSheetTabShape)
                        .arkInteractive(onClick = {
                            when (tab) {
                                MobileSheetTab.SUBTITLE -> { onTabChange(OsdPanel.SUBTITLE); onSubRouteChange(null) }
                                MobileSheetTab.AUDIO -> { onTabChange(OsdPanel.AUDIO); onSubRouteChange(null) }
                                MobileSheetTab.DANMAKU -> { onTabChange(OsdPanel.DANMAKU); onSubRouteChange(null) }
                                MobileSheetTab.SPEED -> { onTabChange(OsdPanel.PLAYBACK); onSubRouteChange(PlaybackSubPanel.SPEED) }
                                MobileSheetTab.MORE -> { onTabChange(OsdPanel.PLAYBACK); onSubRouteChange(null) }
                            }
                        }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                        fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSel) CineArkGoldLight else ArkTextSecondary,
                        softWrap = false,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = isLandscape)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                selectedTab == MobileSheetTab.SUBTITLE -> MobileSheetSubtitleTab(subTracks, selectedSub, controller, settings, settingsStore)
                selectedTab == MobileSheetTab.AUDIO -> MobileSheetAudioTab(audioTracks, selectedAud, controller, settings, settingsStore, onClosePanel)
                selectedTab == MobileSheetTab.SPEED -> MobileSheetSpeedTab(currentSpeed, controller, onSpeedChanged, onClosePanel)
                selectedTab == MobileSheetTab.MORE && subRoute == PlaybackSubPanel.VERSION -> MobileSheetVersionSubTab(session, onSwitchVersion) { onSubRouteChange(null) }
                selectedTab == MobileSheetTab.MORE && subRoute == PlaybackSubPanel.CHAPTERS -> MobileSheetChaptersSubTab(
                    session = session,
                    controller = controller,
                    livePosMs = livePosMs,
                    liveDurMs = liveDurMs,
                    scrollState = scrollState,
                    onSeekChapter = onSeekChapter,
                    onBack = onClosePanel,
                )
                selectedTab == MobileSheetTab.MORE && subRoute == PlaybackSubPanel.INTRO_MARKS -> MobileSheetIntroMarksSubTab(
                    session, controller, livePosMs, liveDurMs,
                    onMarkIntroStart, onMarkIntroEnd, onMarkOutroStart, onClearIntroMark,
                ) { onSubRouteChange(null) }
                selectedTab == MobileSheetTab.DANMAKU && subRoute == PlaybackSubPanel.DANMAKU_PICKER ->
                    MobileSheetDanmakuPickerSubTab(session, subRoute, dmState, controller, settings, onSubRouteChange)
                selectedTab == MobileSheetTab.DANMAKU ->
                    MobileSheetDanmakuRootTab(dmState, danmakuOn, controller, settings, settingsStore, onTabChange, onSubRouteChange)
                else -> MobileSheetMoreRootTab(
                    session, controller, settings, settingsStore, dmState, aspectMode, showInfoHud,
                    livePosMs, liveDurMs,
                    onAspectModeChange, onToggleInfoHud, onOpenItemDetails, onTabChange, onSubRouteChange, onClosePanel,
                    onShowToast,
                )
            }
        }
    }
}
