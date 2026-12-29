package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
            Text(text = "确定继续 · ↓ 控制栏", style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(fmtMs(positionMs), style = MaterialTheme.typography.bodySmall, color = OsdTextPrimary)
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(PlayerTrackShape2)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(ArkAccentGold))
            }
            Text("-${fmtMs((durationMs - positionMs).coerceAtLeast(0L))}", style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }
    }
}

/** 底部播控栏 V2（紧凑提亮版）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun OsdBottomBarV2(
    session: PlayerSession,
    title: String,
    controller: PlayerController,
    aspectMode: PlayerAspectMode,
    seekStepMs: Long,
    markIntroOnBar: Boolean,
    hasEpisodes: Boolean,
    modifier: Modifier = Modifier,
    danmakuSourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
    initialFocusTarget: OsdPillTarget? = null,
    activeIntroPrompt: IntroSegment?,
    onUserInteraction: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onSkipIntro: (IntroSegment) -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?, OsdPillTarget) -> Unit,
    onDismissOsd: () -> Unit,
) {
    val player = controller.player
    val tracksRev = controller.tracksRevision
    val speed = controller.playbackSpeed
    val stats = controller.mediaStats
    val dmState = controller.danmakuState
    val subTrackCount = remember(tracksRev, controller) { controller.subtitleTracks().size }
    val audioTrackCount = remember(tracksRev, controller) { controller.audioTracks().size }
    val hasActiveSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() != null }
    val danmakuActive = controller.isDanmakuEnabled() && dmState.count > 0
    val isNonDefaultSpeed = kotlin.math.abs(speed - 1f) > 0.02f

    val timeSnapshot by produceState(
        initialValue = Triple(0L, 0L, 0L),
        player,
        session.item.id,
        session.activeVersionId,
        controller.playbackMediaToken,
    ) {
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
    val (position, duration, bufferedPos) = timeSnapshot

    val hasChapters = remember(session.item.chapters) { hasNavigableChapters(session.item.chapters) }
    val capabilities = remember(hasEpisodes, subTrackCount, audioTrackCount, danmakuSourceSetting, dmState.count, session.item.mediaVersions.size, hasChapters) {
        resolvePlayerOsdCapabilities(hasEpisodes, subTrackCount, audioTrackCount, danmakuSourceSetting, dmState.count, session.item.mediaVersions.size, hasChapters)
    }
    val activeVersion = remember(session.item.mediaVersions, session.activeVersionId) {
        session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } } ?: session.item.mediaVersions.firstOrNull()
    }
    val resolvedInitialTarget = remember(initialFocusTarget, activeIntroPrompt != null, capabilities) {
        resolveOsdInitialPillTarget(
            initialFocusTarget, activeIntroPrompt != null, capabilities.showEpisodes,
            capabilities.showVersion, capabilities.showSubtitle, capabilities.showAudio, capabilities.showDanmaku,
            capabilities.showChapters,
        )
    }
    val pillFocusMap = remember { OsdPillTarget.entries.associateWith { FocusRequester() } }
    val pillsListState = rememberLazyListState()
    val visiblePillOrder = remember(capabilities) {
        buildList {
            if (capabilities.showEpisodes) add(OsdPillTarget.EPISODES)
            if (capabilities.showChapters) add(OsdPillTarget.CHAPTERS)
            if (capabilities.showSubtitle) add(OsdPillTarget.SUBTITLE)
            if (capabilities.showAudio) add(OsdPillTarget.AUDIO)
            if (capabilities.showDanmaku) add(OsdPillTarget.DANMAKU)
            if (capabilities.showVersion) add(OsdPillTarget.VERSION)
            add(OsdPillTarget.SPEED)
            add(OsdPillTarget.SETTINGS)
        }
    }
    val progressFocus = remember { FocusRequester() }
    var lastFocusedPill by remember(resolvedInitialTarget) { mutableStateOf(resolvedInitialTarget) }
    var barFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val pillIdx = visiblePillOrder.indexOf(resolvedInitialTarget)
        if (pillIdx >= 0) {
            withFrameNanos { }
            runCatching { pillsListState.scrollToItem(pillIdx) }
        }
        var landed = false
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { pillFocusMap.getValue(resolvedInitialTarget).requestFocus() }.isSuccess) {
                landed = true
                break
            }
            if (attempt >= 3) delay(16)
        }
        if (!landed) {
            runCatching { progressFocus.requestFocus() }
        }
    }
    val activeIntroKey = activeIntroPrompt?.let { "${it.kind}:${it.startMs}:${it.endMs}" }
    LaunchedEffect(activeIntroKey) {
        if (activeIntroKey != null && initialFocusTarget == null) {
            delay(24)
            runCatching { pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO).requestFocus() }
        }
    }

    val hasVersions = session.item.mediaVersions.isNotEmpty()
    val effectiveVideoRange = if (hasVersions) activeVersion?.videoRange else session.item.videoRange
    val effectiveDvProfile = remember(activeVersion?.dvProfile, session.item.dvProfile, hasVersions, stats.dvProfile) {
        normalizeDvProfile(if (hasVersions) activeVersion?.dvProfile else session.item.dvProfile) ?: normalizeDvProfile(stats.dvProfile)
    }
    val showDvFallback = stats.dvFallbackActive && (effectiveDvProfile != null || isDolbyVisionRange(effectiveVideoRange) || isDolbyVisionCodecLabel(stats.videoCodec))
    val resBadge = remember(stats.videoWidth, stats.videoHeight, activeVersion?.resolution, session.item.resolution, hasVersions) {
        resolvePlayerResolutionBadge(
            videoWidth = stats.videoWidth,
            videoHeight = stats.videoHeight,
            activeVersionResolution = activeVersion?.resolution,
            itemResolution = session.item.resolution,
            hasVersions = hasVersions,
        )
    }
    val audioBadge = remember(stats.audioCodec, stats.audioChannels, activeVersion?.audioSummary, session.item.audioSummary, hasVersions) {
        listOfNotNull(stats.audioCodec, formatChannelLayout(stats.audioChannels)).joinToString(" ").takeIf { it.isNotBlank() }
            ?: activeVersion?.audioSummary?.takeIf { it.isNotBlank() }
            ?: if (!hasVersions) session.item.audioSummary?.takeIf { it.isNotBlank() } else null
    }
    val trailingBadges = remember(audioBadge, aspectMode) {
        buildList {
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
            "$nowStr · ${fmt.format(Date(nowMs + remainRealMs))} 结束"
        } else nowStr
    }

    Column(
        modifier
            .fillMaxWidth()
            .background(PlayerOsdScrimBrush)
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .padding(top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (activeIntroPrompt != null) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 48.dp), contentAlignment = Alignment.CenterEnd) {
                OsdDockedSkipPill(
                    label = resolveSkipSegmentLabel(activeIntroPrompt.kind),
                    focusRequester = pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO),
                    onFocused = { lastFocusedPill = OsdPillTarget.SKIP_INTRO; onUserInteraction() },
                    onMoveUp = { onDismissOsd() },
                    onMoveDown = { runCatching { progressFocus.requestFocus() }; onUserInteraction() },
                    onClick = { onSkipIntro(activeIntroPrompt) },
                )
            }
        }
        OsdBottomBarHeaderRow(
            title = title, resBadge = resBadge, dvPath = stats.dvRuntimeState.activePath,
            effectiveDvProfile = effectiveDvProfile, effectiveVideoRange = effectiveVideoRange,
            showDvFallback = showDvFallback, videoBaseCodec = stats.videoBaseCodec,
            trailingBadges = trailingBadges, timeMeta = timeMeta,
        )
        OsdBottomBarProgressRow(
            controller = controller, position = position, duration = duration, bufferedPos = bufferedPos,
            seekStepMs = seekStepMs, markIntroOnBar = markIntroOnBar, barFocused = barFocused,
            progressFocus = progressFocus, hasActiveIntroPrompt = activeIntroPrompt != null,
            onBarFocusChanged = { barFocused = it },
            onMoveUpToSkip = { runCatching { pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO).requestFocus() }; onUserInteraction() },
            onDismissOsd = onDismissOsd,
            onMoveDownToPills = {
                val target = resolveOsdInitialPillTarget(
                    lastFocusedPill, false, capabilities.showEpisodes, capabilities.showVersion,
                    capabilities.showSubtitle, capabilities.showAudio, capabilities.showDanmaku,
                    capabilities.showChapters,
                )
                runCatching { pillFocusMap.getValue(target).requestFocus() }
                onUserInteraction()
            },
            onTogglePlayPause = onTogglePlayPause, onUserInteraction = onUserInteraction,
        )
        OsdBottomBarActionPillsRow(
            capabilities = capabilities, hasActiveSub = hasActiveSub, danmakuActive = danmakuActive,
            activeVersion = activeVersion, speed = speed, isNonDefaultSpeed = isNonDefaultSpeed,
            pillFocusMap = pillFocusMap, progressFocus = progressFocus,
            pillsListState = pillsListState,
            onPillFocused = { lastFocusedPill = it; onUserInteraction() },
            onOpenEpisodes = onOpenEpisodes, onOpenPanelTab = onOpenPanelTab, onUserInteraction = onUserInteraction,
        )
    }
}
