package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SpeakerNotesOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val PlayerPillShape = RoundedCornerShape(50)
private val PlayerBadgeShape5 = RoundedCornerShape(5.dp)
private val PlayerTrackShape2 = RoundedCornerShape(2.dp)
private val PlayerPauseScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.80f)),
)
private val PlayerOsdScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.80f), CineArkScrimSolid.copy(alpha = 0.96f)),
)
internal val PlayerFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

internal val OsdTextPrimary = ArkTextPrimary
internal val OsdTextSecondary = ArkTextSecondary
internal val OsdCircleFocus = ArkFocusBg
internal val OsdCircleIconOnFocus = ArkFocusText
internal val OsdAccentGold = ArkAccentGold

/** 纯净暂停态底部极简信息条（不抢焦点、不弹按钮）。 */
@Composable
internal fun MinimalPauseBar(
    title: String,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val frac = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(PlayerPauseScrimBrush)
            .padding(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title.ifBlank { "已暂停" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = OsdTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            Text(
                text = "确定继续 · ↓ 控制栏",
                style = MaterialTheme.typography.bodySmall,
                color = OsdTextSecondary,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(fmtMs(positionMs), style = MaterialTheme.typography.bodySmall, color = OsdTextPrimary)
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(PlayerTrackShape2)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .background(ArkAccentGold),
                )
            }
            val remain = (durationMs - positionMs).coerceAtLeast(0L)
            Text("-${fmtMs(remain)}", style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }
    }
}

