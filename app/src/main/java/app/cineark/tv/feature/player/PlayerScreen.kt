package app.cineark.tv.feature.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Typeface
import android.os.SystemClock
import android.util.TypedValue
import android.view.WindowManager
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.platform.LocalArkWindowChrome
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import app.cineark.tv.app.CineArkApplication
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBorderSubtle
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.feature.intro.IntroKind
import app.cineark.tv.feature.intro.IntroSegment
import app.cineark.tv.feature.player.ass.CineArkAssOverlayHost
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    val isPaused = controller != null && !controller.playWhenReady && controller.playerError == null
    val hasError = controller?.playerError != null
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
    var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    val thumbnailContext = LocalContext.current
    val bifDiskCache = remember(thumbnailContext) {
        (thumbnailContext.applicationContext as? CineArkApplication)?.graph?.bifDiskCache
    }
    val thumbnailSession = remember(
        session?.server?.id,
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
    DisposableEffect(thumbnailSession) {
        onDispose { thumbnailSession?.release() }
    }

    LaunchedEffect(seekPreviewMs, thumbnailSession) {
        val target = seekPreviewMs
        if (target == null || thumbnailSession == null) {
            previewBitmap = null
            return@LaunchedEffect
        }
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
    LaunchedEffect(osdVisible, osdHideTick, isPaused, hasModalOverlay) {
        if (osdVisible && !isPaused && !hasModalOverlay) {
            delay(5000)
            osdVisible = false
        }
    }

    val openPanel: (OsdPanel, PlaybackSubPanel?, Boolean, OsdPillTarget?) -> Unit = { target, sub, fromOsd, restorePill ->
        osdVisible = false
        episodeDrawerVisible = false
        seekPreviewMs = null
        seekOriginMs = null
        doubleBackGuard.reset()
        returnToOsdOnOverlayClose = fromOsd
        if (fromOsd && restorePill != null) {
            osdRestoreFocusTarget = restorePill
        } else if (!fromOsd) {
            osdRestoreFocusTarget = null
        }
        panelOpenedDirectlyToSub = fromOsd && sub != null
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
                statusToast = "屏幕已锁定，请先点击左侧解锁"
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
                        val p = controller?.player ?: return@onPreviewKeyEvent false
                        if (p.playWhenReady) p.pause() else p.play()
                        true
                    }
                    Key.MediaPlay -> {
                        controller?.player?.play()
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
                title = "正在准备播放",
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
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                if (view.resizeMode != aspectMode.resizeMode) {
                    view.resizeMode = aspectMode.resizeMode
                }
                view.keepScreenOn = !isPaused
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
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (osdVisible || hasModalOverlay) return@onPreviewKeyEvent false
                    when (event.key) {
                        // 纯净播放/暂停：绝不弹出 6 颗按钮底栏、绝不抢焦点！
                        Key.DirectionCenter, Key.Enter -> {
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
                subtitle = if (isInitialLoad) "正在加载视频流…" else "缓冲中…",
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

        // 顶部居中状态短提示（画幅切换等）
        AnimatedVisibility(
            visible = statusToast != null,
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
                Text(statusToast.orEmpty(), style = MaterialTheme.typography.labelLarge, color = OsdTextPrimary)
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
                    "再按一次返回键退出播放",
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
                            .padding(start = 16.dp, top = 56.dp, end = 16.dp)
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
                    profile.isTv -> "按确定立刻跳 · ${settings.seekDelaySec}s 自动跳 · 返回取消"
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

        // 底部播控栏：手机/平板使用方案 A 极简影院浮动双层坞；TV 保持现有 6 颗图文胶囊控制栏 V2
        if (osdVisible && seekPreviewMs == null && !hasModalOverlay && controller != null) {
            if (isMobileTouch) {
                MobilePlayerOsdOverlay(
                    session = session,
                    title = displayTitle,
                    controller = controller,
                    isLandscape = profile.isLandscape,
                    showInfoHud = showInfoHud,
                    markIntroOnBar = settings.markIntroOnBar,
                    hasEpisodes = episodes.isNotEmpty(),
                    hasNextEpisode = nextEpisode != null,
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
                    hasEpisodes = episodes.isNotEmpty(),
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
                            if (next == null) panelOpenedDirectlyToSub = false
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
                                "已记为本季片头起点 ${fmtMs(pos)}"
                            } else "已记为片头起点 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkIntroEnd = { pos, dur ->
                            onMarkIntroEnd(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "已记为本季片头结束 ${fmtMs(pos)}（同季沿用）"
                            } else "已记为片头结束 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkOutroStart = { pos, dur ->
                            onMarkOutroStart(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "已记为本季片尾开始 ${fmtMs(pos)}（同季沿用）"
                            } else "已记为片尾开始 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onClearIntroMark = { dur ->
                            onClearIntroMark(session.item, dur)
                            statusToast = "已清除手动片头片尾标记"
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
                                "已记为本季片头起点 ${fmtMs(pos)}"
                            } else "已记为片头起点 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkIntroEnd = { pos, dur ->
                            onMarkIntroEnd(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "已记为本季片头结束 ${fmtMs(pos)}（同季沿用）"
                            } else "已记为片头结束 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onMarkOutroStart = { pos, dur ->
                            onMarkOutroStart(session.item, pos, dur)
                            statusToast = if (session.item.seriesId != null) {
                                "已记为本季片尾开始 ${fmtMs(pos)}（同季沿用）"
                            } else "已记为片尾开始 ${fmtMs(pos)}"
                            statusToastTick += 1
                        },
                        onClearIntroMark = { dur ->
                            onClearIntroMark(session.item, dur)
                            statusToast = "已清除手动片头片尾标记"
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

private enum class SubtitleBottomMode { NORMAL, SEEK_BAR, OSD, EPISODE_DRAWER }

internal fun subtitleFractionalTextSize(sizeLabel: String): Float = when (sizeLabel) {
    "小" -> 0.046f
    "大" -> 0.066f
    "特大" -> 0.080f
    else -> 0.055f // 4K / 1080p 电视默认舒适字号（约 59px@1080p / 119px@4K）
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun applySubtitleViewStyle(
    view: PlayerView,
    settings: AppSettingsStore.Settings,
    bottomMode: SubtitleBottomMode,
    assActive: Boolean = false,
) {
    val sv = view.subtitleView ?: return
    // libass 接管 ASS/SSA 特效字幕时隐藏系统 SubtitleView，避免双层叠字。
    sv.visibility = if (assActive) android.view.View.GONE else android.view.View.VISIBLE
    sv.setApplyEmbeddedStyles(true)
    sv.setApplyEmbeddedFontSizes(false)
    sv.setFractionalTextSize(subtitleFractionalTextSize(settings.subtitleSize))
    val fg = when (settings.subtitleColor) {
        "黄色" -> android.graphics.Color.YELLOW
        "浅灰" -> android.graphics.Color.LTGRAY
        else -> android.graphics.Color.WHITE
    }
    sv.setStyle(
        CaptionStyleCompat(
            fg,
            android.graphics.Color.TRANSPARENT,
            android.graphics.Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            android.graphics.Color.BLACK,
            Typeface.DEFAULT_BOLD,
        ),
    )
    val baseFraction = when (settings.subtitlePosition) {
        "底部" -> 0.04f
        "偏高" -> 0.14f
        else -> 0.08f
    }
    val minRaise = when (bottomMode) {
        SubtitleBottomMode.EPISODE_DRAWER -> 0.44f
        SubtitleBottomMode.OSD -> 0.36f
        SubtitleBottomMode.SEEK_BAR -> 0.18f
        SubtitleBottomMode.NORMAL -> 0f
    }
    sv.setBottomPaddingFraction(maxOf(baseFraction, minRaise))
}

internal enum class OsdPanel(val tabLabel: String) {
    SUBTITLE("字幕"),
    AUDIO("音轨"),
    DANMAKU("弹幕"),
    PLAYBACK("设置"),
}

internal enum class PlaybackSubPanel { SPEED, VERSION, INTRO_MARKS }

internal enum class OsdPillTarget { SKIP_INTRO, EPISODES, SUBTITLE, AUDIO, DANMAKU, VERSION, SPEED, SETTINGS }

internal fun resolveSkipSegmentLabel(kind: IntroKind): String =
    if (kind == IntroKind.OP) "跳过片头" else "跳过片尾"

internal fun shouldShowSkipIntroPill(
    promptSeg: IntroSegment?,
    introSkipBehavior: String,
    skipIntro: Boolean,
    skipOutro: Boolean,
    isPaused: Boolean,
    isBuffering: Boolean,
    seekPreviewActive: Boolean,
    osdVisible: Boolean,
    hasModalOverlay: Boolean,
    showAutoNextCard: Boolean,
    dismissedKey: String?,
): Boolean {
    if (promptSeg == null || introSkipBehavior != "仅提示") return false
    if (isPaused || isBuffering || seekPreviewActive || osdVisible || hasModalOverlay || showAutoNextCard) return false
    val allowed = (promptSeg.kind == IntroKind.OP && skipIntro) || (promptSeg.kind == IntroKind.ED && skipOutro)
    if (!allowed) return false
    val segKey = "${promptSeg.kind}:${promptSeg.startMs}:${promptSeg.endMs}"
    return segKey != dismissedKey
}

internal fun resolveOsdInitialPillTarget(
    initialFocusTarget: OsdPillTarget?,
    hasActiveIntroPrompt: Boolean,
    hasEpisodes: Boolean,
    hasMultipleVersions: Boolean,
): OsdPillTarget = when {
    initialFocusTarget == OsdPillTarget.SKIP_INTRO && !hasActiveIntroPrompt ->
        if (hasEpisodes) OsdPillTarget.EPISODES else OsdPillTarget.SUBTITLE
    initialFocusTarget == OsdPillTarget.EPISODES && !hasEpisodes -> OsdPillTarget.SUBTITLE
    initialFocusTarget == OsdPillTarget.VERSION && !hasMultipleVersions -> OsdPillTarget.SUBTITLE
    initialFocusTarget != null -> initialFocusTarget
    hasActiveIntroPrompt -> OsdPillTarget.SKIP_INTRO
    hasEpisodes -> OsdPillTarget.EPISODES
    else -> OsdPillTarget.SUBTITLE
}

private val PlayerPillShape = RoundedCornerShape(50)
private val PlayerBadgeShape5 = RoundedCornerShape(5.dp)
private val PlayerTrackShape2 = RoundedCornerShape(2.dp)
private val PlayerTrackShape3 = RoundedCornerShape(3.dp)
private val PlayerThumbShape10 = RoundedCornerShape(10.dp)
private val PlayerCardShape14 = RoundedCornerShape(14.dp)
private val PlayerCardShape16 = RoundedCornerShape(16.dp)
private val PlayerCardShape18 = RoundedCornerShape(18.dp)
private val PlayerDrawerScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.14f to CineArkScrimSolid.copy(alpha = 0.85f),
        0.42f to CineArkScrimSolid.copy(alpha = 0.95f),
        1f to CineArkScrimSolid.copy(alpha = 0.99f),
    ),
)
private val PlayerPauseScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.80f)),
)
private val PlayerOsdScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.80f), CineArkScrimSolid.copy(alpha = 0.96f)),
)
private val PlayerLoadingScrimBrush = Brush.verticalGradient(
    colors = listOf(CineArkScrimSolid.copy(alpha = 0.60f), CineArkScrimSolid.copy(alpha = 0.80f)),
)
private val PlayerSeekThumbScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.85f)),
)
private val PlayerSeekBarScrimBrush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, CineArkScrimSolid.copy(alpha = 0.90f)),
)
private val PlayerFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

