package app.cineark.tv.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.Trailer
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.math.roundToInt

/**
 * 媒体详情页 V2（Cinema Details）：
 * - 统一 56dp 左对齐视觉轴线
 * - 双层影院背景 + 滚动平滑过渡至动态氛围暗底
 * - 5 层信息金字塔：眉标 + 片名/Logo + 单行金星评分元信息 + 统一细描边毛玻璃规格胶囊 + 3 行简介 + 高反差操作栏
 * - 剧集优先「分季 + 分段区间 + 剧照/数字网格双视图」选集，彻底解决长剧翻页按断手
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun MediaDetailsScreen(
    state: MainUiState,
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
    val item = state.currentItem
    val md = state.metadata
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

    val activeMenuEpisode = menuEpisode?.let { ep ->
        state.episodes.firstOrNull { it.id == ep.id } ?: ep
    }
    val hasSideOverlay = showVersionPanel || showAudioPanel || showCrossServerPanel ||
        activeMenuEpisode != null || overviewOverride != null || showOverviewReader

    // 非对称纵向安全区：
    // - 顶部留足 96dp，使从「演职员」回翻到选集剧照卡时上方「第 X 季 · 共 N 集 / 分段胶囊」或栏目标题一步完整露出；
    // - 底部留足 112dp，使聚焦「更多类似的」或选集剧照卡时下方片名、年份及聚焦下移（~71dp）完整显示不裁切；
    // - 焦点位于首屏 Hero 或右侧弹层打开时暂停纵向自动顶推，避免与 animateScrollTo(0) 或弹层返回抢滚动。
    val verticalKeepInBoundsSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = 96.dp,
        keepWithinBounds = true,
        boundsPaddingDp = 96.dp,
        endBoundsPaddingDp = 112.dp,
        enabled = { !heroHasFocus && !hasSideOverlay },
    )
    val unpinLeftFocus = appSettings.expUnpinLeftFocus
    LaunchedEffect(heroHasFocus, hasSideOverlay) {
        if (heroHasFocus && !hasSideOverlay && scrollState.value > 0) {
            delay(60)
            if (heroHasFocus && !hasSideOverlay && scrollState.value > 0) {
                scrollState.animateScrollTo(0)
            }
        }
    }

    val currentWatchingEpisode = remember(state.episodes, item, state.lastPlayedEpisodeId) {
        resolveCurrentWatchingEpisode(state.episodes, item, state.lastPlayedEpisodeId)
    }
    val mediaOwner = if (item?.type == ItemType.SERIES) (state.detailsPreviewEpisode ?: currentWatchingEpisode) else item
    val availableVersions = mediaOwner?.mediaVersions.orEmpty()
    val defaultVersion = remember(
        availableVersions,
        appSettings.defaultVideoVersion,
        appSettings.videoPrefResolution,
        appSettings.videoPrefDynamicRange,
        appSettings.videoPrefAudioCodec,
        appSettings.videoPrefAudioChannels,
        appSettings.videoPrefBitrate,
        appSettings.videoPrefPriority,
    ) {
        selectDefaultVideoVersion(availableVersions, VideoVersionRule.fromSettings(appSettings))
    }
    var selectedVersionId by remember(mediaOwner?.id) { mutableStateOf<String?>(null) }
    val activeVersion = remember(availableVersions, selectedVersionId, defaultVersion) {
        selectedVersionId?.let { id -> availableVersions.firstOrNull { it.id == id } }
            ?: defaultVersion
            ?: availableVersions.firstOrNull()
    }
    val availableAudioTracks = activeVersion?.audioTracks.orEmpty()
    var selectedAudioOrder by remember(mediaOwner?.id, activeVersion?.id) { mutableStateOf<Int?>(null) }
    val activeAudio = remember(availableAudioTracks, selectedAudioOrder) {
        selectedAudioOrder?.let { ord -> availableAudioTracks.firstOrNull { it.audioOrderIndex == ord } }
            ?: availableAudioTracks.firstOrNull { it.isDefault }
            ?: availableAudioTracks.firstOrNull()
    }
    val hasMultiVersion = availableVersions.size > 1
    val hasMultiAudio = availableAudioTracks.size > 1

    LaunchedEffect(state.detailsNotice?.first) {
        val current = state.detailsNotice ?: return@LaunchedEffect
        visibleNotice = current.second
        visibleNoticeTick += 1
        onConsumeNotice(current.first)
    }
    LaunchedEffect(visibleNoticeTick) {
        if (visibleNotice != null) {
            delay(2200)
            visibleNotice = null
        }
    }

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
                if (runCatching { target.requestFocus() }.isSuccess) {
                    pendingOverlayReturnFocus = null
                    return@launch
                }
                delay(16)
            }
            pendingOverlayReturnFocus = null
            if (fallback != null) {
                runCatching { fallback.requestFocus() }
            }
        }
    }
    LaunchedEffect(pendingEpisodeMenuRestore, hasSideOverlay) {
        if (!pendingEpisodeMenuRestore || hasSideOverlay) return@LaunchedEffect
        for (attempt in 0 until 8) {
            yield()
            if (runCatching { menuReturnEpisodeFocus.requestFocus() }.isSuccess) {
                pendingEpisodeMenuRestore = false
                pendingOverlayReturnFocus = null
                return@LaunchedEffect
            }
            delay(16)
        }
        pendingEpisodeMenuRestore = false
        pendingOverlayReturnFocus = null
        runCatching { episodeEntryFocus.requestFocus() }
    }

    ArkBackHandler(enabled = overviewOverride != null) {
        overviewOverride = null
        if (activeMenuEpisode == null) {
            pendingOverlayReturnFocus = menuReturnEpisodeFocus
            pendingEpisodeMenuRestore = true
        }
    }
    ArkBackHandler(enabled = overviewOverride == null && showOverviewReader) {
        showOverviewReader = false
        restoreFocusTo(overviewBoxFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && menuEpisodeSubVersions) {
        menuEpisodeSubVersions = false
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && !menuEpisodeSubVersions && activeMenuEpisode != null) {
        pendingOverlayReturnFocus = menuReturnEpisodeFocus
        pendingEpisodeMenuRestore = true
        menuEpisode = null
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && activeMenuEpisode == null && showAudioPanel) {
        showAudioPanel = false
        restoreFocusTo(audioCapsuleFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && activeMenuEpisode == null && !showAudioPanel && showVersionPanel) {
        showVersionPanel = false
        restoreFocusTo(versionCapsuleFocus, playFocus)
    }
    ArkBackHandler(enabled = overviewOverride == null && !showOverviewReader && activeMenuEpisode == null && !showAudioPanel && !showVersionPanel && showCrossServerPanel) {
        showCrossServerPanel = false
        restoreFocusTo(crossServerButtonFocus, playFocus)
    }

    var episodeSectionTopPx by remember { mutableIntStateOf(0) }
    val episodeTopPadPx = with(LocalDensity.current) { 34.dp.toPx().roundToInt() }
    val jumpDownToEpisodes: () -> Unit = {
        coroutineScope.launch {
            if (episodeSectionTopPx > 0) {
                scrollState.animateScrollTo((episodeSectionTopPx - episodeTopPadPx).coerceAtLeast(0))
            }
            for (attempt in 0 until 10) {
                yield()
                if (runCatching { episodeEntryFocus.requestFocus() }.isSuccess) break
                delay(30)
            }
        }
    }
    val jumpUpToHeroPlay: () -> Unit = {
        coroutineScope.launch {
            scrollState.animateScrollTo(0)
            for (attempt in 0 until 8) {
                yield()
                if (runCatching { playFocus.requestFocus() }.isSuccess) break
                delay(30)
            }
        }
    }
    LaunchedEffect(item?.id) {
        if (item != null) {
            scrollState.scrollTo(0)
            if (profile.isTv) runCatching { playFocus.requestFocus() }
        }
    }
    LaunchedEffect(md?.externalIds?.imdb) {
        if (md?.externalIds?.imdb != null) onLoadExternal()
    }
    val seriesId = item?.takeIf { it.type == ItemType.SERIES }?.id
    LaunchedEffect(seriesId) {
        if (seriesId != null) onFetchSeasons(seriesId)
    }

    val isEpisode = item?.type == ItemType.EPISODE
    // 单集优先显示所属剧集名作为主标题，避免主标题变成冷冰冰的「西都」「14」。
    val displayTitle = when {
        isEpisode && !item?.seriesName.isNullOrBlank() -> item!!.seriesName!!
        !md?.title.isNullOrBlank() -> md!!.title
        !item?.name.isNullOrBlank() -> item!!.name
        else -> "—"
    }

    val eyebrowText = remember(item, state.seasons.size, state.episodes.size) {
        when {
            item == null -> null
            item.type == ItemType.EPISODE -> buildList {
                item.parentIndexNumber?.let { add("第 $it 季") }
                item.indexNumber?.let { add("第 $it 集") }
                item.name.takeIf { it.isNotBlank() }?.let(::add)
            }.joinToString(" · ").takeIf { it.isNotBlank() }
            item.type == ItemType.SERIES && (state.seasons.isNotEmpty() || state.episodes.isNotEmpty()) -> buildList {
                if (state.seasons.isNotEmpty()) add("共 ${state.seasons.size} 季")
                if (state.episodes.isNotEmpty()) add("${state.episodes.size} 集")
            }.joinToString(" · ")
            else -> null
        }
    }

    // 服务端真简介优先（防止无 TMDB Key 时维基百科摘要覆盖掉正确简介）。
    val overview = remember(item?.overview, md?.overview) {
        val srvOv = item?.overview?.takeIf { it.isNotBlank() && !isWikipediaDisambiguation(null, it) }
        val mdOv = md?.overview?.takeIf { it.isNotBlank() && !isWikipediaDisambiguation(null, it) }
        srvOv ?: mdOv
    }

    val enabledRatingSources = remember(ratingSources) {
        AppSettingsStore.parseRatingSources(ratingSources)
    }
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
    LaunchedEffect(backdrop) {
        backdropGlowColor = backdrop?.let { ImagePaletteExtractor.peekCachedColor(it) }
    }
    val ambientColor = remember(backdropGlowColor) {
        ImagePaletteExtractor.deriveAmbientBackdropColor(backdropGlowColor)
    }

    Box(
        modifier
            .fillMaxSize()
            .background(DetailsBgBrush),
    ) {
        DetailsBackdropLayer(
            backdrop = backdrop,
            ambientColor = ambientColor,
            scrollState = scrollState,
            onBackdropGlowColor = { backdropGlowColor = it },
        )

        if (state.loading) {
            if (item == null) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                CircularProgressIndicator(
                    color = ArkTextPrimary.copy(alpha = 0.62f),
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                        .padding(
                            top = if (isCompactMobile) rememberCompactTopSafePadding(extra = 6.dp) else 28.dp,
                            end = sideMargin,
                        )
                        .size(18.dp),
                )
            }
        }

        // 仅作用于详情主列表，避免右侧弹层打开时 hasSideOverlay=true 导致弹层内 verticalScroll 被禁用而失焦。
        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalKeepInBoundsSpec) {
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                    .focusProperties {
                        enter = {
                            when {
                                hasSideOverlay -> FocusRequester.Cancel
                                pendingOverlayReturnFocus != null -> pendingOverlayReturnFocus!!
                                else -> FocusRequester.Default
                            }
                        }
                    }
                    .focusGroup()
                    .verticalScroll(scrollState),
            ) {
            val isFavorite = item?.let { state.isDetailFavorite(it) } ?: false
            val isPlayed = item?.userDataPlayed == true

            DetailsHeroSection(
                item = item,
                md = md,
                displayTitle = displayTitle,
                eyebrowText = eyebrowText,
                ratingBadges = ratingBadges,
                metaTextLine = metaTextLine,
                overview = overview,
                mediaOwner = mediaOwner,
                activeVersion = activeVersion,
                activeAudio = activeAudio,
                hasMultiVersion = hasMultiVersion,
                hasMultiAudio = hasMultiAudio,
                currentWatchingEpisode = currentWatchingEpisode,
                detailsPreviewEpisode = state.detailsPreviewEpisode,
                hasEpisodes = state.episodes.isNotEmpty(),
                isFavorite = isFavorite,
                isPlayed = isPlayed,
                showCrossServerPanel = showCrossServerPanel,
                isCompactMobile = isCompactMobile,
                sideMargin = sideMargin,
                playFocus = playFocus,
                versionCapsuleFocus = versionCapsuleFocus,
                audioCapsuleFocus = audioCapsuleFocus,
                crossServerButtonFocus = crossServerButtonFocus,
                overviewBoxFocus = overviewBoxFocus,
                onHeroFocusChanged = { heroHasFocus = it },
                onOpenOverviewReader = { showOverviewReader = true },
                onOpenVersionPanel = { showVersionPanel = true },
                onOpenAudioPanel = { showAudioPanel = true },
                onPlay = onPlay,
                onToggleFavorite = onToggleFavorite,
                onTogglePlayed = onTogglePlayed,
                onOpenCrossServer = {
                    onSearchCrossServerVersions()
                    showCrossServerPanel = true
                },
                onJumpDownToEpisodes = jumpDownToEpisodes,
                crossServerOriginLabel = formatDetailsCrossServerOriginLabel(state.detailServer, state.activeServer),
            )

            // 下半屏模块顺序重构：剧集优先「多季 + 分段区间 + 剧照/数字网格选集」→ 演职员 → 预告片 → 更多类似的
            if (state.episodes.isNotEmpty() || state.seasons.isNotEmpty()) {
                SegmentedEpisodePicker(
                    episodes = state.episodes,
                    currentItemId = currentWatchingEpisode?.id ?: item?.id,
                    seasons = state.seasons,
                    selectedSeasonId = state.selectedSeasonId,
                    onSelectSeason = onSelectSeason,
                    viewMode = episodeViewMode,
                    onViewModeChange = { episodeViewMode = it },
                    onSelectEpisode = onPlayEpisode,
                    onLongClickEpisode = { ep ->
                        lastMenuEpisodeId = ep.id
                        menuEpisodeSubVersions = false
                        menuEpisode = ep
                    },
                    horizontalPadding = sideMargin,
                    badgeTextForCurrent = "当前在看",
                    hintText = if (profile.isTv && episodeRowFocused) "长按确定更多选项" else null,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    compactDrawerStyle = false,
                    externalEntryFocusRequester = episodeEntryFocus,
                    returnFocusItemId = lastMenuEpisodeId,
                    returnFocusRequester = menuReturnEpisodeFocus,
                    onMoveUpOut = jumpUpToHeroPlay,
                    onUserFocusChanged = { episodeRowFocused = it },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .onGloballyPositioned { episodeSectionTopPx = it.positionInParent().y.toInt() },
                )
            }

            val cast = remember(md?.cast, item?.castMembers) {
                md?.cast?.takeIf { it.isNotEmpty() } ?: item?.castMembers.orEmpty()
            }
            if (cast.isNotEmpty()) {
                DetailsCastRow(
                    cast = cast,
                    onPersonClick = onPersonClick,
                    sideMargin = sideMargin,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            val trailerItems = remember(state.externalVideos, md?.trailers, backdrop) {
                buildDetailsTrailerItems(
                    externalVideos = state.externalVideos,
                    trailers = md?.trailers.orEmpty(),
                    fallbackBackdropUrl = backdrop,
                )
            }
            if (trailerItems.isNotEmpty()) {
                DetailsTrailerRow(
                    items = trailerItems,
                    onTrailerClick = onTrailerClick,
                    onPlayExternal = onPlayExternal,
                    sideMargin = sideMargin,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            if (state.similarItems.isNotEmpty()) {
                DetailsSimilarRow(
                    items = state.similarItems,
                    onClick = onSimilarClick,
                    sideMargin = sideMargin,
                    showCardWatchIndicators = showCardWatchIndicators,
                    showCardRatings = showCardRatings,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }

            Spacer(
                Modifier
                    .then(if (!profile.isTv) Modifier.navigationBarsPadding() else Modifier)
                    .height(48.dp),
            )
            }
        }

        if (resolveShouldShowPageBackButton(profile) && !hasSideOverlay) {
            ArkCompactBackButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = sideMargin, top = if (isCompactMobile) rememberCompactTopSafePadding(extra = 6.dp) else 14.dp),
            )
        }

        // 右侧「选择视频版本」预选面板（手机竖屏切换为底部弹窗）
        if (showVersionPanel) {
            val dismissVersion: () -> Unit = {
                showVersionPanel = false
                restoreFocusTo(versionCapsuleFocus, playFocus)
            }
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissVersion, title = "选择视频版本") {
                    DetailsVersionListContent(
                        subtitle = displayTitle,
                        versions = availableVersions,
                        selectedVersionId = activeVersion?.id,
                        firstFocus = null,
                        onPick = { ver ->
                            selectedVersionId = ver.id
                            dismissVersion()
                        },
                        onPlayDefault = {
                            showVersionPanel = false
                            onPlay(activeVersion, activeAudio)
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissVersion) else Modifier),
                ) {
                    DetailsVersionSidePanel(
                        header = "选择视频版本",
                        subtitle = displayTitle,
                        versions = availableVersions,
                        selectedVersionId = activeVersion?.id,
                        onPick = { ver ->
                            selectedVersionId = ver.id
                            dismissVersion()
                        },
                        onPlayDefault = {
                            showVersionPanel = false
                            onPlay(activeVersion, activeAudio)
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }

        // 右侧「选择音轨」预选面板
        if (showAudioPanel) {
            val dismissAudio: () -> Unit = {
                showAudioPanel = false
                restoreFocusTo(audioCapsuleFocus, playFocus)
            }
            val audioSub = activeVersion?.let(::formatVersionCapsuleLabel) ?: displayTitle
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissAudio, title = "选择音轨") {
                    DetailsAudioListContent(
                        subtitle = audioSub,
                        tracks = availableAudioTracks,
                        selectedAudioOrder = activeAudio?.audioOrderIndex,
                        firstFocus = null,
                        onPick = { track ->
                            selectedAudioOrder = track.audioOrderIndex
                            dismissAudio()
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissAudio) else Modifier),
                ) {
                    DetailsAudioSidePanel(
                        subtitle = audioSub,
                        tracks = availableAudioTracks,
                        selectedAudioOrder = activeAudio?.audioOrderIndex,
                        onPick = { track ->
                            selectedAudioOrder = track.audioOrderIndex
                            dismissAudio()
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }

        // 右侧「搜索其它版本」跨服务器搜索面板
        if (showCrossServerPanel) {
            val dismissCrossServer: () -> Unit = {
                showCrossServerPanel = false
                restoreFocusTo(crossServerButtonFocus, playFocus)
            }
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissCrossServer, title = "搜索其它版本") {
                    DetailsCrossServerListContent(
                        candidates = state.crossServerVersions,
                        isSearching = state.crossServerSearching,
                        serverCount = state.crossServerServerCount,
                        warning = state.searchWarning(state.failedVersionServers),
                        firstFocus = null,
                        onSelect = { cand ->
                            showCrossServerPanel = false
                            onPlayCrossServerCandidate(cand)
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissCrossServer) else Modifier),
                ) {
                    DetailsCrossServerVersionPanel(
                        candidates = state.crossServerVersions,
                        isSearching = state.crossServerSearching,
                        serverCount = state.crossServerServerCount,
                        warning = state.searchWarning(state.failedVersionServers),
                        onSelect = { cand ->
                            showCrossServerPanel = false
                            onPlayCrossServerCandidate(cand)
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
        }

        // 右侧单集长按操作菜单 & 多版本子面板
        if (activeMenuEpisode != null) {
            val epLabel = activeMenuEpisode.indexNumber?.let { "第 $it 集" } ?: activeMenuEpisode.name
            val isEpFavorite = state.isDetailFavorite(activeMenuEpisode)
            val dismissEpMenu: () -> Unit = {
                menuEpisodeSubVersions = false
                menuEpisode = null
            }
            if (profile.useBottomSheetForPanels) {
                // 手机底部面板后注册返回处理器，优先关闭其上层的简介或版本列表。
                ArkAdaptiveSheet(visible = true, title = epLabel, onDismiss = {
                    when {
                        overviewOverride != null -> overviewOverride = null
                        menuEpisodeSubVersions -> menuEpisodeSubVersions = false
                        else -> dismissEpMenu()
                    }
                }) {
                    if (menuEpisodeSubVersions) {
                        DetailsVersionListContent(
                            subtitle = null,
                            versions = activeMenuEpisode.mediaVersions,
                            selectedVersionId = null,
                            firstFocus = null,
                            onPick = { ver ->
                                dismissEpMenu()
                                onPlayEpisodeVersion(activeMenuEpisode, ver)
                            },
                            onPlayDefault = {
                                dismissEpMenu()
                                onPlayEpisode(activeMenuEpisode)
                            },
                        )
                    } else {
                        EpisodeMenuRow(
                            icon = Icons.Filled.Layers,
                            label = "选择版本",
                            trailingChevron = true,
                            onClick = { menuEpisodeSubVersions = true },
                        )
                        EpisodeMenuRow(
                            icon = if (isEpFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            label = if (isEpFavorite) "取消收藏" else "加入收藏",
                            onClick = { onToggleEpisodeFavorite(activeMenuEpisode) },
                        )
                        EpisodeMenuRow(
                            icon = Icons.Filled.CheckCircle,
                            label = if (activeMenuEpisode.userDataPlayed) "标为未看" else "标为已看",
                            onClick = { onToggleEpisodePlayed(activeMenuEpisode) },
                        )
                        EpisodeMenuRow(
                            icon = Icons.Filled.Info,
                            label = "查看简介",
                            onClick = {
                                val epOverview = activeMenuEpisode.overview?.takeIf { it.isNotBlank() }
                                    ?: overview
                                    ?: "暂无简介"
                                overviewOverride = Triple(
                                    "$epLabel · ${activeMenuEpisode.name}",
                                    epOverview,
                                    activeMenuEpisode.imageTag ?: md?.posterUrl ?: item?.imageTag,
                                )
                            },
                        )
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissEpMenu) else Modifier),
                ) {
                    if (menuEpisodeSubVersions) {
                        DetailsVersionSidePanel(
                            header = epLabel,
                            subtitle = null,
                            versions = activeMenuEpisode.mediaVersions,
                            onPick = { ver ->
                                dismissEpMenu()
                                onPlayEpisodeVersion(activeMenuEpisode, ver)
                            },
                            onPlayDefault = {
                                dismissEpMenu()
                                onPlayEpisode(activeMenuEpisode)
                            },
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    } else {
                        DetailsEpisodeMenuSidePanel(
                            epTitle = epLabel,
                            isFavorite = isEpFavorite,
                            isPlayed = activeMenuEpisode.userDataPlayed,
                            onSelectVersion = { menuEpisodeSubVersions = true },
                            onToggleFavorite = { onToggleEpisodeFavorite(activeMenuEpisode) },
                            onTogglePlayed = { onToggleEpisodePlayed(activeMenuEpisode) },
                            onShowOverview = {
                                val epOverview = activeMenuEpisode.overview?.takeIf { it.isNotBlank() }
                                    ?: overview
                                    ?: "暂无简介"
                                overviewOverride = Triple(
                                    "$epLabel · ${activeMenuEpisode.name}",
                                    epOverview,
                                    activeMenuEpisode.imageTag ?: md?.posterUrl ?: item?.imageTag,
                                )
                            },
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }
            }
        }

        val ovTarget = overviewOverride
        if (ovTarget != null) {
            OverviewReaderOverlay(
                title = ovTarget.first,
                overview = ovTarget.second,
                posterUrl = ovTarget.third,
                onDismiss = { overviewOverride = null },
            )
        } else if (showOverviewReader && !overview.isNullOrBlank()) {
            OverviewReaderOverlay(
                title = displayTitle,
                overview = overview,
                posterUrl = md?.posterUrl ?: item?.imageTag,
                onDismiss = { showOverviewReader = false },
            )
        }

        // 顶部居中轻提示（收藏 / 已观看 / 操作失败）
        AnimatedVisibility(
            visible = visibleNotice != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp),
        ) {
            Box(
                Modifier
                    .shadow(12.dp, DetailsPillShape)
                    .clip(DetailsPillShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorderStrong, DetailsPillShape)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text(
                    text = visibleNotice.orEmpty(),
                    style = MaterialTheme.typography.labelLarge,
                    color = ArkTextPrimary,
                )
            }
        }
    }
}
