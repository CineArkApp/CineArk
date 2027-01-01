package app.cineark.tv.feature.player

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
import app.cineark.tv.feature.state.PlayerSession
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient

/**
 * CineArk 移动端播放页（触控手势 + 移动端播控栏 + 选集与参数抽屉）。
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
    val mobileBridge = LocalMobilePlayerBridge.current
    val fallbackSettings = remember { MutableStateFlow(AppSettingsStore.Settings()) }
    val settings by (settingsStore?.state ?: fallbackSettings).collectAsState()

    val ui = remember { PlayerOverlayUiState() }
    LaunchedEffect(mobileBridge.isInPipMode) {
        if (mobileBridge.isInPipMode) {
            ui.osdVisible = false
            ui.episodeDrawerVisible = false
            ui.chapterDrawerVisible = false
            ui.resetPanelState()
        }
    }
    val latestSession by rememberUpdatedState(session)
    val latestController by rememberUpdatedState(controller)
    val currentPlaybackIdentity = resolvePlaybackSeekIdentity(session, controller)
    val activeSeekPreviewMs = ui.activeSeekPreviewMs(currentPlaybackIdentity)
    val activeBarScrubPreviewMs = ui.activeBarScrubPreviewMs(currentPlaybackIdentity)
    val activeSeekOriginMs = ui.activeSeekOriginMs(currentPlaybackIdentity)
    val activeTouchScrubbing = ui.activeTouchScrubbing(currentPlaybackIdentity)
    var autoNextCancelledForId by remember(session?.item?.id) { mutableStateOf(false) }
    var dismissedSkipSegmentKey by remember(session?.item?.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(currentPlaybackIdentity) {
        ui.resetSeekStateForIdentityChange(currentPlaybackIdentity)
        ui.chapterDrawerVisible = false
        ui.episodeDrawerVisible = false
    }
    val hasChapters = remember(session?.item?.chapters) {
        hasNavigableChapters(session?.item?.chapters.orEmpty())
    }
    LaunchedEffect(session?.item?.id, hasChapters) {
        if (ui.chapterDrawerVisible && !hasChapters) {
            ui.chapterDrawerVisible = false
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

    val seekThumbnailSession = rememberSeekThumbnailSession(session, httpClient)
    val previewBitmap = rememberSeekPreviewBitmap(seekThumbnailSession, activeSeekPreviewMs ?: activeBarScrubPreviewMs)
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
        ui.setTouchScrubbing(false, null)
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
        ui.triggerSeekStep(dir, latestController)
    }
    val handleBack: () -> Unit = {
        ui.handleBack(
            settings = settings,
            showSkipPill = showSkipPill,
            promptSegKey = promptSegKey,
            videoFocusRequester = videoFocusRequester,
            onDismissSkipPrompt = { dismissedSkipSegmentKey = it },
            onBack = onBack,
            currentPlaybackIdentity = currentPlaybackIdentity,
        )
    }

    ArkBackHandler(enabled = true) { handleBack() }

    PlayerTimersAndChromeEffects(
        profile = profile, windowChrome = windowChrome,
        isPaused = isPaused,
        osdVisible = ui.osdVisible, osdHideTick = ui.osdHideTick, hasModalOverlay = hasModalOverlay,
        isTouchScrubbing = activeTouchScrubbing,
        screenLocked = ui.screenLocked, lockOverlayVisible = ui.lockOverlayVisible,
        lockOverlayTick = ui.lockOverlayTick, statusToast = ui.statusToast, statusToastTick = ui.statusToastTick,
        exitHintVisible = ui.exitHintVisible, exitHintTick = ui.exitHintTick,
        onHideLockOverlay = { ui.lockOverlayVisible = false },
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
            }
            .onPreviewKeyEvent { event ->
                handlePlayerGlobalKeyEvent(
                    event = event,
                    controller = controller,
                    episodeDrawerVisible = ui.episodeDrawerVisible || ui.chapterDrawerVisible,
                    nextEpisode = nextEpisode,
                    episodes = episodes,
                    currentItemId = session?.item?.id,
                    panelOpen = ui.panel != null,
                    onHandleBack = handleBack,
                    onTriggerSeekStep = triggerSeekStep,
                    onSelectEpisode = handleSelectEpisode,
                    onClosePanel = { ui.resetPanelState() },
                    onOpenPlaybackPanel = { ui.openPanel(OsdPanel.PLAYBACK, null, false, null) },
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
            episodeDrawerVisible = (ui.episodeDrawerVisible || ui.chapterDrawerVisible) && !mobileBridge.isInPipMode,
            osdVisible = ui.osdVisible && !mobileBridge.isInPipMode,
            isPaused = isPaused && !mobileBridge.isInPipMode,
            seekPreviewMs = if (mobileBridge.isInPipMode) null else activeSeekPreviewMs,
            keepScreenOnEnabled = !isPaused,
            isTouchScrubbing = activeTouchScrubbing && !mobileBridge.isInPipMode,
        )

        if (!mobileBridge.isInPipMode && !isPaused) {
            controller?.let { DanmakuOverlay(it) }
        }

        if (!mobileBridge.isInPipMode) {
            PlayerHudPromptHost(
                session = session, controller = controller, player = player, displayTitle = displayTitle,
                windowChrome = windowChrome, settings = settings,
                aspectMode = ui.aspectMode, statusToast = ui.statusToast,
                exitHintVisible = ui.exitHintVisible, hasModalOverlay = hasModalOverlay, hasError = hasError,
                isPaused = isPaused, showInfoHud = ui.showInfoHud, osdVisible = ui.osdVisible,
                screenLocked = ui.screenLocked, lockOverlayVisible = ui.lockOverlayVisible, preBoostSpeed = ui.preBoostSpeed,
                playbackIdentity = currentPlaybackIdentity,
                isTouchScrubbing = activeTouchScrubbing, seekOriginMs = activeSeekOriginMs, seekPreviewMs = activeSeekPreviewMs,
                previewBitmap = previewBitmap, showSkipPill = showSkipPill, promptSeg = promptSeg,
                promptSegKey = promptSegKey, skipIntroFocusRequester = skipIntroFocusRequester,
                videoFocusRequester = videoFocusRequester, doubleBackGuard = ui.doubleBackGuard,
                showAutoNextCard = showAutoNextCard, nextEpisode = nextEpisode, autoNextCountdownSec = autoNextCountdownSec,
                onSetOsdVisible = { ui.osdVisible = it }, onBumpOsdHide = { ui.osdHideTick += 1 },
                onSetLockOverlayVisible = { ui.lockOverlayVisible = it }, onBumpLockOverlay = { ui.lockOverlayTick += 1 },
                onSetPreBoostSpeed = { ui.preBoostSpeed = it },
                onTouchSeekPreview = { identity, originMs, targetMs ->
                    if (identity != null && identity == resolvePlaybackSeekIdentity(latestSession, latestController)) {
                        ui.updateTouchSeekPreview(identity, originMs, targetMs)
                    }
                },
                onTouchSeekCommit = { identity, targetMs ->
                    ui.commitTouchSeekIfValid(
                        expectedIdentity = identity,
                        targetMs = targetMs,
                        currentIdentityProvider = { resolvePlaybackSeekIdentity(latestSession, latestController) },
                        controller = latestController,
                    )
                },
                onTouchSeekCancel = { identity -> ui.cancelTouchSeek(identity) },
                onClearSeekPreview = { ui.clearSeekPreview() },
                onSetScreenLocked = { ui.screenLocked = it }, onSetShowInfoHud = { ui.showInfoHud = it },
                onShowToast = ui::showToast, onDismissSkipSegment = { dismissedSkipSegmentKey = it },
                onCancelAutoNextForItem = { autoNextCancelledForId = true },
                onTriggerSeekStep = triggerSeekStep, onSelectEpisode = handleSelectEpisode,
                onRetryPlayback = handleRetryPlayback, onCancelAutoNext = onCancelAutoNext, onBack = onBack,
                onPinchAspectMode = { next ->
                    ui.aspectMode = next
                    controller?.setAspectMode(next)
                },
            )
            PlayerPanelHost(
                session = session, controller = controller, player = player, displayTitle = displayTitle,
                profile = profile, windowChrome = windowChrome, settings = settings,
                settingsStore = settingsStore, aspectMode = ui.aspectMode, showInfoHud = ui.showInfoHud,
                osdVisible = ui.osdVisible, seekPreviewMs = activeSeekPreviewMs, hasModalOverlay = hasModalOverlay,
                episodes = episodes, seasons = seasons, selectedSeasonId = selectedSeasonId,
                nextEpisode = nextEpisode, promptSeg = promptSeg,
                episodeDrawerVisible = ui.episodeDrawerVisible,
                chapterDrawerVisible = ui.chapterDrawerVisible,
                seekThumbnailSession = seekThumbnailSession,
                previewBitmap = previewBitmap,
                episodeViewMode = ui.episodeViewMode,
                panel = ui.panel, panelSubRoute = ui.panelSubRoute,
                panelOpenedDirectlyToSub = ui.panelOpenedDirectlyToSub,
                returnToOsdOnOverlayClose = ui.returnToOsdOnOverlayClose,
                osdRestoreFocusTarget = ui.osdRestoreFocusTarget,
                onBumpOsdHide = { ui.osdHideTick += 1 },
                onSetTouchScrubbing = { scrubbing ->
                    ui.setTouchScrubbing(scrubbing, resolvePlaybackSeekIdentity(latestSession, latestController))
                },
                onSetBarScrubPreview = { pos ->
                    ui.setBarScrubPreview(pos, resolvePlaybackSeekIdentity(latestSession, latestController))
                },
                onSetOsdVisible = { ui.osdVisible = it },
                onSetEpisodeDrawerVisible = { ui.episodeDrawerVisible = it },
                onSetChapterDrawerVisible = { ui.chapterDrawerVisible = it },
                onSetEpisodeViewMode = { ui.episodeViewMode = it },
                onSetPanel = { ui.panel = it }, onSetPanelSubRoute = { ui.panelSubRoute = it },
                onSetPanelOpenedDirectlyToSub = { ui.panelOpenedDirectlyToSub = it },
                onSetReturnToOsd = { ui.returnToOsdOnOverlayClose = it },
                onSetOsdRestoreFocusTarget = { ui.osdRestoreFocusTarget = it },
                onSetShowInfoHud = { ui.showInfoHud = it }, onSetScreenLocked = { ui.screenLocked = it },
                onSetLockOverlayVisible = { ui.lockOverlayVisible = it }, onBumpLockOverlay = { ui.lockOverlayTick += 1 },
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
                onBack = onBack,
            )
        }
    }
}
