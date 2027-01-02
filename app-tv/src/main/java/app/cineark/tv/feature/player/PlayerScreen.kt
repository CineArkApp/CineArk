package app.cineark.tv.feature.player

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.platform.LocalArkWindowChrome
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.settings.rememberTvSettings
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient

internal fun shouldShowTvInfoHud(
    showInfoHud: Boolean,
    hasController: Boolean,
    hasError: Boolean,
): Boolean = showInfoHud && hasController && !hasError

/**
 * CineArk 播放页 V2（直觉化电视遥控交互 + 分段快翻选集 + 四标签融合侧边栏）：
 * - OK 确认键：纯净播放 / 暂停（居中矢量圆徽 + 极简不抢焦底条，绝不乱弹 6 颗按钮！）
 * - ← / → 左右键：轻按 15s 即调即走（松手 0.85s 自动跳转），长按自动加速（15s → 30s → 60s）
 * - ↓ 下键（第 1 下）：呼出紧凑 6 颗图文胶囊底部播控栏（选集/字幕/音轨/弹幕/倍速/更多设置）
 * - ↓ 下键（第 2 下）：展开「多季 + 分段区间 + 剧照/数字网格双视图」选集抽屉
 * - ↑ 上键（净画面）：呼出/关闭左上角播放信息 HUD
 * - 右侧统一四标签侧边栏（字幕 | 音轨 | 弹幕 | 设置）：顶部一键零退回连切，列表左键快捷收起
 * - 净画面 BACK：2 秒双击返回防误触退出（设置页签可关），精准回到详情页
 */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun PlayerScreen(
    session: PlayerSession?,
    modifier: Modifier = Modifier,
    controller: PlayerController? = null,
    settingsStore: AppSettingsStore? = null,
    httpClient: OkHttpClient? = null,
    episodes: List<LibraryItem> = emptyList(),
    seasons: List<LibraryItem> = emptyList(),
    selectedSeasonId: String? = null,
    onSelectSeason: (String) -> Unit = {},
    onSelectEpisode: (LibraryItem) -> Unit = {},
    onSwitchVersion: (MediaVersion) -> Unit = {},
    onRetryPlayback: (Boolean) -> Unit = {},
    onCancelAutoNext: (String) -> Unit = {},
    onMarkIntroStart: (LibraryItem, Long, Long) -> Unit = { _, _, _ -> },
    onMarkIntroEnd: (LibraryItem, Long, Long) -> Unit = { _, _, _ -> },
    onMarkOutroStart: (LibraryItem, Long, Long) -> Unit = { _, _, _ -> },
    onClearIntroMark: (LibraryItem, Long) -> Unit = { _, _ -> },
    onOpenItemDetails: (() -> Unit)? = null,
    onBack: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val windowChrome = LocalArkWindowChrome.current
    val fallbackSettings = remember { MutableStateFlow(AppSettingsStore.Settings()) }
    val settings by (settingsStore?.state ?: fallbackSettings).collectAsState()
    val tvSettings = rememberTvSettings(settingsStore)

    val ui = remember { PlayerOverlayUiState() }
    val latestSession by rememberUpdatedState(session)
    val latestController by rememberUpdatedState(controller)
    val latestTvSettings by rememberUpdatedState(tvSettings)
    val currentPlaybackIdentity = resolvePlaybackSeekIdentity(session, controller)
    val activeSeekPreviewMs = ui.activeSeekPreviewMs(currentPlaybackIdentity)
    val activeSeekOriginMs = ui.activeSeekOriginMs(currentPlaybackIdentity)
    var autoNextCancelledForId by remember(session?.item?.id) { mutableStateOf(false) }
    var dismissedSkipSegmentKey by remember(session?.item?.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(currentPlaybackIdentity) {
        ui.resetSeekStateForIdentityChange(currentPlaybackIdentity)
        ui.chapterDrawerVisible = false
        ui.episodeDrawerVisible = false
        ui.returnToOsdOnOverlayClose = false
        ui.osdRestoreFocusTarget = null
    }

    LaunchedEffect(controller, ui.canvasSize) {
        if (ui.canvasSize.width > 0 && ui.canvasSize.height > 0) {
            controller?.setCanvasSize(ui.canvasSize.width, ui.canvasSize.height)
        }
    }

    LaunchedEffect(controller, controller?.aspectMode) {
        if (controller != null) {
            ui.aspectMode = controller.aspectMode
        }
    }

    val isPaused = controller != null &&
        !controller.playWhenReady &&
        !controller.isWaitingForDisplaySync &&
        controller.playerError == null
    val hasError = controller?.playerError != null || session?.setupError != null
    val hasModalOverlay = ui.hasModalOverlay || hasError
    val nextEpisode = remember(episodes, session?.item?.id) {
        val curId = session?.item?.id ?: return@remember null
        val idx = episodes.indexOfFirst { it.id == curId }
        if (idx >= 0 && idx + 1 < episodes.size) episodes[idx + 1] else null
    }

    val displayRateController = rememberPlayerDisplayRateController(controller, session, tvSettings)
    val seekThumbnailSession = rememberSeekThumbnailSession(session, httpClient)
    val previewBitmap = rememberSeekPreviewBitmap(seekThumbnailSession, activeSeekPreviewMs)
    val player = controller?.player
    val isBuffering = controller == null || controller.isBuffering
    val promptSeg = controller?.activeIntroSegment
    val promptSegKey = promptSeg?.let { "${it.kind}:${it.startMs}:${it.endMs}" }
    LaunchedEffect(promptSegKey) {
        if (promptSegKey == null) dismissedSkipSegmentKey = null
    }
    val autoNextCountdownSec by rememberAutoNextCountdownSec(
        player, nextEpisode, autoNextCancelledForId, isPaused, ui.osdVisible, hasModalOverlay, activeSeekPreviewMs,
    )
    val showAutoNextCard = autoNextCountdownSec != null && nextEpisode != null
    val showSkipPill = shouldShowSkipIntroPill(
        promptSeg = promptSeg,
        introSkipBehavior = settings.introSkipBehavior,
        skipIntro = settings.skipIntro,
        skipOutro = settings.skipOutro,
        isPaused = isPaused,
        isBuffering = isBuffering,
        seekPreviewActive = activeSeekPreviewMs != null,
        osdVisible = ui.osdVisible,
        hasModalOverlay = hasModalOverlay,
        showAutoNextCard = showAutoNextCard,
        dismissedKey = dismissedSkipSegmentKey,
    )

    val videoFocusRequester = remember { FocusRequester() }
    val skipIntroFocusRequester = remember { FocusRequester() }
    val clearSeekBeforeTransition: () -> Unit = {
        ui.clearSeekPreview()
    }
    val handleSelectEpisode: (LibraryItem) -> Unit = { next ->
        clearSeekBeforeTransition()
        onSelectEpisode(next)
    }
    val handleSwitchVersion: (MediaVersion) -> Unit = { version ->
        clearSeekBeforeTransition()
        onSwitchVersion(version)
    }
    val handleRetryPlayback: (Boolean) -> Unit = { preferFfmpeg ->
        clearSeekBeforeTransition()
        onRetryPlayback(preferFfmpeg)
    }
    val triggerSeekStep: (Int) -> Unit = { dir ->
        val liveCtrl = latestController
        ui.triggerSeekStep(
            dir = dir,
            controller = liveCtrl,
            tvSettings = latestTvSettings,
            playbackIdentity = resolvePlaybackSeekIdentity(latestSession, liveCtrl),
        )
    }
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val handleBack: () -> Unit = {
        ui.handleBack(
            settings = settings,
            showSkipPill = showSkipPill,
            showAutoNextCard = showAutoNextCard,
            promptSegKey = promptSegKey,
            videoFocusRequester = videoFocusRequester,
            onDismissAutoNext = {
                autoNextCancelledForId = true
                session?.item?.id?.let(onCancelAutoNext)
            },
            onDismissSkipPrompt = { dismissedSkipSegmentKey = it },
            onBack = onBack,
            currentPlaybackIdentity = currentPlaybackIdentity,
        )
    }

    ArkBackHandler(enabled = true) { handleBack() }

    PlayerTimersAndChromeEffects(
        session = session, windowChrome = windowChrome,
        isPaused = isPaused, isBuffering = isBuffering,
        osdVisible = ui.osdVisible, osdHideTick = ui.osdHideTick, hasModalOverlay = hasModalOverlay,
        currentPlaybackIdentity = currentPlaybackIdentity,
        seekPreviewIdentity = ui.seekPreviewIdentity,
        seekPreviewMs = activeSeekPreviewMs, seekPreviewTick = ui.seekPreviewTick,
        seekDelaySec = tvSettings.seekDelaySec,
        statusToast = ui.statusToast, statusToastTick = ui.statusToastTick,
        exitHintVisible = ui.exitHintVisible, exitHintTick = ui.exitHintTick, showSkipPill = showSkipPill,
        promptSegKey = promptSegKey, showAutoNextCard = showAutoNextCard,
        skipIntroFocusRequester = skipIntroFocusRequester, videoFocusRequester = videoFocusRequester,
        onCommitSeekPreview = { capturedIdentity, targetMs ->
            ui.commitPendingSeekIfValid(
                expectedIdentity = capturedIdentity,
                expectedTargetMs = targetMs,
                currentIdentityProvider = { resolvePlaybackSeekIdentity(latestSession, latestController) },
                controller = latestController,
            )
        },
        onClearStatusToast = { ui.statusToast = null },
        onHideExitHint = { ui.exitHintVisible = false },
        onHideOsd = { ui.osdVisible = false },
    )

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged {
                ui.canvasSize = it
                controller?.setCanvasSize(it.width, it.height)
            }
            .onPreviewKeyEvent { event ->
                handlePlayerGlobalKeyEvent(
                    event = event,
                    controller = controller,
                    displayRateController = displayRateController,
                    episodeDrawerVisible = ui.episodeDrawerVisible || ui.chapterDrawerVisible,
                    nextEpisode = nextEpisode,
                    episodes = episodes,
                    currentItemId = session?.item?.id,
                    panelOpen = ui.panel != null,
                    hasError = hasError,
                    onHandleBack = { backDispatcher?.onBackPressed() ?: handleBack() },
                    onTriggerSeekStep = triggerSeekStep,
                    onSelectEpisode = handleSelectEpisode,
                    onClosePanel = { ui.resetPanelState() },
                    onOpenPlaybackPanel = {
                        if (controller != null && !hasError) ui.openPanel(OsdPanel.PLAYBACK, null, false, null)
                    },
                    onToggleInfoHud = { ui.showInfoHud = !ui.showInfoHud },
                )
            },
    ) {
        if (session == null) {
            PlayerLoadingOverlay(title = "准备播放", subtitle = "请稍候…", backdropUrl = null, fullCover = true)
            return@Box
        }

        val displayTitle = remember(session.item) { formatPlayerDisplayTitle(session.item) }
        PlayerVideoSurfaceHost(
            controller = controller, player = player, settings = settings, aspectMode = ui.aspectMode,
            displayRateController = displayRateController, episodeDrawerVisible = ui.episodeDrawerVisible || ui.chapterDrawerVisible,
            osdVisible = ui.osdVisible, hasModalOverlay = hasModalOverlay || showAutoNextCard, isPaused = isPaused,
            seekPreviewMs = activeSeekPreviewMs, videoFocusRequester = videoFocusRequester,
            onTryCommitSeekPreview = {
                val liveIdentity = resolvePlaybackSeekIdentity(latestSession, latestController)
                ui.commitPendingSeekIfValid(
                    expectedIdentity = liveIdentity,
                    expectedTargetMs = null,
                    currentIdentityProvider = { resolvePlaybackSeekIdentity(latestSession, latestController) },
                    controller = latestController,
                )
            },
            onShowOsdFromVideo = { ui.showOsdFromVideo() },
            onToggleInfoHud = { ui.showInfoHud = !ui.showInfoHud },
            onTriggerSeekStep = triggerSeekStep,
        )

        if (!isPaused || ui.panel == OsdPanel.DANMAKU) {
            controller?.let { DanmakuOverlay(it) }
        }

        PlayerHudPromptHost(
            session = session, controller = controller, player = player, displayTitle = displayTitle,
            settings = settings, tvSettings = tvSettings,
            aspectMode = ui.aspectMode, displayRateController = displayRateController, statusToast = ui.statusToast,
            exitHintVisible = ui.exitHintVisible, hasModalOverlay = hasModalOverlay, panelOpen = ui.panel != null, hasError = hasError,
            isPaused = isPaused, showInfoHud = ui.showInfoHud, osdVisible = ui.osdVisible,
            seekOriginMs = activeSeekOriginMs, seekPreviewMs = activeSeekPreviewMs,
            previewBitmap = previewBitmap, showSkipPill = showSkipPill, promptSeg = promptSeg,
            promptSegKey = promptSegKey, skipIntroFocusRequester = skipIntroFocusRequester,
            videoFocusRequester = videoFocusRequester, doubleBackGuard = ui.doubleBackGuard,
            showAutoNextCard = showAutoNextCard, nextEpisode = nextEpisode, autoNextCountdownSec = autoNextCountdownSec,
            onSetOsdVisible = { ui.osdVisible = it }, onBumpOsdHide = { ui.osdHideTick += 1 },
            onClearSeekPreview = { ui.clearSeekPreview() },
            onSetShowInfoHud = { ui.showInfoHud = it },
            onShowToast = ui::showToast, onDismissSkipSegment = { dismissedSkipSegmentKey = it },
            onCancelAutoNextForItem = { autoNextCancelledForId = true },
            onTriggerSeekStep = triggerSeekStep, onSelectEpisode = handleSelectEpisode,
            onRetryPlayback = handleRetryPlayback, onCancelAutoNext = onCancelAutoNext, onBack = onBack,
        )
        PlayerPanelHost(
            session = session, controller = controller, player = player, displayTitle = displayTitle,
            profile = profile, settings = settings, tvSettings = tvSettings,
            settingsStore = settingsStore, aspectMode = ui.aspectMode, showInfoHud = ui.showInfoHud,
            osdVisible = ui.osdVisible, seekPreviewMs = activeSeekPreviewMs, hasModalOverlay = hasModalOverlay,
            episodes = episodes, seasons = seasons, selectedSeasonId = selectedSeasonId,
            promptSeg = promptSeg,
            episodeDrawerVisible = ui.episodeDrawerVisible,
            chapterDrawerVisible = ui.chapterDrawerVisible,
            seekThumbnailSession = seekThumbnailSession,
            episodeViewMode = ui.episodeViewMode,
            panel = ui.panel, panelSubRoute = ui.panelSubRoute,
            panelOpenedDirectlyToSub = ui.panelOpenedDirectlyToSub,
            returnToOsdOnOverlayClose = ui.returnToOsdOnOverlayClose,
            osdRestoreFocusTarget = ui.osdRestoreFocusTarget,
            onBumpOsdHide = { ui.osdHideTick += 1 },
            onSetOsdVisible = { ui.osdVisible = it },
            onSetEpisodeDrawerVisible = { ui.episodeDrawerVisible = it },
            onSetChapterDrawerVisible = { ui.chapterDrawerVisible = it },
            onSetEpisodeViewMode = { ui.episodeViewMode = it },
            onSetPanel = { ui.panel = it }, onSetPanelSubRoute = { ui.panelSubRoute = it },
            onSetPanelOpenedDirectlyToSub = { ui.panelOpenedDirectlyToSub = it },
            onSetReturnToOsd = { ui.returnToOsdOnOverlayClose = it },
            onSetOsdRestoreFocusTarget = { ui.osdRestoreFocusTarget = it },
            onSetShowInfoHud = { ui.showInfoHud = it },
            onSetAspectMode = {
                ui.aspectMode = it
                controller?.setAspectMode(it)
            },
            onShowToast = ui::showToast,
            onOpenPanel = ui::openPanel,
            onCloseEpisodeDrawer = ui::closeEpisodeDrawer,
            onCloseChapterDrawer = ui::closeChapterDrawer,
            onCloseSidePanelOneStep = ui::closeSidePanelOneStep,
            onSelectEpisode = handleSelectEpisode, onSelectSeason = onSelectSeason,
            onSwitchVersion = handleSwitchVersion, onOpenItemDetails = onOpenItemDetails,
            onMarkIntroStart = onMarkIntroStart, onMarkIntroEnd = onMarkIntroEnd,
            onMarkOutroStart = onMarkOutroStart, onClearIntroMark = onClearIntroMark,
        )

        // 左上角 0dp 贴边播放信息 HUD：置于面板与抽屉最上层，点击「更多设置 → 播放信息」即刻显示且全程常驻，不抢占遥控器焦点。
        AnimatedVisibility(
            visible = shouldShowTvInfoHud(ui.showInfoHud, controller != null, hasError),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            if (controller != null) {
                PlayerInfoHud(
                    controller = controller,
                    displayOutputInfo = displayRateController?.currentDisplayOutputInfo ?: PlayerDisplayOutputInfo(),
                    session = session,
                )
            }
        }
    }
}
