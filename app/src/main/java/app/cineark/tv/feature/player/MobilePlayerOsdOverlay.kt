package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SpeakerNotesOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.DolbyVisionSplitBadge
import app.cineark.tv.core.ui.theme.DvBadgeSize
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.server.isDolbyVisionRange
import app.cineark.tv.feature.server.normalizeDvProfile
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import app.cineark.tv.feature.state.PlayerSession

/**
 * 方案 A（影院清爽风 · 紧凑提亮版）手机/平板触控播控外壳：
 * - 顶栏去大框化：左侧「亮石板磨砂返回圆钮 + 纯净片名/规格」，右侧 3 颗等高磨砂圆钮（信息 / 锁屏 / 更多）；
 * - 中央播放态零遮挡，仅暂停且非拖动时浮现 58dp 琥珀金边磨砂播放圆钮；
 * - 底部单层悬浮控制台：视觉紧凑（主钮 38dp / 次钮与胶囊 32dp，外层保留舒适触控热区），按片源能力智能显隐且去黄底去圆点，
 *   竖屏依据可见功能数自适应单行坍缩 / 限宽横排 / 等宽网格；弹幕源启用时未命中也保留斜杠入口以便手动搜片。
 */
@Composable
internal fun MobilePlayerOsdOverlay(
    session: PlayerSession,
    title: String,
    controller: PlayerController,
    isLandscape: Boolean,
    showInfoHud: Boolean,
    markIntroOnBar: Boolean,
    hasEpisodes: Boolean,
    hasNextEpisode: Boolean,
    activeIntroPrompt: IntroSegment?,
    danmakuSourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
    onUserInteraction: () -> Unit,
    onScrubStateChange: (Boolean) -> Unit,
    onExitPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onQuickSeekDelta: (Long) -> Unit,
    onNextEpisode: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onSkipIntro: (IntroSegment) -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?) -> Unit,
    onToggleInfoHud: () -> Unit,
    onLockScreen: () -> Unit,
    onToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = controller.player
    val tracksRev = controller.tracksRevision
    val speed = controller.playbackSpeed
    val stats = controller.mediaStats
    val dmState = controller.danmakuState
    val isPlaying = controller.playWhenReady && controller.playerError == null
    val isNonDefaultSpeed = abs(speed - 1f) > 0.02f
    val subTrackCount = remember(tracksRev, controller) { controller.subtitleTracks().size }
    val audioTrackCount = remember(tracksRev, controller) { controller.audioTracks().size }
    val hasActiveSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() != null }
    val danmakuActive = controller.isDanmakuEnabled() && dmState.count > 0
    val capabilities = remember(
        hasEpisodes,
        subTrackCount,
        audioTrackCount,
        danmakuSourceSetting,
        dmState.count,
        session.item.mediaVersions.size,
    ) {
        resolvePlayerOsdCapabilities(
            hasEpisodes = hasEpisodes,
            subtitleTrackCount = subTrackCount,
            audioTrackCount = audioTrackCount,
            danmakuSourceSetting = danmakuSourceSetting,
            danmakuLoadedCount = dmState.count,
            mediaVersionCount = session.item.mediaVersions.size,
        )
    }
    val visibleFeatures = remember(
        capabilities,
        speed,
        isNonDefaultSpeed,
        hasActiveSub,
        danmakuActive,
    ) {
        buildList {
            if (capabilities.showEpisodes) {
                add(
                    MobileOsdFeature(
                        key = "episodes",
                        label = "选集",
                        icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        onClick = onOpenEpisodes,
                    ),
                )
            }
            add(
                MobileOsdFeature(
                    key = "speed",
                    label = formatSpeedLabel(speed),
                    icon = Icons.Rounded.Speed,
                    speedHint = isNonDefaultSpeed,
                    onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED) },
                ),
            )
            if (capabilities.showSubtitle) {
                add(
                    MobileOsdFeature(
                        key = "subtitle",
                        label = "字幕",
                        icon = if (hasActiveSub) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                        offState = !hasActiveSub,
                        onClick = { onOpenPanelTab(OsdPanel.SUBTITLE, null) },
                    ),
                )
            }
            if (capabilities.showAudio) {
                add(
                    MobileOsdFeature(
                        key = "audio",
                        label = "音轨",
                        icon = Icons.Rounded.Audiotrack,
                        onClick = { onOpenPanelTab(OsdPanel.AUDIO, null) },
                    ),
                )
            }
            if (capabilities.showDanmaku) {
                add(
                    MobileOsdFeature(
                        key = "danmaku",
                        label = "弹幕",
                        icon = if (danmakuActive) Icons.Rounded.ChatBubbleOutline else Icons.Rounded.SpeakerNotesOff,
                        offState = !danmakuActive,
                        onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null) },
                    ),
                )
            }
        }
    }

    val timeSnapshot by produceState(initialValue = Triple(0L, 0L, 0L), player) {
        if (player == null) return@produceState
        while (true) {
            value = Triple(
                player.currentPosition.coerceAtLeast(0L),
                player.duration.coerceAtLeast(0L),
                player.bufferedPosition.coerceAtLeast(0L),
            )
            delay(400)
        }
    }
    var scrubbingPosMs by remember { mutableStateOf<Long?>(null) }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    var scrubLastPosMs by remember { mutableLongStateOf(0L) }

    val displayPos = scrubbingPosMs ?: timeSnapshot.first
    val duration = timeSnapshot.second
    val bufferedPos = timeSnapshot.third
    val remainMs = (duration - displayPos).coerceAtLeast(0L)
    val outerHPad = if (isLandscape) 18.dp else 12.dp

    val curDuration by rememberUpdatedState(duration)
    val curPlayer by rememberUpdatedState(player)
    val curOnUserInteraction by rememberUpdatedState(onUserInteraction)
    val curOnScrubStateChange by rememberUpdatedState(onScrubStateChange)

    DisposableEffect(Unit) {
        onDispose {
            if (scrubbingPosMs != null) {
                scrubbingPosMs = null
                curOnScrubStateChange(false)
            }
        }
    }

    val activeVersion = remember(session.item.mediaVersions, session.activeVersionId) {
        session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
            ?: session.item.mediaVersions.firstOrNull()
    }
    val hasVersions = session.item.mediaVersions.isNotEmpty()
    val effectiveVideoRange = if (hasVersions) activeVersion?.videoRange else session.item.videoRange
    val effectiveDvProfile = remember(activeVersion?.dvProfile, session.item.dvProfile, hasVersions, stats.dvProfile) {
        normalizeDvProfile(
            if (hasVersions) activeVersion?.dvProfile else session.item.dvProfile,
        ) ?: normalizeDvProfile(stats.dvProfile)
    }
    val showDvFallback = stats.dvFallbackActive && (
        effectiveDvProfile != null ||
            isDolbyVisionRange(effectiveVideoRange) ||
            isDolbyVisionCodecLabel(stats.videoCodec)
        )
    val resBadge = remember(stats.videoHeight, activeVersion?.resolution, session.item.resolution, hasVersions) {
        when {
            stats.videoHeight >= 2000 -> "4K"
            stats.videoHeight >= 1000 -> "1080p"
            stats.videoHeight >= 700 -> "720p"
            !activeVersion?.resolution.isNullOrBlank() -> activeVersion?.resolution
            !hasVersions && !session.item.resolution.isNullOrBlank() -> session.item.resolution
            else -> null
        }
    }
    val audioBrief = remember(stats.audioCodec, stats.audioChannels, activeVersion?.audioSummary, session.item.audioSummary, hasVersions) {
        listOfNotNull(stats.audioCodec, formatChannelLayout(stats.audioChannels))
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
            ?: activeVersion?.audioSummary?.takeIf { it.isNotBlank() }
            ?: if (!hasVersions) session.item.audioSummary?.takeIf { it.isNotBlank() } else null
    }
    val dvPath = stats.dvRuntimeState.activePath
    val hasAnyTopBadge = resBadge != null ||
        dvPath != ActiveDvOutputPath.NATIVE ||
        showDvFallback ||
        effectiveDvProfile != null ||
        !effectiveVideoRange.isNullOrBlank()
    val remainBucket = if (duration > 0L && displayPos < duration) remainMs / 30_000L else -1L
    val endTimeLabel = remember(remainBucket, speed) {
        if (remainBucket < 0L) null
        else {
            val realRemainMs = (remainMs.toDouble() / speed.coerceAtLeast(0.25f)).toLong()
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            "${fmt.format(Date(System.currentTimeMillis() + realRemainMs))} 结束"
        }
    }
    val metaLine = remember(audioBrief, endTimeLabel) {
        listOfNotNull(audioBrief, endTimeLabel).joinToString(" · ")
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 顶部柔和暗场渐晕 + 无框标题 + 亮石板磨砂圆钮（方案 A）
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(MobileTopScrimBrush)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .padding(horizontal = outerHPad)
                .padding(top = if (isLandscape) 12.dp else 10.dp, bottom = 14.dp),
        ) {
            val topVisualDp = if (isLandscape) 36 else 34
            val topTouchDp = if (isLandscape) 40 else 38
            val topIconDp = if (isLandscape) 17 else 16
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 12.dp else 8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 8.dp),
                ) {
                    MobileTopOrbButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "退出播放",
                        visualSizeDp = topVisualDp,
                        touchSizeDp = topTouchDp,
                        iconSizeDp = if (isLandscape) 18 else 17,
                        onClick = onExitPlayer,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title.ifBlank { "正在播放" },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = if (isLandscape) 14.5.sp else 13.5.sp,
                                lineHeight = if (isLandscape) 19.sp else 18.sp,
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (hasAnyTopBadge || metaLine.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                resBadge?.let { b ->
                                    Box(
                                        Modifier
                                            .height(20.dp)
                                            .clip(MobileBadgeShape)
                                            .background(Color.White.copy(alpha = 0.18f))
                                            .padding(horizontal = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = b,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = if (isLandscape) 10.sp else 9.5.sp,
                                                lineHeight = 11.sp,
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                when {
                                    dvPath == ActiveDvOutputPath.CONVERTED_P81 -> DolbyVisionSplitBadge(
                                        dvProfile = effectiveDvProfile,
                                        size = DvBadgeSize.MOBILE_OSD,
                                        convertedToP81 = true,
                                    )
                                    dvPath == ActiveDvOutputPath.CONVERTED_HDR10 -> DolbyVisionSplitBadge(
                                        dvProfile = effectiveDvProfile,
                                        size = DvBadgeSize.MOBILE_OSD,
                                        dvFallbackActive = true,
                                        fallbackBaseCodec = "HDR10",
                                    )
                                    showDvFallback || dvPath == ActiveDvOutputPath.FALLBACK_HDR10 || effectiveDvProfile != null -> DolbyVisionSplitBadge(
                                        dvProfile = effectiveDvProfile,
                                        size = DvBadgeSize.MOBILE_OSD,
                                        dvFallbackActive = showDvFallback || dvPath == ActiveDvOutputPath.FALLBACK_HDR10,
                                        fallbackBaseCodec = stats.videoBaseCodec ?: "HEVC",
                                    )
                                    else -> {
                                        effectiveVideoRange?.takeIf { it.isNotBlank() }?.let { vr ->
                                            Box(
                                                Modifier
                                                    .height(20.dp)
                                                    .clip(MobileBadgeShape)
                                                    .background(Color.White.copy(alpha = 0.18f))
                                                    .padding(horizontal = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = vr,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = if (isLandscape) 10.sp else 9.5.sp,
                                                        lineHeight = 11.sp,
                                                    ),
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (metaLine.isNotBlank()) {
                                    Text(
                                        text = metaLine,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = if (isLandscape) 11.sp else 10.5.sp,
                                            lineHeight = 14.sp,
                                        ),
                                        color = Color.White.copy(alpha = 0.82f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 4.dp),
                ) {
                    MobileTopOrbButton(
                        icon = Icons.Rounded.Info,
                        contentDescription = "播放信息与详情",
                        active = showInfoHud,
                        visualSizeDp = topVisualDp,
                        touchSizeDp = topTouchDp,
                        iconSizeDp = topIconDp,
                        onClick = { onToggleInfoHud(); onUserInteraction() },
                    )
                    MobileTopOrbButton(
                        icon = Icons.Rounded.LockOpen,
                        contentDescription = "锁定屏幕",
                        visualSizeDp = topVisualDp,
                        touchSizeDp = topTouchDp,
                        iconSizeDp = topIconDp,
                        onClick = onLockScreen,
                    )
                    MobileTopOrbButton(
                        icon = Icons.Rounded.MoreHoriz,
                        contentDescription = "更多选项与详情",
                        visualSizeDp = topVisualDp,
                        touchSizeDp = topTouchDp,
                        iconSizeDp = if (isLandscape) 18 else 17,
                        onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, null) },
                    )
                }
            }
        }

        // 中央极简：播放态零遮挡；仅暂停且非拖动时浮现 58dp 琥珀金边磨砂播放圆钮
        if (!isPlaying && scrubbingPosMs == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(MobileCapsuleGlassBrush)
                    .border(1.5.dp, CineArkPrimary.copy(alpha = 0.72f), CircleShape)
                    .arkInteractive(onClick = { onTogglePlayPause(); onUserInteraction() }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "继续播放",
                    tint = CineArkGoldLight,
                    modifier = Modifier.size(30.dp),
                )
            }
        }

        MobilePlayerOsdBottomConsole(
            controller = controller,
            isLandscape = isLandscape,
            isPlaying = isPlaying,
            displayPos = displayPos,
            duration = duration,
            bufferedPos = bufferedPos,
            remainMs = remainMs,
            scrubbingPosMs = scrubbingPosMs,
            scrubLastPosMs = scrubLastPosMs,
            trackWidthPx = trackWidthPx,
            curDuration = curDuration,
            curPlayer = curPlayer,
            curOnUserInteraction = curOnUserInteraction,
            curOnScrubStateChange = curOnScrubStateChange,
            markIntroOnBar = markIntroOnBar,
            hasEpisodes = hasEpisodes,
            hasNextEpisode = hasNextEpisode,
            danmakuSourceSetting = danmakuSourceSetting,
            activeIntroPrompt = activeIntroPrompt,
            onUserInteraction = onUserInteraction,
            onTogglePlayPause = onTogglePlayPause,
            onQuickSeekDelta = onQuickSeekDelta,
            onNextEpisode = onNextEpisode,
            onOpenEpisodes = onOpenEpisodes,
            onSkipIntro = onSkipIntro,
            onOpenPanelTab = onOpenPanelTab,
            onToggleOrientation = onToggleOrientation,
            onSetScrubbingPosMs = { scrubbingPosMs = it },
            onSetScrubLastPosMs = { scrubLastPosMs = it },
            onSetTrackWidthPx = { trackWidthPx = it },
            outerHPad = outerHPad,
            visibleFeatures = visibleFeatures,
        )
    }
}

