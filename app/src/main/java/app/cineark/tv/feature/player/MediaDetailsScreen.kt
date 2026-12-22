package app.cineark.tv.feature.player

import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardCaption
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPalette
import app.cineark.tv.core.ui.theme.CineArkScrimHeavy
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkCardFocus
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.Ratings
import app.cineark.tv.feature.metadata.Trailer
import java.util.Locale
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.math.roundToInt

private val DetailsSideMargin = 56.dp
private val DetailsGlassBg = CineArkGlassHighlight
private val DetailsGlassBorder = CineArkGlassBorderStrong
private val DetailsAccentGold = ArkAccentGold
private val DetailsGoldStar = CineArkGoldLight
private val DetailsBgBrush = Brush.verticalGradient(
    colors = listOf(CineArkSurfaceElevated, ArkBgDeep),
)
private val DetailsLeftScrimBrush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.92f),
        0.44f to ArkBgDeep.copy(alpha = 0.72f),
        0.74f to ArkBgDeep.copy(alpha = 0.21f),
        1f to Color.Transparent,
    ),
)
private val DetailsBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.55f to ArkBgDeep.copy(alpha = 0.60f),
        1f to ArkBgDeep.copy(alpha = 0.96f),
    ),
)
private val DetailsPillShape = RoundedCornerShape(50)
private val DetailsBadgeShape6 = RoundedCornerShape(6.dp)
private val DetailsBadgeShape4 = RoundedCornerShape(4.dp)
private val DetailsCardShape10 = RoundedCornerShape(10.dp)
private val DetailsPosterShape14 = RoundedCornerShape(14.dp)
private val DetailsSidePanelShape = RoundedCornerShape(18.dp)
private val DetailsFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)
private val DetailsCaptionShiftSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 440f)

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
        MainViewModel.resolveCurrentWatchingEpisode(state.episodes, item, state.lastPlayedEpisodeId)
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
        if (item != null) runCatching { playFocus.requestFocus() }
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

    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalKeepInBoundsSpec) {
    Box(
        modifier
            .fillMaxSize()
            .background(DetailsBgBrush),
    ) {
        // 整屏高清背景剧照
        if (backdrop != null) {
            AsyncImage(
                model = backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    ImagePaletteExtractor.cacheFromCoilImageAsync(backdrop, success.result.image)
                    backdropGlowColor = ImagePaletteExtractor.peekCachedColor(backdrop)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 左侧映画暗角渐变（保主标题与简介极高对比度）
        Box(
            Modifier
                .fillMaxSize()
                .background(DetailsLeftScrimBrush),
        )
        // 底部柔和暗渐层
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(320.dp)
                .background(DetailsBottomScrimBrush),
        )
        // 向下滚动时在绘制阶段平滑压暗并融入动态主色氛围底（零组合态整页重组）。
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val dim = (scrollState.value / 320f).coerceIn(0f, 1f)
                    if (dim > 0.01f) {
                        drawRect(ambientColor.copy(alpha = dim * 0.56f))
                        drawRect(ArkBgDeep.copy(alpha = dim * 0.72f))
                    }
                },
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
            val isFavorite = item?.let { cur ->
                state.itemFavoriteOverrides[cur.id]
                    ?: state.currentItemFavoriteOverride
                    ?: (cur.userDataFavorite || state.favorites.any { it.id == cur.id })
            } ?: false
            val isPlayed = item?.userDataPlayed == true

            // 首屏 Hero 区（minHeight=432dp，防止双胶囊出现时顶边裁切，底部干净托出选集标题与分段胶囊）
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isCompactMobile) 310.dp else 432.dp)
                    .onFocusChanged { heroHasFocus = it.hasFocus },
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(if (isCompactMobile) 1f else 0.58f)
                        .padding(
                            start = sideMargin,
                            end = if (isCompactMobile) sideMargin else 24.dp,
                            top = if (isCompactMobile) 64.dp else 28.dp,
                            bottom = if (isCompactMobile) 18.dp else 26.dp,
                        ),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    if (!eyebrowText.isNullOrBlank()) {
                        Text(
                            text = eyebrowText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = DetailsAccentGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                    }

                    var logoFailed by remember(item?.id, item?.logoUrl) { mutableStateOf(false) }
                    if (!item?.logoUrl.isNullOrBlank() && !logoFailed) {
                        AsyncImage(
                            model = item?.logoUrl,
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            onError = { logoFailed = true },
                            modifier = Modifier
                                .width(if (isCompactMobile) 210.dp else 290.dp)
                                .height(if (isCompactMobile) 54.dp else 74.dp),
                        )
                    } else {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontSize = if (isCompactMobile) 24.sp else 34.sp,
                                lineHeight = if (isCompactMobile) 30.sp else 40.sp,
                            ),
                            fontWeight = FontWeight.Bold,
                            color = ArkTextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 多源评分徽章行（按设置页勾选来源显示：豆瓣 / IMDb / TMDB / 烂番茄 / Bangumi / 媒体库）
                    if (ratingBadges.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ratingBadges.forEach { badge ->
                                DetailsSourceRatingBadge(badge = badge)
                            }
                        }
                    }

                    // 年份 · 时长 · 类型 · 分级
                    if (metaTextLine.isNotBlank()) {
                        Spacer(Modifier.height(if (ratingBadges.isNotEmpty()) 8.dp else 10.dp))
                        Text(
                            text = metaTextLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CineArkTextBody,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 始终完整展示当前生效版本与音轨的规格胶囊（切换版本/音轨后实时同步更新）
                    val staticSpecs = remember(activeVersion, activeAudio, mediaOwner, item, hasMultiVersion) {
                        buildDetailsSpecBadges(
                            activeVersion = activeVersion,
                            activeAudio = activeAudio,
                            mediaOwner = mediaOwner,
                            item = item,
                            hasMultiVersion = hasMultiVersion,
                        )
                    }
                    if (staticSpecs.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        if (isCompactMobile) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                staticSpecs.forEach { spec ->
                                    DetailsGlassBadge(text = spec)
                                }
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                staticSpecs.forEach { spec ->
                                    DetailsGlassBadge(text = spec)
                                }
                            }
                        }
                    }

                    // 剧情简介（聚焦柔和玻璃框，按确认展开全文）
                    overview?.let { ovText ->
                        Spacer(Modifier.height(12.dp))
                        var ovFocused by remember { mutableStateOf(false) }
                        Column(
                            modifier = Modifier
                                .clip(DetailsCardShape10)
                                .background(if (ovFocused) CineArkGlassBorder else Color.Transparent)
                                .border(
                                    width = if (ovFocused) 1.dp else 0.dp,
                                    color = if (ovFocused) CineArkGlassBorderStrong else Color.Transparent,
                                    shape = DetailsCardShape10,
                                )
                                .focusRequester(overviewBoxFocus)
                                .onFocusChanged { f -> ovFocused = f.isFocused || f.hasFocus }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { showOverviewReader = true }
                                .padding(horizontal = if (ovFocused) 10.dp else 0.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = ovText,
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                color = if (ovFocused) Color.White else CineArkTextBody,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "展开全文 ›",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (ovFocused) DetailsAccentGold else ArkTextSecondary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }

                    // 方案 B 起播前预选双胶囊（仅有多片源/多音轨时自动露出，无则彻底隐藏）
                    if (hasMultiVersion || hasMultiAudio) {
                        Spacer(Modifier.height(14.dp))
                        if (isCompactMobile) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (hasMultiVersion && activeVersion != null) {
                                    DetailsSelectorCapsule(
                                        icon = Icons.Filled.Layers,
                                        text = formatVersionCapsuleLabel(activeVersion),
                                        onClick = { showVersionPanel = true },
                                        modifier = Modifier.focusRequester(versionCapsuleFocus),
                                    )
                                }
                                if (hasMultiAudio && activeAudio != null) {
                                    DetailsSelectorCapsule(
                                        icon = Icons.Rounded.Audiotrack,
                                        text = formatAudioTrackCapsuleLabel(activeAudio),
                                        onClick = { showAudioPanel = true },
                                        modifier = Modifier.focusRequester(audioCapsuleFocus),
                                    )
                                }
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (hasMultiVersion && activeVersion != null) {
                                    DetailsSelectorCapsule(
                                        icon = Icons.Filled.Layers,
                                        text = formatVersionCapsuleLabel(activeVersion),
                                        onClick = { showVersionPanel = true },
                                        modifier = Modifier.focusRequester(versionCapsuleFocus),
                                    )
                                }
                                if (hasMultiAudio && activeAudio != null) {
                                    DetailsSelectorCapsule(
                                        icon = Icons.Rounded.Audiotrack,
                                        text = formatAudioTrackCapsuleLabel(activeAudio),
                                        onClick = { showAudioPanel = true },
                                        modifier = Modifier.focusRequester(audioCapsuleFocus),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    } else {
                        Spacer(Modifier.height(18.dp))
                    }

                    // 高反差操作栏（矢量播放图标 + 聚焦纯白发光 / 未聚焦玻璃暗底）
                    val playLabel = resolveDetailsPlayButtonLabel(
                        item = item,
                        currentWatchingEpisode = currentWatchingEpisode,
                        detailsPreviewEpisode = state.detailsPreviewEpisode,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (state.episodes.isNotEmpty() && state.externalVideos.isEmpty()) {
                            Modifier.onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                                    jumpDownToEpisodes()
                                    true
                                } else false
                            }
                        } else Modifier,
                    ) {
                        DetailsPrimaryPill(
                            text = playLabel,
                            onClick = { onPlay(activeVersion, activeAudio) },
                            enabled = item != null,
                            modifier = Modifier.focusRequester(playFocus),
                        )
                        DetailsIconButton(
                            icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = "收藏",
                            activeTint = if (isFavorite) CineArkError else null,
                            onClick = onToggleFavorite,
                        )
                        DetailsIconButton(
                            icon = Icons.Filled.CheckCircle,
                            contentDescription = "已看",
                            activeTint = if (isPlayed) CineArkSuccess else null,
                            onClick = onTogglePlayed,
                        )
                        DetailsIconButton(
                            icon = Icons.AutoMirrored.Filled.ManageSearch,
                            contentDescription = "搜索其它版本",
                            activeTint = if (showCrossServerPanel) DetailsAccentGold else null,
                            modifier = Modifier.focusRequester(crossServerButtonFocus),
                            onClick = {
                                onSearchCrossServerVersions()
                                showCrossServerPanel = true
                            },
                        )
                    }

                    if (state.externalVideos.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (state.episodes.isNotEmpty()) {
                                        Modifier.onPreviewKeyEvent { ev ->
                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                                                jumpDownToEpisodes()
                                                true
                                            } else false
                                        }
                                    } else Modifier,
                                ),
                        ) {
                            state.externalVideos.forEach { v ->
                                DetailsSecondaryPill(
                                    text = v.quality ?: v.source,
                                    onClick = { onPlayExternal(v.url) },
                                )
                            }
                        }
                    }
                }

                // 右下角极简主创呼应（两行平衡 16:9 左右重心）
                val studiosLine = item?.studios?.takeIf { it.isNotEmpty() }?.take(2)?.joinToString(" / ")
                val castLine = item?.people?.takeIf { it.isNotEmpty() }?.take(3)?.joinToString("、")
                    ?: md?.cast?.takeIf { it.isNotEmpty() }?.take(3)?.joinToString("、") { it.name }
                if (!isCompactMobile && (!studiosLine.isNullOrBlank() || !castLine.isNullOrBlank())) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .fillMaxWidth(0.32f)
                            .padding(end = sideMargin, bottom = 32.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!studiosLine.isNullOrBlank()) {
                            CreditMiniRow(label = "制作", value = studiosLine)
                        }
                        if (!castLine.isNullOrBlank()) {
                            CreditMiniRow(label = "主演", value = castLine)
                        }
                    }
                }
            }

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

            val trailers = md?.trailers ?: emptyList()
            if (trailers.isNotEmpty()) {
                DetailsTrailerRow(
                    trailers = trailers,
                    onTrailerClick = onTrailerClick,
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
            val isEpFavorite = state.itemFavoriteOverrides[activeMenuEpisode.id]
                ?: (activeMenuEpisode.userDataFavorite || state.favorites.any { it.id == activeMenuEpisode.id })
            val dismissEpMenu: () -> Unit = {
                menuEpisodeSubVersions = false
                menuEpisode = null
            }
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissEpMenu, title = epLabel) {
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
}

/**
 * 构建详情页上方规格徽章列表（始终完整展示分辨率 / 动态范围 / 音频，并随当前选中版本与音轨同步更新）。
 */
internal fun buildDetailsSpecBadges(
    activeVersion: MediaVersion?,
    activeAudio: MediaAudioTrack?,
    mediaOwner: LibraryItem?,
    item: LibraryItem?,
    hasMultiVersion: Boolean = false,
): List<String> = buildList {
    val resolution = (
        if (activeVersion != null && hasMultiVersion) activeVersion.resolution
        else activeVersion?.resolution ?: mediaOwner?.resolution ?: item?.resolution
        )?.trim()?.takeIf { it.isNotEmpty() }
    val videoRange = (
        if (activeVersion != null && hasMultiVersion) activeVersion.videoRange
        else activeVersion?.videoRange ?: mediaOwner?.videoRange ?: item?.videoRange
        )?.trim()?.takeIf { it.isNotEmpty() }
    val activeAudioSpec = activeAudio?.let { track ->
        val ch = track.channelLayout?.trim()?.takeIf { it.isNotEmpty() }
            ?: track.channels?.let { c ->
                when (c) {
                    1 -> "1.0"
                    2 -> "2.0"
                    6 -> "5.1"
                    8 -> "7.1"
                    else -> "${c}ch"
                }
            }
        listOfNotNull(track.codec?.trim()?.takeIf { it.isNotEmpty() }, ch)
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
    }
    val audioSummary = (
        activeAudioSpec
            ?: if (activeVersion != null && hasMultiVersion) activeVersion.audioSummary
            else activeVersion?.audioSummary ?: mediaOwner?.audioSummary ?: item?.audioSummary
        )?.replace("|", "")
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    resolution?.let(::add)
    videoRange?.let(::add)
    audioSummary?.let(::add)
}

internal data class RatingBadgeModel(
    val source: String,
    val scoreText: String,
    val accentColor: Color,
    val contentColor: Color,
)

/**
 * 构建带明确来源标注的评分徽章列表（豆瓣 / IMDb / TMDB / 烂番茄 / Bangumi / 影评 / 媒体库）。
 * 规则：永不输出无来源裸分，也绝不将 Emby/Jellyfin CommunityRating 伪装成 TMDB；
 *       当 [enabledSources] 非 null 时严格按用户勾选集合输出（空集 = 全部隐藏）。
 */
internal fun buildRatingBadges(
    ratings: Ratings?,
    serverCommunityRating: Double?,
    serverCriticRating: Int? = null,
    maxCount: Int = 6,
    enabledSources: Set<String>? = null,
): List<RatingBadgeModel> {
    if (maxCount <= 0) return emptyList()
    if (enabledSources != null && enabledSources.isEmpty()) return emptyList()
    fun allowed(source: String): Boolean = enabledSources == null || source in enabledSources

    val list = mutableListOf<RatingBadgeModel>()
    if (allowed("豆瓣")) {
        ratings?.douban?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "豆瓣",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.DoubanBg,
                contentColor = Color.White,
            )
        }
    }
    if (allowed("IMDb")) {
        ratings?.imdb?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "IMDb",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.ImdbBg,
                contentColor = CineArkPalette.Ratings.ImdbFg,
            )
        }
    }
    if (allowed("TMDB")) {
        ratings?.tmdb?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "TMDB",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.TmdbBg,
                contentColor = Color.White,
            )
        }
    }
    if (allowed("烂番茄")) {
        ratings?.RT?.takeIf { it in 1..100 }?.let { score ->
            list += RatingBadgeModel(
                source = "烂番茄",
                scoreText = "${score}%",
                accentColor = CineArkPalette.Ratings.RottenTomatoesBg,
                contentColor = Color.White,
            )
        }
    }
    if (allowed("Bangumi")) {
        ratings?.bangumi?.takeIf { it > 0.0 }?.let { score ->
            list += RatingBadgeModel(
                source = "Bangumi",
                scoreText = String.format(Locale.ROOT, "%.1f", score),
                accentColor = CineArkPalette.Ratings.BangumiBg,
                contentColor = CineArkPalette.Ratings.BangumiFg,
            )
        }
    }
    if (allowed("媒体库") && (ratings?.RT == null || !allowed("烂番茄"))) {
        serverCriticRating?.takeIf { it in 1..100 }?.let { score ->
            list += RatingBadgeModel(
                source = "影评",
                scoreText = "${score}%",
                accentColor = CineArkPalette.Ratings.CriticBg,
                contentColor = Color.White,
            )
        }
    }
    val serverScore = serverCommunityRating?.takeIf { it > 0.0 }
    val showServerScore = if (enabledSources != null) {
        "媒体库" in enabledSources
    } else {
        val hasTmdb = ratings?.tmdb?.let { it > 0.0 } == true
        !hasTmdb && (list.isEmpty() || list.size < maxCount)
    }
    if (serverScore != null && showServerScore) {
        list += RatingBadgeModel(
            source = "媒体库",
            scoreText = String.format(Locale.ROOT, "%.1f", serverScore),
            accentColor = CineArkPalette.Ratings.ServerBg,
            contentColor = ArkTextPrimary,
        )
    }
    return list.take(maxCount)
}