private val OsdTextPrimary = ArkTextPrimary
private val OsdTextSecondary = ArkTextSecondary
private val OsdCircleFocus = ArkFocusBg
private val OsdCircleIconOnFocus = ArkFocusText
private val OsdAccentGold = ArkAccentGold
private val OsdPanelSurface = CineArkGlassFillStrong

/** 纯净暂停态底部极简信息条（不抢焦点、不弹按钮）。 */
@Composable
private fun MinimalPauseBar(
    title: String,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val frac = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(PlayerPauseScrimBrush)
            .padding(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title.ifBlank { "已暂停" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = OsdTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            Text(
                text = "按确认继续播放 · 按 ↓ 打开控制栏",
                style = MaterialTheme.typography.bodySmall,
                color = OsdTextSecondary,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(fmtMs(positionMs), style = MaterialTheme.typography.bodySmall, color = OsdTextPrimary)
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(PlayerTrackShape2)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .background(ArkAccentGold),
                )
            }
            val remain = (durationMs - positionMs).coerceAtLeast(0L)
            Text("-${fmtMs(remain)}", style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }
    }
}

/** 底部播控栏 V2：紧凑 3 行（片名+徽章+ETA / 可拖动进度条 / 6 颗图文胶囊）。 */
@Composable
private fun OsdBottomBarV2(
    session: PlayerSession,
    title: String,
    controller: PlayerController,
    aspectMode: PlayerAspectMode,
    seekStepMs: Long,
    markIntroOnBar: Boolean,
    hasEpisodes: Boolean,
    initialFocusTarget: OsdPillTarget? = null,
    activeIntroPrompt: IntroSegment?,
    onUserInteraction: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onSkipIntro: (IntroSegment) -> Unit,
    onOpenPanelTab: (OsdPanel, PlaybackSubPanel?, OsdPillTarget) -> Unit,
    onDismissOsd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = controller.player
    val tracksRev = controller.tracksRevision
    val speed = controller.playbackSpeed
    val stats = controller.mediaStats
    val hasActiveSub = remember(tracksRev, controller) { controller.selectedSubtitleTrackIndex() != null }
    val danmakuOn = controller.isDanmakuEnabled()

    val timeSnapshot by produceState(initialValue = Triple(0L, 0L, 0L), player) {
        if (player == null) return@produceState
        while (true) {
            value = Triple(
                player.currentPosition.coerceAtLeast(0L),
                player.duration.coerceAtLeast(0L),
                player.bufferedPosition.coerceAtLeast(0L),
            )
            delay(400)
        }
    }
    val position = timeSnapshot.first
    val duration = timeSnapshot.second
    val bufferedPos = timeSnapshot.third

    val hasMultipleVersions = session.item.mediaVersions.size > 1
    val activeVersion = remember(session.item.mediaVersions, session.activeVersionId) {
        session.activeVersionId?.let { id -> session.item.mediaVersions.firstOrNull { it.id == id } }
            ?: session.item.mediaVersions.firstOrNull()
    }
    val resolvedInitialTarget = remember(initialFocusTarget, activeIntroPrompt != null, hasEpisodes, hasMultipleVersions) {
        resolveOsdInitialPillTarget(
            initialFocusTarget = initialFocusTarget,
            hasActiveIntroPrompt = activeIntroPrompt != null,
            hasEpisodes = hasEpisodes,
            hasMultipleVersions = hasMultipleVersions,
        )
    }
    val pillFocusMap = remember { OsdPillTarget.entries.associateWith { FocusRequester() } }
    val progressFocus = remember { FocusRequester() }
    var lastFocusedPill by remember(resolvedInitialTarget) { mutableStateOf(resolvedInitialTarget) }
    var barFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { pillFocusMap.getValue(resolvedInitialTarget).requestFocus() }
    }
    val activeIntroKey = activeIntroPrompt?.let { "${it.kind}:${it.startMs}:${it.endMs}" }
    LaunchedEffect(activeIntroKey) {
        if (activeIntroKey != null && initialFocusTarget == null) {
            delay(24)
            runCatching { pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO).requestFocus() }
        }
    }

    val badges = remember(stats, session.item, speed, aspectMode) {
        buildList {
            val res = when {
                stats.videoHeight >= 2000 -> "4K"
                stats.videoHeight >= 1000 -> "1080p"
                stats.videoHeight >= 700 -> "720p"
                !session.item.resolution.isNullOrBlank() -> session.item.resolution
                else -> null
            }
            res?.let(::add)
            session.item.videoRange?.takeIf { it.isNotBlank() }?.let(::add)
            val audioBadge = listOfNotNull(
                stats.audioCodec,
                formatChannelLayout(stats.audioChannels),
            ).joinToString(" ").takeIf { it.isNotBlank() } ?: session.item.audioSummary
            audioBadge?.let(::add)
            if (aspectMode != PlayerAspectMode.FIT) add(aspectMode.shortLabel)
        }
    }

    val nowBucket = System.currentTimeMillis() / 30_000L
    val remainBucket = if (duration > 0L && position < duration) (duration - position) / 30_000L else -1L
    val timeMeta = remember(nowBucket, remainBucket, speed) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val nowMs = System.currentTimeMillis()
        val nowStr = fmt.format(Date(nowMs))
        if (duration > 0L && position < duration) {
            val remainRealMs = ((duration - position).toDouble() / speed.coerceAtLeast(0.25f)).toLong()
            val endStr = fmt.format(Date(nowMs + remainRealMs))
            "$nowStr · 预计 $endStr 结束"
        } else nowStr
    }

    Column(
        modifier
            .fillMaxWidth()
            .background(PlayerOsdScrimBrush)
            .padding(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 第 1 行：片名 + 极简徽章 | 当前时间 / 预计结束时间
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = title.ifBlank { "正在播放" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = OsdTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                badges.forEach { b ->
                    Box(
                        Modifier
                            .clip(PlayerBadgeShape5)
                            .background(CineArkGlassHighlight)
                            .border(0.8.dp, CineArkGlassBorder, PlayerBadgeShape5)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(b, style = MaterialTheme.typography.labelSmall, color = ArkTextPrimary)
                    }
                }
            }
            Text(timeMeta, style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }

        // 第 2 行：可拖动进度条（左右微调 + 确认播放/暂停 + ↓ 回到胶囊 + ↑ 收起底栏）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                fmtMs(position),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (barFocused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (barFocused) Color.White else OsdTextSecondary,
            )
            Box(
                Modifier
                    .weight(1f)
                    .height(22.dp)
                    .focusRequester(progressFocus)
                    .onFocusChanged {
                        val f = it.isFocused || it.hasFocus
                        barFocused = f
                        if (f) onUserInteraction()
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft, Key.DirectionRight -> {
                                val p = controller.player ?: return@onPreviewKeyEvent true
                                if (p.duration > 0L) {
                                    val step = seekStepMs.coerceAtLeast(10_000L)
                                    val dir = if (event.key == Key.DirectionRight) 1 else -1
                                    val target = (p.currentPosition.coerceAtLeast(0L) + dir * step).coerceIn(0L, p.duration)
                                    p.seekTo(target)
                                }
                                onUserInteraction()
                                true
                            }
                            Key.DirectionCenter, Key.Enter -> {
                                onTogglePlayPause()
                                true
                            }
                            Key.DirectionUp -> {
                                onDismissOsd()
                                true
                            }
                            Key.DirectionDown -> {
                                val target = resolveOsdInitialPillTarget(
                                    initialFocusTarget = lastFocusedPill,
                                    hasActiveIntroPrompt = activeIntroPrompt != null,
                                    hasEpisodes = hasEpisodes,
                                    hasMultipleVersions = hasMultipleVersions,
                                )
                                runCatching { pillFocusMap.getValue(target).requestFocus() }
                                onUserInteraction()
                                true
                            }
                            else -> false
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTogglePlayPause,
                    )
                    .focusable(),
                contentAlignment = Alignment.CenterStart,
            ) {
                val trackHeight = if (barFocused) 10.dp else 6.dp
                val frac = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                val bufFrac = if (duration > 0) (bufferedPos.toFloat() / duration).coerceIn(frac, 1f) else 0f
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .clip(PlayerBadgeShape5)
                        .background(CineArkGlassBorder)
                        .then(
                            if (barFocused) Modifier.border(1.dp, CineArkGoldLight.copy(alpha = 0.72f), PlayerBadgeShape5)
                            else Modifier,
                        ),
                )
                if (bufFrac > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(bufFrac)
                            .height(trackHeight)
                            .clip(PlayerBadgeShape5)
                            .background(CineArkOnDark.copy(alpha = 0.36f)),
                    )
                }
                if (frac > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(frac)
                            .height(trackHeight)
                            .clip(PlayerBadgeShape5)
                            .background(ArkAccentGold),
                    )
                }
                if (markIntroOnBar && duration > 0L && controller.introSegments.isNotEmpty()) {
                    ProgressBarIntroMarkers(
                        segments = controller.introSegments,
                        durationMs = duration,
                        modifier = Modifier.fillMaxWidth().height(trackHeight),
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth(frac.coerceAtLeast(0.005f))
                        .wrapContentWidth(Alignment.End),
                ) {
                    Box(
                        Modifier
                            .size(if (barFocused) 16.dp else 10.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .then(
                                if (barFocused) Modifier.border(2.dp, ArkFocusText, CircleShape)
                                else Modifier,
                            ),
                    )
                }
            }
            val remain = (duration - position).coerceAtLeast(0L)
            Text("-${fmtMs(remain)}", style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }

        // 第 3 行：横向可滚动图文胶囊（防止 960dp 屏幕下跳过片头+版本同时出现时挤压倍速/设置）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> {
                            runCatching { progressFocus.requestFocus() }
                            onUserInteraction()
                            true
                        }
                        Key.DirectionDown -> {
                            onOpenEpisodes()
                            true
                        }
                        else -> false
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeIntroPrompt != null) {
                    item(key = "pill_skip") {
                        OsdActionPill(
                            icon = Icons.Rounded.SkipNext,
                            label = resolveSkipSegmentLabel(activeIntroPrompt.kind),
                            highlight = true,
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.SKIP_INTRO),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.SKIP_INTRO
                                onUserInteraction()
                            },
                            onClick = { onSkipIntro(activeIntroPrompt) },
                        )
                    }
                }
                if (hasEpisodes) {
                    item(key = "pill_episodes") {
                        OsdActionPill(
                            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            label = "选集",
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.EPISODES),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.EPISODES
                                onUserInteraction()
                            },
                            onClick = onOpenEpisodes,
                        )
                    }
                }
                item(key = "pill_subtitle") {
                    OsdActionPill(
                        icon = Icons.Rounded.Subtitles,
                        label = "字幕",
                        activeDot = hasActiveSub,
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.SUBTITLE),
                        onFocused = {
                            lastFocusedPill = OsdPillTarget.SUBTITLE
                            onUserInteraction()
                        },
                        onClick = { onOpenPanelTab(OsdPanel.SUBTITLE, null, OsdPillTarget.SUBTITLE) },
                    )
                }
                item(key = "pill_audio") {
                    OsdActionPill(
                        icon = Icons.Rounded.Audiotrack,
                        label = "音轨",
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.AUDIO),
                        onFocused = {
                            lastFocusedPill = OsdPillTarget.AUDIO
                            onUserInteraction()
                        },
                        onClick = { onOpenPanelTab(OsdPanel.AUDIO, null, OsdPillTarget.AUDIO) },
                    )
                }
                item(key = "pill_danmaku") {
                    OsdActionPill(
                        icon = Icons.Rounded.ChatBubbleOutline,
                        label = "弹幕",
                        activeDot = danmakuOn,
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.DANMAKU),
                        onFocused = {
                            lastFocusedPill = OsdPillTarget.DANMAKU
                            onUserInteraction()
                        },
                        onClick = { onOpenPanelTab(OsdPanel.DANMAKU, null, OsdPillTarget.DANMAKU) },
                    )
                }
                if (hasMultipleVersions) {
                    item(key = "pill_version") {
                        val verLabel = activeVersion?.resolution?.takeIf { it.isNotBlank() }?.let { "$it 版本" } ?: "版本"
                        OsdActionPill(
                            icon = Icons.Filled.Layers,
                            label = verLabel,
                            focusRequester = pillFocusMap.getValue(OsdPillTarget.VERSION),
                            onFocused = {
                                lastFocusedPill = OsdPillTarget.VERSION
                                onUserInteraction()
                            },
                            onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.VERSION, OsdPillTarget.VERSION) },
                        )
                    }
                }
                item(key = "pill_speed") {
                    OsdActionPill(
                        icon = Icons.Rounded.Speed,
                        label = "${formatSpeedLabel(speed)} 倍速",
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.SPEED),
                        onFocused = {
                            lastFocusedPill = OsdPillTarget.SPEED
                            onUserInteraction()
                        },
                        onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, PlaybackSubPanel.SPEED, OsdPillTarget.SPEED) },
                    )
                }
                item(key = "pill_settings") {
                    OsdActionPill(
                        icon = Icons.Rounded.Tune,
                        label = "更多设置",
                        focusRequester = pillFocusMap.getValue(OsdPillTarget.SETTINGS),
                        onFocused = {
                            lastFocusedPill = OsdPillTarget.SETTINGS
                            onUserInteraction()
                        },
                        onClick = { onOpenPanelTab(OsdPanel.PLAYBACK, null, OsdPillTarget.SETTINGS) },
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (hasEpisodes) "↓ 选集 · ↑ 进度" else "↑ 进度",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
                maxLines = 1,
            )
        }
    }
}

