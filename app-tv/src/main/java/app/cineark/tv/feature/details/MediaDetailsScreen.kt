package app.cineark.tv.feature.details

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldAutoPlayHeroTrailer
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.core.ui.theme.rememberOverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.rememberTrackedFocusRequester
import app.cineark.tv.feature.home.CardMenuAnchorRegistry
import app.cineark.tv.feature.home.LocalCardMenuAnchorRegistry
import app.cineark.tv.feature.home.TRAILER_IMMERSIVE_IDLE_DELAY_MS
import app.cineark.tv.feature.home.TrailerImmersiveBadge
import app.cineark.tv.feature.home.rememberHeroTrailerPlayer
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.player.AudioTrackPreferencePolicy
import app.cineark.tv.feature.player.selectPreferredAudioTrack
import app.cineark.tv.feature.metadata.Trailer
import app.cineark.tv.feature.metadata.isWikipediaDisambiguation
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.VideoVersionRule
import app.cineark.tv.feature.server.resolveCurrentWatchingEpisode
import app.cineark.tv.feature.server.selectDefaultVideoVersion
import app.cineark.tv.feature.state.DetailsUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.math.roundToInt

/**
 * 媒体详情页 V2（Cinema Details）：
 * - 统一 56dp 左对齐视觉轴线
 * - 双层影院背景 + 滚动平滑过渡至动态氛围暗底
 * - 5 层信息金字塔 + 剧集优先分段选集
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaDetailsScreen(
    detailsState: DetailsUiState,
    modifier: Modifier = Modifier,
    servers: List<MediaServer> = emptyList(),
    activeServer: MediaServer? = null,
    favorites: List<LibraryItem> = emptyList(),
    loading: Boolean = false,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onPlayFromStart: (MediaVersion?, MediaAudioTrack?) -> Unit = { ver, audio -> onPlay(ver, audio) },
    onBack: () -> Unit,
    onLoadExternal: () -> Unit = {},
    onPlayExternal: (String) -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    onTogglePlayed: () -> Unit = {},
    onPlayVersion: (MediaVersion) -> Unit = {},
    onFetchSeasons: (String) -> Unit = {},
    onSelectSeason: (String) -> Unit = {},
    onPlayEpisode: (LibraryItem) -> Unit = {},
    onPlayEpisodeFromStart: (LibraryItem) -> Unit = onPlayEpisode,
    onPlayEpisodeVersion: (LibraryItem, MediaVersion) -> Unit = { ep, _ -> onPlayEpisode(ep) },
    onPlayEpisodeWithOptions: ((LibraryItem, MediaVersion?, MediaAudioTrack?, Boolean) -> Unit)? = null,
    onToggleEpisodeFavorite: (LibraryItem) -> Unit = {},
    onToggleEpisodePlayed: (LibraryItem) -> Unit = {},
    onPersonClick: (CastMember) -> Unit = {},
    onSearchCrossServerVersions: () -> Unit = {},
    onPlayCrossServerCandidate: (CrossServerVersionCandidate) -> Unit = {},
    onSimilarClick: (LibraryItem) -> Unit = {},
    onTrailerClick: (Trailer) -> Unit = {},
    onConsumeNotice: (Int) -> Unit = {},
    detailsTrailerUrlFlow: StateFlow<String?>? = null,
    detailsTrailerUrlsFlow: StateFlow<List<String>>? = null,
    onRequestDetailsTrailer: () -> Unit = {},
    onDetailsTrailerError: (String) -> Unit = {},
    returnFocus: DetailsReturnFocus? = null,
    onSaveReturnFocus: ((DetailsReturnFocus) -> Unit)? = null,
    onReturnFocusConsumed: (() -> Unit)? = null,
    appSettings: AppSettingsStore.Settings = AppSettingsStore.Settings(),
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    ratingSources: String = AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    autoPlayHeroTrailer: Boolean = true,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val sideMargin = DetailsSideMargin
    val isCompactMobile = false
    val item = detailsState.currentItem
    val md = detailsState.metadata
    val pageKey = item?.id ?: md?.externalIds?.imdb ?: md?.externalIds?.douban ?: md?.title
    val scrollState = rememberScrollState()
    val restoreTolerancePx = with(LocalDensity.current) { 12.dp.roundToPx() }

    var showVersionPanel by remember { mutableStateOf(false) }
    var showAudioPanel by remember { mutableStateOf(false) }
    var showCrossServerPanel by remember { mutableStateOf(false) }
    var showSeasonPanel by remember { mutableStateOf(false) }
    var showMediaInfoOverlay by remember { mutableStateOf(false) }
    var menuEpisode by remember { mutableStateOf<LibraryItem?>(null) }
    var lastMenuEpisodeId by remember(pageKey) {
        mutableStateOf(
            returnFocus?.takeIf { it.section == DetailsReturnSection.EPISODE }?.itemKey?.takeIf { it.isNotBlank() },
        )
    }
    var menuEpisodeSubVersions by remember { mutableStateOf(false) }
    var showOverviewReader by remember { mutableStateOf(false) }
    var overviewOverride by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    var episodeViewMode by remember(pageKey) {
        mutableStateOf(if (returnFocus?.episodeViewModeGrid == true) EpisodeViewMode.GRID else EpisodeViewMode.CARDS)
    }
    var episodeDescending by remember(pageKey, detailsState.selectedSeasonId) {
        mutableStateOf(returnFocus?.episodeDescending == true)
    }
    var episodeRowFocused by remember { mutableStateOf(false) }
    var episodePassingUp by remember(pageKey) { mutableStateOf(false) }
    var focusedEpisodeId by remember(pageKey) { mutableStateOf<String?>(null) }
    var backdropGlowColor by remember { mutableStateOf<Color?>(null) }
    var visibleNotice by remember { mutableStateOf<String?>(null) }
    var visibleNoticeTick by remember { mutableIntStateOf(0) }
    var heroHasFocus by remember { mutableStateOf(false) }
    var playButtonFocused by remember { mutableStateOf(false) }
    val heroFocusedSync = remember { mutableStateOf(false) }
    var heroUpGuardUntilMs by remember(pageKey) { mutableLongStateOf(0L) }
    var initialFallbackLandedOnCrossServer by remember(pageKey) { mutableStateOf(false) }

    val activeMenuEpisode = menuEpisode?.let { ep -> detailsState.episodes.firstOrNull { it.id == ep.id } ?: ep }
    val hasSideOverlay = showVersionPanel || showAudioPanel || showCrossServerPanel || showSeasonPanel ||
        showMediaInfoOverlay || activeMenuEpisode != null || overviewOverride != null || showOverviewReader
    var restoringReturnFocus by remember(pageKey, returnFocus) { mutableStateOf(returnFocus != null) }
    val verticalKeepInBoundsSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = 96.dp, keepWithinBounds = true, boundsPaddingDp = 96.dp, endBoundsPaddingDp = 112.dp,
        enabled = { !heroFocusedSync.value && !hasSideOverlay && !restoringReturnFocus },
    )
    LaunchedEffect(heroHasFocus, hasSideOverlay, restoringReturnFocus) {
        if (heroHasFocus && !hasSideOverlay && !restoringReturnFocus && scrollState.value > 0) {
            delay(60)
            if (heroHasFocus && !hasSideOverlay && !restoringReturnFocus && scrollState.value > 0) scrollState.animateScrollTo(0)
        }
    }

    val currentWatchingEpisode = remember(detailsState.episodes, item, detailsState.lastPlayedEpisodeId) {
        resolveCurrentWatchingEpisode(detailsState.episodes, item, detailsState.lastPlayedEpisodeId)
    }
    val mediaOwner = if (item?.type == ItemType.SERIES) (detailsState.detailsPreviewEpisode ?: currentWatchingEpisode) else item
    val availableVersions = mediaOwner?.mediaVersions.orEmpty()
    val defaultVersion = remember(
        availableVersions, appSettings.defaultVideoVersion, appSettings.videoPrefResolution,
        appSettings.videoPrefDynamicRange, appSettings.videoPrefAudioCodec, appSettings.videoPrefAudioChannels,
        appSettings.videoPrefBitrate, appSettings.videoPrefPriority,
    ) { selectDefaultVideoVersion(availableVersions, VideoVersionRule.fromSettings(appSettings)) }
    var selectedVersionId by remember(mediaOwner?.id) { mutableStateOf<String?>(null) }
    val activeVersion = remember(availableVersions, selectedVersionId, defaultVersion) {
        selectedVersionId?.let { id -> availableVersions.firstOrNull { it.id == id } } ?: defaultVersion ?: availableVersions.firstOrNull()
    }
    val availableAudioTracks = activeVersion?.audioTracks.orEmpty()
    val audioPolicy = remember(
        appSettings.defaultVideoVersion, appSettings.videoPrefAudioCodec, appSettings.videoPrefAudioChannels,
        md?.originalLanguage, md?.originalTitle, item?.originalTitle, mediaOwner?.originalTitle,
    ) {
        AudioTrackPreferencePolicy.fromSettings(
            settings = appSettings,
            originalLanguageHint = md?.originalLanguage,
            originalTitleHint = item?.originalTitle?.takeIf { it.isNotBlank() }
                ?: md?.originalTitle?.takeIf { it.isNotBlank() }
                ?: mediaOwner?.originalTitle?.takeIf { it.isNotBlank() },
        )
    }
    var selectedAudioOrder by remember(mediaOwner?.id, activeVersion?.id) { mutableStateOf<Int?>(null) }
    val activeAudio = remember(availableAudioTracks, selectedAudioOrder, audioPolicy) {
        selectedAudioOrder?.let { ord -> availableAudioTracks.firstOrNull { it.audioOrderIndex == ord } }
            ?: selectPreferredAudioTrack(availableAudioTracks, audioPolicy)
    }

    LaunchedEffect(detailsState.detailsNotice?.first) {
        val current = detailsState.detailsNotice ?: return@LaunchedEffect
        visibleNotice = current.second; visibleNoticeTick += 1; onConsumeNotice(current.first)
    }
    LaunchedEffect(visibleNoticeTick) { if (visibleNotice != null) { delay(2200); visibleNotice = null } }

    val playFocus = rememberTrackedFocusRequester()
    val specRowFocus = rememberTrackedFocusRequester()
    val seasonTriggerFocus = rememberTrackedFocusRequester()
    val episodeEntryFocus = rememberTrackedFocusRequester()
    val menuReturnEpisodeFocus = rememberTrackedFocusRequester()
    val versionCapsuleFocus = rememberTrackedFocusRequester()
    val audioCapsuleFocus = rememberTrackedFocusRequester()
    val crossServerButtonFocus = rememberTrackedFocusRequester()
    val overviewBoxFocus = rememberTrackedFocusRequester()
    val returnRowFocusRequester = remember { FocusRequester() }
    val castListState = rememberLazyListState()
    val trailerListState = rememberLazyListState()
    val similarListState = rememberLazyListState()
    var activeReturnFocus by remember(pageKey) { mutableStateOf(returnFocus) }
    LaunchedEffect(returnFocus) {
        if (returnFocus != null) activeReturnFocus = returnFocus
    }
    var focusedRowTarget by remember(pageKey) { mutableStateOf<Pair<DetailsReturnSection, String>?>(null) }
    val latestFocusedRowTarget by rememberUpdatedState(focusedRowTarget)
    val latestEpisodeRowFocused by rememberUpdatedState(episodeRowFocused)
    val latestFocusedEpisodeId by rememberUpdatedState(focusedEpisodeId)
    val latestHeroHasFocus by rememberUpdatedState(heroHasFocus)
    val latestPlayButtonFocused by rememberUpdatedState(playButtonFocused)
    val episodeAnchorRegistry = remember { CardMenuAnchorRegistry() }
    var episodeMenuAnchorRect by remember { mutableStateOf<Rect?>(null) }
    var pendingOverlayReturnFocus by remember { mutableStateOf<TrackedFocusRequester?>(null) }
    var pendingEpisodeMenuRestore by remember { mutableStateOf(false) }
    val overlayReturnGate = rememberOverlayReturnFocusGate(isOverlayOpen = hasSideOverlay) {
        val candidate = pendingOverlayReturnFocus ?: when {
            activeMenuEpisode != null || overviewOverride != null -> menuReturnEpisodeFocus
            showSeasonPanel -> seasonTriggerFocus
            showOverviewReader -> overviewBoxFocus
            showMediaInfoOverlay -> specRowFocus
            showAudioPanel -> audioCapsuleFocus
            showVersionPanel -> versionCapsuleFocus
            showCrossServerPanel -> crossServerButtonFocus
            else -> null
        }
        if (candidate === menuReturnEpisodeFocus && !menuReturnEpisodeFocus.isAttached && episodeEntryFocus.isAttached) {
            episodeEntryFocus
        } else {
            candidate
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val restoreFocusTo: (TrackedFocusRequester, FocusRequester?) -> Unit = { target, fallback ->
        pendingOverlayReturnFocus = target
        val returnEpoch = overlayReturnGate.currentEpoch()
        val isEpisodeHeaderTarget = target === seasonTriggerFocus
        coroutineScope.launch {
            try {
                // 浮窗卸载当帧已由 overlayReturnGate.resolveEnter 直接落焦 target；下一帧校验并兜底。
                withFrameNanos { }
                val alreadyLanded = if (isEpisodeHeaderTarget) latestEpisodeRowFocused else latestHeroHasFocus
                if (profile.isTv && alreadyLanded) return@launch
                for (attempt in 0 until 8) {
                    val ok = runCatching { target.requester.requestFocus() }.isSuccess
                    if (ok) {
                        if (!profile.isTv) return@launch
                        withFrameNanos { }
                        if (if (isEpisodeHeaderTarget) latestEpisodeRowFocused else latestHeroHasFocus) return@launch
                    }
                    if (attempt >= 3) delay(16) else withFrameNanos { }
                }
                overlayReturnGate.disarmReturn(returnEpoch)
                if (fallback != null) runCatching { fallback.requestFocus() }
            } finally {
                if (pendingOverlayReturnFocus === target) pendingOverlayReturnFocus = null
                overlayReturnGate.disarmReturn(returnEpoch)
            }
        }
    }
    LaunchedEffect(pendingEpisodeMenuRestore, hasSideOverlay) {
        if (!pendingEpisodeMenuRestore || hasSideOverlay) return@LaunchedEffect
        val returnEpoch = overlayReturnGate.currentEpoch()
        try {
            if (profile.isTv && latestEpisodeRowFocused) return@LaunchedEffect
            withFrameNanos { }
            if (profile.isTv && latestEpisodeRowFocused) return@LaunchedEffect
            for (attempt in 0 until 8) {
                yield()
                val ok = if (menuReturnEpisodeFocus.isAttached) {
                    runCatching { menuReturnEpisodeFocus.requester.requestFocus() }.isSuccess
                } else {
                    runCatching { episodeEntryFocus.requester.requestFocus() }.isSuccess
                }
                if (ok) {
                    if (!profile.isTv) return@LaunchedEffect
                    withFrameNanos { }
                    if (latestEpisodeRowFocused) return@LaunchedEffect
                }
                delay(16)
            }
            overlayReturnGate.disarmReturn(returnEpoch)
            runCatching { episodeEntryFocus.requester.requestFocus() }
        } finally {
            pendingEpisodeMenuRestore = false
            if (pendingOverlayReturnFocus === menuReturnEpisodeFocus || pendingOverlayReturnFocus === episodeEntryFocus) {
                pendingOverlayReturnFocus = null
            }
            overlayReturnGate.disarmReturn(returnEpoch)
        }
    }

    ArkBackHandler(enabled = overviewOverride != null) {
        overviewOverride = null
        if (activeMenuEpisode == null) { pendingOverlayReturnFocus = menuReturnEpisodeFocus; pendingEpisodeMenuRestore = true }
    }
    ArkBackHandler(enabled = overviewOverride == null && showOverviewReader) {
        showOverviewReader = false; restoreFocusTo(overviewBoxFocus, playFocus.requester)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && showMediaInfoOverlay) {
        showMediaInfoOverlay = false; restoreFocusTo(specRowFocus, playFocus.requester)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && menuEpisodeSubVersions) { menuEpisodeSubVersions = false }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && !menuEpisodeSubVersions && activeMenuEpisode != null) {
        pendingOverlayReturnFocus = menuReturnEpisodeFocus; pendingEpisodeMenuRestore = true; menuEpisode = null
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && showSeasonPanel) {
        showSeasonPanel = false; restoreFocusTo(seasonTriggerFocus, playFocus.requester)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && !showSeasonPanel && showAudioPanel) {
        showAudioPanel = false; restoreFocusTo(audioCapsuleFocus, playFocus.requester)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && !showSeasonPanel && !showAudioPanel && showVersionPanel) {
        showVersionPanel = false; restoreFocusTo(versionCapsuleFocus, playFocus.requester)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && !showSeasonPanel && !showAudioPanel && !showVersionPanel && showCrossServerPanel) {
        showCrossServerPanel = false; restoreFocusTo(crossServerButtonFocus, playFocus.requester)
    }

    val backdrop = item?.backdropUrl ?: md?.backdropUrl ?: md?.posterUrl ?: item?.imageTag
    val castList = remember(md?.cast, item?.castMembers) {
        md?.cast?.takeIf { it.isNotEmpty() } ?: item?.castMembers.orEmpty()
    }
    val trailerList = remember(detailsState.externalVideos, md?.trailers, backdrop) {
        buildDetailsTrailerItems(
            externalVideos = detailsState.externalVideos,
            trailers = md?.trailers.orEmpty(),
            fallbackBackdropUrl = backdrop,
        )
    }
    val castReturnTargetIdx = remember(activeReturnFocus, castList) {
        val rf = activeReturnFocus?.takeIf { it.section == DetailsReturnSection.CAST } ?: return@remember null
        if (castList.isEmpty()) return@remember null
        castList.indexOfFirst { castMemberReturnKey(it) == rf.itemKey }
            .takeIf { it >= 0 }
            ?: rf.fallbackIndex.coerceIn(0, castList.lastIndex)
    }
    val trailerReturnTargetIdx = remember(activeReturnFocus, trailerList) {
        val rf = activeReturnFocus?.takeIf { it.section == DetailsReturnSection.TRAILER } ?: return@remember null
        if (trailerList.isEmpty()) return@remember null
        trailerList.indexOfFirst { it.key == rf.itemKey }
            .takeIf { it >= 0 }
            ?: rf.fallbackIndex.coerceIn(0, trailerList.lastIndex)
    }
    val similarReturnTargetIdx = remember(activeReturnFocus, detailsState.similarItems) {
        val rf = activeReturnFocus?.takeIf { it.section == DetailsReturnSection.SIMILAR } ?: return@remember null
        if (detailsState.similarItems.isEmpty()) return@remember null
        detailsState.similarItems.indexOfFirst { it.id == rf.itemKey }
            .takeIf { it >= 0 }
            ?: rf.fallbackIndex.coerceIn(0, detailsState.similarItems.lastIndex)
    }

    var episodeSectionTopPx by remember { mutableIntStateOf(0) }
    val episodeTopPadPx = with(LocalDensity.current) { 34.dp.toPx().roundToInt() }
    var initialFocusHandled by remember(pageKey) { mutableStateOf(false) }
    var hasUserNavigatedSinceEntry by remember(pageKey) { mutableStateOf(false) }
    val hasPlayableItem = item != null

    // 首次进页首焦 Effect：独立于 loading / 异步列表 .size，彻底杜绝异步回包取消协程后跳过播放按钮落焦。
    LaunchedEffect(pageKey, profile.isTv, hasPlayableItem, returnFocus == null) {
        if (pageKey == null || returnFocus != null) return@LaunchedEffect
        val upgradingFromFallback = initialFocusHandled && initialFallbackLandedOnCrossServer && hasPlayableItem && !hasUserNavigatedSinceEntry
        if (initialFocusHandled && !upgradingFromFallback) return@LaunchedEffect
        restoringReturnFocus = false
        if (!upgradingFromFallback) {
            scrollState.scrollTo(0)
            if (castListState.firstVisibleItemIndex > 0 || castListState.firstVisibleItemScrollOffset > 0) {
                castListState.scrollToItem(0)
            }
            if (trailerListState.firstVisibleItemIndex > 0 || trailerListState.firstVisibleItemScrollOffset > 0) {
                trailerListState.scrollToItem(0)
            }
            if (similarListState.firstVisibleItemIndex > 0 || similarListState.firstVisibleItemScrollOffset > 0) {
                similarListState.scrollToItem(0)
            }
        }
        if (!profile.isTv) {
            initialFocusHandled = true
            return@LaunchedEffect
        }
        if (hasPlayableItem) {
            var landed = false
            for (attempt in 0 until 16) {
                if (hasSideOverlay || hasUserNavigatedSinceEntry) break
                withFrameNanos { }
                if (latestPlayButtonFocused) {
                    landed = true
                    break
                }
                val ok = runCatching { playFocus.requester.requestFocus() }.isSuccess
                withFrameNanos { }
                if (ok && latestPlayButtonFocused) {
                    landed = true
                    break
                }
                if (attempt >= 5) delay(16)
            }
            if (landed || hasUserNavigatedSinceEntry) {
                initialFocusHandled = true
                initialFallbackLandedOnCrossServer = false
            }
        } else {
            // 榜单/搜索纯元数据首帧 item == null 时播放按钮禁用，先平稳落焦「其它片源」；待异步匹配命中后再切回播放按钮。
            var landedFallback = false
            for (attempt in 0 until 12) {
                if (hasSideOverlay || hasUserNavigatedSinceEntry) break
                withFrameNanos { }
                val ok = runCatching { crossServerButtonFocus.requester.requestFocus() }.isSuccess
                withFrameNanos { }
                if (ok && latestHeroHasFocus) {
                    landedFallback = true
                    break
                }
                if (attempt >= 4) delay(16)
            }
            if (landedFallback || hasUserNavigatedSinceEntry) {
                initialFocusHandled = true
                initialFallbackLandedOnCrossServer = landedFallback
            }
        }
    }

    // 返回恢复焦点 Effect：仅在 returnFocus != null 时等待对应列表加载并恢复精准位置。
    LaunchedEffect(
        pageKey,
        returnFocus,
        profile.isTv,
        loading,
        detailsState.episodes.size,
        castList.size,
        trailerList.size,
        detailsState.similarItems.size,
    ) {
        if (pageKey == null) return@LaunchedEffect
        val pending = returnFocus ?: return@LaunchedEffect
        val waitingForTargetList = loading && when (pending.section) {
            DetailsReturnSection.EPISODE -> detailsState.episodes.isEmpty()
            DetailsReturnSection.CAST -> castList.isEmpty()
            DetailsReturnSection.TRAILER -> trailerList.isEmpty()
            DetailsReturnSection.SIMILAR -> detailsState.similarItems.isEmpty()
            DetailsReturnSection.PLAY, DetailsReturnSection.CROSS_SERVER -> false
        }
        if (waitingForTargetList) return@LaunchedEffect
        initialFocusHandled = true
        restoringReturnFocus = true
        try {
            if (!profile.isTv) {
                if (pending.scrollY > 0) {
                    withFrameNanos { }
                    scrollState.scrollTo(pending.scrollY.coerceIn(0, scrollState.maxValue))
                }
                onReturnFocusConsumed?.invoke()
                return@LaunchedEffect
            }
            withFrameNanos { }
            if (pending.section == DetailsReturnSection.EPISODE) {
                if (pending.itemKey.isNotBlank()) lastMenuEpisodeId = pending.itemKey
                episodeViewMode = if (pending.episodeViewModeGrid) EpisodeViewMode.GRID else EpisodeViewMode.CARDS
                episodeDescending = pending.episodeDescending
            }
            if (pending.scrollY > 0) {
                // 等待底部行（演职员/预告片/更多类似的）完成测量撑开 scrollState.maxValue，避免沿用上一级短详情页的旧高度被截断。
                for (waitFrame in 0 until 12) {
                    if (scrollState.maxValue >= (pending.scrollY - restoreTolerancePx).coerceAtLeast(0)) break
                    withFrameNanos { }
                }
                scrollState.scrollTo(pending.scrollY.coerceIn(0, scrollState.maxValue))
                withFrameNanos { }
            }
            var landed = false
            when (pending.section) {
                DetailsReturnSection.PLAY -> {
                    scrollState.scrollTo(0)
                    for (attempt in 0 until 12) {
                        val ok = runCatching { playFocus.requester.requestFocus() }.isSuccess
                        withFrameNanos { }
                        if (ok && latestPlayButtonFocused) { landed = true; break }
                    }
                }
                DetailsReturnSection.CROSS_SERVER -> {
                    scrollState.scrollTo(0)
                    for (attempt in 0 until 12) {
                        val ok = runCatching { crossServerButtonFocus.requester.requestFocus() }.isSuccess
                        withFrameNanos { }
                        if (ok && latestHeroHasFocus) { landed = true; break }
                    }
                }
                DetailsReturnSection.EPISODE -> {
                    if (detailsState.episodes.isNotEmpty()) {
                        val desiredEpId = pending.itemKey
                        for (attempt in 0 until 32) {
                            if (pending.scrollY > 0) {
                                val targetY = pending.scrollY.coerceIn(0, scrollState.maxValue)
                                if (scrollState.value != targetY) {
                                    scrollState.scrollTo(targetY)
                                    withFrameNanos { }
                                }
                            }
                            val ok = runCatching { menuReturnEpisodeFocus.requester.requestFocus() }.isSuccess
                            withFrameNanos { }
                            val epHit = latestEpisodeRowFocused &&
                                (desiredEpId.isBlank() || latestFocusedEpisodeId == desiredEpId)
                            if (ok && epHit) {
                                withFrameNanos { }
                                if (latestEpisodeRowFocused &&
                                    (desiredEpId.isBlank() || latestFocusedEpisodeId == desiredEpId)
                                ) {
                                    landed = true
                                    break
                                }
                            }
                            if (attempt >= 12) delay(16)
                        }
                    }
                }
                DetailsReturnSection.CAST -> {
                    val idx = castReturnTargetIdx
                    if (idx != null && idx in castList.indices) {
                        val desiredKey = castMemberReturnKey(castList[idx])
                        for (attempt in 0 until 32) {
                            if (pending.scrollY > 0) {
                                val targetY = pending.scrollY.coerceIn(0, scrollState.maxValue)
                                if (scrollState.value != targetY) {
                                    scrollState.scrollTo(targetY)
                                    withFrameNanos { }
                                }
                            }
                            if (castListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                castListState.scrollToItem(idx)
                                withFrameNanos { }
                                continue
                            }
                            if (attempt == 3 || attempt == 10) {
                                castListState.scrollToItem(idx)
                                withFrameNanos { }
                            }
                            val ok = runCatching { returnRowFocusRequester.requestFocus() }.isSuccess
                            withFrameNanos { }
                            val hit = latestFocusedRowTarget == (DetailsReturnSection.CAST to desiredKey)
                            if (ok && hit) {
                                withFrameNanos { }
                                if (latestFocusedRowTarget == (DetailsReturnSection.CAST to desiredKey)) { landed = true; break }
                            }
                            if (attempt >= 12) delay(16)
                        }
                    }
                }
                DetailsReturnSection.TRAILER -> {
                    val idx = trailerReturnTargetIdx
                    if (idx != null && idx in trailerList.indices) {
                        val desiredKey = trailerList[idx].key
                        for (attempt in 0 until 32) {
                            if (pending.scrollY > 0) {
                                val targetY = pending.scrollY.coerceIn(0, scrollState.maxValue)
                                if (scrollState.value != targetY) {
                                    scrollState.scrollTo(targetY)
                                    withFrameNanos { }
                                }
                            }
                            if (trailerListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                trailerListState.scrollToItem(idx)
                                withFrameNanos { }
                                continue
                            }
                            if (attempt == 3 || attempt == 10) {
                                trailerListState.scrollToItem(idx)
                                withFrameNanos { }
                            }
                            val ok = runCatching { returnRowFocusRequester.requestFocus() }.isSuccess
                            withFrameNanos { }
                            val hit = latestFocusedRowTarget == (DetailsReturnSection.TRAILER to desiredKey)
                            if (ok && hit) {
                                withFrameNanos { }
                                if (latestFocusedRowTarget == (DetailsReturnSection.TRAILER to desiredKey)) { landed = true; break }
                            }
                            if (attempt >= 12) delay(16)
                        }
                    }
                }
                DetailsReturnSection.SIMILAR -> {
                    val idx = similarReturnTargetIdx
                    if (idx != null && idx in detailsState.similarItems.indices) {
                        val desiredKey = detailsState.similarItems[idx].id
                        for (attempt in 0 until 32) {
                            if (pending.scrollY > 0) {
                                val targetY = pending.scrollY.coerceIn(0, scrollState.maxValue)
                                if (scrollState.value != targetY) {
                                    scrollState.scrollTo(targetY)
                                    withFrameNanos { }
                                }
                            }
                            if (similarListState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                                similarListState.scrollToItem(idx)
                                withFrameNanos { }
                                continue
                            }
                            if (attempt == 3 || attempt == 10) {
                                similarListState.scrollToItem(idx)
                                withFrameNanos { }
                            }
                            val ok = runCatching { returnRowFocusRequester.requestFocus() }.isSuccess
                            withFrameNanos { }
                            val hit = latestFocusedRowTarget == (DetailsReturnSection.SIMILAR to desiredKey)
                            if (ok && hit) {
                                withFrameNanos { }
                                if (latestFocusedRowTarget == (DetailsReturnSection.SIMILAR to desiredKey)) { landed = true; break }
                            }
                            if (attempt >= 12) delay(16)
                        }
                    }
                }
            }
            if (landed && pending.scrollY > 0) {
                // 落焦后二次校准纵滚位置，抵消 requestFocus 内部默认 bringIntoView 可能引发的半屏偏移。
                withFrameNanos { }
                scrollState.scrollTo(pending.scrollY.coerceIn(0, scrollState.maxValue))
            }
            if (!landed) {
                runCatching { playFocus.requester.requestFocus() }
            }
            onReturnFocusConsumed?.invoke()
        } finally {
            restoringReturnFocus = false
        }
    }
    LaunchedEffect(md?.externalIds?.imdb, md?.externalIds?.douban, item?.imdbId, item?.doubanId) {
        val hasExternalId = !md?.externalIds?.imdb.isNullOrBlank() ||
            !md?.externalIds?.douban.isNullOrBlank() ||
            !item?.imdbId.isNullOrBlank() ||
            !item?.doubanId.isNullOrBlank()
        if (hasExternalId && detailsState.externalVideos.isEmpty()) onLoadExternal()
    }
    val seriesId = item?.takeIf { it.type == ItemType.SERIES }?.id
    LaunchedEffect(seriesId) { if (seriesId != null) onFetchSeasons(seriesId) }

    val displayTitle = when {
        item?.type == ItemType.EPISODE && !item.seriesName.isNullOrBlank() -> item.seriesName!!
        !md?.title.isNullOrBlank() -> md!!.title
        !item?.name.isNullOrBlank() -> item!!.name
        else -> "—"
    }
    val eyebrowText = remember(item, detailsState.seasons.size, detailsState.episodes.size) {
        when {
            item == null -> null
            item.type == ItemType.EPISODE -> item.formatEpisodeEyebrowText()
            item.type == ItemType.SERIES && (detailsState.seasons.isNotEmpty() || detailsState.episodes.isNotEmpty()) -> buildList {
                if (detailsState.seasons.isNotEmpty()) add("共 ${detailsState.seasons.size} 季")
                if (detailsState.episodes.isNotEmpty()) {
                    val prefix = if (detailsState.seasons.size > 1) "本季 " else ""
                    add("${prefix}${detailsState.episodes.size} 集")
                }
            }.joinToString(" · ")
            else -> null
        }
    }
    val overview = remember(item?.overview, md?.overview) {
        val srvOv = item?.overview?.takeIf { it.isNotBlank() && !isWikipediaDisambiguation(null, it) }
        val mdOv = md?.overview?.takeIf { it.isNotBlank() && !isWikipediaDisambiguation(null, it) }
        srvOv ?: mdOv
    }
    val enabledRatingSources = remember(ratingSources) { AppSettingsStore.parseRatingSources(ratingSources) }
    val ratingBadges = remember(md?.ratings, item?.communityRating, item?.criticRating, enabledRatingSources) {
        buildRatingBadges(
            ratings = md?.ratings,
            serverCommunityRating = item?.communityRating,
            serverCriticRating = item?.criticRating,
            enabledSources = enabledRatingSources,
            maxCount = 6,
        )
    }
    val metaTextLine = remember(md, item) {
        buildList {
            (item?.year ?: md?.year)?.let { add("$it") }
            item?.runTicks?.let { ticks ->
                val mins = (ticks / 10_000_000) / 60
                if (mins > 0) add(if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}分钟")
            }
            val genres = item?.genres?.takeIf { it.isNotEmpty() } ?: md?.genres.orEmpty()
            if (genres.isNotEmpty()) add(genres.take(2).joinToString(" / "))
            item?.officialRating?.takeIf { it.isNotBlank() }?.let(::add)
        }.joinToString("  ·  ")
    }
    LaunchedEffect(backdrop) { backdropGlowColor = backdrop?.let { ImagePaletteExtractor.peekCachedColor(it) } }
    val ambientColor = remember(backdropGlowColor) { ImagePaletteExtractor.deriveAmbientBackdropColor(backdropGlowColor) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var lifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> lifecycleStarted = true
                Lifecycle.Event.ON_STOP -> lifecycleStarted = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val allowAutoTrailer = autoPlayHeroTrailer && resolveShouldAutoPlayHeroTrailer(profile)
    val collectedDetailsTrailer = detailsTrailerUrlFlow?.collectAsStateWithLifecycle()?.value
    val collectedDetailsTrailerList = detailsTrailerUrlsFlow?.collectAsStateWithLifecycle()?.value.orEmpty()
    val effectiveDetailsTrailers = remember(collectedDetailsTrailerList, collectedDetailsTrailer) {
        if (collectedDetailsTrailerList.isNotEmpty()) collectedDetailsTrailerList else listOfNotNull(collectedDetailsTrailer)
    }
    val trailerThresholdPx = with(LocalDensity.current) { 40.dp.roundToPx() }
    val nearTopForTrailer by remember(scrollState, trailerThresholdPx) {
        derivedStateOf { scrollState.value <= trailerThresholdPx }
    }
    val effectiveDetailsTrailerVisible = allowAutoTrailer && lifecycleStarted && nearTopForTrailer && !hasSideOverlay
    val detailsTrailerTargetId = remember(item?.id, item?.seriesId, md?.externalIds?.imdb, md?.externalIds?.douban, md?.title) {
        when {
            item != null -> if (item.type == ItemType.EPISODE && !item.seriesId.isNullOrBlank()) item.seriesId else item.id
            else -> md?.externalIds?.imdb ?: md?.externalIds?.douban ?: md?.title
        }
    }
    val latestOnRequestDetailsTrailer by rememberUpdatedState(onRequestDetailsTrailer)
    val latestOnDetailsTrailerError by rememberUpdatedState(onDetailsTrailerError)
    var idleTrailerArmed by remember(detailsTrailerTargetId, effectiveDetailsTrailerVisible) { mutableStateOf(false) }
    LaunchedEffect(detailsTrailerTargetId, allowAutoTrailer, effectiveDetailsTrailerVisible) {
        idleTrailerArmed = false
        if (allowAutoTrailer && effectiveDetailsTrailerVisible && detailsTrailerTargetId != null) {
            delay(3_200L)
            idleTrailerArmed = true
        }
    }
    LaunchedEffect(
        detailsTrailerTargetId,
        allowAutoTrailer,
        effectiveDetailsTrailerVisible,
        item?.remoteTrailerUrl,
        item?.doubanId,
        item?.imdbId,
        md?.externalIds?.douban,
        md?.externalIds?.imdb,
        detailsState.externalVideos,
    ) {
        if (allowAutoTrailer && effectiveDetailsTrailerVisible && detailsTrailerTargetId != null) {
            delay(1_200L)
            latestOnRequestDetailsTrailer()
        }
    }
    val trailerServer = detailsState.detailServer ?: activeServer
    val trailerAuthUrl = remember(trailerServer?.baseUrl) { trailerServer?.baseUrl }
    val trailerAuthHeaders = remember(trailerServer?.accessToken) {
        trailerServer?.accessToken?.takeIf { it.isNotBlank() }?.let { mapOf("X-Emby-Token" to it) }.orEmpty()
    }
    val trailerState = rememberHeroTrailerPlayer(
        heroId = detailsTrailerTargetId,
        collectedTrailers = effectiveDetailsTrailers,
        allowAutoTrailer = allowAutoTrailer,
        effectiveHeroVisible = effectiveDetailsTrailerVisible && idleTrailerArmed,
        lifecycleStarted = lifecycleStarted,
        heroTrailerAuthUrl = trailerAuthUrl,
        heroTrailerAuthHeaders = trailerAuthHeaders,
        onTrailerError = latestOnDetailsTrailerError,
        trailerAudioEnabled = appSettings.trailerAudioEnabled,
        initialDelayMs = 150L,
    )
    val activeTrailerPlayer = trailerState.player
    val trailerReady = trailerState.ready
    val backdropAlpha by animateFloatAsState(
        targetValue = if (trailerReady) 0f else 1f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "details_backdrop_alpha",
    )
    var trailerUserActivityTick by remember(detailsTrailerTargetId) { mutableLongStateOf(0L) }
    // 详情页保留背景静音预告片播放，不再自动隐藏核心简介与操作栏，避免打断阅读或吞掉方向键。
    val trailerImmersive = false
    val foregroundAlpha = 1f
    val scrimAlpha = 1f
    val badgeAlpha = 0f

    CompositionLocalProvider(LocalCardMenuAnchorRegistry provides episodeAnchorRegistry) {
    Box(
        modifier
            .fillMaxSize()
            .background(DetailsBgBrush)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) episodeAnchorRegistry.rootOriginInWindow = coords.positionInWindow()
            }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key != Key.Back && ev.key != Key.Escape) {
                    trailerUserActivityTick++
                    if (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
                        ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight
                    ) {
                        hasUserNavigatedSinceEntry = true
                    }
                }
                false
            },
    ) {
        DetailsBackdropLayer(
            backdrop = backdrop,
            ambientColor = ambientColor,
            scrollState = scrollState,
            onBackdropGlowColor = { backdropGlowColor = it },
            activeTrailerPlayer = activeTrailerPlayer,
            backdropAlpha = backdropAlpha,
            scrimAlpha = scrimAlpha,
        )
        if (loading) {
            if (item == null) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            } else {
                CircularProgressIndicator(
                    color = ArkTextPrimary.copy(alpha = 0.62f), strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .graphicsLayer { alpha = foregroundAlpha }
                        .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                        .padding(top = if (isCompactMobile) rememberCompactTopSafePadding(extra = 6.dp) else 28.dp, end = sideMargin)
                        .size(18.dp),
                )
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = foregroundAlpha }) {
            MediaDetailsScrollContent(
            profile = profile,
            viewportHeight = maxHeight,
            scrollState = scrollState,
            verticalKeepInBoundsSpec = verticalKeepInBoundsSpec,
            data = DetailsScrollData(
                detailsState = detailsState,
                activeServer = activeServer,
                favorites = favorites,
                item = item,
                md = md,
                backdrop = backdrop,
                displayTitle = displayTitle,
                eyebrowText = eyebrowText,
                ratingBadges = ratingBadges,
                metaTextLine = metaTextLine,
                overview = overview,
                mediaOwner = mediaOwner,
                activeVersion = activeVersion,
                activeAudio = activeAudio,
                hasExplicitAudioSelection = selectedAudioOrder != null,
                hasMultiVersion = availableVersions.size > 1,
                hasMultiAudio = availableAudioTracks.size > 1,
                currentWatchingEpisode = currentWatchingEpisode,
                showCrossServerPanel = showCrossServerPanel,
                isCompactMobile = isCompactMobile,
                sideMargin = sideMargin,
                episodeViewMode = episodeViewMode,
                episodeDescending = episodeDescending,
                showCardWatchIndicators = showCardWatchIndicators,
                showCardRatings = showCardRatings,
                cardGlowEnabled = cardGlowEnabled,
                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            ),
            focus = DetailsScrollFocusState(
                hasSideOverlay = hasSideOverlay,
                overlayReturnGate = overlayReturnGate,
                awaitingInitialPlayFocus = profile.isTv && returnFocus == null && !initialFocusHandled && !hasSideOverlay && item != null,
                playFocus = playFocus,
                specRowFocus = specRowFocus,
                versionCapsuleFocus = versionCapsuleFocus,
                audioCapsuleFocus = audioCapsuleFocus,
                crossServerButtonFocus = crossServerButtonFocus,
                overviewBoxFocus = overviewBoxFocus,
                seasonTriggerFocus = seasonTriggerFocus,
                episodeEntryFocus = episodeEntryFocus,
                menuReturnEpisodeFocus = menuReturnEpisodeFocus,
                lastMenuEpisodeId = lastMenuEpisodeId,
                episodeRowFocused = episodeRowFocused,
                episodePassingUp = episodePassingUp,
                castListState = castListState,
                trailerListState = trailerListState,
                similarListState = similarListState,
                castReturnTargetIdx = castReturnTargetIdx,
                trailerReturnTargetIdx = trailerReturnTargetIdx,
                similarReturnTargetIdx = similarReturnTargetIdx,
                returnRowFocusRequester = returnRowFocusRequester,
                unpinLeftFocus = unpinLeftFocus,
            ),
            actions = DetailsScrollActions(
                onHeroFocusChanged = {
                    heroHasFocus = it
                    heroFocusedSync.value = it
                },
                onPlayButtonFocusChanged = { playButtonFocused = it },
                shouldBlockHeroUpToSpec = { SystemClock.uptimeMillis() < heroUpGuardUntilMs },
                onOpenMediaInfo = { showMediaInfoOverlay = true },
                onOpenOverviewReader = { showOverviewReader = true },
                onOpenVersionPanel = { showVersionPanel = true },
                onOpenAudioPanel = { showAudioPanel = true },
                onOpenSeasonPanel = { showSeasonPanel = true },
                onPlay = { ver, audio ->
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.PLAY, "", 0, 0))
                    onPlay(ver, audio)
                },
                onPlayFromStart = { ver, audio ->
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.PLAY, "", 0, 0))
                    onPlayFromStart(ver, audio)
                },
                onToggleFavorite = onToggleFavorite,
                onTogglePlayed = onTogglePlayed,
                onOpenCrossServer = { onSearchCrossServerVersions(); showCrossServerPanel = true },
                onJumpDownToEpisodes = {
                    heroFocusedSync.value = false
                    episodePassingUp = false
                    coroutineScope.launch {
                        if (episodeSectionTopPx > 0) scrollState.animateScrollTo((episodeSectionTopPx - episodeTopPadPx).coerceAtLeast(0))
                        for (attempt in 0 until 10) {
                            yield(); if (runCatching { episodeEntryFocus.requester.requestFocus() }.isSuccess) break; delay(30)
                        }
                    }
                },
                onPrepareLeaveHeroDown = { heroFocusedSync.value = false },
                onJumpUpToHeroPlay = {
                    episodePassingUp = false
                    heroUpGuardUntilMs = SystemClock.uptimeMillis() + 200L
                    coroutineScope.launch {
                        scrollState.animateScrollTo(0)
                        val canFocusPlay = item != null
                        for (attempt in 0 until 10) {
                            withFrameNanos { }
                            if (canFocusPlay) {
                                val ok = runCatching { playFocus.requester.requestFocus() }.isSuccess
                                withFrameNanos { }
                                if (ok && latestPlayButtonFocused) break
                            } else {
                                val ok = runCatching { crossServerButtonFocus.requester.requestFocus() }.isSuccess ||
                                    runCatching { overviewBoxFocus.requester.requestFocus() }.isSuccess
                                withFrameNanos { }
                                if (ok && latestHeroHasFocus) break
                            }
                            if (attempt >= 4) delay(16)
                        }
                    }
                },
                onEnterEpisodesFromBelow = {
                    episodePassingUp = true
                    coroutineScope.launch {
                        if (episodeSectionTopPx > 0) {
                            scrollState.animateScrollTo((episodeSectionTopPx - episodeTopPadPx).coerceAtLeast(0))
                        }
                        for (attempt in 0 until 10) {
                            withFrameNanos { }
                            val ok = runCatching { episodeEntryFocus.requester.requestFocus() }.isSuccess
                            withFrameNanos { }
                            if (ok && latestEpisodeRowFocused) break
                            if (attempt >= 4) delay(16)
                        }
                    }
                    true
                },
                onUserInteractInEpisodes = { episodePassingUp = false },
                onSelectSeason = onSelectSeason,
                onEpisodeViewModeChange = { episodeViewMode = it },
                onEpisodeDescendingChange = { episodeDescending = it },
                onPlayEpisode = { ep ->
                    val matchingVer = activeVersion?.takeIf { v ->
                        selectedVersionId != null && mediaOwner?.id == ep.id && ep.mediaVersions.any { it.id == v.id }
                    }
                    val matchingAudio = if (selectedAudioOrder != null && mediaOwner?.id == ep.id) activeAudio else null
                    onSaveReturnFocus?.invoke(
                        DetailsReturnFocus(
                            section = DetailsReturnSection.EPISODE,
                            itemKey = ep.id,
                            fallbackIndex = 0,
                            scrollY = scrollState.value,
                            episodeViewModeGrid = episodeViewMode == EpisodeViewMode.GRID,
                            episodeDescending = episodeDescending,
                        ),
                    )
                    if (onPlayEpisodeWithOptions != null) {
                        onPlayEpisodeWithOptions(ep, matchingVer, matchingAudio, false)
                    } else if (matchingVer != null) {
                        onPlayEpisodeVersion(ep, matchingVer)
                    } else {
                        onPlayEpisode(ep)
                    }
                },
                onLongClickEpisode = { ep ->
                    episodeMenuAnchorRect = episodeAnchorRegistry.snapshotLocalAnchor()
                    lastMenuEpisodeId = ep.id
                    menuEpisodeSubVersions = false
                    menuEpisode = ep
                },
                onEpisodeRowFocusChanged = {
                    episodeRowFocused = it
                    if (!it) {
                        focusedEpisodeId = null
                        episodePassingUp = false
                    }
                },
                onEpisodeFocusChanged = { epId, nowFocused ->
                    if (nowFocused) focusedEpisodeId = epId
                    else if (focusedEpisodeId == epId) focusedEpisodeId = null
                },
                onEpisodeSectionPositioned = { episodeSectionTopPx = it },
                onPersonClick = { idx, member ->
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.CAST, castMemberReturnKey(member), idx, scrollState.value))
                    onPersonClick(member)
                },
                onTrailerClick = { idx, itemModel ->
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.TRAILER, itemModel.key, idx, scrollState.value))
                    onTrailerClick(itemModel.trailer)
                },
                onPlayExternal = { idx, itemModel ->
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.TRAILER, itemModel.key, idx, scrollState.value))
                    onPlayExternal(itemModel.video.url)
                },
                onSimilarClick = { idx, sim ->
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.SIMILAR, sim.id, idx, scrollState.value))
                    onSimilarClick(sim)
                },
                onRowCardFocusChanged = { sec, key, nowFocused ->
                    if (nowFocused) heroFocusedSync.value = false
                    val pair = sec to key
                    if (nowFocused) focusedRowTarget = pair
                    else if (focusedRowTarget == pair) focusedRowTarget = null
                },
            ),
        )
        }
        TrailerImmersiveBadge(
            title = displayTitle,
            trailerAudioEnabled = appSettings.trailerAudioEnabled,
            currentIndex = trailerState.currentIndex,
            totalCount = trailerState.totalCount,
            alpha = badgeAlpha,
            modifier = Modifier.align(Alignment.BottomStart),
        )
        if (resolveShouldShowPageBackButton(profile) && !hasSideOverlay) {
            ArkCompactBackButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart)
                    .padding(start = sideMargin, top = if (isCompactMobile) rememberCompactTopSafePadding(extra = 6.dp) else 14.dp),
            )
        }
        MediaDetailsPanelHost(
            detailsState = detailsState, servers = servers, activeServer = activeServer, favorites = favorites,
            item = item, mediaOwner = mediaOwner, md = md, profile = profile, displayTitle = displayTitle, overview = overview,
            availableVersions = availableVersions, activeVersion = activeVersion,
            availableAudioTracks = availableAudioTracks, activeAudio = activeAudio,
            selectedAudioOrder = selectedAudioOrder,
            showVersionPanel = showVersionPanel, showAudioPanel = showAudioPanel,
            showCrossServerPanel = showCrossServerPanel, showSeasonPanel = showSeasonPanel,
            showMediaInfoOverlay = showMediaInfoOverlay,
            activeMenuEpisode = activeMenuEpisode,
            episodeMenuAnchorRect = episodeMenuAnchorRect,
            menuEpisodeSubVersions = menuEpisodeSubVersions,
            episodeViewMode = episodeViewMode,
            episodeDescending = episodeDescending,
            showOverviewReader = showOverviewReader,
            overviewOverride = overviewOverride, visibleNotice = visibleNotice,
            specRowFocus = specRowFocus, versionCapsuleFocus = versionCapsuleFocus, audioCapsuleFocus = audioCapsuleFocus,
            crossServerButtonFocus = crossServerButtonFocus, seasonTriggerFocus = seasonTriggerFocus,
            overviewBoxFocus = overviewBoxFocus,
            playFocus = playFocus.requester,
            restoreFocusTo = restoreFocusTo,
            onRestoreEpisodeFocus = {
                pendingOverlayReturnFocus = menuReturnEpisodeFocus
                pendingEpisodeMenuRestore = true
            },
            onSelectVersionId = { selectedVersionId = it }, onSelectAudioOrder = { selectedAudioOrder = it },
            onSelectSeason = onSelectSeason,
            onToggleEpisodeDescending = {
                episodeDescending = !episodeDescending
                lastMenuEpisodeId = null
                pendingOverlayReturnFocus = episodeEntryFocus
                pendingEpisodeMenuRestore = true
            },
            onToggleEpisodeViewMode = {
                episodeViewMode = if (episodeViewMode == EpisodeViewMode.GRID) EpisodeViewMode.CARDS else EpisodeViewMode.GRID
                pendingOverlayReturnFocus = menuReturnEpisodeFocus
                pendingEpisodeMenuRestore = true
            },
            onSetShowVersionPanel = { showVersionPanel = it }, onSetShowAudioPanel = { showAudioPanel = it },
            onSetShowCrossServerPanel = { showCrossServerPanel = it },
            onSetShowSeasonPanel = { showSeasonPanel = it },
            onSetShowMediaInfoOverlay = { showMediaInfoOverlay = it }, onSetMenuEpisode = { menuEpisode = it },
            onSetMenuEpisodeSubVersions = { menuEpisodeSubVersions = it },
            onSetShowOverviewReader = { showOverviewReader = it }, onSetOverviewOverride = { overviewOverride = it },
            onPlay = { ver, audio ->
                onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.PLAY, "", 0, 0))
                onPlay(ver, audio)
            },
            onPlayEpisode = { ep ->
                val matchingVer = activeVersion?.takeIf { v ->
                    selectedVersionId != null && mediaOwner?.id == ep.id && ep.mediaVersions.any { it.id == v.id }
                }
                val matchingAudio = if (selectedAudioOrder != null && mediaOwner?.id == ep.id) activeAudio else null
                onSaveReturnFocus?.invoke(
                    DetailsReturnFocus(
                        section = DetailsReturnSection.EPISODE,
                        itemKey = ep.id,
                        fallbackIndex = 0,
                        scrollY = scrollState.value,
                        episodeViewModeGrid = episodeViewMode == EpisodeViewMode.GRID,
                        episodeDescending = episodeDescending,
                    ),
                )
                if (onPlayEpisodeWithOptions != null) {
                    onPlayEpisodeWithOptions(ep, matchingVer, matchingAudio, false)
                } else if (matchingVer != null) {
                    onPlayEpisodeVersion(ep, matchingVer)
                } else {
                    onPlayEpisode(ep)
                }
            },
            onPlayEpisodeFromStart = { ep ->
                val matchingVer = activeVersion?.takeIf { v ->
                    selectedVersionId != null && mediaOwner?.id == ep.id && ep.mediaVersions.any { it.id == v.id }
                }
                val matchingAudio = if (selectedAudioOrder != null && mediaOwner?.id == ep.id) activeAudio else null
                onSaveReturnFocus?.invoke(
                    DetailsReturnFocus(
                        section = DetailsReturnSection.EPISODE,
                        itemKey = ep.id,
                        fallbackIndex = 0,
                        scrollY = scrollState.value,
                        episodeViewModeGrid = episodeViewMode == EpisodeViewMode.GRID,
                        episodeDescending = episodeDescending,
                    ),
                )
                if (onPlayEpisodeWithOptions != null) {
                    onPlayEpisodeWithOptions(ep, matchingVer, matchingAudio, true)
                } else {
                    onPlayEpisodeFromStart(ep)
                }
            },
            onPlayEpisodeVersion = { ep, ver ->
                onSaveReturnFocus?.invoke(
                    DetailsReturnFocus(
                        section = DetailsReturnSection.EPISODE,
                        itemKey = ep.id,
                        fallbackIndex = 0,
                        scrollY = scrollState.value,
                        episodeViewModeGrid = episodeViewMode == EpisodeViewMode.GRID,
                        episodeDescending = episodeDescending,
                    ),
                )
                onPlayEpisodeVersion(ep, ver)
            },
            onPlayCrossServerCandidate = { cand ->
                onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.CROSS_SERVER, "", 0, 0))
                onPlayCrossServerCandidate(cand)
            },
            onToggleEpisodeFavorite = onToggleEpisodeFavorite, onToggleEpisodePlayed = onToggleEpisodePlayed,
        )
    }
    }
}