/** 详情页毛玻璃多源评分徽章：左侧品牌色来源小标签 + 右侧加粗分值。 */
@Composable
private fun DetailsSourceRatingBadge(badge: RatingBadgeModel) {
    Row(
        modifier = Modifier
            .height(24.dp)
            .clip(DetailsBadgeShape6)
            .background(CineArkBg.copy(alpha = 0.72f))
            .border(0.8.dp, CineArkGlassBorder, DetailsBadgeShape6)
            .padding(start = 3.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(DetailsBadgeShape4)
                .background(badge.accentColor)
                .padding(horizontal = 5.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badge.source,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 11.sp),
                fontWeight = FontWeight.ExtraBold,
                color = badge.contentColor,
                maxLines = 1,
            )
        }
        Text(
            text = badge.scoreText,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Bold,
            color = ArkTextPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun CreditMiniRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ArkTextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = CineArkTextBody,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 方案 B 起播前预选毛玻璃胶囊（高 34dp，左侧图标 + 规格文案 + 右侧下拉三角）。 */
@Composable
private fun DetailsSelectorCapsule(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsSelScale",
    )
    Row(
        modifier = modifier
            .height(34.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) Color.White else CineArkGlassBorderStrong,
                shape = DetailsPillShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 统一极简细描边毛玻璃规格胶囊（等高 24dp，清爽无违和白块）。 */
@Composable
private fun DetailsGlassBadge(text: String) {
    Box(
        Modifier
            .height(24.dp)
            .clip(DetailsBadgeShape6)
            .background(CineArkGlassHighlightStrong)
            .border(0.8.dp, CineArkGlassBorderStrong, DetailsBadgeShape6)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = ArkTextPrimary,
        )
    }
}

/** 主按钮药丸：矢量 Play 图标；聚焦=纯白发光底+深黑字，未聚焦=通透毛玻璃底+白字。 */
@Composable
private fun DetailsPrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && enabled) 1.06f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsPrimaryScale",
    )
    Row(
        modifier = modifier
            .height(46.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(
                when {
                    !enabled -> CineArkSurfaceDisabled
                    focused -> ArkFocusBg
                    else -> CineArkGlassHighlightStrong
                },
            )
            .border(
                width = if (focused && enabled) 2.dp else 1.dp,
                color = if (focused && enabled) Color.White else CineArkGlassBorderStrong,
                shape = DetailsPillShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = when {
                !enabled -> ArkTextSecondary
                focused -> ArkFocusText
                else -> Color.White
            },
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            fontWeight = FontWeight.Bold,
            color = when {
                !enabled -> ArkTextSecondary
                focused -> ArkFocusText
                else -> Color.White
            },
        )
    }
}

