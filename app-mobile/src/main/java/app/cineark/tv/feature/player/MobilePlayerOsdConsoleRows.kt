package app.cineark.tv.feature.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.MediaChapter
import kotlin.math.roundToInt

@Composable
internal fun ColumnScope.MobileOsdFloatingPills(
    scrubbingPosMs: Long?,
    displayPos: Long,
    duration: Long,
    activeIntroPrompt: IntroSegment?,
    previewBitmap: ImageBitmap? = null,
    chapters: List<MediaChapter> = emptyList(),
    onSkipIntro: (IntroSegment) -> Unit,
) {
    if (scrubbingPosMs != null && duration > 0L) {
        val displayChapters = remember(chapters, duration) {
            if (hasNavigableChapters(chapters)) buildDisplayChapters(chapters, duration) else emptyList()
        }
        val activeChapterTitle = remember(displayChapters, displayPos) {
            val idx = resolveActiveChapterIndex(displayChapters, displayPos)
            displayChapters.getOrNull(idx)?.title
        }
        if (previewBitmap != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(196.dp)
                    .height(110.dp)
                    .clip(PlayerThumbShape10)
                    .background(Color.Black)
                    .border(1.5.dp, ArkAccentGold.copy(alpha = 0.85f), PlayerThumbShape10),
            ) {
                Image(
                    bitmap = previewBitmap,
                    contentDescription = "拖动进度预览",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(PlayerSeekThumbScrimBrush)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    if (!activeChapterTitle.isNullOrBlank()) {
                        Text(
                            text = activeChapterTitle,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            fontWeight = FontWeight.Medium,
                            color = CineArkGoldLight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${fmtMs(displayPos)} / ${fmtMs(duration)}",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.5.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 260.dp)
                    .clip(MobilePillShape)
                    .background(MobileCapsuleGlassBrush)
                    .border(1.dp, ArkAccentGold.copy(alpha = 0.68f), MobilePillShape)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!activeChapterTitle.isNullOrBlank()) {
                    Text(
                        text = activeChapterTitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.90f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "${fmtMs(displayPos)} / ${fmtMs(duration)}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = CineArkGoldLight,
                )
            }
        }
    }
    if (activeIntroPrompt != null && scrubbingPosMs == null) {
        Box(
            modifier = Modifier
                .align(Alignment.End)
                .height(38.dp)
                .arkInteractive(onClick = { onSkipIntro(activeIntroPrompt) }),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .height(30.dp)
                    .clip(MobilePillShape)
                    .background(CineArkGlassFillWarm)
                    .border(1.dp, CineArkPrimary.copy(alpha = 0.75f), MobilePillShape)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = null,
                    tint = CineArkGoldLight,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = resolveSkipSegmentLabel(activeIntroPrompt.kind),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }
    }
}

internal class MobileScrubGestureController(
    private val durationProvider: () -> Long,
    private val trackWidthPxProvider: () -> Float,
    private val seekTo: (Long) -> Unit,
    private val onUserInteraction: () -> Unit,
    private val onScrubStateChange: (Boolean) -> Unit,
    private val onSetScrubbingPosMs: (Long?) -> Unit,
    private val onSetScrubLastPosMs: (Long) -> Unit,
    private val playbackIdentityProvider: () -> PlaybackSeekIdentity? = { null },
) {
    private var activeDragPosMs: Long? = null
    private var activeDragIdentity: PlaybackSeekIdentity? = null

    private fun resolveTarget(x: Float, fallbackWidthPx: Float): Long? {
        val dur = durationProvider()
        val width = trackWidthPxProvider().takeIf { it > 0f } ?: fallbackWidthPx
        if (dur <= 0L || width <= 0f) return null
        return resolveTouchScrubTargetMs(x, width, dur)
    }

    fun onTap(x: Float, fallbackWidthPx: Float = 0f) {
        val target = resolveTarget(x, fallbackWidthPx) ?: return
        seekTo(target)
        onUserInteraction()
    }

    fun onDragStart(x: Float, fallbackWidthPx: Float = 0f) {
        val target = resolveTarget(x, fallbackWidthPx) ?: return
        activeDragIdentity = playbackIdentityProvider()
        onScrubStateChange(true)
        activeDragPosMs = target
        onSetScrubLastPosMs(target)
        onSetScrubbingPosMs(target)
        onUserInteraction()
    }

    fun onDrag(x: Float, fallbackWidthPx: Float = 0f): Boolean {
        if (activeDragPosMs != null && activeDragIdentity != playbackIdentityProvider()) {
            onDragCancel()
            return false
        }
        val target = resolveTarget(x, fallbackWidthPx) ?: return false
        activeDragPosMs = target
        onSetScrubLastPosMs(target)
        onSetScrubbingPosMs(target)
        onUserInteraction()
        return true
    }

    fun onDragEnd() {
        val startedIdentity = activeDragIdentity
        activeDragIdentity = null
        val finalPos = activeDragPosMs ?: return
        activeDragPosMs = null
        if (startedIdentity != playbackIdentityProvider()) {
            onSetScrubbingPosMs(null)
            onScrubStateChange(false)
            return
        }
        seekTo(finalPos)
        onSetScrubbingPosMs(null)
        onScrubStateChange(false)
        onUserInteraction()
    }

    fun onDragCancel() {
        activeDragIdentity = null
        activeDragPosMs = null
        onSetScrubbingPosMs(null)
        onScrubStateChange(false)
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun MobileOsdScrubBarRow(
    controller: PlayerController,
    displayPos: Long,
    duration: Long,
    bufferedPos: Long,
    remainMs: Long,
    scrubbingPosMs: Long?,
    scrubLastPosMs: Long,
    trackWidthPx: Float,
    curDuration: Long,
    curPlayer: androidx.media3.exoplayer.ExoPlayer?,
    curOnUserInteraction: () -> Unit,
    curOnScrubStateChange: (Boolean) -> Unit,
    markIntroOnBar: Boolean,
    chapters: List<MediaChapter> = emptyList(),
    onSetScrubbingPosMs: (Long?) -> Unit,
    onSetScrubLastPosMs: (Long) -> Unit,
    onSetTrackWidthPx: (Float) -> Unit,
    playbackIdentity: PlaybackSeekIdentity? = null,
    playbackIdentityProvider: () -> PlaybackSeekIdentity? = { playbackIdentity },
) {
    val latestDuration by rememberUpdatedState(curDuration)
    val latestTrackWidthPx by rememberUpdatedState(trackWidthPx)
    val latestPlayer by rememberUpdatedState(curPlayer)
    val latestOnUserInteraction by rememberUpdatedState(curOnUserInteraction)
    val latestOnScrubStateChange by rememberUpdatedState(curOnScrubStateChange)
    val latestOnSetScrubbingPosMs by rememberUpdatedState(onSetScrubbingPosMs)
    val latestOnSetScrubLastPosMs by rememberUpdatedState(onSetScrubLastPosMs)
    val latestIdentityProvider by rememberUpdatedState(playbackIdentityProvider)
    val scrubGesture = remember {
        MobileScrubGestureController(
            durationProvider = { latestPlayer?.duration?.takeIf { it > 0L } ?: latestDuration },
            trackWidthPxProvider = { latestTrackWidthPx },
            seekTo = { target ->
                latestPlayer?.let { p ->
                    val liveDur = p.duration
                    p.seekTo(if (liveDur > 0L) target.coerceIn(0L, liveDur) else target)
                }
            },
            onUserInteraction = { latestOnUserInteraction() },
            onScrubStateChange = { active -> latestOnScrubStateChange(active) },
            onSetScrubbingPosMs = { pos -> latestOnSetScrubbingPosMs(pos) },
            onSetScrubLastPosMs = { pos -> latestOnSetScrubLastPosMs(pos) },
            playbackIdentityProvider = { latestIdentityProvider() },
        )
    }
    LaunchedEffect(playbackIdentity) {
        scrubGesture.onDragCancel()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = fmtMs(displayPos),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.96f),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
                .testTag("mobile_osd_scrub_bar")
                .onSizeChanged { onSetTrackWidthPx(it.width.toFloat()) }
                .pointerInput(playbackIdentity) {
                    detectTapGestures { offset ->
                        scrubGesture.onTap(offset.x, size.width.toFloat())
                    }
                }
                .pointerInput(playbackIdentity) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            scrubGesture.onDragStart(offset.x, size.width.toFloat())
                        },
                        onHorizontalDrag = { change, _ ->
                            if (scrubGesture.onDrag(change.position.x, size.width.toFloat())) {
                                change.consume()
                            }
                        },
                        onDragEnd = {
                            scrubGesture.onDragEnd()
                        },
                        onDragCancel = {
                            scrubGesture.onDragCancel()
                        },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            val frac = if (duration > 0L) (displayPos.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val bufFrac = if (duration > 0L) (bufferedPos.toFloat() / duration).coerceIn(frac, 1f) else 0f
            val trackH = if (scrubbingPosMs != null) 7.5.dp else 4.5.dp
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(trackH)
                    .clip(MobileTrackShape)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            )
            if (bufFrac > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(bufFrac)
                        .height(trackH)
                        .clip(MobileTrackShape)
                        .background(CineArkOnDark.copy(alpha = 0.38f)),
                )
            }
            if (frac > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(frac)
                        .height(trackH)
                        .clip(MobileTrackShape)
                        .background(MobileProgressFillBrush),
                )
            }
            if (markIntroOnBar && duration > 0L && controller.introSegments.isNotEmpty()) {
                ProgressBarIntroMarkers(
                    segments = controller.introSegments,
                    durationMs = duration,
                    modifier = Modifier.fillMaxWidth().height(trackH),
                )
            }
            if (duration > 0L && chapters.isNotEmpty()) {
                ProgressBarChapterMarkers(
                    chapters = chapters,
                    durationMs = duration,
                    modifier = Modifier.fillMaxWidth().height(trackH),
                )
            }
            val thumbSize = if (scrubbingPosMs != null) 19.dp else 15.dp
            val thumbPx = with(LocalDensity.current) { thumbSize.toPx() }
            val maxOffsetPx = (trackWidthPx - thumbPx).coerceAtLeast(0f)
            Box(
                Modifier
                    .offset { IntOffset((maxOffsetPx * frac).roundToInt(), 0) }
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(ArkAccentGold),
            )
        }
        Text(
            text = if (duration > 0L) "-${fmtMs(remainMs)}" else "--:--",
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontFeatureSettings = "tnum",
            ),
            color = Color.White.copy(alpha = 0.82f),
        )
    }
}

