package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.SpeakerNotesOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.DolbyVisionSplitBadge
import app.cineark.tv.core.ui.theme.DvBadgeSize
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.core.model.formatDynamicRangeLabel

@Composable
internal fun OsdBottomBarHeaderRow(
    title: String,
    resBadge: String?,
    dvPath: ActiveDvOutputPath,
    effectiveDvProfile: String?,
    effectiveVideoRange: String?,
    showDvFallback: Boolean,
    videoBaseCodec: String?,
    trailingBadges: List<String>,
    timeMeta: String,
) {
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
            resBadge?.let { OsdMetaBadge(it) }
            when {
                dvPath == ActiveDvOutputPath.CONVERTED_P81 -> DolbyVisionSplitBadge(
                    dvProfile = effectiveDvProfile,
                    size = DvBadgeSize.TV_OSD,
                    convertedToP81 = true,
                )
                dvPath == ActiveDvOutputPath.CONVERTED_HDR10 -> DolbyVisionSplitBadge(
                    dvProfile = effectiveDvProfile,
                    size = DvBadgeSize.TV_OSD,
                    dvFallbackActive = true,
                    fallbackBaseCodec = "HDR10",
                )
                showDvFallback || dvPath == ActiveDvOutputPath.FALLBACK_HDR10 || effectiveDvProfile != null -> DolbyVisionSplitBadge(
                    dvProfile = effectiveDvProfile,
                    size = DvBadgeSize.TV_OSD,
                    dvFallbackActive = showDvFallback || dvPath == ActiveDvOutputPath.FALLBACK_HDR10,
                    fallbackBaseCodec = videoBaseCodec ?: "HEVC",
                )
                else -> effectiveVideoRange?.takeIf { it.isNotBlank() }?.let { OsdMetaBadge(it) }
            }
            trailingBadges.forEach { OsdMetaBadge(it) }
        }
        Text(timeMeta, style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
    }
}

@Composable
private fun OsdMetaBadge(text: String) {
    Box(
        Modifier
            .height(22.dp)
            .clip(PlayerBadgeShape5)
            .background(CineArkGlassHighlight)
            .border(0.8.dp, CineArkGlassBorder, PlayerBadgeShape5)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = ArkTextPrimary, maxLines = 1)
    }
}

@Composable
internal fun OsdBottomBarProgressRow(
    controller: PlayerController,
    position: Long,
    duration: Long,
    bufferedPos: Long,
    seekStepMs: Long,
    markIntroOnBar: Boolean,
    barFocused: Boolean,
    progressFocus: FocusRequester,
    hasActiveIntroPrompt: Boolean,
    onBarFocusChanged: (Boolean) -> Unit,
    onMoveUpToSkip: () -> Unit,
    onDismissOsd: () -> Unit,
    onMoveDownToPills: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onUserInteraction: () -> Unit,
) {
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
                    onBarFocusChanged(f)
                    if (f) onUserInteraction()
                }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            val p = controller.player ?: return@onPreviewKeyEvent true
                            if (p.duration > 0L) {
                                val step = resolveEffectiveSeekStepMs(seekStepMs)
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
                            if (hasActiveIntroPrompt) onMoveUpToSkip() else onDismissOsd()
                            true
                        }
                        Key.DirectionDown -> {
                            onMoveDownToPills()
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
}

@Composable
internal fun OsdBottomBarActionPillsRow(
    capabilities: PlayerOsdCapabilities,
    hasActiveSub: Boolean,
    danmakuActive: Boolean,
    activeVersion: MediaVersion?,
    speed: Float,
    isNonDefaultSpeed: Boolean,
    pillFocusMap: Map<OsdPillTarget, FocusRequester>,
    progressFocus: FocusRequester,
    pillsListState: LazyListState = rememberLazyListState(),
    onPillFocused: (OsdPillTarget) -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?, OsdPillTarget) -> Unit,
    onUserInteraction: () -> Unit,
) {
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
                        } else false
                    }
                    else -> false
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LazyRow(
            state = pillsListState,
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
                        onFocused = { onPillFocused(OsdPillTarget.EPISODES) },
                        onClick = onOpenEpisodes,
                    )
                }
            }
            if (capabilities.showChapters) {
                item(key = "pill_chapters") {
                    OsdActionPill(
                        icon = Icons.Rounded.Bookmarks,
                        label = "章节",
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.CHAPTERS),
                        onFocused = { onPillFocused(OsdPillTarget.CHAPTERS) },
                        onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.CHAPTERS, OsdPillTarget.CHAPTERS) },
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
                        onFocused = { onPillFocused(OsdPillTarget.SUBTITLE) },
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
                        onFocused = { onPillFocused(OsdPillTarget.AUDIO) },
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
                        onFocused = { onPillFocused(OsdPillTarget.DANMAKU) },
                        onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null, OsdPillTarget.DANMAKU) },
                    )
                }
            }
            if (capabilities.showVersion) {
                item(key = "pill_version") {
                    val verLabel = formatDynamicRangeLabel(activeVersion?.videoRange, activeVersion?.dvProfile)
                        ?.let { "版本 · $it" }
                        ?: activeVersion?.resolution?.takeIf { it.isNotBlank() }
                        ?: "版本"
                    OsdActionPill(
                        icon = Icons.Filled.Layers,
                        label = verLabel,
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.VERSION),
                        onFocused = { onPillFocused(OsdPillTarget.VERSION) },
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
                    onFocused = { onPillFocused(OsdPillTarget.SPEED) },
                    onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED, OsdPillTarget.SPEED) },
                )
            }
            item(key = "pill_settings") {
                OsdActionPill(
                    icon = Icons.Rounded.Tune,
                    label = "设置",
                    focusRequester = pillFocusMap.getValue(OsdPillTarget.SETTINGS),
                    onFocused = { onPillFocused(OsdPillTarget.SETTINGS) },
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