/** 次要按钮药丸：通透玻璃底 + 白字；聚焦切纯白底深黑字。 */
@Composable
private fun DetailsSecondaryPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsSecondaryScale",
    )
    Row(
        modifier = modifier
            .height(46.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(if (focused) ArkFocusBg else DetailsGlassBg)
            .border(1.dp, if (focused) Color.White else DetailsGlassBorder, DetailsPillShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) ArkFocusText else Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

/** 毛玻璃圆形图标键（收藏/已看/跨服搜源）。 */
@Composable
private fun DetailsIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    activeTint: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.10f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsIconScale",
    )
    Box(
        modifier
            .size(46.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(if (focused) ArkFocusBg else DetailsGlassBg)
            .border(1.dp, if (focused) Color.White else DetailsGlassBorder, CircleShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                focused -> ArkFocusText
                activeTint != null -> activeTint
                else -> Color.White
            },
            modifier = Modifier.size(21.dp),
        )
    }
}

/** 全屏完整简介阅读浮层。 */
@Composable
private fun OverviewReaderOverlay(
    title: String,
    overview: String,
    posterUrl: String?,
    onDismiss: () -> Unit = {},
) {
    val profile = LocalArkUiProfile.current
    val isCompactMobile = profile.isMobileLayout
    if (isCompactMobile) {
        val compactTopSafe = rememberCompactTopSafePadding(extra = 8.dp)
        Column(
            Modifier
                .fillMaxSize()
                .background(CineArkScrimHeavy)
                .horizontalDisplayCutoutPadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (resolveShouldShowPageBackButton(profile)) {
                    ArkCompactBackButton(onClick = onDismiss)
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = overview,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                color = CineArkTextBody,
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            )
        }
        return
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(CineArkScrimHeavy)
            .padding(horizontal = if (profile.isTv) 112.dp else 56.dp, vertical = if (profile.isTv) 76.dp else 48.dp),
    ) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(52.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                )
                Text(
                    text = overview,
                    style = MaterialTheme.typography.titleMedium.copy(lineHeight = 30.sp),
                    color = CineArkTextBody,
                )
            }
            if (!posterUrl.isNullOrBlank()) {
                val optimizedPoster = remember(posterUrl) { optimizeCardImageUrl(posterUrl, 400) }
                AsyncImage(
                    model = optimizedPoster,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(172.dp)
                        .aspectRatio(2f / 3f)
                        .clip(DetailsPosterShape14),
                )
            }
        }
    }
}