@Composable
internal fun MobileOsdTransportGroup(
    isPlaying: Boolean,
    hasNextEpisode: Boolean,
    onTogglePlayPause: () -> Unit,
    onQuickSeekDelta: (Long) -> Unit,
    onNextEpisode: () -> Unit,
    onUserInteraction: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MobilePlayPauseOrb(
            isPlaying = isPlaying,
            onClick = { onTogglePlayPause(); onUserInteraction() },
        )
        MobileChromeIcon(
            icon = Icons.Rounded.Replay10,
            contentDescription = "快退 10 秒",
            subtleGlass = true,
            visualSizeDp = 38,
            touchSizeDp = 44,
            iconSizeDp = 20,
            onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
        )
        MobileChromeIcon(
            icon = Icons.Rounded.Forward10,
            contentDescription = "快进 10 秒",
            subtleGlass = true,
            visualSizeDp = 38,
            touchSizeDp = 44,
            iconSizeDp = 20,
            onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
        )
        if (hasNextEpisode) {
            MobileChromeIcon(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "下一集",
                subtleGlass = true,
                visualSizeDp = 38,
                touchSizeDp = 44,
                iconSizeDp = 20,
                onClick = { onNextEpisode(); onUserInteraction() },
            )
        }
    }
}

@Composable
internal fun MobileOsdActionControlsSection(
    isLandscape: Boolean,
    isPlaying: Boolean,
    hasNextEpisode: Boolean,
    visibleFeatures: List<MobileOsdFeature>,
    onUserInteraction: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onQuickSeekDelta: (Long) -> Unit,
    onNextEpisode: () -> Unit,
    onToggleOrientation: () -> Unit,
) {
    if (isLandscape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MobileOsdTransportGroup(isPlaying, hasNextEpisode, onTogglePlayPause, onQuickSeekDelta, onNextEpisode, onUserInteraction)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.End),
            ) {
                visibleFeatures.forEach { feature ->
                    MobileCompactActionPill(feature = feature, minWidthDp = 64, maxWidthDp = null)
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .width(1.dp)
                        .height(18.dp)
                        .background(Color.White.copy(alpha = 0.18f)),
                )
                MobileChromeIcon(
                    icon = Icons.Rounded.ScreenRotation,
                    contentDescription = "切换竖屏",
                    subtleGlass = true,
                    visualSizeDp = 38,
                    touchSizeDp = 44,
                    iconSizeDp = 19,
                    onClick = { onToggleOrientation(); onUserInteraction() },
                )
            }
        }
        return
    }
    when (resolveMobilePortraitFeatureLayout(visibleFeatures.size)) {
        MobilePortraitFeatureLayout.SINGLE_ROW -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MobileOsdTransportGroup(isPlaying, hasNextEpisode, onTogglePlayPause, onQuickSeekDelta, onNextEpisode, onUserInteraction)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    visibleFeatures.firstOrNull()?.let { only ->
                        MobileCompactActionPill(feature = only, minWidthDp = 64, maxWidthDp = null)
                    }
                    MobileChromeIcon(
                        icon = Icons.Rounded.ScreenRotation,
                        contentDescription = "切换横屏",
                        subtleGlass = true,
                        visualSizeDp = 38,
                        touchSizeDp = 44,
                        iconSizeDp = 19,
                        onClick = { onToggleOrientation(); onUserInteraction() },
                    )
                }
            }
        }
        MobilePortraitFeatureLayout.CAPPED_ROW -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MobileOsdTransportGroup(isPlaying, hasNextEpisode, onTogglePlayPause, onQuickSeekDelta, onNextEpisode, onUserInteraction)
                MobileChromeIcon(
                    icon = Icons.Rounded.ScreenRotation,
                    contentDescription = "切换横屏",
                    subtleGlass = true,
                    visualSizeDp = 38,
                    touchSizeDp = 44,
                    iconSizeDp = 19,
                    onClick = { onToggleOrientation(); onUserInteraction() },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                visibleFeatures.forEach { feature ->
                    MobileCompactActionPill(
                        feature = feature,
                        minWidthDp = 70,
                        maxWidthDp = 92,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
        MobilePortraitFeatureLayout.GRID -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MobileOsdTransportGroup(isPlaying, hasNextEpisode, onTogglePlayPause, onQuickSeekDelta, onNextEpisode, onUserInteraction)
                MobileChromeIcon(
                    icon = Icons.Rounded.ScreenRotation,
                    contentDescription = "切换横屏",
                    subtleGlass = true,
                    visualSizeDp = 38,
                    touchSizeDp = 44,
                    iconSizeDp = 19,
                    onClick = { onToggleOrientation(); onUserInteraction() },
                )
            }
            val gridRows = if (visibleFeatures.size > 5) {
                visibleFeatures.chunked((visibleFeatures.size + 1) / 2)
            } else {
                listOf(visibleFeatures)
            }
            gridRows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rowItems.forEach { feature ->
                        MobileCompactPortraitCell(feature = feature, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