/** 播控栏图文胶囊：清晰矢量图标 + 中文文字，聚焦纯白亮底深黑字。 */
@Composable
private fun OsdActionPill(
    icon: ImageVector,
    label: String,
    activeDot: Boolean = false,
    highlight: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "osdPillScale",
    )
    Row(
        modifier = Modifier
            .height(40.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(
                when {
                    focused -> OsdCircleFocus
                    highlight -> CineArkPrimary.copy(alpha = 0.28f)
                    else -> CineArkGlassHighlight
                },
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    highlight -> OsdAccentGold
                    else -> CineArkGlassBorder
                },
                shape = PlayerPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                val f = it.isFocused || it.hasFocus
                focused = f
                if (f) onFocused()
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (focused) OsdCircleIconOnFocus else Color.White,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
            maxLines = 1,
        )
        if (activeDot && !focused) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(OsdAccentGold),
            )
        }
    }
}

/** 启动/二次缓冲遮罩。 */
@Composable
private fun PlayerLoadingOverlay(
    title: String,
    subtitle: String,
    backdropUrl: String?,
    fullCover: Boolean,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (fullCover) {
            Box(Modifier.fillMaxSize().background(ArkBgDeep))
            if (!backdropUrl.isNullOrBlank()) {
                AsyncImage(
                    model = backdropUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.24f),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(PlayerLoadingScrimBrush),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(44.dp))
                Text(
                    text = title.ifBlank { "正在播放" },
                    style = MaterialTheme.typography.titleLarge,
                    color = OsdTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 64.dp),
                )
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = OsdTextSecondary)
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(PlayerPillShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorder, PlayerPillShape)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                Text(subtitle, style = MaterialTheme.typography.labelLarge, color = OsdTextPrimary)
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun PlayerErrorOverlay(
    errorMessage: String,
    onRetry: () -> Unit,
    onRetryFfmpeg: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) runCatching { retryFocus.requestFocus() }
    }
    Column(
        modifier = modifier
            .then(
                if (profile.isTv) {
                    Modifier.widthIn(min = 380.dp, max = 560.dp)
                } else {
                    Modifier.fillMaxWidth(0.90f).widthIn(max = 460.dp)
                },
            )
            .clip(PlayerCardShape18)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, PlayerCardShape18)
            .padding(horizontal = if (profile.isTv) 28.dp else 20.dp, vertical = if (profile.isTv) 24.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("视频播放失败", style = MaterialTheme.typography.titleLarge, color = Color.White)
        Text(
            errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = OsdTextSecondary,
            maxLines = if (profile.isTv) 4 else 6,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PlayerPillButton(label = "重试", icon = Icons.Rounded.Refresh, focusRequester = retryFocus, onClick = onRetry)
            PlayerPillButton(label = "FFmpeg 软解重试", onClick = onRetryFfmpeg)
            PlayerPillButton(label = "返回", onClick = onBack)
        }
    }
}