/** 详情页右侧毛玻璃侧栏共用壳。 */
@Composable
private fun DetailsSidePanelShell(
    width: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .width(width)
            .fillMaxHeight()
            .padding(24.dp)
            .clip(DetailsSidePanelShape)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, DetailsSidePanelShape)
            .onPreviewKeyEvent { ev ->
                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft
            }
            .padding(horizontal = horizontalPadding, vertical = 22.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun DetailsVersionListContent(
    subtitle: String?,
    versions: List<MediaVersion>,
    selectedVersionId: String?,
    firstFocus: FocusRequester?,
    onPick: (MediaVersion) -> Unit,
    onPlayDefault: () -> Unit,
) {
    if (!subtitle.isNullOrBlank()) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(4.dp))
    if (versions.isEmpty()) {
        VersionPanelRow(
            primary = "默认流",
            secondary = "点击直接播放默认版本",
            focusRequester = firstFocus,
            onClick = onPlayDefault,
        )
    } else {
        versions.forEachIndexed { idx, ver ->
            val mbps = ver.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) }
            val sizeLabel = ver.sizeBytes?.let { bytes ->
                val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                if (gb >= 1.0) "%.1f GB".format(gb) else "${bytes / (1024 * 1024)} MB"
            }
            val head = listOfNotNull(
                ver.resolution ?: ver.name,
                ver.videoRange,
                ver.audioSummary,
            ).joinToString(" · ")
            val subCount = ver.externalSubtitles.size.takeIf { it > 0 }?.let { "外挂字幕 $it 条" }
            val sub = listOfNotNull(
                ver.videoCodec,
                mbps,
                sizeLabel,
                subCount,
                ver.name.takeIf { it.isNotBlank() && it != ver.resolution },
            ).joinToString(" / ")
            VersionPanelRow(
                primary = head.ifBlank { ver.name },
                secondary = sub.ifBlank { ver.name },
                selected = selectedVersionId != null && ver.id == selectedVersionId,
                focusRequester = if (idx == 0) firstFocus else null,
                onClick = { onPick(ver) },
            )
        }
    }
}

