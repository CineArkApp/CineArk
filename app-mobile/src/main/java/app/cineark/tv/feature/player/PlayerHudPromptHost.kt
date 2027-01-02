package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.platform.ArkWindowChrome
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.PlayerSession

@Composable
internal fun BoxScope.PlayerHudPromptHost(
    session: PlayerSession,
    controller: PlayerController?,
    player: androidx.media3.exoplayer.ExoPlayer?,
    displayTitle: String,
    windowChrome: ArkWindowChrome,
    settings: AppSettingsStore.Settings,
    aspectMode: PlayerAspectMode,
    statusToast: String?,
    exitHintVisible: Boolean,
    hasModalOverlay: Boolean,
    hasError: Boolean,
    isPaused: Boolean,
    showInfoHud: Boolean,
    osdVisible: Boolean,
    screenLocked: Boolean,
    lockOverlayVisible: Boolean,
    preBoostSpeed: Float?,
    playbackIdentity: PlaybackSeekIdentity?,
    isTouchScrubbing: Boolean,
    seekOriginMs: Long?,
    seekPreviewMs: Long?,
    previewBitmap: ImageBitmap?,
    showSkipPill: Boolean,
    promptSeg: IntroSegment?,
    promptSegKey: String?,
    skipIntroFocusRequester: FocusRequester,
    videoFocusRequester: FocusRequester,
    doubleBackGuard: DoubleBackExitGuard,
    showAutoNextCard: Boolean,
    nextEpisode: LibraryItem?,
    autoNextCountdownSec: Int?,
    onSetOsdVisible: (Boolean) -> Unit,
    onBumpOsdHide: () -> Unit,
    onSetLockOverlayVisible: (Boolean) -> Unit,
    onBumpLockOverlay: () -> Unit,
    onSetPreBoostSpeed: (Float?) -> Unit,
    onTouchSeekPreview: (PlaybackSeekIdentity?, Long, Long) -> Unit,
    onTouchSeekCommit: (PlaybackSeekIdentity?, Long) -> Unit,
    onTouchSeekCancel: (PlaybackSeekIdentity?) -> Unit,
    onClearSeekPreview: () -> Unit,
    onSetScreenLocked: (Boolean) -> Unit,
    onSetShowInfoHud: (Boolean) -> Unit,
    onShowToast: (String) -> Unit,
    onDismissSkipSegment: (String?) -> Unit,
    onCancelAutoNextForItem: () -> Unit,
    onTriggerSeekStep: (Int) -> Unit,
    onSelectEpisode: (LibraryItem) -> Unit,
    onRetryPlayback: (Boolean) -> Unit,
    onCancelAutoNext: (String) -> Unit,
    onBack: () -> Unit,
    onPinchAspectMode: ((PlayerAspectMode) -> Unit)? = null,
) {
        var centerGestureHudActive by remember { mutableStateOf(false) }
        PlaybackInteraction(
            controller, player, displayTitle, windowChrome,
            hasModalOverlay, hasError, isPaused, osdVisible,
            screenLocked, lockOverlayVisible, preBoostSpeed, playbackIdentity,
            seekPreviewMs, onSetOsdVisible, onBumpOsdHide, onSetLockOverlayVisible,
            onBumpLockOverlay, onSetPreBoostSpeed, onTouchSeekPreview, onTouchSeekCommit,
            onTouchSeekCancel, onSetScreenLocked, onShowToast,
            aspectMode = aspectMode,
            onPinchAspectMode = onPinchAspectMode,
            onCenterGestureHudActiveChange = { centerGestureHudActive = it },
        )

        val err = controller?.playerError ?: session.setupError
        if (err != null) {
            PlayerErrorOverlay(
                errorMessage = err,
                onRetry = { onRetryPlayback(false) },
                onRetryFfmpeg = { onRetryPlayback(true) },
                onBack = onBack,
                modifier = Modifier.align(Alignment.Center),
            )
        } else if (controller == null || controller.isBuffering) {
            val isInitialLoad = controller == null || controller.mediaStats.videoWidth == 0
            val suppressMidStreamPill = !isInitialLoad && (centerGestureHudActive || isTouchScrubbing || seekPreviewMs != null)
            if (!suppressMidStreamPill) {
                PlayerLoadingOverlay(
                    title = displayTitle,
                    subtitle = if (isInitialLoad) "加载视频流…" else "缓冲中…",
                    backdropUrl = session.item.backdropUrl,
                    fullCover = isInitialLoad,
                    avoidCenterControl = !isInitialLoad && osdVisible && isPaused,
                )
            }
        }

        // 顶部状态短提示（横屏展开左上角播放信息 HUD 时右移避让，防止叠压）
        val profile = LocalArkUiProfile.current
        val displayOutputInfo = rememberMobileDisplayOutputInfo()
        val infoHudActive = showInfoHud && controller != null && !hasError
        val topBannerText = statusToast
        val topBannerAlign = if (infoHudActive && profile.isLandscape) Alignment.TopEnd else Alignment.TopCenter
        AnimatedVisibility(
            visible = topBannerText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(topBannerAlign)
                .displayCutoutPadding()
                .padding(top = 18.dp, end = if (topBannerAlign == Alignment.TopEnd) 18.dp else 0.dp),
        ) {
            Box(
                Modifier
                    .clip(PlayerPillShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorder, PlayerPillShape)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                Text(topBannerText.orEmpty(), style = MaterialTheme.typography.labelLarge, color = OsdTextPrimary)
            }
        }

        // 双击返回防误触轻提示胶囊
        AnimatedVisibility(
            visible = exitHintVisible && !hasModalOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
        ) {
            Box(
                Modifier
                    .clip(PlayerPillShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorderStrong, PlayerPillShape)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text(
                    "再按一次返回退出",
                    style = MaterialTheme.typography.labelLarge,
                    color = OsdTextPrimary,
                )
            }
        }

        // 左上角 0dp 贴边播放信息 HUD：玻璃底直接延展到 x=0/y=0，挖孔安全区位于卡片内部；顶栏 OSD 展开时平滑下移至顶栏下方避让，并按导航栏 inset 动态对齐底栏滑块上方。
        val infoHudTopOffset by animateDpAsState(
            targetValue = when {
                !osdVisible -> 0.dp
                profile.isLandscape -> 64.dp
                else -> 88.dp
            },
            animationSpec = tween(durationMillis = 160),
            label = "mobileInfoHudTopOffset",
        )
        AnimatedVisibility(
            visible = infoHudActive,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .then(
                    if (osdVisible) {
                        Modifier
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    } else Modifier,
                )
                .padding(
                    top = infoHudTopOffset,
                    end = 12.dp,
                    bottom = when {
                        !osdVisible -> 8.dp
                        profile.isLandscape -> 94.dp
                        else -> 96.dp
                    },
                ),
        ) {
            if (controller != null) {
                PlayerInfoHud(
                    controller = controller,
                    displayOutputInfo = displayOutputInfo,
                    isFlushTop = !osdVisible,
                    onDismiss = { onSetShowInfoHud(false) },
                    session = session,
                )
            }
        }

        // 快进/快退预览 HUD
        val preview = seekPreviewMs
        if (preview != null && player != null) {
            val curPos = player.currentPosition.coerceAtLeast(0L)
            val totalDur = player.duration.coerceAtLeast(1L)
            val delta = preview - (seekOriginMs ?: curPos)
            SeekPreviewHud(
                currentPosMs = curPos,
                previewPosMs = preview,
                totalDurMs = totalDur,
                deltaMs = delta,
                delayLabel = if (isTouchScrubbing) "松手立即跳转" else "",
                introSegments = if (settings.markIntroOnBar) controller?.introSegments.orEmpty() else emptyList(),
                previewBitmap = previewBitmap,
                chapters = session.item.chapters,
            )
        }

        // 「仅提示」跳过片头/片尾浮动胶囊
        if (showSkipPill && promptSeg != null) {
            val isOp = promptSeg.kind == IntroKind.OP
            val skipLabel = resolveSkipSegmentLabel(promptSeg.kind)
            SkipIntroFloatingPill(
                label = skipLabel,
                focusRequester = skipIntroFocusRequester,
                onClick = {
                    player?.seekTo(promptSeg.endMs)
                    onShowToast(if (isOp) "已跳过片头" else "已跳过片尾")
                },
                onDismiss = {
                    onDismissSkipSegment(promptSegKey)
                    doubleBackGuard.reset()
                },
                onOpenOsd = {
                    onClearSeekPreview()
                    onSetOsdVisible(true)
                    onBumpOsdHide()
                },
                onToggleHud = { onSetShowInfoHud(!showInfoHud) },
                onSeekStep = onTriggerSeekStep,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .displayCutoutPadding()
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 92.dp),
            )
        }

        // 末尾 15s 下一集倒计时卡片
        if (showAutoNextCard && nextEpisode != null) {
            NextEpisodeCountdownCard(
                nextEpisode = nextEpisode,
                countdownSec = autoNextCountdownSec ?: 15,
                onPlayNow = { onSelectEpisode(nextEpisode) },
                onCancel = {
                    onCancelAutoNextForItem()
                    onCancelAutoNext(session.item.id)
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .displayCutoutPadding()
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 24.dp),
            )
        }

}
