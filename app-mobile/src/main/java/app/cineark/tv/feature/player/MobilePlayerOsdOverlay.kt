package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SpeakerNotesOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.feature.player.dv.ActiveDvOutputPath
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.core.model.isDolbyVisionRange
import app.cineark.tv.core.model.normalizeDvProfile
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** 方案 A（影院清爽风 · 紧凑提亮版）手机/平板触控播控外壳。 */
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
    modifier: Modifier = Modifier,
    previewBitmap: ImageBitmap? = null,
    danmakuSourceSetting: String = AppSettingsStore.DEFAULT_DANMAKU_SOURCES,
    onUserInteraction: () -> Unit,
    onScrubStateChange: (Boolean) -> Unit,
    onScrubPreviewChange: (Long?) -> Unit = {},
    onExitPlayer: () -> Unit,
    onOpenItemDetails: (() -> Unit)? = null,
    onTogglePlayPause: () -> Unit,
    onQuickSeekDelta: (Long) -> Unit,
    onNextEpisode: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenChapters: () -> Unit = {},
    onSkipIntro: (IntroSegment) -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?) -> Unit,
    onToggleInfoHud: () -> Unit,
    onLockScreen: () -> Unit,
    onToggleOrientation: () -> Unit,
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
    val hasChapters = remember(session.item.chapters) { hasNavigableChapters(session.item.chapters) }
    val capabilities = remember(hasEpisodes, subTrackCount, audioTrackCount, danmakuSourceSetting, dmState.count, session.item.mediaVersions.size, hasChapters) {
        resolvePlayerOsdCapabilities(hasEpisodes, subTrackCount, audioTrackCount, danmakuSourceSetting, dmState.count, session.item.mediaVersions.size, hasChapters)
    }
    val visibleFeatures = remember(capabilities, speed, isNonDefaultSpeed, hasActiveSub, danmakuActive) {
        buildList {
            if (capabilities.showEpisodes) add(MobileOsdFeature("episodes", "选集", Icons.AutoMirrored.Rounded.PlaylistPlay, onClick = onOpenEpisodes))
            if (capabilities.showChapters) add(MobileOsdFeature("chapters", "章节", Icons.Rounded.Bookmarks, onClick = onOpenChapters))
            add(MobileOsdFeature("speed", formatSpeedLabel(speed), Icons.Rounded.Speed, speedHint = isNonDefaultSpeed, onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED) }))
            if (capabilities.showSubtitle) add(MobileOsdFeature("subtitle", "字幕", if (hasActiveSub) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff, offState = !hasActiveSub, onClick = { onOpenPanelTab(OsdPanel.SUBTITLE, null) }))
            if (capabilities.showAudio) add(MobileOsdFeature("audio", "音轨", Icons.Rounded.Audiotrack, onClick = { onOpenPanelTab(OsdPanel.AUDIO, null) }))
            if (capabilities.showDanmaku) add(MobileOsdFeature("danmaku", "弹幕", if (danmakuActive) Icons.Rounded.ChatBubbleOutline else Icons.Rounded.SpeakerNotesOff, offState = !danmakuActive, onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null) }))
        }
    }

    val latestSession by rememberUpdatedState(session)
    val latestController by rememberUpdatedState(controller)
    val playbackIdentity = resolvePlaybackSeekIdentity(session, controller)
    val timeSnapshot by produceState(initialValue = Triple(0L, 0L, 0L), player, playbackIdentity) {
        if (player == null) return@produceState
        while (true) {
            value = Triple(player.currentPosition.coerceAtLeast(0L), player.duration.coerceAtLeast(0L), player.bufferedPosition.coerceAtLeast(0L))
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
    val curOnScrubPreviewChange by rememberUpdatedState(onScrubPreviewChange)

    LaunchedEffect(playbackIdentity) {
        if (scrubbingPosMs != null) {
            scrubbingPosMs = null
            curOnScrubPreviewChange(null)
            curOnScrubStateChange(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (scrubbingPosMs != null) {
                scrubbingPosMs = null
                curOnScrubPreviewChange(null)
                curOnScrubStateChange(false)
            }
        }
    }

    val activeVersion = remember(session.item.mediaVersions, session.activeVersionId) {
        session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } } ?: session.item.mediaVersions.firstOrNull()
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
    val audioBrief = remember(stats.audioCodec, stats.audioChannels, activeVersion?.audioSummary, session.item.audioSummary, hasVersions) {
        listOfNotNull(stats.audioCodec, formatChannelLayout(stats.audioChannels)).joinToString(" ").takeIf { it.isNotBlank() }
            ?: activeVersion?.audioSummary?.takeIf { it.isNotBlank() }
            ?: if (!hasVersions) session.item.audioSummary?.takeIf { it.isNotBlank() } else null
    }
    val dvPath = stats.dvRuntimeState.activePath
    val hasAnyTopBadge = resBadge != null || dvPath != ActiveDvOutputPath.NATIVE || showDvFallback || effectiveDvProfile != null || !effectiveVideoRange.isNullOrBlank()
    val remainBucket = if (duration > 0L && displayPos < duration) remainMs / 30_000L else -1L
    val endTimeLabel = remember(remainBucket, speed) {
        if (remainBucket < 0L) null
        else {
            val realRemainMs = (remainMs.toDouble() / speed.coerceAtLeast(0.25f)).toLong()
            "${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(System.currentTimeMillis() + realRemainMs))} 结束"
        }
    }
    val metaLine = remember(audioBrief, endTimeLabel) { listOfNotNull(audioBrief, endTimeLabel).joinToString(" · ") }

    Box(modifier = modifier.fillMaxSize()) {
        MobilePlayerOsdTopBar(
            title = title, isLandscape = isLandscape, outerHPad = outerHPad,
            resBadge = resBadge, dvPath = dvPath, effectiveDvProfile = effectiveDvProfile,
            effectiveVideoRange = effectiveVideoRange, showDvFallback = showDvFallback,
            videoBaseCodec = stats.videoBaseCodec, hasAnyTopBadge = hasAnyTopBadge,
            metaLine = metaLine, showInfoHud = showInfoHud,
            onExitPlayer = onExitPlayer,
            onOpenItemDetails = onOpenItemDetails,
            onToggleInfoHud = onToggleInfoHud,
            onLockScreen = onLockScreen, onOpenMore = { onOpenPanelTab(OsdPanel.PLAYBACK, null) },
            onUserInteraction = onUserInteraction, modifier = Modifier.align(Alignment.TopCenter),
        )
        if (!isPlaying && scrubbingPosMs == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MobileCapsuleGlassBrush)
                    .border(1.5.dp, CineArkPrimary.copy(alpha = 0.72f), CircleShape)
                    .arkInteractive(onClick = { onTogglePlayPause(); onUserInteraction() }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, "继续播放", tint = CineArkGoldLight, modifier = Modifier.size(34.dp))
            }
        }
        MobilePlayerOsdBottomConsole(
            controller = controller, isLandscape = isLandscape, isPlaying = isPlaying,
            displayPos = displayPos, duration = duration, bufferedPos = bufferedPos, remainMs = remainMs,
            scrubbingPosMs = scrubbingPosMs, scrubLastPosMs = scrubLastPosMs, trackWidthPx = trackWidthPx,
            curDuration = curDuration, curPlayer = curPlayer,
            curOnUserInteraction = curOnUserInteraction, curOnScrubStateChange = curOnScrubStateChange,
            markIntroOnBar = markIntroOnBar, hasEpisodes = hasEpisodes, hasNextEpisode = hasNextEpisode,
            danmakuSourceSetting = danmakuSourceSetting, activeIntroPrompt = activeIntroPrompt,
            previewBitmap = previewBitmap,
            chapters = session.item.chapters,
            onUserInteraction = onUserInteraction, onTogglePlayPause = onTogglePlayPause,
            onQuickSeekDelta = onQuickSeekDelta, onNextEpisode = onNextEpisode,
            onOpenEpisodes = onOpenEpisodes, onSkipIntro = onSkipIntro,
            onOpenPanelTab = onOpenPanelTab, onToggleOrientation = onToggleOrientation,
            onSetScrubbingPosMs = { pos ->
                scrubbingPosMs = pos
                curOnScrubPreviewChange(pos)
            },
            onSetScrubLastPosMs = { scrubLastPosMs = it },
            onSetTrackWidthPx = { trackWidthPx = it }, outerHPad = outerHPad, visibleFeatures = visibleFeatures,
            playbackIdentity = playbackIdentity,
            playbackIdentityProvider = { resolvePlaybackSeekIdentity(latestSession, latestController) },
        )
    }
}
