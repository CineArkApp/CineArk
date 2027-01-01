package app.cineark.tv.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.MediaChapter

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
    previewBitmap: ImageBitmap? = null,
    chapters: List<MediaChapter> = emptyList(),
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
    playbackIdentity: PlaybackSeekIdentity? = null,
    playbackIdentityProvider: () -> PlaybackSeekIdentity? = { playbackIdentity },
) {
    // 底部柔和暗场渐晕（无外层漂浮硬框，与画面自然衔接不漏底边视频缝隙）
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(MobileBottomScrimBrush)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .navigationBarsPadding()
            .padding(horizontal = outerHPad)
            .padding(top = 24.dp, bottom = if (isLandscape) 12.dp else 22.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .then(if (isLandscape) Modifier.widthIn(max = 880.dp) else Modifier)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MobileOsdFloatingPills(
                scrubbingPosMs = scrubbingPosMs,
                displayPos = displayPos,
                duration = duration,
                activeIntroPrompt = activeIntroPrompt,
                previewBitmap = previewBitmap,
                chapters = chapters,
                onSkipIntro = onSkipIntro,
            )

            // 影院无框控制台：直接承载在底部渐晕上，彻底消除框套框的线框堆叠感
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onUserInteraction,
                    )
                    .padding(horizontal = if (isLandscape) 6.dp else 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(if (isLandscape) 6.dp else 8.dp),
            ) {
                MobileOsdScrubBarRow(
                    controller = controller,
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
                    playbackIdentity = playbackIdentity,
                    playbackIdentityProvider = playbackIdentityProvider,
                    markIntroOnBar = markIntroOnBar,
                    chapters = chapters,
                    onSetScrubbingPosMs = onSetScrubbingPosMs,
                    onSetScrubLastPosMs = onSetScrubLastPosMs,
                    onSetTrackWidthPx = onSetTrackWidthPx,
                )
                MobileOsdActionControlsSection(
                    isLandscape = isLandscape,
                    isPlaying = isPlaying,
                    hasNextEpisode = hasNextEpisode,
                    visibleFeatures = visibleFeatures,
                    onUserInteraction = onUserInteraction,
                    onTogglePlayPause = onTogglePlayPause,
                    onQuickSeekDelta = onQuickSeekDelta,
                    onNextEpisode = onNextEpisode,
                    onToggleOrientation = onToggleOrientation,
                )
            }
        }
    }
}
