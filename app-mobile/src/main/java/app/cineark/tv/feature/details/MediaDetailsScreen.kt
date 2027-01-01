package app.cineark.tv.feature.details

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.feature.player.AudioTrackPreferencePolicy
import app.cineark.tv.feature.player.selectPreferredAudioTrack
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.ArkFormFactor
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldAutoPlayHeroTrailer
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.feature.home.CardMenuAnchorRegistry
import app.cineark.tv.feature.home.LocalCardMenuAnchorRegistry
import app.cineark.tv.feature.home.trackCardMenuTouchOrigin
import app.cineark.tv.feature.home.rememberHeroTrailerPlayer
import app.cineark.tv.feature.metadata.CastMember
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
    onPreviewEpisode: (LibraryItem) -> Unit = {},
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
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val sideMargin = dimens.pageMarginHorizontal
    val isCompactMobile = profile.isMobileLayout
    val item = detailsState.currentItem
    val md = detailsState.metadata
    val pageKey = item?.id ?: md?.externalIds?.imdb ?: md?.externalIds?.douban ?: md?.title
    val scrollState = rememberScrollState()

    var showVersionPanel by remember { mutableStateOf(false) }
    var showAudioPanel by remember { mutableStateOf(false) }
    var showCrossServerPanel by remember { mutableStateOf(false) }
    var showSeasonPanel by remember { mutableStateOf(false) }
    var showMediaInfoOverlay by remember { mutableStateOf(false) }
    var menuEpisode by remember { mutableStateOf<LibraryItem?>(null) }
    var lastMenuEpisodeId by remember { mutableStateOf<String?>(null) }
    var menuEpisodeSubVersions by remember { mutableStateOf(false) }
    var showOverviewReader by remember { mutableStateOf(false) }
    var overviewOverride by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    var episodeViewMode by remember(pageKey) { mutableStateOf(EpisodeViewMode.CARDS) }
    var episodeRowFocused by remember { mutableStateOf(false) }
    var backdropGlowColor by remember { mutableStateOf<Color?>(null) }
    var visibleNotice by remember { mutableStateOf<String?>(null) }
    var visibleNoticeTick by remember { mutableIntStateOf(0) }
    var heroHasFocus by remember { mutableStateOf(false) }

    val activeMenuEpisode = menuEpisode?.let { ep -> detailsState.episodes.firstOrNull { it.id == ep.id } ?: ep }
    val hasSideOverlay = showVersionPanel || showAudioPanel || showCrossServerPanel || showSeasonPanel ||
        showMediaInfoOverlay || activeMenuEpisode != null || overviewOverride != null || showOverviewReader
    var restoringReturnFocus by remember { mutableStateOf(returnFocus != null) }
    val verticalKeepInBoundsSpec = LocalBringIntoViewSpec.current
    LaunchedEffect(heroHasFocus, hasSideOverlay, restoringReturnFocus) {
        if (heroHasFocus && !hasSideOverlay && !restoringReturnFocus && scrollState.value > 0) {
            delay(60)
            if (heroHasFocus && !hasSideOverlay && !restoringReturnFocus && scrollState.value > 0) scrollState.animateScrollTo(0)
        }
    }

    val currentWatchingEpisode = remember(detailsState.episodes, item, detailsState.lastPlayedEpisodeId) {
        resolveCurrentWatchingEpisode(detailsState.episodes, item, detailsState.lastPlayedEpisodeId)
    }
    var selectedEpisodeId by remember(pageKey, detailsState.selectedSeasonId) { mutableStateOf<String?>(null) }
    val selectedEpisode = remember(selectedEpisodeId, detailsState.episodes, detailsState.detailsPreviewEpisode) {
        selectedEpisodeId?.let { id ->
            val listEp = detailsState.episodes.firstOrNull { it.id == id }
            val previewEp = detailsState.detailsPreviewEpisode?.takeIf { it.id == id }
            when {
                previewEp != null && (listEp == null || previewEp.mediaVersions.isNotEmpty()) -> previewEp
                else -> listEp
            }
        }
    }
    val effectiveCurrentEpisode = selectedEpisode ?: currentWatchingEpisode
    val mediaOwner = when {
        selectedEpisode != null -> selectedEpisode
        item?.type == ItemType.SERIES -> detailsState.detailsPreviewEpisode ?: currentWatchingEpisode
        else -> item
    }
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

    val playFocus = remember { FocusRequester() }
    val specRowFocus = remember { FocusRequester() }
    val episodeEntryFocus = remember { FocusRequester() }
    val menuReturnEpisodeFocus = remember { FocusRequester() }
    val versionCapsuleFocus = remember { FocusRequester() }
    val audioCapsuleFocus = remember { FocusRequester() }
    val crossServerButtonFocus = remember { FocusRequester() }
    val overviewBoxFocus = remember { FocusRequester() }
    val returnRowFocusRequester = remember { FocusRequester() }
    val castListState = rememberLazyListState()
    val trailerListState = rememberLazyListState()
    val similarListState = rememberLazyListState()
    var activeReturnFocus by remember(item?.id, md?.title) { mutableStateOf(returnFocus) }
    LaunchedEffect(returnFocus) {
        if (returnFocus != null) activeReturnFocus = returnFocus
    }
    var pendingOverlayReturnFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var pendingEpisodeMenuRestore by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val episodeAnchorRegistry = remember { CardMenuAnchorRegistry() }
    var episodeMenuAnchorRect by remember { mutableStateOf<Rect?>(null) }
    var episodeMenuTouchPoint by remember { mutableStateOf<Offset?>(null) }
    var versionMenuAnchorRect by remember { mutableStateOf<Rect?>(null) }
    var audioMenuAnchorRect by remember { mutableStateOf<Rect?>(null) }
    var seasonMenuAnchorRect by remember { mutableStateOf<Rect?>(null) }
    val restoreFocusTo: (FocusRequester, FocusRequester?) -> Unit = { target, fallback ->
        if (profile.useHoverEffects) {
            pendingOverlayReturnFocus = target
            coroutineScope.launch {
                withFrameNanos { }
                pendingOverlayReturnFocus = null
                for (attempt in 0 until 6) {
                    if (runCatching { target.requestFocus() }.isSuccess) return@launch
                    delay(16)
                }
                if (fallback != null) runCatching { fallback.requestFocus() }
            }
        }
    }
    LaunchedEffect(pendingEpisodeMenuRestore, hasSideOverlay) {
        if (!pendingEpisodeMenuRestore || hasSideOverlay) return@LaunchedEffect
        if (!profile.useHoverEffects) {
            pendingEpisodeMenuRestore = false
            return@LaunchedEffect
        }
        withFrameNanos { }
        pendingOverlayReturnFocus = null
        for (attempt in 0 until 8) {
            yield()
            if (runCatching { menuReturnEpisodeFocus.requestFocus() }.isSuccess) {
                pendingEpisodeMenuRestore = false; return@LaunchedEffect
            }
            delay(16)
        }
        pendingEpisodeMenuRestore = false
        runCatching { episodeEntryFocus.requestFocus() }
    }

    ArkBackHandler(enabled = overviewOverride != null) {
        overviewOverride = null
        if (activeMenuEpisode == null) { pendingOverlayReturnFocus = menuReturnEpisodeFocus; pendingEpisodeMenuRestore = true }
    }
    ArkBackHandler(enabled = overviewOverride == null && showOverviewReader) {
        showOverviewReader = false; restoreFocusTo(overviewBoxFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && showMediaInfoOverlay) {
        showMediaInfoOverlay = false; restoreFocusTo(specRowFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && menuEpisodeSubVersions) {
        menuEpisodeSubVersions = false
        menuEpisode = null
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && !menuEpisodeSubVersions && activeMenuEpisode != null) {
        pendingOverlayReturnFocus = menuReturnEpisodeFocus; pendingEpisodeMenuRestore = true; menuEpisode = null
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && showAudioPanel) {
        showAudioPanel = false; restoreFocusTo(audioCapsuleFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && !showAudioPanel && showVersionPanel) {
        showVersionPanel = false; restoreFocusTo(versionCapsuleFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && !showAudioPanel && !showVersionPanel && showCrossServerPanel) {
        showCrossServerPanel = false; restoreFocusTo(crossServerButtonFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !showMediaInfoOverlay && activeMenuEpisode == null && !showAudioPanel && !showVersionPanel && !showCrossServerPanel && showSeasonPanel) {
        showSeasonPanel = false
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
    LaunchedEffect(pageKey, detailsState.loading, returnFocus) {
        if (pageKey == null || detailsState.loading) return@LaunchedEffect
        val pending = returnFocus
        if (pending == null) {
            if (initialFocusHandled) return@LaunchedEffect
            initialFocusHandled = true
            restoringReturnFocus = false
            scrollState.scrollTo(0)
            return@LaunchedEffect
        }
        initialFocusHandled = true
        restoringReturnFocus = true
        try {
            withFrameNanos { }
            if (pending.scrollY > 0) {
                for (waitFrame in 0 until 12) {
                    if (scrollState.maxValue >= (pending.scrollY - 24).coerceAtLeast(0)) break
                    withFrameNanos { }
                }
                scrollState.scrollTo(pending.scrollY.coerceIn(0, scrollState.maxValue))
            }
            val (targetListState, targetIdx) = when (pending.section) {
                DetailsReturnSection.CAST -> castListState to castReturnTargetIdx
                DetailsReturnSection.TRAILER -> trailerListState to trailerReturnTargetIdx
                DetailsReturnSection.SIMILAR -> similarListState to similarReturnTargetIdx
                else -> null to null
            }
            if (targetListState != null && targetIdx != null && targetIdx > 0) {
                withFrameNanos { }
                runCatching { targetListState.scrollToItem(targetIdx) }
            }
            onReturnFocusConsumed?.invoke()
        } finally {
            restoringReturnFocus = false
        }
    }
    LaunchedEffect(md?.externalIds?.imdb) {
        if (md?.externalIds?.imdb != null && detailsState.externalVideos.isEmpty()) onLoadExternal()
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
    // 移动端详情页不自动播放背景预告片，避免耗电耗流与干扰阅读
    val allowAutoTrailer = false
    val collectedDetailsTrailer = detailsTrailerUrlFlow?.collectAsStateWithLifecycle()?.value
    val nearTopForTrailer by remember { derivedStateOf { scrollState.value <= 80 } }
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
    val (activeTrailerPlayer, trailerReady) = rememberHeroTrailerPlayer(
        heroId = detailsTrailerTargetId,
        collectedTrailer = collectedDetailsTrailer,
        allowAutoTrailer = allowAutoTrailer,
        effectiveHeroVisible = effectiveDetailsTrailerVisible && idleTrailerArmed,
        lifecycleStarted = lifecycleStarted,
        heroTrailerAuthUrl = trailerAuthUrl,
        heroTrailerAuthHeaders = trailerAuthHeaders,
        onTrailerError = latestOnDetailsTrailerError,
        trailerAudioEnabled = appSettings.trailerAudioEnabled,
        initialDelayMs = 150L,
    )
    val backdropAlpha by animateFloatAsState(
        targetValue = if (trailerReady) 0f else 1f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "details_backdrop_alpha",
    )

    CompositionLocalProvider(LocalCardMenuAnchorRegistry provides episodeAnchorRegistry) {
    Box(
        modifier
            .fillMaxSize()
            .background(DetailsBgBrush)
            .trackCardMenuTouchOrigin(episodeAnchorRegistry)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) episodeAnchorRegistry.rootOriginInWindow = coords.positionInWindow()
            },
    ) {
        DetailsBackdropLayer(
            backdrop = backdrop,
            ambientColor = ambientColor,
            scrollState = scrollState,
            onBackdropGlowColor = { backdropGlowColor = it },
            activeTrailerPlayer = activeTrailerPlayer,
            backdropAlpha = backdropAlpha,
        )
        if (loading) {
            if (item == null) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            } else if (!isCompactMobile) {
                CircularProgressIndicator(
                    color = ArkTextPrimary.copy(alpha = 0.62f), strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .horizontalDisplayCutoutPadding()
                        .padding(top = 28.dp, end = sideMargin)
                        .size(18.dp),
                )
            }
        }
        MediaDetailsScrollContent(
            profile = profile,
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
                currentWatchingEpisode = effectiveCurrentEpisode,
                hasExplicitEpisodeSelection = selectedEpisode != null,
                showCrossServerPanel = showCrossServerPanel,
                showVersionPanel = showVersionPanel,
                showAudioPanel = showAudioPanel,
                showSeasonPanel = showSeasonPanel,
                isCompactMobile = isCompactMobile,
                sideMargin = sideMargin,
                episodeViewMode = episodeViewMode,
                showCardWatchIndicators = showCardWatchIndicators,
                showCardRatings = showCardRatings,
                cardGlowEnabled = cardGlowEnabled,
                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            ),
            focus = DetailsScrollFocusState(
                hasSideOverlay = hasSideOverlay,
                pendingOverlayReturnFocus = pendingOverlayReturnFocus,
                playFocus = playFocus,
                specRowFocus = specRowFocus,
                versionCapsuleFocus = versionCapsuleFocus,
                audioCapsuleFocus = audioCapsuleFocus,
                crossServerButtonFocus = crossServerButtonFocus,
                overviewBoxFocus = overviewBoxFocus,
                episodeEntryFocus = episodeEntryFocus,
                menuReturnEpisodeFocus = menuReturnEpisodeFocus,
                lastMenuEpisodeId = lastMenuEpisodeId,
                episodeRowFocused = episodeRowFocused,
                castListState = castListState,
                trailerListState = trailerListState,
                similarListState = similarListState,
                castReturnTargetIdx = castReturnTargetIdx,
                trailerReturnTargetIdx = trailerReturnTargetIdx,
                similarReturnTargetIdx = similarReturnTargetIdx,
                returnRowFocusRequester = returnRowFocusRequester,
                unpinLeftFocus = false,
            ),
            actions = DetailsScrollActions(
                onHeroFocusChanged = { heroHasFocus = it },
                onOpenMediaInfo = { showMediaInfoOverlay = true },
                onOpenOverviewReader = { showOverviewReader = true },
                onOpenVersionPanel = {
                    versionMenuAnchorRect = episodeAnchorRegistry.snapshotLocalAnchor()
                    showVersionPanel = true
                },
                onOpenAudioPanel = {
                    audioMenuAnchorRect = episodeAnchorRegistry.snapshotLocalAnchor()
                    showAudioPanel = true
                },
                onPlay = { ver, audio ->
                    val explicitEp = selectedEpisode
                    if (explicitEp != null) {
                        val matchingVer = ver?.takeIf { v -> explicitEp.mediaVersions.any { it.id == v.id } }
                        onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.EPISODE, explicitEp.id, 0, scrollState.value))
                        if (onPlayEpisodeWithOptions != null) {
                            onPlayEpisodeWithOptions(explicitEp, matchingVer, audio, false)
                        } else if (matchingVer != null) {
                            onPlayEpisodeVersion(explicitEp, matchingVer)
                        } else {
                            onPlayEpisode(explicitEp)
                        }
                    } else {
                        onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.PLAY, "", 0, 0))
                        onPlay(ver, audio)
                    }
                },
                onPlayFromStart = { ver, audio ->
                    val explicitEp = selectedEpisode
                    if (explicitEp != null) {
                        val matchingVer = ver?.takeIf { v -> explicitEp.mediaVersions.any { it.id == v.id } }
                        onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.EPISODE, explicitEp.id, 0, scrollState.value))
                        if (onPlayEpisodeWithOptions != null) {
                            onPlayEpisodeWithOptions(explicitEp, matchingVer, audio, true)
                        } else {
                            onPlayEpisodeFromStart(explicitEp)
                        }
                    } else {
                        onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.PLAY, "", 0, 0))
                        onPlayFromStart(ver, audio)
                    }
                },
                onToggleFavorite = onToggleFavorite,
                onTogglePlayed = onTogglePlayed,
                onOpenCrossServer = { onSearchCrossServerVersions(); showCrossServerPanel = true },
                onJumpDownToEpisodes = {
                    coroutineScope.launch {
                        if (episodeSectionTopPx > 0) scrollState.animateScrollTo((episodeSectionTopPx - episodeTopPadPx).coerceAtLeast(0))
                        for (attempt in 0 until 10) {
                            yield(); if (runCatching { episodeEntryFocus.requestFocus() }.isSuccess) break; delay(30)
                        }
                    }
                },
                onJumpUpToHeroPlay = {
                    coroutineScope.launch {
                        scrollState.animateScrollTo(0)
                        for (attempt in 0 until 8) {
                            yield(); if (runCatching { playFocus.requestFocus() }.isSuccess) break; delay(30)
                        }
                    }
                },
                onSelectSeason = onSelectSeason,
                onOpenSeasonPicker = if (detailsState.seasons.size > 1) {
                    {
                        seasonMenuAnchorRect = episodeAnchorRegistry.snapshotLocalAnchor()
                        showSeasonPanel = true
                    }
                } else null,
                onEpisodeViewModeChange = { episodeViewMode = it },
                onPlayEpisode = { ep ->
                    val activeSelectedId = selectedEpisode?.id
                        ?: currentWatchingEpisode?.id
                        ?: detailsState.detailsPreviewEpisode?.id
                    if (isCompactMobile && ep.id != activeSelectedId) {
                        // 方案 1B：手机端单击未选中分集卡片仅选中并同步顶部播放按钮与片源，再次点击或点顶部主按钮才起播
                        lastMenuEpisodeId = null
                        selectedEpisodeId = ep.id
                        onPreviewEpisode(ep)
                    } else {
                        val targetEp = selectedEpisode?.takeIf { it.id == ep.id } ?: ep
                        val matchingVer = activeVersion?.takeIf { v ->
                            selectedVersionId != null && targetEp.mediaVersions.any { it.id == v.id }
                        }
                        val matchingAudio = if (selectedAudioOrder != null && mediaOwner?.id == targetEp.id) {
                            activeAudio
                        } else {
                            null
                        }
                        onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.EPISODE, targetEp.id, 0, scrollState.value))
                        if (onPlayEpisodeWithOptions != null) {
                            onPlayEpisodeWithOptions(targetEp, matchingVer, matchingAudio, false)
                        } else if (matchingVer != null) {
                            onPlayEpisodeVersion(targetEp, matchingVer)
                        } else {
                            onPlayEpisode(targetEp)
                        }
                    }
                },
                onLongClickEpisode = { ep ->
                    episodeMenuAnchorRect = episodeAnchorRegistry.snapshotLocalAnchor()
                    episodeMenuTouchPoint = episodeAnchorRegistry.snapshotTouchPoint()
                    lastMenuEpisodeId = ep.id
                    menuEpisodeSubVersions = false
                    menuEpisode = ep
                },
                onEpisodeRowFocusChanged = { episodeRowFocused = it },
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
            ),
        )
        if ((resolveShouldShowPageBackButton(profile) || isCompactMobile || profile.formFactor == ArkFormFactor.TABLET) && !hasSideOverlay) {
            if (isCompactMobile) {
                MobileDetailsTopBar(
                    displayTitle = displayTitle,
                    ambientColor = ambientColor,
                    scrollState = scrollState,
                    sideMargin = sideMargin,
                    loading = loading && item != null,
                    onBack = onBack,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            } else {
                ArkCompactBackButton(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.TopStart)
                        .padding(start = sideMargin, top = rememberCompactTopSafePadding(extra = 10.dp)),
                )
            }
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
            episodeMenuTouchPoint = episodeMenuTouchPoint,
            versionMenuAnchorRect = versionMenuAnchorRect,
            audioMenuAnchorRect = audioMenuAnchorRect,
            seasonMenuAnchorRect = seasonMenuAnchorRect,
            menuEpisodeSubVersions = menuEpisodeSubVersions, showOverviewReader = showOverviewReader,
            overviewOverride = overviewOverride, visibleNotice = visibleNotice,
            specRowFocus = specRowFocus, versionCapsuleFocus = versionCapsuleFocus, audioCapsuleFocus = audioCapsuleFocus,
            crossServerButtonFocus = crossServerButtonFocus, playFocus = playFocus,
            restoreFocusTo = restoreFocusTo,
            onSelectVersionId = { selectedVersionId = it }, onSelectAudioOrder = { selectedAudioOrder = it },
            onSetShowVersionPanel = { showVersionPanel = it }, onSetShowAudioPanel = { showAudioPanel = it },
            onSetShowCrossServerPanel = { showCrossServerPanel = it },
            onSetShowSeasonPanel = { showSeasonPanel = it },
            onSelectSeason = onSelectSeason,
            onSetShowMediaInfoOverlay = { showMediaInfoOverlay = it },
            onSetMenuEpisode = {
                menuEpisode = it
                if (it == null && isCompactMobile) lastMenuEpisodeId = null
            },
            onSetMenuEpisodeSubVersions = { menuEpisodeSubVersions = it },
            onSetShowOverviewReader = { showOverviewReader = it }, onSetOverviewOverride = { overviewOverride = it },
            onPlay = { ver, audio ->
                val explicitEp = selectedEpisode
                if (explicitEp != null) {
                    val matchingVer = ver?.takeIf { v -> explicitEp.mediaVersions.any { it.id == v.id } }
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.EPISODE, explicitEp.id, 0, scrollState.value))
                    if (onPlayEpisodeWithOptions != null) {
                        onPlayEpisodeWithOptions(explicitEp, matchingVer, audio, false)
                    } else if (matchingVer != null) {
                        onPlayEpisodeVersion(explicitEp, matchingVer)
                    } else {
                        onPlayEpisode(explicitEp)
                    }
                } else {
                    onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.PLAY, "", 0, 0))
                    onPlay(ver, audio)
                }
            },
            onPlayEpisode = { ep ->
                onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.EPISODE, ep.id, 0, scrollState.value))
                onPlayEpisode(ep)
            },
            onPlayEpisodeFromStart = { ep ->
                val matchingVer = activeVersion?.takeIf { v ->
                    selectedVersionId != null && mediaOwner?.id == ep.id && ep.mediaVersions.any { it.id == v.id }
                }
                val matchingAudio = if (selectedAudioOrder != null && mediaOwner?.id == ep.id) activeAudio else null
                onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.EPISODE, ep.id, 0, scrollState.value))
                if (onPlayEpisodeWithOptions != null) {
                    onPlayEpisodeWithOptions(ep, matchingVer, matchingAudio, true)
                } else {
                    onPlayEpisodeFromStart(ep)
                }
            },
            onPlayEpisodeVersion = { ep, ver ->
                onSaveReturnFocus?.invoke(DetailsReturnFocus(DetailsReturnSection.EPISODE, ep.id, 0, scrollState.value))
                onPlayEpisodeVersion(ep, ver)
            },
            onPlayCrossServerCandidate = onPlayCrossServerCandidate,
            onToggleEpisodeFavorite = onToggleEpisodeFavorite, onToggleEpisodePlayed = onToggleEpisodePlayed,
        )
    }
    }
}