/** 底部播控栏 V2（紧凑提亮版）：跳过片头停靠进度条右上方 / 片名+徽章+ETA / 可拖动进度条 / 按需显隐 34dp 等宽下限图文胶囊。 */
@Composable
internal fun OsdBottomBarV2(
    session: PlayerSession,
    title: String,
    controller: PlayerController,
    aspectMode: PlayerAspectMode,
    seekStepMs: Long,
    markIntroOnBar: Boolean,
    hasEpisodes: Boolean,
    danmakuSourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
    initialFocusTarget: OsdPillTarget? = null,
    activeIntroPrompt: IntroSegment?,
    onUserInteraction: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onSkipIntro: (IntroSegment) -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?, OsdPillTarget) -> Unit,
    onDismissOsd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = controller.player
    val tracksRev = controller.tracksRevision
    val speed = controller.playbackSpeed
    val stats = controller.mediaStats
    val dmState = controller.danmakuState
    val subTrackCount = remember(tracksRev, controller) { controller.subtitleTracks().size }
    val audioTrackCount = remember(tracksRev, controller) { controller.audioTracks().size }
    val hasActiveSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() != null }
    val danmakuOn = controller.isDanmakuEnabled()
    val danmakuActive = danmakuOn && dmState.count > 0
    val isNonDefaultSpeed = kotlin.math.abs(speed - 1f) > 0.02f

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
    val position = timeSnapshot.first
    val duration = timeSnapshot.second
    val bufferedPos = timeSnapshot.third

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
    val activeVersion = remember(session.item.mediaVersions, session.activeVersionId) {
        session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
            ?: session.item.mediaVersions.firstOrNull()
    }
    val resolvedInitialTarget = remember(
        initialFocusTarget,
        activeIntroPrompt != null,
        capabilities,
    ) {
        resolveOsdInitialPillTarget(
            initialFocusTarget = initialFocusTarget,
            hasActiveIntroPrompt = activeIntroPrompt != null,
            hasEpisodes = capabilities.showEpisodes,
            hasMultipleVersions = capabilities.showVersion,
            hasSubtitles = capabilities.showSubtitle,
            hasMultipleAudio = capabilities.showAudio,
            showDanmaku = capabilities.showDanmaku,
        )
    }
    val pillFocusMap = remember { OsdPillTarget.entries.associateWith { FocusRequester() } }
    val progressFocus = remember { FocusRequester() }
    var lastFocusedPill by remember(resolvedInitialTarget) { mutableStateOf(resolvedInitialTarget) }
    var barFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { pillFocusMap.getValue(resolvedInitialTarget).requestFocus() }
    }
    val activeIntroKey = activeIntroPrompt?.let { "${it.kind}:${it.startMs}:${it.endMs}" }
    LaunchedEffect(activeIntroKey) {
        if (activeIntroKey != null && initialFocusTarget == null) {
            delay(24)
            runCatching { pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO).requestFocus() }
        }
    }

    val badges = remember(stats, session.item, speed, aspectMode) {
        buildList {
            val res = when {
                stats.videoHeight >= 2000 -> "4K"
                stats.videoHeight >= 1000 -> "1080p"
                stats.videoHeight >= 700 -> "720p"
                !session.item.resolution.isNullOrBlank() -> session.item.resolution
                else -> null
            }
            res?.let(::add)
            session.item.videoRange?.takeIf { it.isNotBlank() }?.let(::add)
            val audioBadge = listOfNotNull(
                stats.audioCodec,
                formatChannelLayout(stats.audioChannels),
            ).joinToString(" ").takeIf { it.isNotBlank() } ?: session.item.audioSummary
            audioBadge?.let(::add)
            if (aspectMode != PlayerAspectMode.FIT) add(aspectMode.shortLabel)
        }
    }

    val nowBucket = System.currentTimeMillis() / 30_000L
    val remainBucket = if (duration > 0L && position < duration) (duration - position) / 30_000L else -1L
    val timeMeta = remember(nowBucket, remainBucket, speed) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val nowMs = System.currentTimeMillis()
        val nowStr = fmt.format(Date(nowMs))
        if (duration > 0L && position < duration) {
            val remainRealMs = ((duration - position).toDouble() / speed.coerceAtLeast(0.25f)).toLong()
            val endStr = fmt.format(Date(nowMs + remainRealMs))
            "$nowStr · $endStr 结束"
        } else nowStr
    }

    Column(
        modifier
            .fillMaxWidth()
            .background(PlayerOsdScrimBrush)
            .padding(top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 停靠在进度条右上方的「跳过片头/片尾」瞬态胶囊（不挤占底部常规胶囊排布）
        if (activeIntroPrompt != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                OsdDockedSkipPill(
                    label = resolveSkipSegmentLabel(activeIntroPrompt.kind),
                    focusRequester = pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO),
                    onFocused = {
                        lastFocusedPill = OsdPillTarget.SKIP_INTRO
                        onUserInteraction()
                    },
                    onMoveUp = { onDismissOsd() },
                    onMoveDown = {
                        runCatching { progressFocus.requestFocus() }
                        onUserInteraction()
                    },
                    onClick = { onSkipIntro(activeIntroPrompt) },
                )
            }
        }

        // 第 1 行：片名 + 极简徽章 | 当前时间 / 预计结束时间
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 48.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = title.ifBlank { "正在播放" },
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.5.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = OsdTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                badges.forEach { b ->
                    Box(
                        Modifier
                            .clip(PlayerBadgeShape5)
                            .background(CineArkGlassHighlight)
                            .border(0.8.dp, CineArkGlassBorder, PlayerBadgeShape5)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(b, style = MaterialTheme.typography.labelSmall, color = ArkTextPrimary)
                    }
                }
            }
            Text(timeMeta, style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }

        // 第 2 行：可拖动进度条（左右微调 + 确认播放/暂停 + ↓ 回到胶囊 + ↑ 收起底栏）
        Row(
            modifier = Modifier.padding(horizontal = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                fmtMs(position),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (barFocused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (barFocused) Color.White else OsdTextSecondary,
            )
            Box(
                Modifier
                    .weight(1f)
                    .height(22.dp)
                    .focusRequester(progressFocus)
                    .onFocusChanged {
                        val f = it.isFocused || it.hasFocus
                        barFocused = f
                        if (f) onUserInteraction()
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft, Key.DirectionRight -> {
                                val p = controller.player ?: return@onPreviewKeyEvent true
                                if (p.duration > 0L) {
                                    val step = seekStepMs.coerceAtLeast(10_000L)
                                    val dir = if (event.key == Key.DirectionRight) 1 else -1
                                    val target = (p.currentPosition.coerceAtLeast(0L) + dir * step).coerceIn(0L, p.duration)
                                    p.seekTo(target)
                                }
                                onUserInteraction()
                                true
                            }
                            Key.DirectionCenter, Key.Enter -> {
                                onTogglePlayPause()
                                true
                            }
                            Key.DirectionUp -> {
                                if (activeIntroPrompt != null) {
                                    runCatching { pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO).requestFocus() }
                                    onUserInteraction()
                                } else {
                                    onDismissOsd()
                                }
                                true
                            }
                            Key.DirectionDown -> {
                                val target = resolveOsdInitialPillTarget(
                                    initialFocusTarget = lastFocusedPill,
                                    hasActiveIntroPrompt = false,
                                    hasEpisodes = capabilities.showEpisodes,
                                    hasMultipleVersions = capabilities.showVersion,
                                    hasSubtitles = capabilities.showSubtitle,
                                    hasMultipleAudio = capabilities.showAudio,
                                    showDanmaku = capabilities.showDanmaku,
                                )
                                runCatching { pillFocusMap.getValue(target).requestFocus() }
                                onUserInteraction()
                                true
                            }
                            else -> false
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTogglePlayPause,
                    )
                    .focusable(),
                contentAlignment = Alignment.CenterStart,
            ) {
                val trackHeight = if (barFocused) 10.dp else 6.dp
                val frac = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                val bufFrac = if (duration > 0) (bufferedPos.toFloat() / duration).coerceIn(frac, 1f) else 0f
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .clip(PlayerBadgeShape5)
                        .background(CineArkGlassBorder)
                        .then(
                            if (barFocused) Modifier.border(1.dp, CineArkGoldLight.copy(alpha = 0.72f), PlayerBadgeShape5)
                            else Modifier,
                        ),
                )
                if (bufFrac > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(bufFrac)
                            .height(trackHeight)
                            .clip(PlayerBadgeShape5)
                            .background(CineArkOnDark.copy(alpha = 0.36f)),
                    )
                }
                if (frac > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(frac)
                            .height(trackHeight)
                            .clip(PlayerBadgeShape5)
                            .background(ArkAccentGold),
                    )
                }
                if (markIntroOnBar && duration > 0L && controller.introSegments.isNotEmpty()) {
                    ProgressBarIntroMarkers(
                        segments = controller.introSegments,
                        durationMs = duration,
                        modifier = Modifier.fillMaxWidth().height(trackHeight),
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth(frac.coerceAtLeast(0.005f))
                        .wrapContentWidth(Alignment.End),
                ) {
                    Box(
                        Modifier
                            .size(if (barFocused) 16.dp else 10.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .then(
                                if (barFocused) Modifier.border(2.dp, ArkFocusText, CircleShape)
                                else Modifier,
                            ),
                    )
                }
            }
            val remain = (duration - position).coerceAtLeast(0L)
            Text("-${fmtMs(remain)}", style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }

        // 第 3 行：横向可滚动图文胶囊（防止 960dp 屏幕下跳过片头+版本同时出现时挤压倍速/设置）
        // Row 左边距退让 8dp 并交给 LazyRow contentPadding，确保首尾胶囊聚焦 1.06x 缩放不被裁剪且静息时与上方 48dp 左对齐。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 40.dp, end = 48.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> {
                            runCatching { progressFocus.requestFocus() }
                            onUserInteraction()
                            true
                        }
                        Key.DirectionDown -> {
                            if (capabilities.showEpisodes) {
                                onOpenEpisodes()
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (capabilities.showEpisodes) {
                    item(key = "pill_episodes") {
                        OsdActionPill(
                            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            label = "选集",
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.EPISODES),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.EPISODES
                                onUserInteraction()
                            },
                            onClick = onOpenEpisodes,
                        )
                    }
                }
                if (capabilities.showSubtitle) {
                    item(key = "pill_subtitle") {
                        OsdActionPill(
                            icon = if (hasActiveSub) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                            label = "字幕",
                            offState = !hasActiveSub,
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.SUBTITLE),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.SUBTITLE
                                onUserInteraction()
                            },
                            onClick = { onOpenPanelTab(OsdPanel.SUBTITLE, null, OsdPillTarget.SUBTITLE) },
                        )
                    }
                }
                if (capabilities.showAudio) {
                    item(key = "pill_audio") {
                        OsdActionPill(
                            icon = Icons.Rounded.Audiotrack,
                            label = "音轨",
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.AUDIO),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.AUDIO
                                onUserInteraction()
                            },
                            onClick = { onOpenPanelTab(OsdPanel.AUDIO, null, OsdPillTarget.AUDIO) },
                        )
                    }
                }
                if (capabilities.showDanmaku) {
                    item(key = "pill_danmaku") {
                        OsdActionPill(
                            icon = if (danmakuActive) Icons.Rounded.ChatBubbleOutline else Icons.Rounded.SpeakerNotesOff,
                            label = "弹幕",
                            offState = !danmakuActive,
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.DANMAKU),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.DANMAKU
                                onUserInteraction()
                            },
                            onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null, OsdPillTarget.DANMAKU) },
                        )
                    }
                }
                if (capabilities.showVersion) {
                    item(key = "pill_version") {
                        val verLabel = activeVersion?.resolution?.takeIf { it.isNotBlank() } ?: "版本"
                        OsdActionPill(
                            icon = Icons.Filled.Layers,
                            label = verLabel,
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.VERSION),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.VERSION
                                onUserInteraction()
                            },
                            onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.VERSION, OsdPillTarget.VERSION) },
                        )
                    }
                }
                item(key = "pill_speed") {
                    OsdActionPill(
                        icon = Icons.Rounded.Speed,
                        label = formatSpeedLabel(speed),
                        speedHint = isNonDefaultSpeed,
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.SPEED),
                        onFocused = {
                            lastFocusedPill = OsdPillTarget.SPEED
                            onUserInteraction()
                        },
                        onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED, OsdPillTarget.SPEED) },
                    )
                }
                item(key = "pill_settings") {
                    OsdActionPill(
                        icon = Icons.Rounded.Tune,
                        label = "设置",
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.SETTINGS),
                        onFocused = {
                            lastFocusedPill = OsdPillTarget.SETTINGS
                            onUserInteraction()
                        },
                        onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, null, OsdPillTarget.SETTINGS) },
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (capabilities.showEpisodes) "↓ 选集 · ↑ 进度" else "↑ 进度",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
                maxLines = 1,
            )
        }
    }
}