@Composable
private fun PlayerPillButton(
    label: String,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "playerPillScale",
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else CineArkGlassHighlight)
            .border(
                width = if (focused) 0.dp else 1.dp,
                color = if (focused) Color.Transparent else CineArkGlassBorder,
                shape = PlayerPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) OsdCircleIconOnFocus else Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
        )
    }
}

@Composable
private fun SkipIntroFloatingPill(
    label: String,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    onOpenOsd: () -> Unit,
    onToggleHud: () -> Unit,
    onSeekStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = PlayerFocusScaleSpec,
        label = "skipPillScale",
    )
    Row(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PlayerPillShape)
            .background(if (focused) OsdCircleFocus else CineArkGlassFillStrong)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else CineArkBorderSubtle,
                shape = PlayerPillShape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionDown -> { onOpenOsd(); true }
                    Key.DirectionUp -> { onToggleHud(); true }
                    Key.DirectionLeft -> { onSeekStep(-1); true }
                    Key.DirectionRight -> { onSeekStep(1); true }
                    Key.Escape -> { onDismiss(); true }
                    else -> false
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .focusable()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.SkipNext,
            contentDescription = null,
            tint = if (focused) OsdCircleIconOnFocus else Color.White,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) OsdCircleIconOnFocus else Color.White,
            maxLines = 1,
        )
    }
}

