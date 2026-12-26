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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.danmaku.DanmakuCandidateAnime
import app.cineark.tv.feature.player.audio.AudioOutputMode
import app.cineark.tv.feature.player.dv.DolbyVisionCompatMode
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkErrorSoft
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.core.ui.theme.DynamicRangeSpecRow
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.formatDynamicRangeLabel
import app.cineark.tv.feature.server.isDolbyVisionRange
import app.cineark.tv.feature.server.normalizeDvProfile
import kotlin.math.abs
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

/**
 * 方案 B 悬浮磨砂设置抽屉（与底部胶囊台同源材质）：
 * - 横屏：右侧 356dp 独立悬浮圆角磨砂舱；竖屏：底部圆角悬浮磨砂抽屉（带拖柄条）；
 * - 52dp+ 舒展单列触控行与 14~15sp 清晰字号，覆盖字幕、音轨、倍速、弹幕、画幅、版本、片头片尾标记、播放信息与影片详情。
 */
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
        scrollState.scrollTo(0)
    }

    val selectedSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() }
    val selectedAud = remember(tracksRev, controller) { controller.selectedAudioTrackIndex() }
    val subTracks = remember(tracksRev, controller) { controller.subtitleTracks() }
    val audioTracks = remember(tracksRev, controller) { controller.audioTracks() }

    val panelShape = if (isLandscape) MobileSheetSideShape else MobileSheetBottomShape
    val sizingModifier = if (isLandscape) {
        Modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
            .padding(end = 14.dp, top = 14.dp, bottom = 14.dp)
            .width(356.dp)
            .fillMaxHeight()
    } else {
        Modifier
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .navigationBarsPadding()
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
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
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
                        .border(
                            width = 1.dp,
                            color = if (isSel) CineArkPrimary.copy(alpha = 0.55f) else Color.Transparent,
                            shape = MobileSheetTabShape,
                        )
                        .arkInteractive(onClick = {
                            when (tab) {
                                MobileSheetTab.SUBTITLE -> {
                                    onTabChange(OsdPanel.SUBTITLE)
                                    onSubRouteChange(null)
                                }
                                MobileSheetTab.AUDIO -> {
                                    onTabChange(OsdPanel.AUDIO)
                                    onSubRouteChange(null)
                                }
                                MobileSheetTab.DANMAKU -> {
                                    onTabChange(OsdPanel.DANMAKU)
                                    onSubRouteChange(null)
                                }
                                MobileSheetTab.SPEED -> {
                                    onTabChange(OsdPanel.PLAYBACK)
                                    onSubRouteChange(PlaybackSubPanel.SPEED)
                                }
                                MobileSheetTab.MORE -> {
                                    onTabChange(OsdPanel.PLAYBACK)
                                    onSubRouteChange(null)
                                }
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
                selectedTab == MobileSheetTab.SUBTITLE -> {
                    MobileSheetOptionRow(
                        title = "关闭字幕",
                        selected = selectedSub == null,
                        onClick = {
                            controller.disableSubtitles()
                            settingsStore?.setSubtitleEnabled(false)
                        },
                    )
                    subTracks.forEach { (idx, label) ->
                        val (cleanTitle, badges) = parseSubtitleTrackDisplay(label)
                        MobileSheetOptionRow(
                            title = cleanTitle,
                            badges = badges,
                            selected = selectedSub == idx,
                            onClick = {
                                controller.selectSubtitleTrack(idx)
                                settingsStore?.setSubtitleEnabled(true)
                            },
                        )
                    }
                    MobileSheetSectionLabel("字号")
                    MobileSheetSegmentedRow(
                        options = MobileSubSizeSteps,
                        selected = settings.subtitleSize,
                        onSelect = { next ->
                            settingsStore?.setSubtitleSize(next)
                            controller.setAssFontScaleForLabel(next)
                        },
                    )
                }

                selectedTab == MobileSheetTab.AUDIO -> {
                    if (audioTracks.isEmpty()) {
                        MobileSheetOptionRow(
                            title = "无可用音轨",
                            selected = false,
                            onClick = onClosePanel,
                        )
                    } else {
                        audioTracks.forEach { (idx, label) ->
                            MobileSheetOptionRow(
                                title = label,
                                subtitle = if (selectedAud == idx) "当前播放" else null,
                                selected = selectedAud == idx,
                                onClick = { controller.selectAudioTrack(idx) },
                            )
                        }
                    }
                    MobileSheetSectionLabel("音频输出")
                    MobileSheetSegmentedRow(
                        options = AudioOutputMode.entries.map { it.shortLabel },
                        selected = settings.audioOutputModeEnum.shortLabel,
                        onSelect = { label ->
                            AudioOutputMode.entries.firstOrNull { it.shortLabel == label }?.let { next ->
                                settingsStore?.setAudioOutputMode(next)
                                controller.setAudioOutputMode(next)
                            }
                        },
                    )
                }

                selectedTab == MobileSheetTab.SPEED -> {
                    MobileSheetSectionLabel("倍速")
                    SPEED_OPTIONS.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { sp ->
                                val isSel = abs(currentSpeed - sp) < 0.02f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .clip(MobileSheetRowShape)
                                        .background(
                                            if (isSel) CineArkPrimary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isSel) ArkAccentGold.copy(alpha = 0.78f) else CineArkGlassBorder.copy(alpha = 0.55f),
                                            shape = MobileSheetRowShape,
                                        )
                                        .arkInteractive(onClick = {
                                            controller.setPlaybackSpeed(sp)
                                            onSpeedChanged(sp)
                                            onClosePanel()
                                        }),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = formatSpeedLabel(sp),
                                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) CineArkGoldLight else Color.White,
                                    )
                                }
                            }
                        }
                    }
                }

                selectedTab == MobileSheetTab.MORE && subRoute == PlaybackSubPanel.VERSION -> {
                    MobileSheetSectionLabel("视频版本")
                    session.item.mediaVersions.forEach { ver ->
                        val bitrateStr = ver.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) }
                        val rangeLabel = formatDynamicRangeLabel(ver.videoRange, ver.dvProfile)
                        val meta = listOfNotNull(
                            ver.resolution,
                            rangeLabel,
                            ver.audioSummary,
                            bitrateStr,
                        ).joinToString(" · ")
                        val trailingSpec = listOfNotNull(ver.audioSummary, bitrateStr)
                            .joinToString(" · ")
                            .takeIf { it.isNotBlank() }
                        val isCurrent = ver.id == session.activeVersionId ||
                            (session.activeVersionId == null && ver.id == session.item.mediaVersions.firstOrNull()?.id)
                        MobileSheetOptionRow(
                            title = ver.name,
                            subtitle = meta.ifBlank { null },
                            selected = isCurrent,
                            subtitleContent = if (meta.isNotBlank()) {
                                {
                                    DynamicRangeSpecRow(
                                        leadingText = ver.resolution,
                                        videoRange = ver.videoRange,
                                        dvProfile = ver.dvProfile,
                                        trailingText = trailingSpec,
                                        textStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                                        textColor = ArkTextSecondary,
                                        onLightSurface = false,
                                        chipFontSize = 11.sp,
                                    )
                                }
                            } else null,
                            onClick = { if (!isCurrent) onSwitchVersion(ver) },
                        )
                    }
                    MobileSheetBackRow(onClick = { onSubRouteChange(null) })
                }

                selectedTab == MobileSheetTab.MORE && subRoute == PlaybackSubPanel.INTRO_MARKS -> {
                    val segs = controller.introSegments
                    val opSeg = segs.firstOrNull { it.kind == IntroKind.OP }
                    val edSeg = segs.firstOrNull { it.kind == IntroKind.ED }
                    val scopeTag = if (session.item.seriesId != null) "本季" else "本片"
                    val hasManual = segs.any { it.source.equals("manual", true) }
                    MobileSheetSectionLabel("当前识别区间")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MobileSheetRowShape)
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, CineArkGlassBorder.copy(alpha = 0.45f), MobileSheetRowShape)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = if (opSeg != null) "片头 ${fmtMs(opSeg.startMs)}–${fmtMs(opSeg.endMs)}" else "片头：未识别",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = CineArkInfoSoft,
                        )
                        Text(
                            text = if (edSeg != null) "片尾 ${fmtMs(edSeg.startMs)}–${fmtMs(edSeg.endMs)}" else "片尾：未识别",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = CineArkWarningSoft,
                        )
                    }
                    MobileSheetActionRow(
                        title = "片头起点",
                        trailingText = fmtMs(livePosMs),
                        onClick = { onMarkIntroStart(livePosMs, liveDurMs) },
                    )
                    MobileSheetActionRow(
                        title = "片头结束",
                        trailingText = fmtMs(livePosMs),
                        accent = CineArkGoldLight,
                        onClick = { onMarkIntroEnd(livePosMs, liveDurMs) },
                    )
                    MobileSheetActionRow(
                        title = "片尾开始",
                        trailingText = fmtMs(livePosMs),
                        accent = CineArkWarning,
                        onClick = { onMarkOutroStart(livePosMs, liveDurMs) },
                    )
                    if (hasManual) {
                        MobileSheetActionRow(
                            title = "清除${scopeTag}标记",
                            trailingText = "恢复自动",
                            accent = CineArkErrorSoft,
                            onClick = { onClearIntroMark(liveDurMs) },
                        )
                    }
                    MobileSheetBackRow(onClick = { onSubRouteChange(null) })
                }

                selectedTab == MobileSheetTab.DANMAKU && subRoute == PlaybackSubPanel.DANMAKU_PICKER -> {
                    val defaultQuery = session.item.seriesName?.takeIf { it.isNotBlank() } ?: session.item.name
                    val epNum = session.item.indexNumber ?: 1
                    val durMs = (session.item.runTicks ?: 0L) / 10_000L
                    val isLocalOnly = AppSettingsStore.parseDanmakuSources(settings.danmakuSource)
                        .none { it == "弹弹play" || it == "自定义" }
                    var queryInput by remember(session.item.id) {
                        mutableStateOf(controller.danmakuSearchQuery.ifBlank { defaultQuery })
                    }
                    var pickedAnime by remember(session.item.id, subRoute) {
                        mutableStateOf<DanmakuCandidateAnime?>(null)
                    }
                    val keyboard = LocalSoftwareKeyboardController.current

                    LaunchedEffect(session.item.id, subRoute) {
                        if (!isLocalOnly && controller.danmakuCandidates.isEmpty() && !controller.danmakuSearchLoading && queryInput.isNotBlank()) {
                            controller.searchDanmakuCandidates(
                                keyword = queryInput,
                                sourceSetting = settings.danmakuSource,
                                customBaseUrl = settings.danmakuCustomUrl,
                                episodeHint = epNum,
                            )
                        }
                    }

                    val triggerSearch: () -> Unit = {
                        keyboard?.hide()
                        pickedAnime = null
                        controller.searchDanmakuCandidates(
                            keyword = queryInput,
                            sourceSetting = settings.danmakuSource,
                            customBaseUrl = settings.danmakuCustomUrl,
                            episodeHint = epNum,
                        )
                    }

                    val activeAnime = pickedAnime
                    if (activeAnime == null) {
                        MobileSheetSectionLabel("手动搜片 / 选集")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(MobileSheetRowShape)
                                    .background(Color.Black.copy(alpha = 0.28f))
                                    .border(1.dp, CineArkGlassBorder.copy(alpha = 0.6f), MobileSheetRowShape)
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = ArkTextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                                BasicTextField(
                                    value = queryInput,
                                    onValueChange = { queryInput = it },
                                    singleLine = true,
                                    cursorBrush = SolidColor(CineArkGoldLight),
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        color = Color.White,
                                    ),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { triggerSearch() },
                                        onDone = { triggerSearch() },
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .height(44.dp)
                                    .clip(MobileSheetRowShape)
                                    .background(ArkFocusBg)
                                    .arkInteractive(onClick = triggerSearch)
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (controller.danmakuSearchLoading) "…" else "搜索",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ArkFocusText,
                                )
                            }
                        }
                        MobileSheetActionRow(
                            icon = Icons.Rounded.Refresh,
                            title = "按当前影片重新自动匹配",
                            trailingText = defaultQuery,
                            accent = CineArkGoldLight,
                            onClick = {
                                controller.loadDanmaku(
                                    animeName = defaultQuery,
                                    episode = epNum,
                                    durationMs = durMs,
                                    sourceSetting = settings.danmakuSource,
                                    customBaseUrl = settings.danmakuCustomUrl,
                                    seasonNumber = session.item.parentIndexNumber,
                                    forceRefresh = true,
                                    releaseYear = session.item.year,
                                    isMovie = when (session.item.type) {
                                        app.cineark.tv.feature.server.ItemType.MOVIE -> true
                                        app.cineark.tv.feature.server.ItemType.EPISODE -> false
                                        else -> null
                                    },
                                    originalTitle = session.danmakuOriginalTitle
                                        ?: session.item.originalTitle?.takeIf { session.item.type == app.cineark.tv.feature.server.ItemType.MOVIE },
                                    seasonName = session.danmakuSeasonName ?: session.item.seasonName,
                                )
                                onSubRouteChange(null)
                            },
                        )

                        when {
                            isLocalOnly -> Text(
                                text = "当前仅启用「仅本地」源，请在设置中勾选自定义或弹弹play 后搜片",
                                style = MaterialTheme.typography.labelMedium,
                                color = CineArkWarning,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuSearchLoading -> Text(
                                text = "正在搜索「$queryInput」…",
                                style = MaterialTheme.typography.labelMedium,
                                color = CineArkInfoSoft,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            controller.danmakuCandidates.isEmpty() -> Text(
                                text = controller.danmakuSearchError ?: "输入片名关键词后点击搜索",
                                style = MaterialTheme.typography.labelMedium,
                                color = ArkTextSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                            else -> controller.danmakuCandidates.forEach { anime ->
                                val isCurrent = anime.animeTitle == dmState.matchedTitle
                                val meta = listOfNotNull(
                                    anime.sourceLabel,
                                    anime.typeLabel,
                                    "共 ${anime.episodes.size} 集",
                                ).joinToString(" · ")
                                MobileSheetOptionRow(
                                    title = anime.animeTitle,
                                    subtitle = meta,
                                    selected = isCurrent,
                                    onClick = {
                                        if (anime.episodes.size == 1) {
                                            controller.selectDanmakuCandidateEpisode(anime, anime.episodes[0], durMs)
                                            onSubRouteChange(null)
                                        } else if (anime.episodes.isNotEmpty()) {
                                            pickedAnime = anime
                                        }
                                    },
                                )
                            }
                        }
                        MobileSheetBackRow(onClick = { onSubRouteChange(null) })
                    } else {
                        MobileSheetSectionLabel("${activeAnime.animeTitle} · 选集")
                        activeAnime.episodes.forEach { ep ->
                            val isCurrentEp = activeAnime.animeTitle == dmState.matchedTitle &&
                                ep.episodeTitle == dmState.matchedEpisodeTitle
                            val sub = when {
                                isCurrentEp -> "当前弹幕"
                                ep.episodeNumber == epNum -> "推荐 · 对应当前第 $epNum 集"
                                else -> null
                            }
                            MobileSheetOptionRow(
                                title = ep.episodeTitle,
                                subtitle = sub,
                                selected = isCurrentEp,
                                onClick = {
                                    controller.selectDanmakuCandidateEpisode(activeAnime, ep, durMs)
                                    pickedAnime = null
                                    onSubRouteChange(null)
                                },
                            )
                        }
                        MobileSheetBackRow(onClick = { pickedAnime = null })
                    }
                }

                selectedTab == MobileSheetTab.DANMAKU -> {
                    val (dmSub, dmWarn) = formatDanmakuTileStatus(dmState.loading, dmState.count, dmState.message)
                    MobileSheetSectionLabel("弹幕控制")
                    MobileSheetActionRow(
                        icon = Icons.Rounded.ChatBubbleOutline,
                        title = "弹幕",
                        trailingText = if (danmakuOn) "已开启" else "已关闭",
                        accent = if (danmakuOn) CineArkGoldLight else ArkTextSecondary,
                        onClick = {
                            controller.setDanmakuEnabled(!danmakuOn)
                            settingsStore?.setDanmakuEnabled(!danmakuOn)
                        },
                    )
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Search,
                        title = if (dmState.loading) "搜索中…" else "搜片 / 选集",
                        trailingText = dmSub,
                        accent = if (dmWarn) CineArkWarning else CineArkSuccessSoft,
                        showChevron = true,
                        onClick = {
                            onTabChange(OsdPanel.DANMAKU)
                            onSubRouteChange(PlaybackSubPanel.DANMAKU_PICKER)
                        },
                    )
                    if (dmState.count == 0 && !dmState.loading && !dmState.message.isNullOrBlank()) {
                        Text(
                            text = dmState.message,
                            style = MaterialTheme.typography.labelMedium,
                            color = CineArkWarning,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                    MobileDanmakuOffsetRow(
                        offsetMs = controller.danmakuOffsetMs,
                        onAdjust = { delta -> controller.adjustDanmakuOffsetMs(delta) },
                        onReset = { controller.setDanmakuOffsetMs(0L) },
                    )
                    MobileSheetSectionLabel("弹幕样式")
                    MobileSheetSectionLabel("不透明度")
                    val curOpacityLabel = "${(settings.danmakuOpacity.coerceIn(0.2f, 1.0f) * 100).toInt()}%"
                    MobileSheetSegmentedRow(
                        options = BENTO_OPACITY_STEPS.map { "${(it * 100).toInt()}%" },
                        selected = curOpacityLabel,
                        onSelect = { label ->
                            val next = label.removeSuffix("%").toIntOrNull()?.div(100f) ?: return@MobileSheetSegmentedRow
                            settingsStore?.setDanmakuOpacity(next)
                            controller.applyDanmakuStyle(next, settings.danmakuFontSize, settings.danmakuSpeed, settings.danmakuArea)
                        },
                    )
                    MobileSheetSectionLabel("字号")
                    MobileSheetSegmentedRow(
                        options = MobileDmFontSteps,
                        selected = settings.danmakuFontSize,
                        onSelect = { next ->
                            settingsStore?.setDanmakuFontSize(next)
                            controller.applyDanmakuStyle(settings.danmakuOpacity, next, settings.danmakuSpeed, settings.danmakuArea)
                        },
                    )
                    MobileSheetSectionLabel("滚动速度")
                    MobileSheetSegmentedRow(
                        options = MobileDmSpeedSteps,
                        selected = settings.danmakuSpeed,
                        onSelect = { next ->
                            settingsStore?.setDanmakuSpeed(next)
                            controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, next, settings.danmakuArea)
                        },
                    )
                    MobileSheetSectionLabel("显示区域")
                    MobileSheetSegmentedRow(
                        options = MobileDmAreaSteps.map(::danmakuAreaShortLabel),
                        selected = danmakuAreaShortLabel(settings.danmakuArea),
                        onSelect = { short ->
                            val next = MobileDmAreaSteps.firstOrNull { danmakuAreaShortLabel(it) == short } ?: "全屏"
                            settingsStore?.setDanmakuArea(next)
                            controller.applyDanmakuStyle(settings.danmakuOpacity, settings.danmakuFontSize, settings.danmakuSpeed, next)
                        },
                    )
                }

                else -> {
                    MobileSheetSectionLabel("详情与播放")
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Info,
                        title = "播放信息",
                        trailingText = if (showInfoHud) "已开启" else "查看",
                        accent = if (showInfoHud) CineArkGoldLight else Color.White,
                        onClick = {
                            onToggleInfoHud()
                            onClosePanel()
                        },
                    )
                    if (onOpenItemDetails != null && session.item.id != "ext") {
                        MobileSheetActionRow(
                            icon = Icons.Rounded.Movie,
                            title = "影片详情",
                            showChevron = true,
                            onClick = {
                                onClosePanel()
                                onOpenItemDetails()
                            },
                        )
                    }
                    MobileSheetActionRow(
                        icon = Icons.Rounded.AspectRatio,
                        title = "画面比例",
                        trailingText = aspectMode.label,
                        onClick = { onAspectModeChange(aspectMode.next()) },
                    )
                    MobileSheetActionRow(
                        icon = Icons.Rounded.ChatBubbleOutline,
                        title = "弹幕",
                        trailingText = when {
                            dmState.loading -> "搜索中…"
                            dmState.count > 0 -> "已加载 ${dmState.count} 条"
                            else -> "手动搜片"
                        },
                        accent = if (dmState.count > 0) CineArkSuccessSoft else CineArkWarning,
                        showChevron = true,
                        onClick = {
                            onTabChange(OsdPanel.DANMAKU)
                            onSubRouteChange(if (dmState.count == 0) PlaybackSubPanel.DANMAKU_PICKER else null)
                        },
                    )
                    if (session.item.mediaVersions.size > 1) {
                        MobileSheetActionRow(
                            icon = Icons.Rounded.VideoSettings,
                            title = "视频版本",
                            trailingText = "共 ${session.item.mediaVersions.size} 版",
                            showChevron = true,
                            onClick = {
                                onTabChange(OsdPanel.PLAYBACK)
                                onSubRouteChange(PlaybackSubPanel.VERSION)
                            },
                        )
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
                        MobileSheetSectionLabel("杜比视界 P7 兼容")
                        MobileSheetSegmentedRow(
                            options = DolbyVisionCompatMode.entries.map { it.shortLabel },
                            selected = settings.dvCompatModeEnum.shortLabel,
                            onSelect = { label ->
                                DolbyVisionCompatMode.entries.firstOrNull { it.shortLabel == label }?.let { next ->
                                    settingsStore?.setDvCompatMode(next)
                                    controller.setDvCompatMode(next)
                                }
                            },
                        )
                    }
                    MobileSheetActionRow(
                        icon = Icons.Rounded.Bookmarks,
                        title = "片头片尾标记",
                        trailingText = formatIntroStatusBrief(controller.introSegments),
                        accent = CineArkSuccessSoft,
                        showChevron = true,
                        onClick = {
                            onTabChange(OsdPanel.PLAYBACK)
                            onSubRouteChange(PlaybackSubPanel.INTRO_MARKS)
                        },
                    )
                }
            }
        }
    }
}