/** 右侧「选择版本」面板。 */
@Composable
private fun DetailsVersionSidePanel(
    header: String,
    subtitle: String?,
    versions: List<MediaVersion>,
    selectedVersionId: String? = null,
    onPick: (MediaVersion) -> Unit,
    onPlayDefault: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(header, versions.size) { runCatching { firstFocus.requestFocus() } }
    DetailsSidePanelShell(width = 340.dp, modifier = modifier) {
        Text(header, style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        DetailsVersionListContent(
            subtitle = subtitle,
            versions = versions,
            selectedVersionId = selectedVersionId,
            firstFocus = firstFocus,
            onPick = onPick,
            onPlayDefault = onPlayDefault,
        )
    }
}

@Composable
private fun DetailsAudioListContent(
    subtitle: String?,
    tracks: List<MediaAudioTrack>,
    selectedAudioOrder: Int?,
    firstFocus: FocusRequester?,
    onPick: (MediaAudioTrack) -> Unit,
) {
    if (!subtitle.isNullOrBlank()) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(4.dp))
    tracks.forEachIndexed { idx, track ->
        val primary = formatAudioTrackCapsuleLabel(track)
        val rawTitle = track.title?.trim()?.takeIf { it.isNotEmpty() && it != primary }
        val layoutInText = track.channelLayout?.takeIf { it.isNotBlank() }?.let { lay ->
            lay in primary || (rawTitle != null && lay in rawTitle)
        } ?: false
        val secondary = listOfNotNull(
            rawTitle,
            track.channels?.takeIf { it > 0 && !layoutInText && rawTitle == null }?.let { "$it 声道" },
            if (track.isDefault) "默认轨" else null,
        ).joinToString(" · ").ifBlank { "音轨 ${track.audioOrderIndex + 1}" }
        VersionPanelRow(
            primary = primary,
            secondary = secondary,
            selected = selectedAudioOrder != null && track.audioOrderIndex == selectedAudioOrder,
            focusRequester = if (idx == 0) firstFocus else null,
            onClick = { onPick(track) },
        )
    }
}

