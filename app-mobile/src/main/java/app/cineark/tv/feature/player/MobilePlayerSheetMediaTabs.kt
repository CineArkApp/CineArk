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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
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
    MobileSheetSectionLabel("位置")
    MobileSheetSegmentedRow(
        options = MobileSubPosSteps,
        selected = settings.subtitlePosition,
        onSelect = { next ->
            settingsStore?.setSubtitlePosition(next)
        },
    )
    MobileSheetSectionLabel("颜色")
    MobileSheetSegmentedRow(
        options = MobileSubColorSteps,
        selected = settings.subtitleColor,
        onSelect = { next ->
            settingsStore?.setSubtitleColor(next)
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
                        .height(46.dp)
                        .clip(MobileSheetRowShape)
                        .background(if (isSel) CineArkPrimary.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                        .then(
                            if (isSel) Modifier.border(1.dp, ArkAccentGold.copy(alpha = 0.72f), MobileSheetRowShape)
                            else Modifier,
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
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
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
    MobileSheetSectionLabel("片源")
    val titleHints = listOfNotNull(session.item.seriesName, session.item.name, session.item.originalTitle)
    session.item.mediaVersions.forEach { ver ->
        val cleanTitle = stripVersionTitlePrefix(ver.name, titleHints, session.item.year)
            .ifBlank { ver.name.ifBlank { "默认片源" } }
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
            .border(1.dp, CineArkGlassBorder, MobileSheetRowShape)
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
internal fun MobileSheetMoreRootTab(
    session: PlayerSession,
    controller: PlayerController,
    settings: AppSettingsStore.Settings,
    settingsStore: AppSettingsStore?,
    aspectMode: PlayerAspectMode,
    showInfoHud: Boolean,
    onAspectModeChange: (PlayerAspectMode) -> Unit,
    onToggleInfoHud: () -> Unit,
    onTabChange: (OsdPanel) -> Unit,
    onSubRouteChange: (PlaybackSubPanel?) -> Unit,
    onClosePanel: () -> Unit,
    isLandscape: Boolean = true,
) {
    // 竖屏顶栏未常驻 ⓘ 按钮，在「更多」中补回播放信息入口；横屏顶栏已有 ⓘ / 画中画 / 标题跳转详情，不再重复堆砌。
    if (!isLandscape) {
        MobileSheetActionRow(
            icon = Icons.Outlined.Info,
            title = "播放信息",
            trailingText = if (showInfoHud) "已开启" else "查看",
            accent = if (showInfoHud) CineArkGoldLight else Color.White,
            onClick = {
                onToggleInfoHud()
                onClosePanel()
            },
        )
    }
    MobileSheetActionRow(
        icon = Icons.Rounded.AspectRatio,
        title = "画面比例",
        trailingText = aspectMode.label,
        onClick = { onAspectModeChange(aspectMode.next()) },
    )
    if (session.item.mediaVersions.size > 1) {
        MobileSheetActionRow(
            icon = Icons.Rounded.VideoSettings,
            title = "片源",
            trailingText = "共 ${session.item.mediaVersions.size} 个",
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
    val hasMarks = controller.introSegments.isNotEmpty()
    MobileSheetActionRow(
        icon = Icons.Rounded.Bookmarks,
        title = "片头片尾标记",
        trailingText = formatIntroStatusBrief(controller.introSegments),
        accent = if (hasMarks) CineArkSuccessSoft else ArkTextSecondary,
        showChevron = true,
        onClick = {
            onTabChange(OsdPanel.PLAYBACK)
            onSubRouteChange(PlaybackSubPanel.INTRO_MARKS)
        },
    )
}
