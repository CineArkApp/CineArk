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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CinemaPanelBottomFadeBrush
import app.cineark.tv.core.ui.theme.CinemaPanelTopFadeBrush
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.core.ui.theme.trackFocusAttachment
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
    val firstContentFocus = rememberTrackedFocusRequester()
    val versionRowFocus = rememberTrackedFocusRequester()
    val introMarksRowFocus = rememberTrackedFocusRequester()
    val danmakuPickerFocus = rememberTrackedFocusRequester()
    val listScrollState = rememberScrollState()
    val tabBodyScrollState = rememberScrollState()
    var panelHasFocus by remember { mutableStateOf(false) }
    val latestPanelHasFocus by rememberUpdatedState(panelHasFocus)
    var initialFocusSettled by remember { mutableStateOf(false) }
    var prevActiveTab by remember { mutableStateOf(activeTab) }
    var prevSubRoute by remember { mutableStateOf(subRoute) }
    val subReturnRef = remember {
        object {
            var lastCommittedSubRoute: PlaybackSubPanel? = subRoute
            var pendingTarget: TrackedFocusRequester? = null
        }
    }
    if (subRoute != subReturnRef.lastCommittedSubRoute) {
        subReturnRef.pendingTarget = if (subReturnRef.lastCommittedSubRoute != null && subRoute == null) {
            when (subReturnRef.lastCommittedSubRoute) {
                PlaybackSubPanel.VERSION -> if (session.item.mediaVersions.size > 1) versionRowFocus else firstContentFocus
                PlaybackSubPanel.INTRO_MARKS -> introMarksRowFocus
                PlaybackSubPanel.DANMAKU_PICKER -> danmakuPickerFocus
                else -> firstContentFocus
            }
        } else {
            firstContentFocus
        }
        subReturnRef.lastCommittedSubRoute = subRoute
    }

    LaunchedEffect(Unit) {
        try {
            if (profile.isTv && !latestPanelHasFocus) {
                requestFocusAfterAttach(firstContentFocus.requester)
                for (attempt in 0 until 6) {
                    if (latestPanelHasFocus) break
                    withFrameNanos { }
                    if (!latestPanelHasFocus) {
                        runCatching { firstContentFocus.requester.requestFocus() }
                    }
                }
            }
        } finally {
            initialFocusSettled = true
        }
    }
    LaunchedEffect(activeTab, subRoute) {
        val focusTarget = resolveBentoRouteFocusTarget(
            prevTab = prevActiveTab,
            prevSubRoute = prevSubRoute,
            activeTab = activeTab,
            subRoute = subRoute,
            hasMultipleVersions = session.item.mediaVersions.size > 1,
        )
        prevActiveTab = activeTab
        prevSubRoute = subRoute
        listScrollState.scrollTo(0)
        tabBodyScrollState.scrollTo(0)
        try {
            if (profile.isTv && focusTarget != BentoRouteFocusTarget.NONE) {
                val requester = when (focusTarget) {
                    BentoRouteFocusTarget.FIRST_CONTENT -> firstContentFocus.requester
                    BentoRouteFocusTarget.VERSION_ROW -> versionRowFocus.requester
                    BentoRouteFocusTarget.INTRO_MARKS_ROW -> introMarksRowFocus.requester
                    BentoRouteFocusTarget.DANMAKU_PICKER_TILE -> danmakuPickerFocus.requester
                    BentoRouteFocusTarget.NONE -> null
                }
                requester?.let { requestFocusAfterAttach(it) }
            }
        } finally {
            subReturnRef.pendingTarget = null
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
            .padding(end = BENTO_TV_PANEL_END_PADDING_DP.dp, bottom = 22.dp)
            .width(BENTO_TV_PANEL_WIDTH_DP.dp)
            .wrapContentHeight()
            .heightIn(max = 496.dp)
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
                .onFocusChanged { panelHasFocus = it.hasFocus }
                .focusProperties {
                    enter = {
                        if (profile.isTv && !panelHasFocus) {
                            val pending = subReturnRef.pendingTarget
                            val candidate = pending ?: firstContentFocus
                            when {
                                candidate.isAttached -> candidate.requester
                                pending == null && firstContentFocus.isAttached -> firstContentFocus.requester
                                !initialFocusSettled || pending != null -> FocusRequester.Cancel
                                else -> FocusRequester.Default
                            }
                        } else {
                            FocusRequester.Default
                        }
                    }
                    exit = { FocusRequester.Cancel }
                }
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
                .padding(14.dp),
        ) {
            val tabAttachmentMap = remember { OsdPanel.entries.associateWith { FocusAttachmentCounter() } }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(BentoTabBarShape)
                    .background(CineArkBg.copy(alpha = 0.42f))
                    .padding(4.dp)
                    .focusProperties {
                        enter = {
                            if (tabAttachmentMap.getValue(activeTab).isAttached) {
                                tabFocusMap.getValue(activeTab)
                            } else {
                                FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            runCatching { firstContentFocus.requester.requestFocus() }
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
                            .height(30.dp)
                            .clip(BentoTabItemShape)
                            .background(
                                when {
                                    focused -> ArkFocusBg
                                    isSelected -> CineArkGlassHighlightStrong
                                    else -> Color.Transparent
                                },
                            )
                            .border(
                                width = if (focused) 2.dp else 0.dp,
                                color = if (focused) CineArkGoldLight else Color.Transparent,
                                shape = BentoTabItemShape,
                            )
                            .trackFocusAttachment(tabAttachmentMap.getValue(tab))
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
                                    runCatching { firstContentFocus.requester.requestFocus() }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tab.tabLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontSize = 13.sp,
                            fontWeight = if (focused) FontWeight.Bold else if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = when {
                                focused -> ArkFocusText
                                isSelected -> Color.White
                                else -> ArkTextSecondary
                            },
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(tabBodyScrollState),
                ) {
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
                            introMarksRowFocus = introMarksRowFocus,
                            focusTab = focusTab,
                            onAspectModeChange = onAspectModeChange,
                            onToggleInfoHud = onToggleInfoHud,
                            onSubRouteChange = onSubRouteChange,
                            onClosePanel = onClosePanel,
                        )
                    }
                }
                if (tabBodyScrollState.canScrollBackward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(18.dp)
                            .background(CinemaPanelTopFadeBrush),
                    )
                }
                if (tabBodyScrollState.canScrollForward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(18.dp)
                            .background(CinemaPanelBottomFadeBrush),
                    )
                }
            }

            if (profile.isTv) {
                Spacer(Modifier.height(8.dp))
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
                    fontSize = 11.5.sp,
                    color = CineArkOnDark.copy(alpha = 0.56f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