/** 右侧「选择音轨」预选面板。 */
@Composable
private fun DetailsAudioSidePanel(
    subtitle: String?,
    tracks: List<MediaAudioTrack>,
    selectedAudioOrder: Int?,
    onPick: (MediaAudioTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(tracks.size, selectedAudioOrder) { runCatching { firstFocus.requestFocus() } }
    DetailsSidePanelShell(width = 380.dp, modifier = modifier) {
        Text("选择音轨", style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        DetailsAudioListContent(
            subtitle = subtitle,
            tracks = tracks,
            selectedAudioOrder = selectedAudioOrder,
            firstFocus = firstFocus,
            onPick = onPick,
        )
    }
}

@Composable
private fun DetailsCrossServerListContent(
    candidates: List<CrossServerVersionCandidate>,
    isSearching: Boolean,
    serverCount: Int,
    firstFocus: FocusRequester?,
    onSelect: (CrossServerVersionCandidate) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("一共搜索到 ${candidates.size} 个", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
        if (isSearching) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp, color = ArkTextSecondary)
        }
    }
    Spacer(Modifier.height(4.dp))
    if (candidates.isEmpty()) {
        val emptyText = when {
            isSearching -> "正在搜索其它版本…"
            serverCount == 0 -> "暂无可搜索的媒体服务器"
            serverCount == 1 -> "当前服务器中未找到其它版本"
            else -> "没有搜索结果"
        }
        var focused by remember { mutableStateOf(false) }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(DetailsCardShape10)
                .background(if (focused) CineArkGlassHighlightStrong else CineArkGlassHighlight)
                .border(
                    width = if (focused) 1.dp else 0.dp,
                    color = if (focused) CineArkGlassBorderStrong else Color.Transparent,
                    shape = DetailsCardShape10,
                )
                .then(if (firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .focusable()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (focused) CineArkTextBody else ArkTextSecondary,
            )
        }
    } else {
        candidates.forEachIndexed { idx, cand ->
            CrossServerCandidateRow(
                candidate = cand,
                focusRequester = if (idx == 0) firstFocus else null,
                onClick = { onSelect(cand) },
            )
        }
    }
}

