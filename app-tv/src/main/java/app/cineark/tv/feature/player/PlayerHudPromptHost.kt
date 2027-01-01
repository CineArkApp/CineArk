package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.server.IntroSegment
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.settings.TvSettings
import app.cineark.tv.feature.state.PlayerSession

@Composable
internal fun BoxScope.PlayerHudPromptHost(
    session: PlayerSession,
    controller: PlayerController?,
    player: androidx.media3.exoplayer.ExoPlayer?,
    displayTitle: String,
    settings: AppSettingsStore.Settings,
    tvSettings: TvSettings,
    aspectMode: PlayerAspectMode,
    displayRateController: PlayerDisplaySync?,
    statusToast: String?,
    exitHintVisible: Boolean,
    hasModalOverlay: Boolean,
    hasError: Boolean,
    isPaused: Boolean,
    showInfoHud: Boolean,
    osdVisible: Boolean,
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
    onClearSeekPreview: () -> Unit,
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
    PlaybackInteraction(
        player = player,
        displayTitle = displayTitle,
        hasModalOverlay = hasModalOverlay,
        isPaused = isPaused,
        osdVisible = osdVisible,
        seekPreviewMs = seekPreviewMs,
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
        if (isInitialLoad || (!hasModalOverlay && seekPreviewMs == null)) {
            PlayerLoadingOverlay(
                title = displayTitle,
                subtitle = if (isInitialLoad) "加载视频流…" else "缓冲中…",
                backdropUrl = session.item.backdropUrl,
                fullCover = isInitialLoad,
            )
        }
    }

    // 顶部状态短提示（刷新率同步等待 / 画幅切换等）：当左上角播放信息 HUD 展开时自动右移避让，防止与 HUD 边缘叠压。
    val topBannerText = displayRateController?.syncNoticeText ?: statusToast
    val hudActive = showInfoHud && !hasModalOverlay && controller != null && !hasError
    AnimatedVisibility(
        visible = topBannerText != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(if (hudActive) Alignment.TopEnd else Alignment.TopCenter)
            .padding(top = 34.dp, end = if (hudActive) 36.dp else 0.dp),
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

    // 双击返回防误触轻提示胶囊（暂停态自动抬升至极简暂停条上方，避免撞到长片名）
    AnimatedVisibility(
        visible = exitHintVisible && !hasModalOverlay,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = if (isPaused) 112.dp else 52.dp),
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

    // 左上角播放信息 HUD（↑ 键呼出；打开底部选集/章节抽屉或右侧 Bento 面板时自动暂隐避让，显示底栏 OSD 时底部留出避让区）
    AnimatedVisibility(
        visible = hudActive,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(start = 36.dp, top = 22.dp, bottom = if (osdVisible) 142.dp else 22.dp),
    ) {
        if (controller != null) {
            PlayerInfoHud(
                title = displayTitle,
                controller = controller,
                aspectMode = aspectMode,
                displayRefreshRateHz = displayRateController?.currentDisplayRefreshRateHz ?: 0f,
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
            delayLabel = if (tvSettings.seekDelaySec <= 0) "已跳转" else "确定跳转 · ${tvSettings.seekDelaySec}s 自动跳 · 返回取消",
            introSegments = if (settings.markIntroOnBar) controller?.introSegments.orEmpty() else emptyList(),
            previewBitmap = previewBitmap,
            chapters = session.item.chapters,
        )
    }

    // 「仅提示」跳过片头/片尾浮动胶囊（自动获焦）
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
                onClearSeekPreview()
                onSetOsdVisible(true)
                onBumpOsdHide()
            },
            onToggleHud = { onSetShowInfoHud(!showInfoHud) },
            onSeekStep = onTriggerSeekStep,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 44.dp, bottom = 44.dp),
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
                .padding(end = 44.dp, bottom = 44.dp),
        )
    }
}
