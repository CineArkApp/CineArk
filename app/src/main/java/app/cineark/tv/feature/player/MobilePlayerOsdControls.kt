package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
import kotlin.math.roundToInt

@Composable
internal fun BoxScope.MobilePlayerOsdBottomConsole(
    controller: PlayerController,
    isLandscape: Boolean,
    isPlaying: Boolean,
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
    hasEpisodes: Boolean,
    hasNextEpisode: Boolean,
    danmakuSourceSetting: String,
    activeIntroPrompt: IntroSegment?,
    onUserInteraction: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onQuickSeekDelta: (Long) -> Unit,
    onNextEpisode: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onSkipIntro: (IntroSegment) -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?) -> Unit,
    onToggleOrientation: () -> Unit,
    onSetScrubbingPosMs: (Long?) -> Unit,
    onSetScrubLastPosMs: (Long) -> Unit,
    onSetTrackWidthPx: (Float) -> Unit,
    outerHPad: Dp,
    visibleFeatures: List<MobileOsdFeature>,
) {
        // 底部柔和暗场渐晕 + 单层紧凑磨砂控制台
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MobileBottomScrimBrush)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .navigationBarsPadding()
                .padding(horizontal = outerHPad)
                .padding(top = 18.dp, bottom = if (isLandscape) 12.dp else 14.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .then(if (isLandscape) Modifier.widthIn(max = 860.dp) else Modifier)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 悬空卫星胶囊：拖拽时间预览 / 跳过片头片尾
                if (scrubbingPosMs != null && duration > 0L) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .clip(MobilePillShape)
                            .background(MobileCapsuleGlassBrush)
                            .border(1.dp, ArkAccentGold.copy(alpha = 0.68f), MobilePillShape)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "${fmtMs(displayPos)} / ${fmtMs(duration)}",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 13.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = CineArkGoldLight,
                        )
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

                // 方案 A 核心：单层紧凑控制台（底色退暗，按键提亮加细白边）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MobileConsoleShapeCompact)
                        .background(MobileConsoleGlassBrushV2)
                        .border(1.dp, MobileConsoleRimV2, MobileConsoleShapeCompact)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onUserInteraction,
                        )
                        .padding(
                            horizontal = if (isLandscape) 12.dp else 10.dp,
                            vertical = 8.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 第 1 层：24dp 进度条热区（4dp 静息 / 7dp 拖拽）+ 11.5sp 等宽时间戳
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = fmtMs(displayPos),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.95f),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp)
                                .onSizeChanged { onSetTrackWidthPx(it.width.toFloat()) }
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        val dur = curDuration
                                        if (dur > 0L) {
                                            val target = resolveTouchScrubTargetMs(offset.x, trackWidthPx, dur)
                                            curPlayer?.seekTo(target)
                                            curOnUserInteraction()
                                        }
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { offset ->
                                            val dur = curDuration
                                            if (dur > 0L) {
                                                curOnScrubStateChange(true)
                                                val target = resolveTouchScrubTargetMs(offset.x, trackWidthPx, dur)
                                                onSetScrubLastPosMs(target)
                                                onSetScrubbingPosMs(target)
                                                curOnUserInteraction()
                                            }
                                        },
                                        onHorizontalDrag = { change, _ ->
                                            val dur = curDuration
                                            if (dur > 0L) {
                                                change.consume()
                                                val target = resolveTouchScrubTargetMs(change.position.x, trackWidthPx, dur)
                                                onSetScrubLastPosMs(target)
                                                onSetScrubbingPosMs(target)
                                                curOnUserInteraction()
                                            }
                                        },
                                        onDragEnd = {
                                            if (scrubbingPosMs != null) {
                                                curPlayer?.seekTo(scrubLastPosMs)
                                                onSetScrubbingPosMs(null)
                                                curOnScrubStateChange(false)
                                                curOnUserInteraction()
                                            }
                                        },
                                        onDragCancel = {
                                            onSetScrubbingPosMs(null)
                                            curOnScrubStateChange(false)
                                        },
                                    )
                                },
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            val frac = if (duration > 0L) (displayPos.toFloat() / duration).coerceIn(0f, 1f) else 0f
                            val bufFrac = if (duration > 0L) (bufferedPos.toFloat() / duration).coerceIn(frac, 1f) else 0f
                            val trackH = if (scrubbingPosMs != null) 7.dp else 4.dp
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(trackH)
                                    .clip(MobileTrackShape)
                                    .background(CineArkOnDark.copy(alpha = 0.22f)),
                            )
                            if (bufFrac > 0f) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(bufFrac)
                                        .height(trackH)
                                        .clip(MobileTrackShape)
                                        .background(CineArkOnDark.copy(alpha = 0.36f)),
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
                            val thumbSize = if (scrubbingPosMs != null) 18.dp else 13.dp
                            val thumbPx = with(LocalDensity.current) { thumbSize.toPx() }
                            val maxOffsetPx = (trackWidthPx - thumbPx).coerceAtLeast(0f)
                            Box(
                                Modifier
                                    .offset { IntOffset((maxOffsetPx * frac).roundToInt(), 0) }
                                    .size(thumbSize)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .border(2.dp, ArkAccentGold, CircleShape),
                            )
                        }
                        Text(
                            text = if (duration > 0L) "-${fmtMs(remainMs)}" else "--:--",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }

                    // 第 2 层：横屏单行舒展；竖屏按可见功能数自适应单行坍缩 / 限宽横排 / 等宽网格
                    if (isLandscape) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                MobilePlayPauseOrb(
                                    isPlaying = isPlaying,
                                    onClick = { onTogglePlayPause(); onUserInteraction() },
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.Replay10,
                                    contentDescription = "快退 10 秒",
                                    subtleGlass = true,
                                    visualSizeDp = 32,
                                    touchSizeDp = 40,
                                    iconSizeDp = 17,
                                    onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.Forward10,
                                    contentDescription = "快进 10 秒",
                                    subtleGlass = true,
                                    visualSizeDp = 32,
                                    touchSizeDp = 40,
                                    iconSizeDp = 17,
                                    onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
                                )
                                if (hasNextEpisode) {
                                    MobileChromeIcon(
                                        icon = Icons.Rounded.SkipNext,
                                        contentDescription = "下一集",
                                        subtleGlass = true,
                                        visualSizeDp = 32,
                                        touchSizeDp = 40,
                                        iconSizeDp = 17,
                                        onClick = { onNextEpisode(); onUserInteraction() },
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            ) {
                                visibleFeatures.forEach { feature ->
                                    MobileCompactActionPill(
                                        feature = feature,
                                        minWidthDp = 58,
                                        maxWidthDp = null,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 2.dp)
                                        .width(1.dp)
                                        .height(16.dp)
                                        .background(Color.White.copy(alpha = 0.18f)),
                                )
                                MobileChromeIcon(
                                    icon = Icons.Rounded.ScreenRotation,
                                    contentDescription = "切换竖屏",
                                    subtleGlass = true,
                                    visualSizeDp = 32,
                                    touchSizeDp = 38,
                                    iconSizeDp = 16,
                                    onClick = { onToggleOrientation(); onUserInteraction() },
                                )
                            }
                        }
                    } else {
                        when (resolveMobilePortraitFeatureLayout(visibleFeatures.size)) {
                            MobilePortraitFeatureLayout.SINGLE_ROW -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        MobilePlayPauseOrb(
                                            isPlaying = isPlaying,
                                            onClick = { onTogglePlayPause(); onUserInteraction() },
                                        )
                                        MobileChromeIcon(
                                            icon = Icons.Rounded.Replay10,
                                            contentDescription = "快退 10 秒",
                                            subtleGlass = true,
                                            visualSizeDp = 32,
                                            touchSizeDp = 40,
                                            iconSizeDp = 17,
                                            onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
                                        )
                                        MobileChromeIcon(
                                            icon = Icons.Rounded.Forward10,
                                            contentDescription = "快进 10 秒",
                                            subtleGlass = true,
                                            visualSizeDp = 32,
                                            touchSizeDp = 40,
                                            iconSizeDp = 17,
                                            onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
                                        )
                                        if (hasNextEpisode) {
                                            MobileChromeIcon(
                                                icon = Icons.Rounded.SkipNext,
                                                contentDescription = "下一集",
                                                subtleGlass = true,
                                                visualSizeDp = 32,
                                                touchSizeDp = 40,
                                                iconSizeDp = 17,
                                                onClick = { onNextEpisode(); onUserInteraction() },
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        visibleFeatures.firstOrNull()?.let { only ->
                                            MobileCompactActionPill(
                                                feature = only,
                                                minWidthDp = 58,
                                                maxWidthDp = null,
                                            )
                                        }
                                        MobileChromeIcon(
                                            icon = Icons.Rounded.ScreenRotation,
                                            contentDescription = "切换横屏",
                                            subtleGlass = true,
                                            visualSizeDp = 32,
                                            touchSizeDp = 38,
                                            iconSizeDp = 16,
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        MobilePlayPauseOrb(
                                            isPlaying = isPlaying,
                                            onClick = { onTogglePlayPause(); onUserInteraction() },
                                        )
                                        MobileChromeIcon(
                                            icon = Icons.Rounded.Replay10,
                                            contentDescription = "快退 10 秒",
                                            subtleGlass = true,
                                            visualSizeDp = 32,
                                            touchSizeDp = 40,
                                            iconSizeDp = 17,
                                            onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
                                        )
                                        MobileChromeIcon(
                                            icon = Icons.Rounded.Forward10,
                                            contentDescription = "快进 10 秒",
                                            subtleGlass = true,
                                            visualSizeDp = 32,
                                            touchSizeDp = 40,
                                            iconSizeDp = 17,
                                            onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
                                        )
                                        if (hasNextEpisode) {
                                            MobileChromeIcon(
                                                icon = Icons.Rounded.SkipNext,
                                                contentDescription = "下一集",
                                                subtleGlass = true,
                                                visualSizeDp = 32,
                                                touchSizeDp = 40,
                                                iconSizeDp = 17,
                                                onClick = { onNextEpisode(); onUserInteraction() },
                                            )
                                        }
                                    }
                                    MobileChromeIcon(
                                        icon = Icons.Rounded.ScreenRotation,
                                        contentDescription = "切换横屏",
                                        subtleGlass = true,
                                        visualSizeDp = 32,
                                        touchSizeDp = 38,
                                        iconSizeDp = 16,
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
                                            minWidthDp = 66,
                                            maxWidthDp = 84,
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        MobilePlayPauseOrb(
                                            isPlaying = isPlaying,
                                            onClick = { onTogglePlayPause(); onUserInteraction() },
                                        )
                                        MobileChromeIcon(
                                            icon = Icons.Rounded.Replay10,
                                            contentDescription = "快退 10 秒",
                                            subtleGlass = true,
                                            visualSizeDp = 32,
                                            touchSizeDp = 40,
                                            iconSizeDp = 17,
                                            onClick = { onQuickSeekDelta(-10_000L); onUserInteraction() },
                                        )
                                        MobileChromeIcon(
                                            icon = Icons.Rounded.Forward10,
                                            contentDescription = "快进 10 秒",
                                            subtleGlass = true,
                                            visualSizeDp = 32,
                                            touchSizeDp = 40,
                                            iconSizeDp = 17,
                                            onClick = { onQuickSeekDelta(10_000L); onUserInteraction() },
                                        )
                                        if (hasNextEpisode) {
                                            MobileChromeIcon(
                                                icon = Icons.Rounded.SkipNext,
                                                contentDescription = "下一集",
                                                subtleGlass = true,
                                                visualSizeDp = 32,
                                                touchSizeDp = 40,
                                                iconSizeDp = 17,
                                                onClick = { onNextEpisode(); onUserInteraction() },
                                            )
                                        }
                                    }
                                    MobileChromeIcon(
                                        icon = Icons.Rounded.ScreenRotation,
                                        contentDescription = "切换横屏",
                                        subtleGlass = true,
                                        visualSizeDp = 32,
                                        touchSizeDp = 38,
                                        iconSizeDp = 16,
                                        onClick = { onToggleOrientation(); onUserInteraction() },
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    visibleFeatures.forEach { feature ->
                                        MobileCompactPortraitCell(
                                            feature = feature,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

}
