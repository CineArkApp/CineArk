package app.cineark.tv.feature.details

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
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
    servers: List<MediaServer> = emptyList(),
    activeServer: MediaServer? = null,
    favorites: List<LibraryItem> = emptyList(),
    loading: Boolean = false,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onBack: () -> Unit,
    onLoadExternal: () -> Unit = {},
    onPlayExternal: (String) -> Unit = {},
    onToggleFavorite: () -> Unit = {},
    onTogglePlayed: () -> Unit = {},
    onPlayVersion: (MediaVersion) -> Unit = {},
    onFetchSeasons: (String) -> Unit = {},
    onSelectSeason: (String) -> Unit = {},
    onPlayEpisode: (LibraryItem) -> Unit = {},
    onPlayEpisodeVersion: (LibraryItem, MediaVersion) -> Unit = { ep, _ -> onPlayEpisode(ep) },
    onToggleEpisodeFavorite: (LibraryItem) -> Unit = {},
    onToggleEpisodePlayed: (LibraryItem) -> Unit = {},
    onPersonClick: (CastMember) -> Unit = {},
    onSearchCrossServerVersions: () -> Unit = {},
    onPlayCrossServerCandidate: (CrossServerVersionCandidate) -> Unit = {},
    onSimilarClick: (LibraryItem) -> Unit = {},
    onTrailerClick: (Trailer) -> Unit = {},
    onConsumeNotice: (Int) -> Unit = {},
    appSettings: AppSettingsStore.Settings = AppSettingsStore.Settings(),
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    ratingSources: String = AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val sideMargin = if (profile.isTv) DetailsSideMargin else dimens.pageMarginHorizontal
    val isCompactMobile = profile.isMobileLayout
    val item = detailsState.currentItem
    val md = detailsState.metadata
    val scrollState = rememberScrollState()

    var showVersionPanel by remember { mutableStateOf(false) }
    var showAudioPanel by remember { mutableStateOf(false) }
    var showCrossServerPanel by remember { mutableStateOf(false) }
    var menuEpisode by remember { mutableStateOf<LibraryItem?>(null) }
    var lastMenuEpisodeId by remember { mutableStateOf<String?>(null) }
    var menuEpisodeSubVersions by remember { mutableStateOf(false) }
    var showOverviewReader by remember { mutableStateOf(false) }
    var overviewOverride by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    var episodeViewMode by remember { mutableStateOf(EpisodeViewMode.CARDS) }
    var episodeRowFocused by remember { mutableStateOf(false) }
    var backdropGlowColor by remember { mutableStateOf<Color?>(null) }
    var visibleNotice by remember { mutableStateOf<String?>(null) }
    var visibleNoticeTick by remember { mutableStateOf(0) }
    var heroHasFocus by remember { mutableStateOf(false) }

    val activeMenuEpisode = menuEpisode?.let { ep -> detailsState.episodes.firstOrNull { it.id == ep.id } ?: ep }
    val hasSideOverlay = showVersionPanel || showAudioPanel || showCrossServerPanel ||
        activeMenuEpisode != null || overviewOverride != null || showOverviewReader
    val verticalKeepInBoundsSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = 96.dp, keepWithinBounds = true, boundsPaddingDp = 96.dp, endBoundsPaddingDp = 112.dp,
        enabled = { !heroHasFocus && !hasSideOverlay },
    )
    LaunchedEffect(heroHasFocus, hasSideOverlay) {
        if (heroHasFocus && !hasSideOverlay && scrollState.value > 0) {
            delay(60)
            if (heroHasFocus && !hasSideOverlay && scrollState.value > 0) scrollState.animateScrollTo(0)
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
    var selectedAudioOrder by remember(mediaOwner?.id, activeVersion?.id) { mutableStateOf<Int?>(null) }
    val activeAudio = remember(availableAudioTracks, selectedAudioOrder) {
        selectedAudioOrder?.let { ord -> availableAudioTracks.firstOrNull { it.audioOrderIndex == ord } }
            ?: availableAudioTracks.firstOrNull { it.isDefault } ?: availableAudioTracks.firstOrNull()
    }

    LaunchedEffect(detailsState.detailsNotice?.first) {
        val current = detailsState.detailsNotice ?: return@LaunchedEffect
        visibleNotice = current.second; visibleNoticeTick += 1; onConsumeNotice(current.first)
    }
    LaunchedEffect(visibleNoticeTick) { if (visibleNotice != null) { delay(2200); visibleNotice = null } }

    val playFocus = remember { FocusRequester() }
    val episodeEntryFocus = remember { FocusRequester() }
    val menuReturnEpisodeFocus = remember { FocusRequester() }
    val versionCapsuleFocus = remember { FocusRequester() }
    val audioCapsuleFocus = remember { FocusRequester() }
    val crossServerButtonFocus = remember { FocusRequester() }
    val overviewBoxFocus = remember { FocusRequester() }
    var pendingOverlayReturnFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var pendingEpisodeMenuRestore by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val restoreFocusTo: (FocusRequester, FocusRequester?) -> Unit = { target, fallback ->
        pendingOverlayReturnFocus = target
        coroutineScope.launch {
            yield()
            for (attempt in 0 until 6) {
                if (runCatching { target.requestFocus() }.isSuccess) { pendingOverlayReturnFocus = null; return@launch }
                delay(16)
            }
            pendingOverlayReturnFocus = null
            if (fallback != null) runCatching { fallback.requestFocus() }
        }
    }
    LaunchedEffect(pendingEpisodeMenuRestore, hasSideOverlay) {
        if (!pendingEpisodeMenuRestore || hasSideOverlay) return@LaunchedEffect
        for (attempt in 0 until 8) {
            yield()
            if (runCatching { menuReturnEpisodeFocus.requestFocus() }.isSuccess) {
                pendingEpisodeMenuRestore = false; pendingOverlayReturnFocus = null; return@LaunchedEffect
            }
            delay(16)
        }
        pendingEpisodeMenuRestore = false; pendingOverlayReturnFocus = null
        runCatching { episodeEntryFocus.requestFocus() }
    }

    ArkBackHandler(enabled = overviewOverride != null) {
        overviewOverride = null
        if (activeMenuEpisode == null) { pendingOverlayReturnFocus = menuReturnEpisodeFocus; pendingEpisodeMenuRestore = true }
    }
    ArkBackHandler(enabled = overviewOverride == null && showOverviewReader) {
        showOverviewReader = false; restoreFocusTo(overviewBoxFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && menuEpisodeSubVersions) { menuEpisodeSubVersions = false }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !menuEpisodeSubVersions && activeMenuEpisode != null) {
        pendingOverlayReturnFocus = menuReturnEpisodeFocus; pendingEpisodeMenuRestore = true; menuEpisode = null
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && activeMenuEpisode == null && showAudioPanel) {
        showAudioPanel = false; restoreFocusTo(audioCapsuleFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && activeMenuEpisode == null && !showAudioPanel && showVersionPanel) {
        showVersionPanel = false; restoreFocusTo(versionCapsuleFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && activeMenuEpisode == null && !showAudioPanel && !showVersionPanel && showCrossServerPanel) {
        showCrossServerPanel = false; restoreFocusTo(crossServerButtonFocus, playFocus)
    }

    var episodeSectionTopPx by remember { mutableIntStateOf(0) }
    val episodeTopPadPx = with(LocalDensity.current) { 34.dp.toPx().roundToInt() }
    LaunchedEffect(item?.id) {
        if (item != null) { scrollState.scrollTo(0); if (profile.isTv) runCatching { playFocus.requestFocus() } }
    }
    LaunchedEffect(md?.externalIds?.imdb) { if (md?.externalIds?.imdb != null) onLoadExternal() }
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
            item.type == ItemType.EPISODE -> buildList {
                item.parentIndexNumber?.let { add("第 $it 季") }
                item.indexNumber?.let { add("第 $it 集") }
                item.name.takeIf { it.isNotBlank() }?.let(::add)
            }.joinToString(" · ").takeIf { it.isNotBlank() }
            item.type == ItemType.SERIES && (detailsState.seasons.isNotEmpty() || detailsState.episodes.isNotEmpty()) -> buildList {
                if (detailsState.seasons.isNotEmpty()) add("共 ${detailsState.seasons.size} 季")
                if (detailsState.episodes.isNotEmpty()) add("${detailsState.episodes.size} 集")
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
    val backdrop = item?.backdropUrl ?: md?.backdropUrl ?: md?.posterUrl ?: item?.imageTag
    LaunchedEffect(backdrop) { backdropGlowColor = backdrop?.let { ImagePaletteExtractor.peekCachedColor(it) } }
    val ambientColor = remember(backdropGlowColor) { ImagePaletteExtractor.deriveAmbientBackdropColor(backdropGlowColor) }

    Box(modifier.fillMaxSize().background(DetailsBgBrush)) {
        DetailsBackdropLayer(backdrop = backdrop, ambientColor = ambientColor, scrollState = scrollState, onBackdropGlowColor = { backdropGlowColor = it })
        if (loading) {
            if (item == null) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            } else {
                CircularProgressIndicator(
                    color = ArkTextPrimary.copy(alpha = 0.62f), strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                        .padding(top = if (isCompactMobile) rememberCompactTopSafePadding(extra = 6.dp) else 28.dp, end = sideMargin)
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
                hasMultiVersion = availableVersions.size > 1,
                hasMultiAudio = availableAudioTracks.size > 1,
                currentWatchingEpisode = currentWatchingEpisode,
                showCrossServerPanel = showCrossServerPanel,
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
                versionCapsuleFocus = versionCapsuleFocus,
                audioCapsuleFocus = audioCapsuleFocus,
                crossServerButtonFocus = crossServerButtonFocus,
                overviewBoxFocus = overviewBoxFocus,
                episodeEntryFocus = episodeEntryFocus,
                menuReturnEpisodeFocus = menuReturnEpisodeFocus,
                lastMenuEpisodeId = lastMenuEpisodeId,
                episodeRowFocused = episodeRowFocused,
                unpinLeftFocus = appSettings.expUnpinLeftFocus,
            ),
            actions = DetailsScrollActions(
                onHeroFocusChanged = { heroHasFocus = it },
                onOpenOverviewReader = { showOverviewReader = true },
                onOpenVersionPanel = { showVersionPanel = true },
                onOpenAudioPanel = { showAudioPanel = true },
                onPlay = onPlay,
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
                onEpisodeViewModeChange = { episodeViewMode = it },
                onPlayEpisode = onPlayEpisode,
                onLongClickEpisode = { ep -> lastMenuEpisodeId = ep.id; menuEpisodeSubVersions = false; menuEpisode = ep },
                onEpisodeRowFocusChanged = { episodeRowFocused = it },
                onEpisodeSectionPositioned = { episodeSectionTopPx = it },
                onPersonClick = onPersonClick,
                onTrailerClick = onTrailerClick,
                onPlayExternal = onPlayExternal,
                onSimilarClick = onSimilarClick,
            ),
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
            item = item, md = md, profile = profile, displayTitle = displayTitle, overview = overview,
            availableVersions = availableVersions, activeVersion = activeVersion,
            availableAudioTracks = availableAudioTracks, activeAudio = activeAudio,
            showVersionPanel = showVersionPanel, showAudioPanel = showAudioPanel,
            showCrossServerPanel = showCrossServerPanel, activeMenuEpisode = activeMenuEpisode,
            menuEpisodeSubVersions = menuEpisodeSubVersions, showOverviewReader = showOverviewReader,
            overviewOverride = overviewOverride, visibleNotice = visibleNotice,
            versionCapsuleFocus = versionCapsuleFocus, audioCapsuleFocus = audioCapsuleFocus,
            crossServerButtonFocus = crossServerButtonFocus, playFocus = playFocus,
            restoreFocusTo = restoreFocusTo,
            onSelectVersionId = { selectedVersionId = it }, onSelectAudioOrder = { selectedAudioOrder = it },
            onSetShowVersionPanel = { showVersionPanel = it }, onSetShowAudioPanel = { showAudioPanel = it },
            onSetShowCrossServerPanel = { showCrossServerPanel = it }, onSetMenuEpisode = { menuEpisode = it },
            onSetMenuEpisodeSubVersions = { menuEpisodeSubVersions = it },
            onSetShowOverviewReader = { showOverviewReader = it }, onSetOverviewOverride = { overviewOverride = it },
            onPlay = onPlay, onPlayEpisode = onPlayEpisode, onPlayEpisodeVersion = onPlayEpisodeVersion,
            onPlayCrossServerCandidate = onPlayCrossServerCandidate,
            onToggleEpisodeFavorite = onToggleEpisodeFavorite, onToggleEpisodePlayed = onToggleEpisodePlayed,
        )
    }
}
