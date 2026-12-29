package app.cineark.tv.feature.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.PlayerSession

/** 方案 C：右下角 Bento 磨砂磁贴浮窗（自适应内容高度，零空黑区）。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun PlayerBentoOsdPanel(
    activeTab: OsdPanel,
    onTabChange: (OsdPanel) -> Unit,
    subRoute: PlaybackSubPanel?,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    modifier: Modifier = Modifier,
    openedDirectlyToSub: Boolean = false,
    returnToOsd: Boolean = false,
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    aspectMode: PlayerAspectMode,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onSpeedChanged: (Float) -> Unit = {},
    showInfoHud: Boolean,
    onToggleInfoHud: () -> Unit,
    onSwitchVersion: (MediaVersion) -> Unit,
    livePosMs: Long = 0L,
    liveDurMs: Long = 0L,
    onMarkIntroStart: (Long, Long) -> Unit = { _, _ -> },
    onMarkIntroEnd: (Long, Long) -> Unit = { _, _ -> },
    onMarkOutroStart: (Long, Long) -> Unit = { _, _ -> },
    onClearIntroMark: (Long) -> Unit = {},
    onSeekChapter: (DisplayChapter) -> Unit = {},
    onClosePanel: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val tracksRev = controller.tracksRevision
    val currentSpeed = controller.playbackSpeed
    val dmState = controller.danmakuState
    val danmakuOn = controller.isDanmakuEnabled()

    val tabFocusMap = remember { OsdPanel.entries.associateWith { FocusRequester() } }
    val firstContentFocus = remember { FocusRequester() }
    val versionRowFocus = remember { FocusRequester() }
    val chaptersRowFocus = remember { FocusRequester() }
    val introMarksRowFocus = remember { FocusRequester() }
    val danmakuPickerFocus = remember { FocusRequester() }
    val listScrollState = rememberScrollState()
    var prevActiveTab by remember { mutableStateOf(activeTab) }
    var prevSubRoute by remember { mutableStateOf(subRoute) }

    LaunchedEffect(Unit) {
        if (profile.isTv) {
            requestFocusAfterAttach(firstContentFocus)
        }
    }
    LaunchedEffect(activeTab, subRoute) {
        val focusTarget = resolveBentoRouteFocusTarget(
            prevTab = prevActiveTab,
            prevSubRoute = prevSubRoute,
            activeTab = activeTab,
            subRoute = subRoute,
            hasMultipleVersions = session.item.mediaVersions.size > 1,
            hasChapters = hasNavigableChapters(session.item.chapters),
        )
        prevActiveTab = activeTab
        prevSubRoute = subRoute
        listScrollState.scrollTo(0)
        if (profile.isTv && focusTarget != BentoRouteFocusTarget.NONE) {
            val requester = when (focusTarget) {
                BentoRouteFocusTarget.FIRST_CONTENT -> firstContentFocus
                BentoRouteFocusTarget.VERSION_ROW -> versionRowFocus
                BentoRouteFocusTarget.CHAPTERS_ROW -> chaptersRowFocus
                BentoRouteFocusTarget.INTRO_MARKS_ROW -> introMarksRowFocus
                BentoRouteFocusTarget.DANMAKU_PICKER_TILE -> danmakuPickerFocus
                BentoRouteFocusTarget.NONE -> null
            }
            requester?.let { requestFocusAfterAttach(it) }
        }
    }

    val selectedSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() }
    val selectedAud = remember(tracksRev, controller) { controller.selectedAudioTrackIndex() }
    val subTracks = remember(tracksRev, controller) { controller.subtitleTracks() }
    val audioTracks = remember(tracksRev, controller) { controller.audioTracks() }

    val focusTab: () -> Unit = {
        runCatching { tabFocusMap.getValue(activeTab).requestFocus() }
    }

    val panelSizing = when {
        profile.isTv -> Modifier
            .padding(end = 26.dp, bottom = 22.dp)
            .width(412.dp)
            .wrapContentHeight()
            .heightIn(max = 560.dp)
        profile.isLandscape -> Modifier
            .displayCutoutPadding()
            .padding(end = 12.dp, top = 12.dp, bottom = 12.dp)
            .widthIn(max = 340.dp)
            .fillMaxWidth(0.52f)
            .fillMaxHeight()
        else -> Modifier
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .wrapContentHeight()
            .heightIn(max = 420.dp)
    }
    val panelListBringIntoViewSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = 12.dp,
        keepWithinBounds = true,
        boundsPaddingDp = 12.dp,
    )
    CompositionLocalProvider(LocalBringIntoViewSpec provides panelListBringIntoViewSpec) {
        Column(
            modifier = modifier
                .then(panelSizing)
                .clip(BentoPanelShape)
                .background(BentoGlassBrush)
                .border(1.dp, BentoRimBrush, BentoPanelShape)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .then(
                    if (!profile.isTv) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(BentoTabBarShape)
                    .background(CineArkBg.copy(alpha = 0.33f))
                    .border(1.dp, CineArkGlassBorder, BentoTabBarShape)
                    .padding(4.dp)
                    .focusProperties {
                        enter = { tabFocusMap.getValue(activeTab) }
                    }
                    .focusGroup()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            runCatching { firstContentFocus.requestFocus() }
                            true
                        } else false
                    },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val allTabs = OsdPanel.entries
                allTabs.forEachIndexed { idx, tab ->
                    val isSelected = tab == activeTab
                    var focused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(BentoTabItemShape)
                            .background(if (focused || isSelected) CineArkGlassHighlightStrong else Color.Transparent)
                            .border(
                                width = if (focused) 1.dp else 0.dp,
                                color = if (focused) CineArkGoldLight else Color.Transparent,
                                shape = BentoTabItemShape,
                            )
                            .focusRequester(tabFocusMap.getValue(tab))
                            .onFocusChanged {
                                focused = it.isFocused || it.hasFocus
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        stepBentoTabIndex(allTabs.size, idx, -1)?.let { nextIdx ->
                                            val targetTab = allTabs[nextIdx]
                                            onTabChange(targetTab)
                                            runCatching { tabFocusMap.getValue(targetTab).requestFocus() }
                                        }
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        stepBentoTabIndex(allTabs.size, idx, +1)?.let { nextIdx ->
                                            val targetTab = allTabs[nextIdx]
                                            onTabChange(targetTab)
                                            runCatching { tabFocusMap.getValue(targetTab).requestFocus() }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                val staysOnRoot = activeTab == tab && subRoute == null
                                onTabChange(tab)
                                if (staysOnRoot) {
                                    runCatching { firstContentFocus.requestFocus() }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tab.tabLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected || focused) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected || focused) Color.White else ArkTextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            when {
                activeTab == OsdPanel.DANMAKU && subRoute == PlaybackSubPanel.DANMAKU_PICKER -> {
                    BentoDanmakuPickerSubPanel(
                        subRoute = subRoute,
                        dmState = dmState,
                        session = session,
                        controller = controller,
                        settings = settings,
                        profile = profile,
                        firstContentFocus = firstContentFocus,
                        focusTab = focusTab,
                        openedDirectlyToSub = openedDirectlyToSub,
                        onSubRouteChange = onSubRouteChange,
                        onClosePanel = onClosePanel,
                    )
                }
                activeTab == OsdPanel.DANMAKU -> BentoDanmakuRootTab(
                    dmState = dmState,
                    danmakuOn = danmakuOn,
                    controller = controller,
                    settings = settings,
                    settingsStore = settingsStore,
                    firstContentFocus = firstContentFocus,
                    pickerFocus = danmakuPickerFocus,
                    focusTab = focusTab,
                    onOpenPicker = { onSubRouteChange(PlaybackSubPanel.DANMAKU_PICKER) },
                )
                activeTab == OsdPanel.SUBTITLE -> BentoSubtitleTab(
                    subTracks = subTracks,
                    selectedSub = selectedSub,
                    controller = controller,
                    settings = settings,
                    settingsStore = settingsStore,
                    listScrollState = listScrollState,
                    firstContentFocus = firstContentFocus,
                    focusTab = focusTab,
                    onClosePanel = onClosePanel,
                )
                activeTab == OsdPanel.AUDIO -> BentoAudioTab(
                    audioTracks = audioTracks,
                    selectedAud = selectedAud,
                    controller = controller,
                    settings = settings,
                    settingsStore = settingsStore,
                    listScrollState = listScrollState,
                    firstContentFocus = firstContentFocus,
                    focusTab = focusTab,
                    onClosePanel = onClosePanel,
                )
                activeTab == OsdPanel.PLAYBACK && subRoute != null -> BentoPlaybackSubPanel(
                    subRoute = subRoute,
                    session = session,
                    controller = controller,
                    currentSpeed = currentSpeed,
                    profile = profile,
                    openedDirectlyToSub = openedDirectlyToSub,
                    firstContentFocus = firstContentFocus,
                    listScrollState = listScrollState,
                    focusTab = focusTab,
                    livePosMs = livePosMs,
                    liveDurMs = liveDurMs,
                    onSpeedChanged = onSpeedChanged,
                    onSwitchVersion = onSwitchVersion,
                    onMarkIntroStart = onMarkIntroStart,
                    onMarkIntroEnd = onMarkIntroEnd,
                    onMarkOutroStart = onMarkOutroStart,
                    onClearIntroMark = onClearIntroMark,
                    onSeekChapter = onSeekChapter,
                    onSubRouteChange = onSubRouteChange,
                    onClosePanel = onClosePanel,
                )
                else -> BentoPlaybackRootTab(
                    session = session,
                    controller = controller,
                    settings = settings,
                    settingsStore = settingsStore,
                    currentSpeed = currentSpeed,
                    aspectMode = aspectMode,
                    showInfoHud = showInfoHud,
                    livePosMs = livePosMs,
                    liveDurMs = liveDurMs,
                    firstContentFocus = firstContentFocus,
                    versionRowFocus = versionRowFocus,
                    chaptersRowFocus = chaptersRowFocus,
                    introMarksRowFocus = introMarksRowFocus,
                    focusTab = focusTab,
                    onAspectModeChange = onAspectModeChange,
                    onToggleInfoHud = onToggleInfoHud,
                    onSubRouteChange = onSubRouteChange,
                    onClosePanel = onClosePanel,
                )
            }

            if (profile.isTv) {
                Spacer(Modifier.height(10.dp))
                val backHint = if (returnToOsd) "返回控制栏" else "返回收起"
                val hintText = when {
                    subRoute == PlaybackSubPanel.DANMAKU_PICKER -> "确定输入/选集 · 返回上一步"
                    activeTab == OsdPanel.DANMAKU || activeTab == OsdPanel.SUBTITLE || activeTab == OsdPanel.AUDIO ->
                        "↑ 切分类 · ←→ 调档 · 确定 · $backHint"
                    else -> "↑ 切分类 · 确定切换 · $backHint"
                }
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    color = CineArkOnDark.copy(alpha = 0.47f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