/** 停靠在进度条右上方的瞬态「跳过片头/片尾」胶囊（32dp 紧凑暖琥珀描边）。 */
@Composable
private fun OsdDockedSkipPill(
    label: String,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "osdDockedSkipScale",
    )
    Row(
        modifier = Modifier
            .height(32.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else CineArkGlassFillWarm)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else OsdAccentGold.copy(alpha = 0.78f),
                shape = PlayerPillShape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged {
                val f = it.isFocused || it.hasFocus
                focused = f
                if (f) onFocused()
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> { onMoveUp(); true }
                    Key.DirectionDown -> { onMoveDown(); true }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = label,
            tint = if (focused) OsdCircleIconOnFocus else CineArkGoldLight,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
            maxLines = 1,
        )
    }
}

/** 播控栏图文胶囊（V2 紧凑提亮版）：统一 34dp 高、76dp 最小宽，去黄底去圆点，开关态靠图标语义与透明度表达。 */
@Composable
private fun OsdActionPill(
    icon: ImageVector,
    label: String,
    offState: Boolean = false,
    speedHint: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "osdPillScale",
    )
    val contentTint = when {
        focused -> OsdCircleIconOnFocus
        speedHint -> CineArkGoldLight
        offState -> Color.White.copy(alpha = 0.74f)
        else -> Color.White
    }
    Row(
        modifier = Modifier
            .height(34.dp)
            .widthIn(min = 76.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(
                when {
                    focused -> OsdCircleFocus
                    offState -> Color.White.copy(alpha = 0.08f)
                    else -> Color.White.copy(alpha = 0.15f)
                },
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    offState -> Color.White.copy(alpha = 0.13f)
                    else -> Color.White.copy(alpha = 0.22f)
                },
                shape = PlayerPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                val f = it.isFocused || it.hasFocus
                focused = f
                if (f) onFocused()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentTint,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.5.sp,
                fontFeatureSettings = "tnum",
            ),
            fontWeight = when {
                focused -> FontWeight.Bold
                speedHint -> FontWeight.SemiBold
                else -> FontWeight.Medium
            },
            color = contentTint,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ProgressBarIntroMarkers(
    segments: List<IntroSegment>,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val ranges = remember(segments, durationMs) { computeSegmentMarkerRanges(segments, durationMs) }
    if (ranges.isEmpty()) return
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        ranges.forEach { r ->
            val left = r.startFrac * w
            val segW = ((r.endFrac - r.startFrac) * w).coerceAtLeast(3f)
            val fillColor = if (r.kind == IntroKind.OP) CineArkInfo.copy(alpha = 0.80f) else CineArkWarning.copy(alpha = 0.80f)
            val edgeColor = if (r.kind == IntroKind.OP) CineArkInfoSoft else CineArkWarningSoft
            drawRect(color = fillColor, topLeft = Offset(left, 0f), size = Size(segW, h))
            drawLine(color = edgeColor, start = Offset(left, 0f), end = Offset(left, h), strokeWidth = 2f)
            drawLine(color = edgeColor, start = Offset(left + segW, 0f), end = Offset(left + segW, h), strokeWidth = 2f)
        }
    }
}
