package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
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
    profile: ArkUiProfile,
    isMobileTouch: Boolean,
    windowChrome: ArkWindowChrome,
    settings: AppSettingsStore.Settings,
    aspectMode: PlayerAspectMode,
    displayRateController: DisplayRefreshRateController?,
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
    onSetTouchScrubbing: (Boolean) -> Unit,
    onSetSeekOriginMs: (Long?) -> Unit,
    onSetSeekPreviewMs: (Long?) -> Unit,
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
) {
        if (isMobileTouch && !hasModalOverlay && !hasError && controller != null) {
            PlayerTouchGestureLayer(
                screenLocked = screenLocked,
                isPlaying = controller.playWhenReady && controller.playerError == null,
                positionMsProvider = { controller.player?.currentPosition?.coerceAtLeast(0L) ?: 0L },
                durationMsProvider = { controller.player?.duration?.coerceAtLeast(0L) ?: 0L },
                windowChrome = windowChrome,
                onToggleOsd = {
                    if (osdVisible) {
                        onSetOsdVisible(false)
                    } else {
                        onSetOsdVisible(true)
                        onBumpOsdHide()
                    }
                },
                onTapWhileLocked = {
                    onSetLockOverlayVisible(!lockOverlayVisible)
                    if (lockOverlayVisible) onBumpLockOverlay()
                },
                onTogglePlayPause = {
                    val p = controller.player ?: return@PlayerTouchGestureLayer
                    if (p.playWhenReady) p.pause() else p.play()
                },
                onQuickSeekDelta = { deltaMs ->
                    val p = controller.player ?: return@PlayerTouchGestureLayer
                    if (p.duration > 0L) {
                        val target = (p.currentPosition.coerceAtLeast(0L) + deltaMs).coerceIn(0L, p.duration)
                        p.seekTo(target)
                    }
                },
                onStartSpeedBoost = {
                    val cur = controller.playbackSpeed
                    onSetPreBoostSpeed(cur)
                    val boost = resolveTouchLongPressBoostSpeed(cur)
                    controller.setPlaybackSpeed(boost)
                    boost
                },
                onEndSpeedBoost = {
                    val prev = preBoostSpeed
                    onSetPreBoostSpeed(null)
                    if (prev != null) {
                        controller.setPlaybackSpeed(prev)
                    }
                },
                onTouchSeekPreview = { originMs, targetMs ->
                    onSetTouchScrubbing(true)
                    onSetOsdVisible(false)
                    onSetSeekOriginMs(originMs)
                    onSetSeekPreviewMs(targetMs)
                },
                onTouchSeekCommit = { targetMs ->
                    onSetTouchScrubbing(false)
                    controller.player?.seekTo(targetMs)
                    onSetSeekPreviewMs(null)
                    onSetSeekOriginMs(null)
                },
                onTouchSeekCancel = {
                    onSetTouchScrubbing(false)
                    onSetSeekPreviewMs(null)
                    onSetSeekOriginMs(null)
                },
            )
        }

        if (isMobileTouch && screenLocked) {
            MobilePlayerLockOverlay(
                visible = lockOverlayVisible,
                onUnlock = {
                    onSetScreenLocked(false)
                    onSetLockOverlayVisible(false)
                    onShowToast("已解锁屏幕")
                },
                modifier = Modifier.align(Alignment.TopStart),
            )
        }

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
            PlayerLoadingOverlay(
                title = displayTitle,
                subtitle = if (isInitialLoad) "加载视频流…" else "缓冲中…",
                backdropUrl = session.item.backdropUrl,
                fullCover = isInitialLoad,
            )
        }

        // 纯净暂停态：居中矢量暂停圆徽 + 底部极简非抢焦进度细条（仅 TV / 非触屏模式展示）
        AnimatedVisibility(
            visible = !isMobileTouch && isPaused && seekPreviewMs == null && !osdVisible && !hasModalOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(CineArkGlassFillStrong)
                        .border(1.5.dp, CineArkGlassBorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = "已暂停",
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
                MinimalPauseBar(
                    title = displayTitle,
                    positionMs = player?.currentPosition?.coerceAtLeast(0L) ?: 0L,
                    durationMs = player?.duration?.coerceAtLeast(0L) ?: 0L,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        // 顶部居中状态短提示（刷新率同步等待 / 画幅切换等）
        val topBannerText = displayRateController?.syncNoticeText ?: statusToast
        AnimatedVisibility(
            visible = topBannerText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(if (isMobileTouch) Modifier.displayCutoutPadding() else Modifier)
                .padding(top = if (isMobileTouch) 18.dp else 34.dp),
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
                .then(if (isMobileTouch) Modifier.navigationBarsPadding() else Modifier)
                .padding(bottom = if (isMobileTouch) 28.dp else 52.dp),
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

        // 左上角播放信息 HUD（↑ 键或移动端顶栏信息按钮呼出）
        AnimatedVisibility(
            visible = showInfoHud && controller != null && !hasError,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .then(
                    if (isMobileTouch) {
                        Modifier
                            .displayCutoutPadding()
                            .padding(start = 18.dp, top = 74.dp, end = 18.dp)
                    } else {
                        Modifier.padding(start = 36.dp, top = 28.dp)
                    },
                ),
        ) {
            if (controller != null) {
                PlayerInfoHud(
                    title = displayTitle,
                    controller = controller,
                    aspectMode = aspectMode,
                    displayRefreshRateHz = displayRateController?.currentDisplayRefreshRateHz ?: 0f,
                    isMobileTouch = isMobileTouch,
                    onDismiss = { onSetShowInfoHud(false) },
                    session = session,
                )
            }
        }

        // 快进/快退预览 HUD（支持 Trickplay / BIF / 章节缩略图 + 长按加速）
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
                delayLabel = when {
                    isTouchScrubbing -> "松手立即跳转"
                    settings.seekDelaySec <= 0 -> "已跳转"
                    profile.isTv -> "确定立即跳 · ${settings.seekDelaySec}s 自动跳 · 返回取消"
                    else -> ""
                },
                introSegments = if (settings.markIntroOnBar) controller?.introSegments.orEmpty() else emptyList(),
                previewBitmap = previewBitmap,
                isMobileTouch = isMobileTouch,
            )
        }

        // 「仅提示」跳过片头/片尾浮动胶囊（自动获焦：文案仅显示“跳过片头”/“跳过片尾”；确定跳过、↓ 开控制栏、←→ 快进退、↑ HUD、返回收起）
        if (showSkipPill && promptSeg != null) {
            val isOp = promptSeg.kind == IntroKind.OP
            val skipLabel = resolveSkipSegmentLabel(promptSeg.kind)
            SkipIntroFloatingPill(
                label = skipLabel,
                focusRequester = skipIntroFocusRequester,
                onClick = {
                    player?.seekTo(promptSeg.endMs)
                    onShowToast(if (isOp) "已跳过片头" else "已跳过片尾")
                    runCatching { videoFocusRequester.requestFocus() }
                },
                onDismiss = {
                    onDismissSkipSegment(promptSegKey)
                    doubleBackGuard.reset()
                    runCatching { videoFocusRequester.requestFocus() }
                },
                onOpenOsd = {
                    onSetSeekPreviewMs(null)
                    onSetSeekOriginMs(null)
                    onSetOsdVisible(true)
                    onBumpOsdHide()
                },
                onToggleHud = { onSetShowInfoHud(!showInfoHud) },
                onSeekStep = onTriggerSeekStep,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (isMobileTouch) Modifier.displayCutoutPadding().navigationBarsPadding() else Modifier)
                    .padding(
                        end = if (isMobileTouch) 20.dp else 44.dp,
                        bottom = if (isMobileTouch) 92.dp else 44.dp,
                    ),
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
                    .then(if (isMobileTouch) Modifier.displayCutoutPadding().navigationBarsPadding() else Modifier)
                    .padding(
                        end = if (isMobileTouch) 20.dp else 44.dp,
                        bottom = if (isMobileTouch) 24.dp else 44.dp,
                    ),
            )
        }

}