internal fun computeMobileDetailsTopBarProgress(
    scrollPx: Float,
    startPx: Float,
    endPx: Float,
): Float {
    if (endPx <= startPx) return if (scrollPx >= endPx) 1f else 0f
    return ((scrollPx - startPx) / (endPx - startPx)).coerceIn(0f, 1f)
}

/**
 * 手机详情页渐显顶栏：
 * - 顶部静止时保持无底沉浸悬浮返回键；
 * - 上滑 8dp..44dp 平滑过渡为与滚动氛围底色融合的实底导航栏，在评分徽章与元信息触及返回键前完全不透明，彻底消除透底与压字；
 * - 上滑 36dp..78dp（主标题/Logo 滚入顶栏后）在返回键右侧平滑淡入单行作品标题。
 */
@Composable
private fun MobileDetailsTopBar(
    displayTitle: String,
    ambientColor: Color,
    scrollState: ScrollState,
    sideMargin: Dp,
    loading: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val topBackPad = rememberCompactTopSafePadding(extra = 6.dp)
    val density = LocalDensity.current
    val barStartPx = with(density) { 8.dp.toPx() }
    val barEndPx = with(density) { 44.dp.toPx() }
    val titleStartPx = with(density) { 36.dp.toPx() }
    val titleEndPx = with(density) { 78.dp.toPx() }
    val titleSlidePx = with(density) { 6.dp.toPx() }

    val topBarProgress by remember(scrollState, barStartPx, barEndPx) {
        derivedStateOf {
            computeMobileDetailsTopBarProgress(scrollState.value.toFloat(), barStartPx, barEndPx)
        }
    }
    val titleProgress by remember(scrollState, titleStartPx, titleEndPx) {
        derivedStateOf {
            computeMobileDetailsTopBarProgress(scrollState.value.toFloat(), titleStartPx, titleEndPx)
        }
    }
    val barBaseColor = remember(ambientColor) {
        lerp(ArkBgDeep, ambientColor, 0.16f)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(barBaseColor.copy(alpha = topBarProgress))
                .horizontalDisplayCutoutPadding()
                .padding(start = sideMargin, end = sideMargin, top = topBackPad, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ArkCompactBackButton(onClick = onBack)
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (titleProgress > 0.02f && displayTitle.isNotBlank() && displayTitle != "—") {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = titleProgress
                            translationY = (1f - titleProgress) * titleSlidePx
                        },
                    )
                }
            }
            if (loading) {
                CircularProgressIndicator(
                    color = ArkTextPrimary.copy(alpha = 0.62f),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (topBarProgress > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(Color.White.copy(alpha = 0.09f * topBarProgress)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                barBaseColor.copy(alpha = 0.42f * topBarProgress),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
        }
    }
}
