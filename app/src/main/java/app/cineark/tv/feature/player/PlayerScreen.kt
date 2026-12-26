package app.cineark.tv.feature.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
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
import app.cineark.tv.feature.server.IntroKind
import app.cineark.tv.feature.player.ass.CineArkAssOverlayHost
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import app.cineark.tv.feature.details.EpisodeViewMode
import app.cineark.tv.feature.state.PlayerSession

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
                handlePlayerGlobalKeyEvent(
                    event = event,
                    controller = controller,
                    displayRateController = displayRateController,
                    episodeDrawerVisible = episodeDrawerVisible,
                    nextEpisode = nextEpisode,
                    episodes = episodes,
                    currentItemId = session?.item?.id,
                    panelOpen = panel != null,
                    onHandleBack = handleBack,
                    onTriggerSeekStep = triggerSeekStep,
                    onSelectEpisode = onSelectEpisode,
                    onClosePanel = {
                        panel = null
                        panelSubRoute = null
                        panelOpenedDirectlyToSub = false
                        returnToOsdOnOverlayClose = false
                        osdRestoreFocusTarget = null
                    },
                    onOpenPlaybackPanel = { openPanel(OsdPanel.PLAYBACK, null, false, null) },
                    onToggleInfoHud = { showInfoHud = !showInfoHud },
                )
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

        PlayerHudPromptHost(
            session = session, controller = controller, player = player, displayTitle = displayTitle,
            profile = profile, isMobileTouch = isMobileTouch, windowChrome = windowChrome, settings = settings,
            aspectMode = aspectMode, displayRateController = displayRateController, statusToast = statusToast,
            exitHintVisible = exitHintVisible, hasModalOverlay = hasModalOverlay, hasError = hasError,
            isPaused = isPaused, showInfoHud = showInfoHud, osdVisible = osdVisible,
            screenLocked = screenLocked, lockOverlayVisible = lockOverlayVisible, preBoostSpeed = preBoostSpeed,
            isTouchScrubbing = isTouchScrubbing, seekOriginMs = seekOriginMs, seekPreviewMs = seekPreviewMs,
            previewBitmap = previewBitmap, showSkipPill = showSkipPill, promptSeg = promptSeg,
            promptSegKey = promptSegKey, skipIntroFocusRequester = skipIntroFocusRequester,
            videoFocusRequester = videoFocusRequester, doubleBackGuard = doubleBackGuard,
            showAutoNextCard = showAutoNextCard, nextEpisode = nextEpisode, autoNextCountdownSec = autoNextCountdownSec,
            onSetOsdVisible = { osdVisible = it }, onBumpOsdHide = { osdHideTick += 1 },
            onSetLockOverlayVisible = { lockOverlayVisible = it }, onBumpLockOverlay = { lockOverlayTick += 1 },
            onSetPreBoostSpeed = { preBoostSpeed = it }, onSetTouchScrubbing = { isTouchScrubbing = it },
            onSetSeekOriginMs = { seekOriginMs = it }, onSetSeekPreviewMs = { seekPreviewMs = it },
            onSetScreenLocked = { screenLocked = it }, onSetShowInfoHud = { showInfoHud = it },
            onShowToast = { msg -> statusToast = msg; statusToastTick += 1 },
            onDismissSkipSegment = { dismissedSkipSegmentKey = it },
            onCancelAutoNextForItem = { autoNextCancelledForId = true },
            onTriggerSeekStep = triggerSeekStep, onSelectEpisode = onSelectEpisode,
            onRetryPlayback = onRetryPlayback, onCancelAutoNext = onCancelAutoNext, onBack = onBack,
        )
        PlayerPanelHost(
            session = session,
            controller = controller,
            player = player,
            displayTitle = displayTitle,
            profile = profile,
            isMobileTouch = isMobileTouch,
            windowChrome = windowChrome,
            settings = settings,
            settingsStore = settingsStore,
            aspectMode = aspectMode,
            showInfoHud = showInfoHud,
            osdVisible = osdVisible,
            seekPreviewMs = seekPreviewMs,
            hasModalOverlay = hasModalOverlay,
            episodes = episodes,
            seasons = seasons,
            selectedSeasonId = selectedSeasonId,
            nextEpisode = nextEpisode,
            promptSeg = promptSeg,
            episodeDrawerVisible = episodeDrawerVisible,
            episodeViewMode = episodeViewMode,
            panel = panel,
            panelSubRoute = panelSubRoute,
            panelOpenedDirectlyToSub = panelOpenedDirectlyToSub,
            returnToOsdOnOverlayClose = returnToOsdOnOverlayClose,
            osdRestoreFocusTarget = osdRestoreFocusTarget,
            onBumpOsdHide = { osdHideTick += 1 },
            onSetTouchScrubbing = { isTouchScrubbing = it },
            onSetOsdVisible = { osdVisible = it },
            onSetEpisodeDrawerVisible = { episodeDrawerVisible = it },
            onSetEpisodeViewMode = { episodeViewMode = it },
            onSetPanel = { panel = it },
            onSetPanelSubRoute = { panelSubRoute = it },
            onSetPanelOpenedDirectlyToSub = { panelOpenedDirectlyToSub = it },
            onSetReturnToOsd = { returnToOsdOnOverlayClose = it },
            onSetOsdRestoreFocusTarget = { osdRestoreFocusTarget = it },
            onSetShowInfoHud = { showInfoHud = it },
            onSetScreenLocked = { screenLocked = it },
            onSetLockOverlayVisible = { lockOverlayVisible = it },
            onBumpLockOverlay = { lockOverlayTick += 1 },
            onSetAspectMode = { aspectMode = it },
            onShowToast = { msg -> statusToast = msg; statusToastTick += 1 },
            onOpenPanel = openPanel,
            onCloseEpisodeDrawer = closeEpisodeDrawer,
            onCloseSidePanelOneStep = closeSidePanelOneStep,
            onSelectEpisode = onSelectEpisode,
            onSelectSeason = onSelectSeason,
            onSwitchVersion = onSwitchVersion,
            onOpenItemDetails = onOpenItemDetails,
            onMarkIntroStart = onMarkIntroStart,
            onMarkIntroEnd = onMarkIntroEnd,
            onMarkOutroStart = onMarkOutroStart,
            onClearIntroMark = onClearIntroMark,
            onBack = onBack,
        )
    }
}

