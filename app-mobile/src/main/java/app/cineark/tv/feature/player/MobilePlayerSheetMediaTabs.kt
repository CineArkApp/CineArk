package app.cineark.tv.feature.player

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.VideoSettings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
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
import app.cineark.tv.core.settings.AudioOutputMode
import app.cineark.tv.core.settings.DolbyVisionCompatMode
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.stripVersionTitlePrefix
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.settings.rememberMobileSettings
import app.cineark.tv.feature.settings.setBackgroundAudioPlayback
import app.cineark.tv.feature.state.PlayerSession
import kotlin.math.abs

@Composable
internal fun MobileSheetSubtitleTab(
    subTracks: List<Pair<Int, String>>,
    selectedSub: Int?,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
) {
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
    MobileSheetSectionLabel("时间轴同步")
    MobileSubtitleOffsetRow(
        offsetMs = controller.subtitleOffsetMs,
        onAdjust = { delta -> controller.adjustSubtitleOffsetMs(delta) },
        onReset = { controller.setSubtitleOffsetMs(0L) },
    )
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

@Composable
internal fun MobileSheetAudioTab(
    audioTracks: List<Pair<Int, String>>,
    selectedAud: Int?,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    onClosePanel: () -> Unit,
) {
    if (audioTracks.isEmpty()) {
        MobileSheetOptionRow(title = "无可用音轨", selected = false, onClick = onClosePanel)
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
    val audioModes = AudioOutputMode.entriesForPlatform(isTv = false)
    val currentAudioMode = AudioOutputMode.effectiveForPlatform(settings.audioOutputModeEnum, isTv = false)
    MobileSheetSegmentedRow(
        options = audioModes.map { it.shortLabelFor(isTv = false) },
        selected = currentAudioMode.shortLabelFor(isTv = false),
        onSelect = { label ->
            audioModes.firstOrNull { it.shortLabelFor(isTv = false) == label }?.let { next ->
                settingsStore?.setAudioOutputMode(next)
                controller.setAudioOutputMode(next)
            }
        },
    )
}

@Composable
internal fun MobileSheetSpeedTab(
    currentSpeed: Float,
    controller: PlayerController,
    onSpeedChanged: (Float) -> Unit,
    onClosePanel: () -> Unit,
) {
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
                        .background(if (isSel) CineArkPrimary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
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

@Composable
internal fun MobileSheetVersionSubTab(
    session: PlayerSession,
    onSwitchVersion: (MediaVersion) -> Unit,
    onBack: () -> Unit,
) {
    MobileSheetSectionLabel("视频版本")
    val titleHints = listOfNotNull(session.item.seriesName, session.item.name, session.item.originalTitle)
    session.item.mediaVersions.forEach { ver ->
        val cleanTitle = stripVersionTitlePrefix(ver.name, titleHints, session.item.year)
            .ifBlank { ver.name.ifBlank { "默认版本" } }
        val bitrateStr = ver.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) }
        val specExtra = bitrateStr ?: ver.videoCodec?.trim()?.takeIf { it.isNotEmpty() }
        val rangeLabel = formatDynamicRangeLabel(ver.videoRange, ver.dvProfile)
        val meta = listOfNotNull(ver.resolution, rangeLabel, ver.audioSummary, specExtra).joinToString(" · ")
        val trailingSpec = listOfNotNull(ver.audioSummary, specExtra).joinToString(" · ").takeIf { it.isNotBlank() }
        val isCurrent = ver.id == session.activeVersionId ||
            (session.activeVersionId == null && ver.id == session.item.mediaVersions.firstOrNull()?.id)
        MobileSheetOptionRow(
            title = cleanTitle,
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
    MobileSheetBackRow(onClick = onBack)
}

@Composable
internal fun MobileSheetIntroMarksSubTab(
    session: PlayerSession,
    controller: PlayerController,
    livePosMs: Long,
    liveDurMs: Long,
    onMarkIntroStart: (Long, Long) -> Unit,
    onMarkIntroEnd: (Long, Long) -> Unit,
    onMarkOutroStart: (Long, Long) -> Unit,
    onClearIntroMark: (Long) -> Unit,
    onBack: () -> Unit,
) {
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
    MobileSheetActionRow(title = "片头起点", trailingText = fmtMs(livePosMs), onClick = { onMarkIntroStart(livePosMs, liveDurMs) })
    MobileSheetActionRow(title = "片头结束", trailingText = fmtMs(livePosMs), accent = CineArkGoldLight, onClick = { onMarkIntroEnd(livePosMs, liveDurMs) })
    MobileSheetActionRow(title = "片尾开始", trailingText = fmtMs(livePosMs), accent = CineArkWarning, onClick = { onMarkOutroStart(livePosMs, liveDurMs) })
    if (hasManual) {
        MobileSheetActionRow(
            title = "清除${scopeTag}标记",
            trailingText = "恢复自动",
            accent = CineArkErrorSoft,
            onClick = { onClearIntroMark(liveDurMs) },
        )
    }
    MobileSheetBackRow(onClick = onBack)
}

@Composable
internal fun MobileSheetChaptersSubTab(
    session: PlayerSession,
    controller: PlayerController,
    livePosMs: Long,
    liveDurMs: Long,
    scrollState: ScrollState? = null,
    onSeekChapter: (DisplayChapter) -> Unit,
    onBack: () -> Unit,
) {
    val chapters = remember(session.item.chapters, liveDurMs) {
        buildDisplayChapters(session.item.chapters, liveDurMs)
    }
    val activeIdx = resolveActiveChapterIndex(chapters, livePosMs)
    val initialActiveIdx = remember(session.item.id, chapters.size) { activeIdx }
    var initialActiveTopPx by remember(session.item.id, chapters.size) { mutableIntStateOf(-1) }
    LaunchedEffect(session.item.id, chapters.size, initialActiveTopPx, scrollState) {
        if (scrollState == null) return@LaunchedEffect
        if (initialActiveIdx <= 0) {
            scrollState.scrollTo(0)
        } else if (initialActiveTopPx >= 0) {
            scrollState.scrollTo((initialActiveTopPx - 48).coerceAtLeast(0))
        }
    }
    MobileSheetSectionLabel("章节快跳（共 ${chapters.size} 章）")
    chapters.forEachIndexed { pos, ch ->
        val isCurrent = pos == activeIdx
        val timeSpan = buildString {
            append(formatChapterTimestamp(ch.startMs))
            ch.endMs?.let {
                append(" – ")
                append(formatChapterTimestamp(it))
            }
            if (isCurrent) append(" · 当前播放")
        }
        Box(
            modifier = if (pos == initialActiveIdx) {
                Modifier.onGloballyPositioned { coords ->
                    if (initialActiveTopPx < 0) {
                        initialActiveTopPx = coords.positionInParent().y.toInt()
                    }
                }
            } else Modifier,
        ) {
            MobileSheetOptionRow(
                title = "${ch.index + 1}. ${ch.title}",
                subtitle = timeSpan,
                badges = listOfNotNull(ch.markerBadge),
                selected = isCurrent,
                onClick = {
                    controller.player?.seekTo(ch.startMs)
                    onSeekChapter(ch)
                },
            )
        }
    }
    MobileSheetBackRow(onClick = onBack)
}

@Composable
internal fun MobileSheetMoreRootTab(
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    dmState: DanmakuLoadState,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    livePosMs: Long = 0L,
    liveDurMs: Long = 0L,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onToggleInfoHud: () -> Unit,
    onOpenItemDetails: (() -> Unit)?,
    onTabChange: (OsdPanel) -> Unit,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    onClosePanel: () -> Unit,
    onShowToast: (String) -> Unit = {},
) {
    val mobileBridge = LocalMobilePlayerBridge.current
    val mobileSettings = rememberMobileSettings(settingsStore)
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
    if (hasNavigableChapters(session.item.chapters)) {
        val displayChapters = remember(session.item.chapters, liveDurMs) {
            buildDisplayChapters(session.item.chapters, liveDurMs)
        }
        val activeChapterIdx = resolveActiveChapterIndex(displayChapters, livePosMs)
        val chapterTrailing = displayChapters.getOrNull(activeChapterIdx)?.title
            ?.let { "${activeChapterIdx + 1}/${displayChapters.size} · $it" }
            ?: "共 ${displayChapters.size} 章"
        MobileSheetActionRow(
            icon = Icons.Rounded.Bookmarks,
            title = "章节列表",
            trailingText = chapterTrailing,
            accent = CineArkInfoSoft,
            showChevron = true,
            onClick = {
                onTabChange(OsdPanel.PLAYBACK)
                onSubRouteChange(PlaybackSubPanel.CHAPTERS)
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
    MobileSheetSectionLabel("小窗与外部播放")
    if (mobileBridge.isPipSupported) {
        MobileSheetActionRow(
            icon = Icons.Rounded.PictureInPictureAlt,
            title = "小窗画中画",
            trailingText = if (mobileSettings.autoEnterPip) "自动小窗 · 立即开启" else "立即开启",
            accent = CineArkGoldLight,
            onClick = {
                onClosePanel()
                if (!mobileBridge.enterPip()) {
                    onShowToast("当前无法进入画中画小窗")
                }
            },
        )
    }
    MobileSheetActionRow(
        icon = Icons.Rounded.Headphones,
        title = "后台听剧（息屏继续播放）",
        trailingText = if (mobileSettings.backgroundAudioPlayback) "已开启" else "已关闭",
        accent = if (mobileSettings.backgroundAudioPlayback) CineArkSuccessSoft else Color.White,
        onClick = {
            val next = !mobileSettings.backgroundAudioPlayback
            settingsStore?.setBackgroundAudioPlayback(next)
            onShowToast(if (next) "已开启后台听剧（息屏不暂停）" else "已关闭后台听剧")
        },
    )
    if (session.playSource != null) {
        MobileSheetActionRow(
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            title = "调用外部播放器",
            trailingText = "MPV / MX / VLC",
            showChevron = true,
            onClick = {
                controller.player?.pause()
                controller.flushPausedProgress()
                onClosePanel()
                val spec = buildExternalPlayerLaunchSpec(
                    source = session.playSource,
                    title = formatPlayerDisplayTitle(session.item),
                    positionMs = livePosMs,
                )
                if (spec == null || !mobileBridge.launchExternalSpec(spec)) {
                    onShowToast("未找到可用的外部视频播放器")
                }
            },
        )
    }
}
