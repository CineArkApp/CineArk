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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.Icon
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
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.player.audio.AudioOutputMode
import app.cineark.tv.feature.player.dv.DolbyVisionCompatMode
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.isDolbyVisionRange
import app.cineark.tv.feature.server.normalizeDvProfile
import kotlinx.coroutines.delay
import app.cineark.tv.feature.state.PlayerSession

/** 方案 C：右下角 Bento 磨砂磁贴浮窗（自适应内容高度，零空黑区）。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun PlayerBentoOsdPanel(
    activeTab: OsdPanel,
    onTabChange: (OsdPanel) -> Unit,
    subRoute: PlaybackSubPanel?,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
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
    onClosePanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val tracksRev = controller.tracksRevision
    val currentSpeed = controller.playbackSpeed
    val dmState = controller.danmakuState
    val danmakuOn = controller.isDanmakuEnabled()

    val tabFocusMap = remember { OsdPanel.entries.associateWith { FocusRequester() } }
    val firstContentFocus = remember { FocusRequester() }
    val versionRowFocus = remember { FocusRequester() }
    val listScrollState = rememberScrollState()
    var tabBarFocused by remember { mutableStateOf(false) }
    var prevSubRoute by remember { mutableStateOf(subRoute) }

    LaunchedEffect(Unit) {
        if (profile.isTv) {
            delay(32)
            runCatching { firstContentFocus.requestFocus() }
        }
    }
    LaunchedEffect(subRoute) {
        if (subRoute != prevSubRoute) {
            val exitedSub = prevSubRoute
            prevSubRoute = subRoute
            if (profile.isTv && !tabBarFocused) {
                delay(32)
                val target = if (subRoute == null && exitedSub == PlaybackSubPanel.VERSION && session.item.mediaVersions.size > 1) {
                    versionRowFocus
                } else firstContentFocus
                runCatching { target.requestFocus() }
            }
        }
    }
    LaunchedEffect(activeTab, subRoute) {
        listScrollState.scrollTo(0)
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
        // 顶部 4 标签磨砂胶囊栏：字幕 | 音轨 | 弹幕 | 设置
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(BentoTabBarShape)
                .background(CineArkBg.copy(alpha = 0.33f))
                .border(1.dp, CineArkGlassBorder, BentoTabBarShape)
                .padding(4.dp)
                .onFocusChanged { tabBarFocused = it.hasFocus }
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
                        .background(
                            when {
                                focused -> CineArkGlassHighlightStrong
                                isSelected -> CineArkGlassHighlightStrong
                                else -> Color.Transparent
                            },
                        )
                        .border(
                            width = if (focused) 1.dp else 0.dp,
                            color = if (focused) CineArkGoldLight else Color.Transparent,
                            shape = BentoTabItemShape,
                        )
                        .focusRequester(tabFocusMap.getValue(tab))
                        .onFocusChanged {
                            val f = it.isFocused || it.hasFocus
                            focused = f
                            if (f && activeTab != tab) onTabChange(tab)
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                event.key == Key.DirectionLeft && idx == 0 -> true
                                event.key == Key.DirectionRight && idx == allTabs.lastIndex -> true
                                else -> false
                            }
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            onTabChange(tab)
                            runCatching { firstContentFocus.requestFocus() }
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

            activeTab == OsdPanel.DANMAKU -> {
                val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Row 1：2 列大磁贴（弹幕总开关 + 手动搜片/选集）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BentoTileContainer(
                            active = danmakuOn,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onClick = {
                                controller.setDanmakuEnabled(!danmakuOn)
                                settingsStore?.setDanmakuEnabled(!danmakuOn)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(82.dp),
                        ) { focused ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = if (danmakuOn || focused) Color.White else CineArkOnDark.copy(alpha = 0.76f),
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = "弹幕",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = if (danmakuOn) "已开启" else "已关闭",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        BentoTileContainer(
                            active = false,
                            onMoveUp = focusTab,
                            onClick = { onSubRouteChange(PlaybackSubPanel.DANMAKU_PICKER) },
                            modifier = Modifier
                                .weight(1f)
                                .height(82.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = CineArkGoldLight,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = if (dmState.loading) "搜索中…" else "搜片 / 选集",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = dmSub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Row 2：通栏时间轴偏移校准条（← 提前 0.5s / → 延后 0.5s / 确定归零）
                    BentoOffsetStepperTile(
                        offsetMs = controller.danmakuOffsetMs,
                        onAdjust = { delta -> controller.adjustDanmakuOffsetMs(delta) },
                        onReset = { controller.setDanmakuOffsetMs(0L) },
                    )

                    // Row 3：通栏粗滑条调节不透明度（支持 ← / → 实时调档）
                    BentoOpacitySliderTile(
                        opacity = settings.danmakuOpacity,
                        onAdjust = { next ->
                            settingsStore?.setDanmakuOpacity(next)
                            controller.applyDanmakuStyle(next, settings.danmakuFontSize, settings.danmakuSpeed, settings.danmakuArea)
                        },
                    )

                    // Row 3：3 列紧凑 Bento 磁贴（字号 / 速度 / 区域）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val sizeIdx = resolveBentoStepIndex(BENTO_DM_FONT_STEPS, settings.danmakuFontSize, 1)
                        BentoCompactValueTile(
                            title = "字号",
                            value = settings.danmakuFontSize,
                            stepTotal = BENTO_DM_FONT_STEPS.size,
                            stepIndex = sizeIdx,
                            onStep = { dir ->
                                val next = BENTO_DM_FONT_STEPS[(sizeIdx + dir + BENTO_DM_FONT_STEPS.size) % BENTO_DM_FONT_STEPS.size]
                                settingsStore?.setDanmakuFontSize(next)
                                controller.applyDanmakuStyle(settings.danmakuOpacity, next, settings.danmakuSpeed, settings.danmakuArea)
                            },
                            modifier = Modifier.weight(1f),
                        )

                        val speedIdx = resolveBentoStepIndex(BENTO_DM_SPEED_STEPS, settings.danmakuSpeed, 1)
                        BentoCompactValueTile(
                            title = "速度",
                            value = settings.danmakuSpeed,
                            stepTotal = BENTO_DM_SPEED_STEPS.size,
                            stepIndex = speedIdx,
                            onStep = { dir ->
                                val next = BENTO_DM_SPEED_STEPS[(speedIdx + dir + BENTO_DM_SPEED_STEPS.size) % BENTO_DM_SPEED_STEPS.size]
                                settingsStore?.setDanmakuSpeed(next)
                                controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, next, settings.danmakuArea)
                            },
                            modifier = Modifier.weight(1f),
                        )

                        val areaIdx = resolveBentoStepIndex(BENTO_DM_AREA_STEPS, settings.danmakuArea, 3)
                        BentoCompactValueTile(
                            title = "区域",
                            value = danmakuAreaShortLabel(settings.danmakuArea),
                            stepTotal = BENTO_DM_AREA_STEPS.size,
                            stepIndex = areaIdx,
                            leadingIcon = {
                                BentoMiniTvAreaIcon(
                                    fillFraction = danmakuAreaFillFraction(settings.danmakuArea),
                                    tint = Color.White,
                                )
                            },
                            onStep = { dir ->
                                val next = BENTO_DM_AREA_STEPS[(areaIdx + dir + BENTO_DM_AREA_STEPS.size) % BENTO_DM_AREA_STEPS.size]
                                settingsStore?.setDanmakuArea(next)
                                controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, settings.danmakuSpeed, next)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            activeTab == OsdPanel.SUBTITLE -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(listScrollState)
                            .padding(vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BentoListCard(
                            title = "关闭字幕",
                            selected = selectedSub == null,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onMoveLeft = onClosePanel,
                            onClick = {
                                controller.disableSubtitles()
                                settingsStore?.setSubtitleEnabled(false)
                            },
                        )
                        subTracks.forEach { (idx, label) ->
                            val (cleanTitle, badges) = parseSubtitleTrackDisplay(label)
                            BentoListCard(
                                title = cleanTitle,
                                badges = badges,
                                selected = selectedSub == idx,
                                onMoveLeft = onClosePanel,
                                onClick = {
                                    controller.selectSubtitleTrack(idx)
                                    settingsStore?.setSubtitleEnabled(true)
                                },
                            )
                        }
                    }

                    // 底部通栏字幕字号分段磁贴（4K 电视校准）
                    val subIdx = resolveBentoStepIndex(BENTO_SUB_SIZE_STEPS, settings.subtitleSize, 1)
                    BentoTileContainer(
                        active = false,
                        onKeyEvent = { event ->
                            when (event.key) {
                                Key.DirectionLeft -> {
                                    val next = BENTO_SUB_SIZE_STEPS[(subIdx - 1).coerceAtLeast(0)]
                                    settingsStore?.setSubtitleSize(next)
                                    controller.setAssFontScaleForLabel(next)
                                    true
                                }
                                Key.DirectionRight -> {
                                    val next = BENTO_SUB_SIZE_STEPS[(subIdx + 1).coerceAtMost(BENTO_SUB_SIZE_STEPS.lastIndex)]
                                    settingsStore?.setSubtitleSize(next)
                                    controller.setAssFontScaleForLabel(next)
                                    true
                                }
                                else -> false
                            }
                        },
                        onClick = {
                            val next = BENTO_SUB_SIZE_STEPS[(subIdx + 1) % BENTO_SUB_SIZE_STEPS.size]
                            settingsStore?.setSubtitleSize(next)
                            controller.setAssFontScaleForLabel(next)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "字号",
                                style = MaterialTheme.typography.labelLarge,
                                color = CineArkGoldLight,
                                modifier = Modifier.width(34.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CineArkBg.copy(alpha = 0.25f))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                BENTO_SUB_SIZE_STEPS.forEach { step ->
                                    val active = settings.subtitleSize == step
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (active) ArkFocusBg else Color.Transparent)
                                            .clickable {
                                                settingsStore?.setSubtitleSize(step)
                                                controller.setAssFontScaleForLabel(step)
                                            }
                                            .padding(vertical = 5.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = step,
                                            fontSize = 12.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) ArkFocusText else CineArkOnDark.copy(alpha = 0.72f),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            activeTab == OsdPanel.AUDIO -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(listScrollState)
                            .padding(vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (audioTracks.isEmpty()) {
                            BentoListCard(
                                title = "无可用音轨",
                                selected = false,
                                focusRequester = firstContentFocus,
                                onMoveUp = focusTab,
                                onMoveLeft = onClosePanel,
                                onClick = onClosePanel,
                            )
                        } else {
                            audioTracks.forEachIndexed { pos, (idx, label) ->
                                val isSel = selectedAud == idx
                                BentoListCard(
                                    title = label,
                                    subtitle = if (isSel) "当前音轨" else null,
                                    badgeRight = if (isSel) "当前" else null,
                                    selected = isSel,
                                    useSapphireActive = isSel,
                                    focusRequester = if (pos == 0) firstContentFocus else null,
                                    onMoveUp = if (pos == 0) focusTab else null,
                                    onMoveLeft = onClosePanel,
                                    onClick = { controller.selectAudioTrack(idx) },
                                )
                            }
                        }
                    }

                    val audioModes = AudioOutputMode.entries
                    val modeIdx = audioModes.indexOf(settings.audioOutputModeEnum).coerceAtLeast(0)
                    BentoTileContainer(
                        active = false,
                        onKeyEvent = { event ->
                            when (event.key) {
                                Key.DirectionLeft -> {
                                    val next = audioModes[(modeIdx - 1).coerceAtLeast(0)]
                                    settingsStore?.setAudioOutputMode(next)
                                    controller.setAudioOutputMode(next)
                                    true
                                }
                                Key.DirectionRight -> {
                                    val next = audioModes[(modeIdx + 1).coerceAtMost(audioModes.lastIndex)]
                                    settingsStore?.setAudioOutputMode(next)
                                    controller.setAudioOutputMode(next)
                                    true
                                }
                                else -> false
                            }
                        },
                        onClick = {
                            val next = audioModes[(modeIdx + 1) % audioModes.size]
                            settingsStore?.setAudioOutputMode(next)
                            controller.setAudioOutputMode(next)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "输出",
                                style = MaterialTheme.typography.labelLarge,
                                color = CineArkGoldLight,
                                modifier = Modifier.width(34.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CineArkBg.copy(alpha = 0.25f))
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                audioModes.forEach { mode ->
                                    val active = settings.audioOutputModeEnum == mode
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (active) ArkFocusBg else Color.Transparent)
                                            .clickable {
                                                settingsStore?.setAudioOutputMode(mode)
                                                controller.setAudioOutputMode(mode)
                                            }
                                            .padding(vertical = 5.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = mode.shortLabel,
                                            fontSize = 11.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                            color = if (active) ArkFocusText else CineArkOnDark.copy(alpha = 0.72f),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            activeTab == OsdPanel.PLAYBACK && subRoute != null -> {
                BentoPlaybackSubPanel(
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
                    onSubRouteChange = onSubRouteChange,
                    onClosePanel = onClosePanel,
                )
            }

            else -> {
                // OsdPanel.PLAYBACK 根视图：2 列 Bento 磁贴 + 通栏片头片尾标记
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BentoTileContainer(
                            active = false,
                            focusRequester = firstContentFocus,
                            onMoveUp = focusTab,
                            onClick = { onSubRouteChange(PlaybackSubPanel.SPEED) },
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(Icons.Rounded.Speed, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                                Column {
                                    Text("倍速", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                    Text(
                                        text = formatSpeedLabel(currentSpeed),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                    )
                                }
                            }
                        }

                        BentoTileContainer(
                            active = false,
                            onMoveUp = focusTab,
                            onClick = { onAspectModeChange(aspectMode.next()) },
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(Icons.Rounded.AspectRatio, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                                Column {
                                    Text("画幅", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                    Text(aspectMode.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (session.item.mediaVersions.size > 1) {
                            BentoTileContainer(
                                active = false,
                                focusRequester = versionRowFocus,
                                onMoveLeft = onClosePanel,
                                onClick = { onSubRouteChange(PlaybackSubPanel.VERSION) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(74.dp),
                            ) { _ ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 13.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Icon(Icons.Rounded.VideoSettings, null, tint = CineArkGoldLight, modifier = Modifier.size(18.dp))
                                    Column {
                                        Text("视频版本", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                        Text("共 ${session.item.mediaVersions.size} 版", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = CineArkInfoSoft)
                                    }
                                }
                            }
                        }

                        BentoTileContainer(
                            active = showInfoHud,
                            onMoveLeft = if (session.item.mediaVersions.size <= 1) onClosePanel else null,
                            onClick = onToggleInfoHud,
                            modifier = Modifier
                                .weight(1f)
                                .height(74.dp),
                        ) { _ ->
                            Column(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 13.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Icon(Icons.Rounded.Info, null, tint = if (showInfoHud) Color.White else CineArkGoldLight, modifier = Modifier.size(18.dp))
                                Column {
                                    Text("信息 HUD", style = MaterialTheme.typography.labelSmall, color = ArkTextSecondary)
                                    Text(if (showInfoHud) "已开启" else "已关闭", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                            }
                        }
                    }

                    val hasVersions = session.item.mediaVersions.isNotEmpty()
                    val activeVer = remember(session.item.mediaVersions, session.activeVersionId) {
                        session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
                            ?: session.item.mediaVersions.firstOrNull()
                    }
                    val verDvProfile = normalizeDvProfile(if (hasVersions) activeVer?.dvProfile else session.item.dvProfile)
                    val verRange = if (hasVersions) activeVer?.videoRange else session.item.videoRange
                    val isCurrentVideoDv = verDvProfile != null ||
                        isDolbyVisionRange(verRange) ||
                        normalizeDvProfile(controller.mediaStats.dvProfile) != null ||
                        isDolbyVisionCodecLabel(controller.mediaStats.videoCodec)
                    if (isCurrentVideoDv) {
                        val dvModes = DolbyVisionCompatMode.entries
                        val dvIdx = dvModes.indexOf(settings.dvCompatModeEnum).coerceAtLeast(0)
                        BentoTileContainer(
                            active = false,
                            onMoveLeft = onClosePanel,
                            onKeyEvent = { event ->
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        val next = dvModes[(dvIdx - 1).coerceAtLeast(0)]
                                        settingsStore?.setDvCompatMode(next)
                                        controller.setDvCompatMode(next)
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        val next = dvModes[(dvIdx + 1).coerceAtMost(dvModes.lastIndex)]
                                        settingsStore?.setDvCompatMode(next)
                                        controller.setDvCompatMode(next)
                                        true
                                    }
                                    else -> false
                                }
                            },
                            onClick = {
                                val next = dvModes[(dvIdx + 1) % dvModes.size]
                                settingsStore?.setDvCompatMode(next)
                                controller.setDvCompatMode(next)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { _ ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "杜比 P7",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = CineArkGoldLight,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(CineArkBg.copy(alpha = 0.25f))
                                        .padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    dvModes.forEach { mode ->
                                        val active = settings.dvCompatModeEnum == mode
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (active) ArkFocusBg else Color.Transparent)
                                                .clickable {
                                                    settingsStore?.setDvCompatMode(mode)
                                                    controller.setDvCompatMode(mode)
                                                }
                                                .padding(vertical = 5.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = mode.shortLabel,
                                                fontSize = 11.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                color = if (active) ArkFocusText else CineArkOnDark.copy(alpha = 0.72f),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    BentoTileContainer(
                        active = false,
                        onMoveLeft = onClosePanel,
                        onClick = { onSubRouteChange(PlaybackSubPanel.INTRO_MARKS) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.Bookmarks, null, tint = CineArkSuccessSoft, modifier = Modifier.size(18.dp))
                            Text(
                                text = "片头片尾标记",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatIntroStatusBrief(controller.introSegments),
                                style = MaterialTheme.typography.labelSmall,
                                color = CineArkSuccessSoft,
                            )
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ArkTextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        if (profile.isTv) {
            Spacer(Modifier.height(10.dp))
            val backHint = if (returnToOsd) "返回控制栏" else "返回收起"
            val hintText = when {
                subRoute == PlaybackSubPanel.DANMAKU_PICKER ->
                    "确定输入/选集 · 返回上一步"
                activeTab == OsdPanel.DANMAKU || activeTab == OsdPanel.SUBTITLE ->
                    "↑ 切分类 · ←→ 调档 · 确定 · $backHint"
                else ->
                    "↑ 切分类 · 确定切换 · $backHint"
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