/** 右侧「搜索其它版本」跨服务器搜索面板。 */
@Composable
private fun DetailsCrossServerVersionPanel(
    candidates: List<CrossServerVersionCandidate>,
    isSearching: Boolean,
    serverCount: Int,
    onSelect: (CrossServerVersionCandidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(candidates.size, isSearching) { runCatching { firstFocus.requestFocus() } }
    DetailsSidePanelShell(width = 356.dp, modifier = modifier) {
        Text("搜索其它版本", style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        DetailsCrossServerListContent(
            candidates = candidates,
            isSearching = isSearching,
            serverCount = serverCount,
            firstFocus = firstFocus,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun CrossServerCandidateRow(
    candidate: CrossServerVersionCandidate,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(DetailsCardShape10)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = candidate.serverLabel,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = candidate.resolutionSpec,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (focused) CineArkTextOnFocusMuted else CineArkTextBody,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = candidate.detailSpec,
            style = MaterialTheme.typography.bodySmall,
            color = if (focused) CineArkTextOnFocusMuted else ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailsEpisodeMenuSidePanel(
    epTitle: String,
    isFavorite: Boolean,
    isPlayed: Boolean,
    onSelectVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onShowOverview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(epTitle) {
        for (attempt in 0 until 5) {
            if (runCatching { firstFocus.requestFocus() }.isSuccess) break
            yield()
        }
    }
    DetailsSidePanelShell(width = 320.dp, horizontalPadding = 18.dp, modifier = modifier) {
        Text(
            text = epTitle,
            style = MaterialTheme.typography.titleLarge,
            color = ArkTextPrimary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(4.dp))
        EpisodeMenuRow(
            icon = Icons.Filled.Layers,
            label = "选择版本",
            trailingChevron = true,
            focusRequester = firstFocus,
            onClick = onSelectVersion,
        )
        EpisodeMenuRow(
            icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            label = if (isFavorite) "取消收藏" else "收藏",
            activeTint = isFavorite,
            onClick = onToggleFavorite,
        )
        EpisodeMenuRow(
            icon = Icons.Filled.CheckCircle,
            label = if (isPlayed) "标记为未播放" else "标记为已播放",
            activeTint = isPlayed,
            onClick = onTogglePlayed,
        )
        EpisodeMenuRow(
            icon = Icons.Filled.Info,
            label = "查看简介",
            onClick = onShowOverview,
        )
    }
}

@Composable
private fun EpisodeMenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    trailingChevron: Boolean = false,
    activeTint: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(DetailsCardShape10)
            .background(if (focused) ArkFocusBg else Color.Transparent)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = when {
                focused -> ArkFocusText
                activeTint -> DetailsAccentGold
                else -> ArkTextPrimary
            },
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingChevron) {
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = if (focused) ArkFocusText else ArkTextSecondary,
            )
        }
    }
}

@Composable
private fun VersionPanelRow(
    primary: String,
    secondary: String,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(DetailsCardShape10)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = primary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = secondary,
                style = MaterialTheme.typography.bodySmall,
                color = if (focused) CineArkTextOnFocusMuted else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = if (focused) ArkFocusText else DetailsAccentGold,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 演职员行（统一 56dp 左对齐轴线）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailsCastRow(
    cast: List<CastMember>,
    onPersonClick: (CastMember) -> Unit,
    sideMargin: Dp = DetailsSideMargin,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var rowFocused by remember { mutableStateOf(false) }
    val pivotSpec = rememberArkPivotBringIntoViewSpec(
        sideMargin,
        keepWithinBounds = unpinLeftFocus,
        boundsPaddingDp = sideMargin,
    )
    Column(modifier.fillMaxWidth()) {
        ArkSectionTitle(
            title = "演职员",
            rowFocused = rowFocused,
            modifier = Modifier.padding(start = sideMargin),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(
                    start = sideMargin,
                    end = sideMargin,
                    top = 16.dp,
                    bottom = 8.dp,
                ),
                modifier = Modifier
                    .arkHorizontalKeyThrottle()
                    .onFocusChanged { rowFocused = it.hasFocus },
            ) {
                items(cast.size) { idx ->
                    val member = cast[idx]
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        Modifier
                            .width(156.dp)
                            .zIndex(if (focused) 1f else 0f)
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when {
                                    ev.key == Key.DirectionLeft && idx == 0 -> true
                                    ev.key == Key.DirectionRight && idx == cast.lastIndex -> true
                                    else -> false
                                }
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onPersonClick(member) },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(ArkCardMetrics.CastAvatarSize)
                                .arkCardFocus(
                                    focused = focused,
                                    scale = ArkCardMetrics.CircleCardScale,
                                    shape = CircleShape,
                                    imageUrl = member.profileUrl,
                                    enableGlow = cardGlowEnabled,
                                    enableBreathing = cardBorderBreathingEnabled,
                                    dimmed = rowFocused && !focused,
                                )
                                .background(CardIdleBg, CircleShape)
                                .clip(CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            val avatarUrl = remember(member.profileUrl) { optimizeCardImageUrl(member.profileUrl, 256) }
                            var imgLoaded by remember(avatarUrl) { mutableStateOf(false) }
                            if (!imgLoaded) {
                                Text(
                                    text = member.name.take(1),
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = CineArkTextDim,
                                )
                            }
                            if (avatarUrl != null) {
                                AsyncImage(
                                    model = avatarUrl,
                                    contentDescription = member.name,
                                    contentScale = ContentScale.Crop,
                                    onSuccess = { success ->
                                        imgLoaded = true
                                        ImagePaletteExtractor.cacheFromCoilImageAsync(avatarUrl, success.result.image)
                                    },
                                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                                )
                            }
                        }
                        ArkCardCaption(
                            title = member.name,
                            subtitle = member.character,
                            rowFocused = rowFocused,
                            cardFocused = focused,
                            twoLines = true,
                            alwaysShow = true,
                            subtitleMaxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 预告片与花絮行（统一 56dp 左对齐轴线）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailsTrailerRow(
    trailers: List<Trailer>,
    onTrailerClick: (Trailer) -> Unit = {},
    sideMargin: Dp = DetailsSideMargin,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var rowFocused by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ArkSectionTitle(
            title = "预告片与花絮",
            rowFocused = rowFocused,
            modifier = Modifier.padding(start = sideMargin),
        )
        val trailerPivotSpec = rememberArkPivotBringIntoViewSpec(
            sideMargin,
            keepWithinBounds = unpinLeftFocus,
            boundsPaddingDp = sideMargin,
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides trailerPivotSpec) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(ArkCardMetrics.EpisodeSpacing),
                contentPadding = PaddingValues(
                    start = sideMargin,
                    end = sideMargin,
                    top = 16.dp,
                    bottom = 12.dp,
                ),
                modifier = Modifier
                    .arkHorizontalKeyThrottle()
                    .onFocusChanged { rowFocused = it.hasFocus },
            ) {
                items(trailers.size) { idx ->
                    TrailerCard(
                        t = trailers[idx],
                        onClick = { onTrailerClick(trailers[idx]) },
                        rowFocused = rowFocused,
                        cardGlowEnabled = cardGlowEnabled,
                        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrailerCard(
    t: Trailer,
    onClick: () -> Unit = {},
    rowFocused: Boolean = false,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val captionShiftPxState = animateFloatAsState(
        targetValue = if (focused) with(density) { 8.dp.toPx() } else 0f,
        animationSpec = DetailsCaptionShiftSpring,
        label = "trailerCaptionShift",
    )
    val thumbUrl = remember(t.key) { "https://i.ytimg.com/vi/${t.key}/mqdefault.jpg" }
    Column(
        Modifier
            .width(262.dp)
            .zIndex(if (focused) 1f else 0f)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .arkCardFocus(
                    focused = focused,
                    scale = ArkCardMetrics.WideCardScale,
                    shape = ArkCardShape,
                    imageUrl = thumbUrl,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(CardIdleBg, ArkCardShape)
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = thumbUrl,
                contentDescription = t.name,
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    ImagePaletteExtractor.cacheFromCoilImageAsync(thumbUrl, success.result.image)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            text = t.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            color = if (focused) Color.White else ArkTextPrimary.copy(alpha = 0.78f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = captionShiftPxState.value }
                .padding(top = 10.dp),
        )
    }
}

internal fun resolveDetailsPlayButtonLabel(
    item: LibraryItem?,
    currentWatchingEpisode: LibraryItem?,
    detailsPreviewEpisode: LibraryItem?,
): String {
    if (item == null) return "仅元数据"
    val resumeTarget = if (item.type == ItemType.SERIES) {
        currentWatchingEpisode ?: detailsPreviewEpisode
    } else {
        item
    }
    val hasProgress = resumeTarget != null &&
        !resumeTarget.userDataPlayed &&
        (resumeTarget.playbackPositionTicks ?: 0L) > 0L
    return if (hasProgress) "继续播放" else "立即观看"
}

/** 更多类似的 16:9 剧照横栏（统一 56dp 左对齐轴线）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailsSimilarRow(
    items: List<LibraryItem>,
    onClick: (LibraryItem) -> Unit,
    sideMargin: Dp = DetailsSideMargin,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val pivotSpec = rememberArkPivotBringIntoViewSpec(
        sideMargin,
        keepWithinBounds = unpinLeftFocus,
        boundsPaddingDp = sideMargin,
    )
    ArkMediaBookshelfRow(
        title = "更多类似的",
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = LocalArkDimens.current.landscapeSpacing,
        horizontalPadding = sideMargin,
        topPadding = 0.dp,
        rowTopPadding = 16.dp,
        rowBottomPadding = 16.dp,
        pivotSpec = pivotSpec,
    ) { _, sim, rowFocused, _, _ ->
        ArkMediaCard(
            title = sim.cardTitleText(),
            subtitle = sim.cardSubtitleText(),
            imageUrl = sim.backdropUrl ?: sim.imageTag,
            aspectRatio = 16f / 9f,
            cardWidth = LocalArkDimens.current.landscapeCardWidth,
            placeholderColor = CardIdleBg,
            optimizeMaxWidth = 640,
            played = sim.userDataPlayed,
            unplayedCount = sim.unplayedItemCount,
            rating = sim.communityRating,
            showWatchIndicators = showCardWatchIndicators,
            showRatings = showCardRatings,
            showBottomVignette = false,
            rowFocused = rowFocused,
            alwaysShowCaption = true,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            onClick = { onClick(sim) },
        )
    }
}