@Composable
private fun NextEpisodeCountdownCard(
    nextEpisode: LibraryItem,
    countdownSec: Int,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val playNowFocus = remember { FocusRequester() }
    LaunchedEffect(profile.isTv) {
        if (profile.isTv) {
            delay(32)
            runCatching { playNowFocus.requestFocus() }
        }
    }
    Column(
        modifier = modifier
            .then(
                if (profile.isTv) {
                    Modifier.width(310.dp)
                } else {
                    Modifier.fillMaxWidth(0.88f).widthIn(max = 310.dp)
                },
            )
            .clip(PlayerCardShape16)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, PlayerCardShape16)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("${countdownSec}s 后自动播放下一集", style = MaterialTheme.typography.labelMedium, color = OsdAccentGold)
        val epPrefix = nextEpisode.indexNumber?.let { "第 $it 集" } ?: "下一集"
        Text(
            text = "$epPrefix · ${nextEpisode.name}",
            style = MaterialTheme.typography.titleSmall,
            color = OsdTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlayerPillButton(label = "立即播放", icon = Icons.Rounded.PlayArrow, focusRequester = playNowFocus, onClick = onPlayNow)
            PlayerPillButton(label = "取消", onClick = onCancel)
        }
    }
}

@Composable
private fun PlayerInfoHud(
    title: String,
    controller: PlayerController,
    aspectMode: PlayerAspectMode,
    isMobileTouch: Boolean = false,
    onDismiss: (() -> Unit)? = null,
) {
    val stats = controller.mediaStats
    val dm = controller.danmakuState
    val assActive = controller.isAssActive
    val subStatus = when {
        controller.selectedSubtitleTrackIndex() == null -> "已关闭"
        assActive -> "libass (ass-media 0.5.1)"
        else -> "ExoPlayer 内置渲染"
    }
    val resText = if (stats.videoWidth > 0 && stats.videoHeight > 0) "${stats.videoWidth}×${stats.videoHeight}" else "读取中…"
    val fpsText = if (stats.videoFps > 0f) " · %.2f fps".format(stats.videoFps) else ""
    val videoLine = listOfNotNull(resText, stats.videoCodec).joinToString(" · ") + fpsText
    val audioLine = listOfNotNull(
        stats.audioLanguage,
        stats.audioCodec,
        formatChannelLayout(stats.audioChannels),
        stats.audioSampleRate.takeIf { it > 0 }?.let { "${it / 1000} kHz" },
    ).joinToString(" · ").ifBlank { "无音轨 / 读取中" }
    val streamLine = buildString {
        append(if (stats.directPlay) "DirectPlay 直连" else "HLS 转码串流")
        if (stats.streamContainer.isNotBlank()) append(" · ${stats.streamContainer.uppercase()}")
    }
    val decoderLine = if (stats.usingFfmpegAudio) "FFmpeg 音频软解优先" else "硬件 MediaCodec"
    val danmakuLine = when {
        !controller.isDanmakuEnabled() -> "已关闭"
        dm.loading -> "搜索中…"
        dm.count > 0 -> "已加载 ${dm.count} 条"
        else -> "无匹配弹幕"
    }

    Column(
        modifier = Modifier
            .then(if (isMobileTouch) Modifier.widthIn(max = 316.dp) else Modifier.width(340.dp))
            .clip(PlayerCardShape14)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassHighlight, PlayerCardShape14)
            .then(
                if (isMobileTouch && onDismiss != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    )
                } else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("播放信息", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = OsdAccentGold)
            if (isMobileTouch) {
                Text("点击收起", style = MaterialTheme.typography.labelSmall, color = OsdTextSecondary)
            }
        }
        InfoHudRow("片名", title)
        InfoHudRow("视频", videoLine)
        InfoHudRow("音频", audioLine)
        InfoHudRow("解码", decoderLine)
        InfoHudRow("串流", streamLine)
        InfoHudRow(
            "缓冲 / 速率",
            formatBufferHudText(
                bufferedAheadMs = controller.bufferedAheadMs,
                downloadBytesPerSec = controller.downloadBytesPerSec,
                readAheadMb = controller.activeReadAheadMb,
            ),
        )
        InfoHudRow("字幕", subStatus)
        InfoHudRow("片头片尾", formatIntroHudText(controller.introSegments))
        InfoHudRow("弹幕", danmakuLine)
        InfoHudRow("倍速 / 画幅", "${formatSpeedLabel(controller.playbackSpeed)} · ${aspectMode.label}")
    }
}

