package app.cineark.tv.feature.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldShowDisplayRefreshRate
import app.cineark.tv.core.ui.platform.LocalArkWindowChrome
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.player.ass.CineArkAssOverlayHost
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient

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
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val windowChrome = LocalArkWindowChrome.current
    val chromeMode = resolvePlayerChromeMode(profile)
    val isMobileTouch = chromeMode == PlayerChromeMode.MOBILE_TOUCH

    val fallbackSettings = remember {
        kotlinx.coroutines.flow.MutableStateFlow(AppSettingsStore.Settings())
    }
    val settings by (settingsStore?.state ?: fallbackSettings).collectAsState()

    var osdVisible by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<OsdPanel?>(null) }
    var panelSubRoute by remember { mutableStateOf<PlaybackSubPanel?>(null) }
    var returnToOsdOnOverlayClose by remember { mutableStateOf(false) }
    var osdRestoreFocusTarget by remember { mutableStateOf<OsdPillTarget?>(null) }
    var panelOpenedDirectlyToSub by remember { mutableStateOf(false) }
    var episodeDrawerVisible by remember { mutableStateOf(false) }
    var episodeViewMode by remember { mutableStateOf(EpisodeViewMode.CARDS) }
    var showInfoHud by remember { mutableStateOf(false) }
    var aspectMode by remember { mutableStateOf(PlayerAspectMode.FIT) }
    var screenLocked by remember { mutableStateOf(false) }
    var lockOverlayVisible by remember { mutableStateOf(false) }
    var lockOverlayTick by remember { mutableIntStateOf(0) }
    var isTouchScrubbing by remember { mutableStateOf(false) }
    var preBoostSpeed by remember { mutableStateOf<Float?>(null) }
    var statusToast by remember { mutableStateOf<String?>(null) }
    var statusToastTick by remember { mutableIntStateOf(0) }
    var autoNextCancelledForId by remember(session?.item?.id) { mutableStateOf(false) }
    var dismissedSkipSegmentKey by remember(session?.item?.id) { mutableStateOf<String?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(controller, canvasSize) {
        if (canvasSize.width > 0 && canvasSize.height > 0) {
            controller?.setCanvasSize(canvasSize.width, canvasSize.height)
        }
    }

    val doubleBackGuard = remember { DoubleBackExitGuard(2_000L) }
    var exitHintVisible by remember { mutableStateOf(false) }
    var exitHintTick by remember { mutableIntStateOf(0) }

    val isPaused = controller != null &&
        !controller.playWhenReady &&
        !controller.isWaitingForDisplaySync &&
        controller.playerError == null
    val hasError = controller?.playerError != null || session?.setupError != null
    val hasModalOverlay = panel != null || episodeDrawerVisible || hasError

    val nextEpisode = remember(episodes, session?.item?.id) {
        val curId = session?.item?.id ?: return@remember null
        val idx = episodes.indexOfFirst { it.id == curId }
        if (idx >= 0 && idx + 1 < episodes.size) episodes[idx + 1] else null
    }

    // 快进/快退预览 HUD（支持 1s 默认即调即走 + 长按 15s→30s→60s 加速 + Trickplay/BIF/章节缩略图）
    var seekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var seekOriginMs by remember { mutableStateOf<Long?>(null) }
    var seekPreviewTick by remember { mutableIntStateOf(0) }
    var lastSeekKeyAtMs by remember { mutableLongStateOf(0L) }
    var lastSeekDir by remember { mutableIntStateOf(0) }
    var consecutiveSeekCount by remember { mutableIntStateOf(0) }

    val thumbnailContext = LocalContext.current
    val refreshRateEnabled = resolveShouldShowDisplayRefreshRate(profile)
    val displayRateController = remember(thumbnailContext, refreshRateEnabled) {
        if (refreshRateEnabled) {
            DisplayRefreshRateController(thumbnailContext, isTvDevice = true)
        } else {
            null
        }
    }
    DisposableEffect(displayRateController) {
        onDispose { displayRateController?.release() }
    }
    LaunchedEffect(displayRateController, settings.autoMatchFrameRate, settings.refreshRateSwitchDelayMs) {
        displayRateController?.updateSettings(
            autoMatch = settings.autoMatchFrameRate,
            delayMs = settings.refreshRateSwitchDelayMs,
        )
    }
    LaunchedEffect(displayRateController, controller, settings.autoMatchFrameRate, refreshRateEnabled) {
        controller?.setDisableExoFrameRateSwitching(refreshRateEnabled && settings.autoMatchFrameRate)
        displayRateController?.bindController(controller)
        controller?.setOnVideoFrameRateDetected(
            if (displayRateController != null) {
                { fps -> displayRateController.onDecoderFrameRateDetected(fps) }
            } else {
                null
            },
        )
    }
    LaunchedEffect(
        displayRateController,
        session?.item?.id,
        session?.activeVersionId,
        session?.item?.mediaVersions,
        settings.autoMatchFrameRate,
    ) {
        val rateCtrl = displayRateController ?: return@LaunchedEffect
        val currentSession = session ?: return@LaunchedEffect
        val activeVersion = currentSession.activeVersionId?.let { id ->
            currentSession.item.mediaVersions.firstOrNull { it.id == id }
        } ?: currentSession.item.mediaVersions.firstOrNull()
        rateCtrl.onSessionItemChanged(
            itemId = currentSession.item.id,
            metadataFps = activeVersion?.videoFrameRate,
        )
    }
    LaunchedEffect(displayRateController, controller?.mediaStats?.videoFps, settings.autoMatchFrameRate) {
        val rateCtrl = displayRateController ?: return@LaunchedEffect
        val fps = controller?.mediaStats?.videoFps ?: 0f
        if (fps > 0f) {
            rateCtrl.onDecoderFrameRateDetected(fps)
        }
    }
    val bifDiskCache = remember(thumbnailContext) {
        (thumbnailContext.applicationContext as? CineArkApplication)?.graph?.bifDiskCache
    }
    val thumbnailSession = remember(
        session?.server,
        session?.item?.id,
        session?.playSource?.mediaSourceId,
        httpClient,
        bifDiskCache,
    ) {
        val srv = session?.server
        val it = session?.item
        if (srv != null && it != null && httpClient != null) {
            SeekThumbnailSession(
                server = srv,
                item = it,
                mediaSourceId = session.playSource?.mediaSourceId,
                http = httpClient,
                bifCache = bifDiskCache,
            )
        } else null
    }
    var previewBitmap by remember(thumbnailSession) { mutableStateOf<ImageBitmap?>(null) }
    DisposableEffect(thumbnailSession) {
        onDispose { thumbnailSession?.release() }
    }

    LaunchedEffect(seekPreviewMs, thumbnailSession) {
        val target = seekPreviewMs
        if (target == null || thumbnailSession == null) {
            previewBitmap = null
            return@LaunchedEffect
        }
        // 快速连按或拖动时只加载最后停留的预览。
        delay(150L)
        val bmp = thumbnailSession.thumbnailAt(target)
        if (seekPreviewMs == target) {
            previewBitmap = bmp
        }
    }

    LaunchedEffect(seekPreviewMs, seekPreviewTick, settings.seekDelaySec, isTouchScrubbing) {
        if (isTouchScrubbing) return@LaunchedEffect
        val pending = seekPreviewMs ?: return@LaunchedEffect
        val autoCommitMs = resolveSeekAutoCommitDelayMs(settings.seekDelaySec)
        if (autoCommitMs > 0L) {
            delay(autoCommitMs)
            controller?.player?.seekTo(pending)
            seekPreviewMs = null
            seekOriginMs = null
            consecutiveSeekCount = 0
        }
    }

    LaunchedEffect(screenLocked, lockOverlayVisible, lockOverlayTick) {
        if (screenLocked && lockOverlayVisible) {
            delay(3500)
            lockOverlayVisible = false
        }
    }

    LaunchedEffect(statusToastTick) {
        if (statusToast != null) {
            delay(2000)
            statusToast = null
        }
    }

    LaunchedEffect(exitHintTick) {
        if (exitHintVisible) {
            delay(2000)
            exitHintVisible = false
        }
    }

    var osdHideTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(osdVisible, osdHideTick, isPaused, hasModalOverlay, isTouchScrubbing) {
        if (osdVisible && !isPaused && !hasModalOverlay && !isTouchScrubbing) {
            delay(5000)
            osdVisible = false
        }
    }

    val openPanel: (OsdPanel, PlaybackSubPanel?, Boolean, OsdPillTarget?) -> Unit = { target, sub, fromOsd, restorePill ->
        osdVisible = false
        episodeDrawerVisible = false
        isTouchScrubbing = false
        seekPreviewMs = null
        seekOriginMs = null
        doubleBackGuard.reset()
        returnToOsdOnOverlayClose = fromOsd
        if (fromOsd && restorePill != null) {
            osdRestoreFocusTarget = restorePill
        } else if (!fromOsd) {
            osdRestoreFocusTarget = null
        }
        panelOpenedDirectlyToSub = (fromOsd || isMobileTouch) && sub != null
        panel = target
        panelSubRoute = sub
    }

    val closeSidePanelOneStep: () -> Unit = {
        if (panelSubRoute != null && !panelOpenedDirectlyToSub) {
            panelSubRoute = null
        } else {
            panel = null
            panelSubRoute = null
            panelOpenedDirectlyToSub = false
            if (returnToOsdOnOverlayClose) {
                returnToOsdOnOverlayClose = false
                osdVisible = true
                osdHideTick += 1
            }
        }
        doubleBackGuard.reset()
    }

    val closeEpisodeDrawer: () -> Unit = {
        episodeDrawerVisible = false
        if (returnToOsdOnOverlayClose) {
            returnToOsdOnOverlayClose = false
            osdVisible = true
            osdHideTick += 1
        }
        doubleBackGuard.reset()
    }

    val player = controller?.player
    val isBuffering = controller == null || controller.isBuffering
    val promptSeg = controller?.activeIntroSegment
    val promptSegKey = promptSeg?.let { "${it.kind}:${it.startMs}:${it.endMs}" }
    LaunchedEffect(promptSegKey) {
        if (promptSegKey == null) dismissedSkipSegmentKey = null
    }
    // 仅在有下一集且处于净播放态时检测末尾 15s；常规播放期间值恒为 null，零整页重组。
    val autoNextCountdownSec by produceState<Int?>(
        initialValue = null,
        player,
        nextEpisode?.id,
        autoNextCancelledForId,
        isPaused,
        osdVisible,
        hasModalOverlay,
        seekPreviewMs,
    ) {
        if (player == null || nextEpisode == null || autoNextCancelledForId ||
            isPaused || osdVisible || hasModalOverlay || seekPreviewMs != null
        ) {
            value = null
            return@produceState
        }
        while (true) {
            val dur = player.duration.coerceAtLeast(0L)
            val pos = player.currentPosition.coerceAtLeast(0L)
            val rem = if (dur > 60_000L) (dur - pos).coerceAtLeast(0L) else 0L
            value = if (dur > 60_000L && rem in 1_000L..15_000L) {
                ((rem + 999L) / 1000L).toInt().coerceIn(1, 15)
            } else {
                null
            }
            delay(if (value != null) 500L else 1_000L)
        }
    }
    val showAutoNextCard = autoNextCountdownSec != null && nextEpisode != null
    val showSkipPill = shouldShowSkipIntroPill(
        promptSeg = promptSeg,
        introSkipBehavior = settings.introSkipBehavior,
        skipIntro = settings.skipIntro,
        skipOutro = settings.skipOutro,
        isPaused = isPaused,
        isBuffering = isBuffering,
        seekPreviewActive = seekPreviewMs != null,
        osdVisible = osdVisible,
        hasModalOverlay = hasModalOverlay,
        showAutoNextCard = showAutoNextCard,
        dismissedKey = dismissedSkipSegmentKey,
    )

    val videoFocusRequester = remember { FocusRequester() }
    val skipIntroFocusRequester = remember { FocusRequester() }

    val handleBack: () -> Unit = {
        when (
            resolvePlayerBackAction(
                hasPanelSub = panel != null && panelSubRoute != null,
                hasPanel = panel != null,
                episodeDrawerVisible = episodeDrawerVisible,
                infoHudVisible = showInfoHud,
                seekPreviewActive = seekPreviewMs != null,
                osdVisible = osdVisible,
                panelOpenedDirectlyToSub = panelOpenedDirectlyToSub,
                skipPromptVisible = showSkipPill,
                screenLocked = isMobileTouch && screenLocked,
            )
        ) {
            PlayerBackAction.BLOCKED_BY_LOCK -> {
                lockOverlayVisible = true
                lockOverlayTick += 1
                statusToast = "已锁屏，点击左侧解锁"
                statusToastTick += 1
            }
            PlayerBackAction.POP_PANEL_SUB -> {
                panelSubRoute = null
                doubleBackGuard.reset()
            }
            PlayerBackAction.CLOSE_PANEL -> {
                panel = null
                panelSubRoute = null
                panelOpenedDirectlyToSub = false
                if (returnToOsdOnOverlayClose) {
                    returnToOsdOnOverlayClose = false
                    osdVisible = true
                    osdHideTick += 1
                }
                doubleBackGuard.reset()
            }
            PlayerBackAction.CLOSE_EPISODES -> {
                closeEpisodeDrawer()
            }
            PlayerBackAction.CLOSE_INFO_HUD -> {
                showInfoHud = false
                doubleBackGuard.reset()
            }
            PlayerBackAction.CANCEL_SEEK_PREVIEW -> {
                isTouchScrubbing = false
                seekPreviewMs = null
                seekOriginMs = null
                consecutiveSeekCount = 0
                doubleBackGuard.reset()
            }
            PlayerBackAction.HIDE_OSD -> {
                osdVisible = false
                returnToOsdOnOverlayClose = false
                osdRestoreFocusTarget = null
                doubleBackGuard.reset()
            }
            PlayerBackAction.DISMISS_SKIP_PROMPT -> {
                dismissedSkipSegmentKey = promptSegKey
                doubleBackGuard.reset()
                runCatching { videoFocusRequester.requestFocus() }
            }
            PlayerBackAction.EXIT_PLAYER -> {
                if (doubleBackGuard.onBackPressed(SystemClock.elapsedRealtime(), settings.doubleBackToExitPlayer)) {
                    exitHintVisible = false
                    onBack()
                } else {
                    exitHintVisible = true
                    exitHintTick += 1
                }
            }
        }
    }

    ArkBackHandler(enabled = true) {
        handleBack()
    }

    LaunchedEffect(session?.item?.id, osdVisible, hasModalOverlay, showSkipPill, promptSegKey, showAutoNextCard, isBuffering, isMobileTouch) {
        if (!isMobileTouch && session != null && !osdVisible && !hasModalOverlay) {
            if (showSkipPill) {
                for (attempt in 0 until 8) {
                    yield()
                    if (runCatching { skipIntroFocusRequester.requestFocus() }.isSuccess) break
                    delay(32)
                }
            } else if (!showAutoNextCard) {
                runCatching { videoFocusRequester.requestFocus() }
            }
        }
    }

    DisposableEffect(windowChrome, isPaused) {
        windowChrome.setKeepScreenOn(!isPaused)
        onDispose {
            windowChrome.setKeepScreenOn(false)
        }
    }
    DisposableEffect(windowChrome, isMobileTouch, profile.formFactor) {
        if (isMobileTouch) {
            windowChrome.setImmersiveFullscreen(true)
            if (profile.formFactor == ArkFormFactor.PHONE) {
                windowChrome.requestOrientation(true)
            }
        }
        onDispose {
            if (isMobileTouch) {
                windowChrome.resetBrightness()
                windowChrome.setImmersiveFullscreen(false)
                windowChrome.requestOrientation(null)
            }
        }
    }

    val triggerSeekStep: (Int) -> Unit = { dir ->
        val p = controller?.player
        if (p != null && p.duration > 0) {
            val now = SystemClock.elapsedRealtime()
            if (dir == lastSeekDir && (now - lastSeekKeyAtMs) < 650L) {
                consecutiveSeekCount += 1
            } else {
                consecutiveSeekCount = 0
            }
            lastSeekDir = dir
            lastSeekKeyAtMs = now
            val baseStep = if (settings.seekStepMs == 30_000L) 15_000L else settings.seekStepMs.coerceAtLeast(5_000L)
            val step = computeAcceleratedSeekStepMs(baseStep, consecutiveSeekCount)
            if (settings.seekDelaySec <= 0) {
                val target = (p.currentPosition.coerceAtLeast(0L) + dir * step).coerceIn(0L, p.duration)
                p.seekTo(target)
                seekPreviewMs = null
                seekOriginMs = null
            } else {
                if (seekPreviewMs == null) seekOriginMs = p.currentPosition.coerceAtLeast(0L)
                val cur = seekPreviewMs ?: p.currentPosition
                seekPreviewMs = (cur + dir * step).coerceIn(0L, p.duration)
                seekPreviewTick += 1
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged {
                canvasSize = it
                controller?.setCanvasSize(it.width, it.height)
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Escape -> {
                        handleBack()
                        true
                    }
                    Key.MediaPlayPause -> {
                        if (controller?.isWaitingForDisplaySync == true) {
                            displayRateController?.cancelSyncHoldAndPlay()
                            true
                        } else {
                            val p = controller?.player ?: return@onPreviewKeyEvent false
                            if (p.playWhenReady) p.pause() else p.play()
                            true
                        }
                    }
                    Key.MediaPlay -> {
                        if (controller?.isWaitingForDisplaySync == true) {
                            displayRateController?.cancelSyncHoldAndPlay()
                        } else {
                            controller?.player?.play()
                        }
                        true
                    }
                    Key.MediaPause -> {
                        controller?.player?.pause()
                        true
                    }
                    Key.MediaFastForward -> {
                        if (!episodeDrawerVisible) {
                            triggerSeekStep(1)
                            true
                        } else false
                    }
                    Key.MediaRewind -> {
                        if (!episodeDrawerVisible) {
                            triggerSeekStep(-1)
                            true
                        } else false
                    }
                    Key.MediaNext -> {
                        if (nextEpisode != null) {
                            onSelectEpisode(nextEpisode)
                            true
                        } else false
                    }
                    Key.MediaPrevious -> {
                        val curIdx = episodes.indexOfFirst { it.id == session?.item?.id }
                        if (curIdx > 0) {
                            onSelectEpisode(episodes[curIdx - 1])
                            true
                        } else false
                    }
                    Key.Menu -> {
                        if (panel != null) {
                            panel = null
                            panelSubRoute = null
                            panelOpenedDirectlyToSub = false
                            returnToOsdOnOverlayClose = false
                            osdRestoreFocusTarget = null
                        } else {
                            openPanel(OsdPanel.PLAYBACK, null, false, null)
                        }
                        true
                    }
                    Key.Info -> {
                        showInfoHud = !showInfoHud
                        true
                    }
                    else -> false
                }
            },
    ) {
        if (session == null) {
            PlayerLoadingOverlay(
                title = "准备播放",
                subtitle = "请稍候…",
                backdropUrl = null,
                fullCover = true,
            )
            return@Box
        }

        val displayTitle = remember(session.item) { formatPlayerDisplayTitle(session.item) }
        val assActive = controller?.isAssActive ?: false
        val currentAssHandler = controller?.assHandler
        val subtitleBottomMode = when {
            episodeDrawerVisible -> SubtitleBottomMode.EPISODE_DRAWER
            osdVisible -> SubtitleBottomMode.OSD
            seekPreviewMs != null || isPaused -> SubtitleBottomMode.SEEK_BAR
            else -> SubtitleBottomMode.NORMAL
        }
        var lastAppliedSubKey by remember { mutableStateOf<String?>(null) }
        val assHostRef = remember { arrayOfNulls<CineArkAssOverlayHost>(1) }
        DisposableEffect(Unit) {
            onDispose {
                assHostRef[0]?.release()
                assHostRef[0] = null
            }
        }
        LaunchedEffect(controller, settings.subtitleSize) {
            controller?.setAssFontScaleForLabel(settings.subtitleSize)
        }

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    resizeMode = aspectMode.resizeMode
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    assHostRef[0] = CineArkAssOverlayHost(this)
                    displayRateController?.attachPlayerView(this)
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                if (view.resizeMode != aspectMode.resizeMode) {
                    view.resizeMode = aspectMode.resizeMode
                }
                view.keepScreenOn = !isPaused
                displayRateController?.attachPlayerView(view)
                val subKey = "${settings.subtitleSize}|${settings.subtitleColor}|${settings.subtitlePosition}|$subtitleBottomMode|$assActive"
                if (lastAppliedSubKey != subKey) {
                    lastAppliedSubKey = subKey
                    applySubtitleViewStyle(view, settings, subtitleBottomMode, assActive)
                }
                assHostRef[0]?.bind(currentAssHandler, assActive)
            },
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(videoFocusRequester)
                .focusProperties { canFocus = !osdVisible && !hasModalOverlay }
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (osdVisible || hasModalOverlay) return@onPreviewKeyEvent false
                    when (event.key) {
                        // 纯净播放/暂停：绝不弹出 6 颗按钮底栏、绝不抢焦点！
                        Key.DirectionCenter, Key.Enter -> {
                            if (controller?.isWaitingForDisplaySync == true) {
                                displayRateController?.cancelSyncHoldAndPlay()
                                return@onPreviewKeyEvent true
                            }
                            val p = player
                            val preview = seekPreviewMs
                            if (p != null && preview != null) {
                                p.seekTo(preview)
                                seekPreviewMs = null
                                seekOriginMs = null
                                consecutiveSeekCount = 0
                            } else if (p != null) {
                                if (p.playWhenReady) p.pause() else p.play()
                            }
                            true
                        }
                        // ↓ 下键（第 1 下）：呼出底部 6 颗图文胶囊控制栏；再按 ↓ 进入分段选集抽屉。
                        Key.DirectionDown -> {
                            seekPreviewMs = null
                            seekOriginMs = null
                            osdVisible = true
                            osdHideTick += 1
                            true
                        }
                        // ↑ 上键（净画面）：开关左上角播放信息 HUD。
                        Key.DirectionUp -> {
                            showInfoHud = !showInfoHud
                            true
                        }
                        Key.DirectionLeft -> {
                            triggerSeekStep(-1)
                            true
                        }
                        Key.DirectionRight -> {
                            triggerSeekStep(1)
                            true
                        }
                        else -> false
                    }
                },
        )

        controller?.let { DanmakuOverlay(it) }

        if (isMobileTouch && !hasModalOverlay && !hasError && controller != null) {
            PlayerTouchGestureLayer(
                screenLocked = screenLocked,
                isPlaying = controller.playWhenReady && controller.playerError == null,
                positionMsProvider = { controller.player?.currentPosition?.coerceAtLeast(0L) ?: 0L },
                durationMsProvider = { controller.player?.duration?.coerceAtLeast(0L) ?: 0L },
                windowChrome = windowChrome,
                onToggleOsd = {
                    if (osdVisible) {
                        osdVisible = false
                    } else {
                        osdVisible = true
                        osdHideTick += 1
                    }
                },
                onTapWhileLocked = {
                    lockOverlayVisible = !lockOverlayVisible
                    if (lockOverlayVisible) lockOverlayTick += 1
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
                    preBoostSpeed = cur
                    val boost = resolveTouchLongPressBoostSpeed(cur)
                    controller.setPlaybackSpeed(boost)
                    boost
                },
                onEndSpeedBoost = {
                    val prev = preBoostSpeed
                    preBoostSpeed = null
                    if (prev != null) {
                        controller.setPlaybackSpeed(prev)
                    }
                },
                onTouchSeekPreview = { originMs, targetMs ->
                    isTouchScrubbing = true
                    osdVisible = false
                    seekOriginMs = originMs
                    seekPreviewMs = targetMs
                },
                onTouchSeekCommit = { targetMs ->
                    isTouchScrubbing = false
                    controller.player?.seekTo(targetMs)
                    seekPreviewMs = null
                    seekOriginMs = null
                },
                onTouchSeekCancel = {
                    isTouchScrubbing = false
                    seekPreviewMs = null
                    seekOriginMs = null
                },
            )
        }

        if (isMobileTouch && screenLocked) {
            MobilePlayerLockOverlay(
                visible = lockOverlayVisible,
                onUnlock = {
                    screenLocked = false
                    lockOverlayVisible = false
                    statusToast = "已解锁屏幕"
                    statusToastTick += 1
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
                    onDismiss = { showInfoHud = false },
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
                introSegments = if (settings.markIntroOnBar) controller.introSegments else emptyList(),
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
                    statusToast = if (isOp) "已跳过片头" else "已跳过片尾"
                    statusToastTick += 1
                    runCatching { videoFocusRequester.requestFocus() }
                },
                onDismiss = {
                    dismissedSkipSegmentKey = promptSegKey
                    doubleBackGuard.reset()
                    runCatching { videoFocusRequester.requestFocus() }
                },
                onOpenOsd = {
                    seekPreviewMs = null
                    seekOriginMs = null
                    osdVisible = true
                    osdHideTick += 1
                },
                onToggleHud = { showInfoHud = !showInfoHud },
                onSeekStep = triggerSeekStep,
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
                    autoNextCancelledForId = true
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

        // 底部播控栏：手机/平板使用方案 B 悬浮磨砂胶囊台；TV 保持现有 6 颗图文胶囊控制栏 V2
        if (osdVisible && seekPreviewMs == null && !hasModalOverlay && controller != null) {
            if (isMobileTouch) {
                MobilePlayerOsdOverlay(
                    session = session,
                    title = displayTitle,
                    controller = controller,
                    isLandscape = profile.isLandscape,
                    showInfoHud = showInfoHud,
                    markIntroOnBar = settings.markIntroOnBar,
                    hasEpisodes = episodes.size > 1,
                    hasNextEpisode = nextEpisode != null,
                    danmakuSourceSetting = settings.danmakuSource,
                    activeIntroPrompt = if (promptSeg != null && settings.introSkipBehavior == "仅提示" &&
                        ((promptSeg.kind == IntroKind.OP && settings.skipIntro) ||
                            (promptSeg.kind == IntroKind.ED && settings.skipOutro))
                    ) promptSeg else null,
                    onUserInteraction = { osdHideTick += 1 },
                    onScrubStateChange = { scrubbing ->
                        isTouchScrubbing = scrubbing
                        if (scrubbing) osdHideTick += 1
                    },
                    onExitPlayer = onBack,
                    onTogglePlayPause = {
                        val p = controller.player ?: return@MobilePlayerOsdOverlay
                        if (p.playWhenReady) p.pause() else p.play()
                        osdHideTick += 1
                    },
                    onQuickSeekDelta = { deltaMs ->
                        val p = controller.player ?: return@MobilePlayerOsdOverlay
                        if (p.duration > 0L) {
                            val target = (p.currentPosition.coerceAtLeast(0L) + deltaMs).coerceIn(0L, p.duration)
                            p.seekTo(target)
                        }
                        osdHideTick += 1
                    },
                    onNextEpisode = {
                        nextEpisode?.let(onSelectEpisode)
                    },
                    onOpenEpisodes = {
                        if (episodes.isNotEmpty()) {
                            osdRestoreFocusTarget = OsdPillTarget.EPISODES
                            returnToOsdOnOverlayClose = true
                            osdVisible = false
                            episodeDrawerVisible = true
                        }
                    },
                    onSkipIntro = { seg ->
                        controller.player?.seekTo(seg.endMs)
                        osdHideTick += 1
                    },
                    onOpenPanelTab = { target, sub ->
                        openPanel(target, sub, true, null)
                    },
                    onToggleInfoHud = { showInfoHud = !showInfoHud },
                    onLockScreen = {
                        screenLocked = true
                        osdVisible = false
                        lockOverlayVisible = true
                        lockOverlayTick += 1
                    },
                    onToggleOrientation = {
                        windowChrome.requestOrientation(
                            resolveNextPlayerLandscapeTarget(profile.isLandscape),
                        )
                    },
                )
            } else {
                OsdBottomBarV2(
                    session = session,
                    title = displayTitle,
                    controller = controller,
                    aspectMode = aspectMode,
                    seekStepMs = if (settings.seekStepMs == 30_000L) 15_000L else settings.seekStepMs,
                    markIntroOnBar = settings.markIntroOnBar,
                    hasEpisodes = episodes.size > 1,
                    danmakuSourceSetting = settings.danmakuSource,
                    initialFocusTarget = osdRestoreFocusTarget,
                    activeIntroPrompt = if (promptSeg != null && settings.introSkipBehavior == "仅提示" &&
                        ((promptSeg.kind == IntroKind.OP && settings.skipIntro) ||
                            (promptSeg.kind == IntroKind.ED && settings.skipOutro))
                    ) promptSeg else null,
                    onUserInteraction = { osdHideTick += 1 },
                    onTogglePlayPause = {
                        val p = controller.player ?: return@OsdBottomBarV2
                        if (p.playWhenReady) p.pause() else p.play()
                        osdHideTick += 1
                    },
                    onOpenEpisodes = {
                        if (episodes.isNotEmpty()) {
                            osdRestoreFocusTarget = OsdPillTarget.EPISODES
                            returnToOsdOnOverlayClose = true
                            osdVisible = false
                            episodeDrawerVisible = true
                        } else {
                            osdVisible = false
                            osdRestoreFocusTarget = null
                        }
                    },
                    onSkipIntro = { seg ->
                        controller.player?.seekTo(seg.endMs)
                        osdHideTick += 1
                    },
                    onOpenPanelTab = { target, sub, pill -> openPanel(target, sub, true, pill) },
                    onDismissOsd = {
                        osdVisible = false
                        returnToOsdOnOverlayClose = false
                        osdRestoreFocusTarget = null
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        // 分段快翻选集抽屉 V2（触屏模式点空白视频区可关闭）
        if (episodeDrawerVisible && episodes.isNotEmpty()) {
            val drawerBody: @Composable () -> Unit = {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(PlayerDrawerScrimBrush)
                        .then(
                            if (isMobileTouch) {
                                Modifier
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    )
                                    .displayCutoutPadding()
                                    .navigationBarsPadding()
                            } else Modifier,
                        )
                        .padding(top = if (isMobileTouch) 18.dp else 52.dp, bottom = if (isMobileTouch) 14.dp else 22.dp),
                ) {
                    SegmentedEpisodePicker(
                        episodes = episodes,
                        currentItemId = session.item.id,
                        seasons = seasons,
                        selectedSeasonId = selectedSeasonId,
                        onSelectSeason = onSelectSeason,
                        viewMode = episodeViewMode,
                        onViewModeChange = { episodeViewMode = it },
                        onSelectEpisode = { ep ->
                            returnToOsdOnOverlayClose = false
                            osdRestoreFocusTarget = null
                            episodeDrawerVisible = false
                            if (ep.id != session.item.id) onSelectEpisode(ep)
                        },
                        horizontalPadding = if (isMobileTouch) 16.dp else 48.dp,
                        badgeTextForCurrent = "当前播放",
                        hintText = when {
                            isMobileTouch -> null
                            episodes.size > 15 -> "CH± 翻段 · ↑ 切分段"
                            returnToOsdOnOverlayClose -> "↑ 返回控制栏"
                            else -> "↑ 关闭"
                        },
                        compactDrawerStyle = true,
                        unpinLeftFocus = settings.expUnpinLeftFocus,
                        initialFocusOnCurrent = !isMobileTouch,
                        initialFocusTrigger = episodeDrawerVisible to episodeViewMode,
                        onMoveUpOut = closeEpisodeDrawer,
                    )
                }
            }
            if (isMobileTouch) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = closeEpisodeDrawer,
                        ),
                ) {
                    drawerBody()
                }
            } else {
                drawerBody()
            }
        }

        // 方案 C：右下角 Bento 磨砂磁贴浮窗（字幕 | 音轨 | 弹幕 | 设置；触屏模式点空白区关闭）
        val panelKind = panel
        if (panelKind != null && controller != null) {
            val panelProgress by produceState(initialValue = 0L to 0L, player) {
                if (player == null) return@produceState
                while (true) {
                    value = player.currentPosition.coerceAtLeast(0L) to player.duration.coerceAtLeast(0L)
                    delay(500)
                }
            }
            val panelOverlay: @Composable () -> Unit = {
                if (isMobileTouch) {
                    MobilePlayerSheetPanel(
                        activeTab = panelKind,
                        onTabChange = { next ->
                            panel = next
                            panelSubRoute = null
                            panelOpenedDirectlyToSub = false
                        },
                        subRoute = panelSubRoute,
                        onSubRouteChange = { next ->
                            panelSubRoute = next
                            panelOpenedDirectlyToSub = next == PlaybackSubPanel.SPEED
                        },
                        session = session,
                        controller = controller,
                        settings = settings,
                        settingsStore = settingsStore,
                        isLandscape = profile.isLandscape,
                        aspectMode = aspectMode,
                        onAspectModeChange = { next ->
                            aspectMode = next
                            statusToast = "画面比例：${next.label}"
                            statusToastTick += 1
                        },
                        onSpeedChanged = { sp ->
                            statusToast = "播放速度：${formatSpeedLabel(sp)}"
                            statusToastTick += 1
                        },
                        showInfoHud = showInfoHud,
                        onToggleInfoHud = { showInfoHud = !showInfoHud },
                        onOpenItemDetails = onOpenItemDetails,
                        onSwitchVersion = { ver ->
                            panel = null
                            panelSubRoute = null
                            panelOpenedDirectlyToSub = false
                            returnToOsdOnOverlayClose = false
                            osdRestoreFocusTarget = null
                            onSwitchVersion(ver)
                        },
                        livePosMs = panelProgress.first,
                        liveDurMs = panelProgress.second,
                        onMarkIntroStart = { pos, dur ->
                            onMarkIntroStart(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "本季片头起点 ${fmtMs(pos)}"
                            } else "片头起点 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkIntroEnd = { pos, dur ->
                            onMarkIntroEnd(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "本季片头结束 ${fmtMs(pos)}"
                            } else "片头结束 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkOutroStart = { pos, dur ->
                            onMarkOutroStart(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "本季片尾开始 ${fmtMs(pos)}"
                            } else "片尾开始 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onClearIntroMark = { dur ->
                            onClearIntroMark(session.item, dur)
                            statusToast = "已清除手动标记"
                            statusToastTick += 1
                        },
                        onClosePanel = closeSidePanelOneStep,
                        modifier = Modifier.align(
                            if (profile.isLandscape) Alignment.CenterEnd else Alignment.BottomCenter,
                        ),
                    )
                } else {
                    PlayerBentoOsdPanel(
                        activeTab = panelKind,
                        onTabChange = { next ->
                            panel = next
                            panelSubRoute = null
                            panelOpenedDirectlyToSub = false
                        },
                        subRoute = panelSubRoute,
                        onSubRouteChange = { next ->
                            panelSubRoute = next
                            if (next == null) panelOpenedDirectlyToSub = false
                        },
                        openedDirectlyToSub = panelOpenedDirectlyToSub,
                        returnToOsd = returnToOsdOnOverlayClose,
                        session = session,
                        controller = controller,
                        settings = settings,
                        settingsStore = settingsStore,
                        aspectMode = aspectMode,
                        onAspectModeChange = { next ->
                            aspectMode = next
                            statusToast = "画面比例：${next.label}"
                            statusToastTick += 1
                        },
                        onSpeedChanged = { sp ->
                            statusToast = "播放速度：${formatSpeedLabel(sp)}"
                            statusToastTick += 1
                        },
                        showInfoHud = showInfoHud,
                        onToggleInfoHud = { showInfoHud = !showInfoHud },
                        onSwitchVersion = { ver ->
                            panel = null
                            panelSubRoute = null
                            panelOpenedDirectlyToSub = false
                            returnToOsdOnOverlayClose = false
                            osdRestoreFocusTarget = null
                            onSwitchVersion(ver)
                        },
                        livePosMs = panelProgress.first,
                        liveDurMs = panelProgress.second,
                        onMarkIntroStart = { pos, dur ->
                            onMarkIntroStart(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "本季片头起点 ${fmtMs(pos)}"
                            } else "片头起点 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkIntroEnd = { pos, dur ->
                            onMarkIntroEnd(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "本季片头结束 ${fmtMs(pos)}"
                            } else "片头结束 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkOutroStart = { pos, dur ->
                            onMarkOutroStart(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "本季片尾开始 ${fmtMs(pos)}"
                            } else "片尾开始 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onClearIntroMark = { dur ->
                            onClearIntroMark(session.item, dur)
                            statusToast = "已清除手动标记"
                            statusToastTick += 1
                        },
                        onClosePanel = closeSidePanelOneStep,
                        modifier = Modifier.align(Alignment.BottomEnd),
                    )
                }
            }
            if (isMobileTouch) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = closeSidePanelOneStep,
                        ),
                ) {
                    panelOverlay()
                }
            } else {
                panelOverlay()
            }
        }
    }
}

private val PlayerDrawerScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.14f to CineArkScrimSolid.copy(alpha = 0.85f),
        0.42f to CineArkScrimSolid.copy(alpha = 0.95f),
        1f to CineArkScrimSolid.copy(alpha = 0.99f),
    ),
)