@Composable
private fun InfoHudRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary, modifier = Modifier.width(72.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = OsdTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun resolveSeekAutoCommitDelayMs(seekDelaySec: Int): Long =
    if (seekDelaySec <= 0) 0L else seekDelaySec * 1000L

@Composable
private fun SeekPreviewHud(
    currentPosMs: Long,
    previewPosMs: Long,
    totalDurMs: Long,
    deltaMs: Long,
    delayLabel: String,
    introSegments: List<IntroSegment>,
    previewBitmap: ImageBitmap? = null,
    isMobileTouch: Boolean = false,
) {
    Box(Modifier.fillMaxSize()) {
        val abs = kotlin.math.abs(deltaMs) / 1000
        val sign = when {
            abs == 0L -> ""
            deltaMs > 0 -> "+"
            else -> "-"
        }
        val deltaText = "$sign${abs / 60}:${"%02d".format(abs % 60)}"
        Column(
            Modifier
                .align(if (previewBitmap != null) Alignment.BottomCenter else Alignment.Center)
                .padding(bottom = if (previewBitmap != null) 76.dp else 0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (previewBitmap != null) {
                Box(
                    Modifier
                        .width(240.dp)
                        .height(135.dp)
                        .clip(PlayerThumbShape10)
                        .background(Color.Black)
                        .border(2.dp, ArkAccentGold.copy(alpha = 0.85f), PlayerThumbShape10),
                ) {
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "快进预览",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(PlayerSeekThumbScrimBrush)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = fmtMs(previewPosMs),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                            Text(
                                text = deltaText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = CineArkGoldLight,
                            )
                        }
                    }
                }
            } else {
                Box(
                    Modifier
                        .size(74.dp)
                        .clip(CircleShape)
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, CineArkGlassBorderStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (deltaMs >= 0) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                        contentDescription = if (deltaMs >= 0) "快进" else "快退",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .clip(PlayerPillShape)
                        .background(CineArkScrimSolid.copy(alpha = 0.85f))
                        .border(1.dp, CineArkGlassHighlight, PlayerPillShape)
                        .padding(horizontal = 20.dp, vertical = 7.dp),
                ) {
                    Text(
                        deltaText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
            if (delayLabel.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .clip(PlayerPillShape)
                        .background(CineArkScrimSolid.copy(alpha = 0.76f))
                        .border(1.dp, CineArkGlassBorder, PlayerPillShape)
                        .padding(horizontal = 16.dp, vertical = 5.dp),
                ) {
                    Text(delayLabel, style = MaterialTheme.typography.bodySmall, color = ArkTextPrimary)
                }
            }
        }
        val curFrac = (currentPosMs.toFloat() / totalDurMs).coerceIn(0f, 1f)
        val targetFrac = (previewPosMs.toFloat() / totalDurMs).coerceIn(0f, 1f)
        val minFrac = minOf(curFrac, targetFrac)
        val maxFrac = maxOf(curFrac, targetFrac)
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(PlayerSeekBarScrimBrush)
                .then(if (isMobileTouch) Modifier.displayCutoutPadding().navigationBarsPadding() else Modifier)
                .padding(horizontal = if (isMobileTouch) 20.dp else 48.dp, vertical = if (isMobileTouch) 16.dp else 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(fmtMs(previewPosMs), style = MaterialTheme.typography.bodySmall, color = Color.White)
            Box(Modifier.weight(1f).height(20.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(PlayerTrackShape3).background(CineArkGlassBorder))
                if (maxFrac > 0f) {
                    Box(Modifier.fillMaxWidth(maxFrac).height(6.dp).clip(PlayerTrackShape3).background(CineArkOnDark.copy(alpha = 0.50f)))
                }
                if (minFrac > 0f) {
                    Box(Modifier.fillMaxWidth(minFrac).height(6.dp).clip(PlayerTrackShape3).background(ArkAccentGold))
                }
                if (introSegments.isNotEmpty()) {
                    ProgressBarIntroMarkers(introSegments, totalDurMs, Modifier.fillMaxWidth().height(6.dp))
                }
                Box(Modifier.fillMaxWidth(targetFrac.coerceAtLeast(0.004f)).wrapContentWidth(Alignment.End)) {
                    Box(Modifier.width(3.dp).height(18.dp).background(Color.White))
                }
            }
            val remain = (totalDurMs - previewPosMs).coerceAtLeast(0L)
            Text("-${fmtMs(remain)}", style = MaterialTheme.typography.bodySmall, color = OsdTextSecondary)
        }
    }
}

@Composable
internal fun ProgressBarIntroMarkers(
    segments: List<IntroSegment>,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val ranges = remember(segments, durationMs) { computeSegmentMarkerRanges(segments, durationMs) }
    if (ranges.isEmpty()) return
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        ranges.forEach { r ->
            val left = r.startFrac * w
            val segW = ((r.endFrac - r.startFrac) * w).coerceAtLeast(3f)
            val fillColor = if (r.kind == IntroKind.OP) CineArkInfo.copy(alpha = 0.80f) else CineArkWarning.copy(alpha = 0.80f)
            val edgeColor = if (r.kind == IntroKind.OP) CineArkInfoSoft else CineArkWarningSoft
            drawRect(color = fillColor, topLeft = Offset(left, 0f), size = Size(segW, h))
            drawLine(color = edgeColor, start = Offset(left, 0f), end = Offset(left, h), strokeWidth = 2f)
            drawLine(color = edgeColor, start = Offset(left + segW, 0f), end = Offset(left + segW, h), strokeWidth = 2f)
        }
    }
}

internal val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal fun formatSpeedLabel(speed: Float): String = when {
    kotlin.math.abs(speed - 1f) < 0.01f -> "1x"
    kotlin.math.abs(speed - 2f) < 0.01f -> "2x"
    else -> "${speed}x"
}

internal fun fmtMs(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun DanmakuOverlay(controller: PlayerController) {
    val paint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            setShadowLayer(4f, 2f, 2f, android.graphics.Color.BLACK)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width.toInt()
        val h = size.height.toInt()
        if (w > 0 && h > 0) controller.setCanvasSize(w, h)
        val ops = controller.drawOps
        if (ops.isEmpty()) return@Canvas
        val opacity = controller.opacity
        val nativeCanvas = drawContext.canvas.nativeCanvas
        var lastTextSize = 0f
        for (i in ops.indices) {
            val op = ops[i]
            val alpha = (android.graphics.Color.alpha(op.color) * opacity).toInt().coerceIn(0, 255)
            paint.color = android.graphics.Color.argb(
                alpha,
                android.graphics.Color.red(op.color),
                android.graphics.Color.green(op.color),
                android.graphics.Color.blue(op.color),
            )
            if (op.size != lastTextSize) {
                lastTextSize = op.size
                paint.textSize = op.size
                paint.setShadowLayer((op.size * 0.08f).coerceIn(2f, 6f), 2f, 2f, android.graphics.Color.BLACK)
            }
            nativeCanvas.drawText(op.text, op.x, op.y, paint)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun introSourceDisplayName(source: String): String = when (source.lowercase()) {
    "manual" -> "本地手动"
    "server" -> "服务器标记"
    "chapter" -> "内嵌章节"
    "ass_style" -> "ASS 歌词"
    "introdb" -> "TheIntroDB"
    "aniskip" -> "AniSkip"
    "theotherdb" -> "TheOtherDB"
    "seekr" -> "Seekr"
    else -> source
}

internal fun formatIntroStatusBrief(segments: List<IntroSegment>): String {
    if (segments.isEmpty()) return "未标记"
    val hasOp = segments.any { it.kind == IntroKind.OP }
    val hasEd = segments.any { it.kind == IntroKind.ED }
    val manual = segments.any { it.source.equals("manual", true) }
    val tag = when {
        hasOp && hasEd -> "头/尾"
        hasOp -> "片头"
        else -> "片尾"
    }
    return if (manual) "手动 $tag" else tag
}

private fun formatIntroHudText(segments: List<IntroSegment>): String {
    if (segments.isEmpty()) return "未识别"
    return segments.take(2).joinToString(" / ") { seg ->
        val lbl = if (seg.kind == IntroKind.OP) "OP" else "ED"
        "$lbl ${fmtMs(seg.startMs)}–${fmtMs(seg.endMs)} (${introSourceDisplayName(seg.source)})"
    }
}
