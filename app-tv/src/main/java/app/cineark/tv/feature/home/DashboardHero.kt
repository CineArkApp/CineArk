package app.cineark.tv.feature.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.resolveShouldAutoPlayHeroTrailer
import app.cineark.tv.core.ui.adaptive.resolveShouldShowHeroThumbStrip
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * 全屏 Hero 聚光灯：右侧 Backdrop + 左/底深色渐暗遮罩；
 * 左侧堆叠 ClearLogo → 类型·年份 → 最多 2 行简介；
 * 下方 16:9 精选缩略图横条（5 张完整 + 左右探头），点击切换驱动上方 Backdrop 与元数据。
 */
@OptIn(ExperimentalFoundationApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun DashboardHero(
    items: List<LibraryItem>,
    modifier: Modifier = Modifier,
    heroMetadata: AggregatedMetadata? = null,
    heroTrailerUrl: String? = null,
    heroMetadataFlow: StateFlow<AggregatedMetadata?>? = null,
    heroTrailerUrlFlow: StateFlow<String?>? = null,
    heroTrailerAuthUrl: String? = null,
    heroTrailerAuthHeaders: Map<String, String> = emptyMap(),
    trailerAudioEnabled: Boolean = false,
    onHeroActiveItemVisible: (LibraryItem) -> Unit = {},
    onHeroTrailerError: (String) -> Unit = {},
    heroVisible: Boolean = true,
    heroIndex: Int = 0,
    stripListState: LazyListState = rememberLazyListState(),
    onHeroSelected: (Int) -> Unit = {},
    onHeroItemClick: (Int, LibraryItem) -> Unit = { _, _ -> },
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    onHeroCardFocusChanged: ((String, Boolean) -> Unit)? = null,
    onNavigateUpToTopBar: () -> Unit = {},
    hasBodyRows: Boolean = false,
    onNavigateDownFromHero: () -> Unit = {},
    showCardRatings: Boolean = true,
    ratingSources: String = AppSettingsStore.DEFAULT_RATING_SOURCES,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
) {
    val collectedMeta = heroMetadataFlow?.collectAsStateWithLifecycle()?.value ?: heroMetadata
    val collectedTrailer = heroTrailerUrlFlow?.collectAsStateWithLifecycle()?.value ?: heroTrailerUrl
    val hero = items.getOrNull(heroIndex) ?: items.firstOrNull()
    val heroBgUrl = hero?.backdropUrl ?: hero?.imageTag
    var displayedBgUrl by remember { mutableStateOf(heroBgUrl) }
    LaunchedEffect(heroBgUrl) {
        if (displayedBgUrl == null || heroBgUrl == null) {
            displayedBgUrl = heroBgUrl
        } else {
            delay(110)
            displayedBgUrl = heroBgUrl
        }
    }
    val profile = LocalArkUiProfile.current
    val isCompactMobile = false
    val allowAutoTrailer = resolveShouldAutoPlayHeroTrailer(profile)
    val showHeroThumbStrip = resolveShouldShowHeroThumbStrip(profile)
    val safeHeroIndex = if (items.isNotEmpty()) heroIndex.coerceIn(0, items.lastIndex) else 0
    val pagerState = if (!profile.isTv && items.isNotEmpty()) {
        rememberPagerState(initialPage = safeHeroIndex, pageCount = { items.size })
    } else null
    if (pagerState != null) {
        val latestHeroIndex by rememberUpdatedState(safeHeroIndex)
        val latestOnHeroSelected by rememberUpdatedState(onHeroSelected)
        LaunchedEffect(pagerState, items.size) {
            snapshotFlow { pagerState.settledPage }.collect { page ->
                val clamped = page.coerceIn(0, items.lastIndex)
                if (clamped != latestHeroIndex) latestOnHeroSelected(clamped)
            }
        }
        LaunchedEffect(safeHeroIndex, items.size, showHeroThumbStrip) {
            if (pagerState.currentPage != safeHeroIndex) pagerState.animateScrollToPage(safeHeroIndex)
            if (showHeroThumbStrip) stripListState.animateScrollToItem(safeHeroIndex)
        }
    }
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
    val effectiveHeroVisible = heroVisible && lifecycleStarted
    val latestOnHeroActiveVisible by rememberUpdatedState(onHeroActiveItemVisible)
    val latestOnHeroTrailerError by rememberUpdatedState(onHeroTrailerError)
    LaunchedEffect(hero?.id, allowAutoTrailer, effectiveHeroVisible) {
        val activeHero = hero
        if (allowAutoTrailer && effectiveHeroVisible && activeHero != null) latestOnHeroActiveVisible(activeHero)
    }
    val (activeTrailerPlayer, trailerReady) = rememberHeroTrailerPlayer(
        heroId = hero?.id,
        collectedTrailer = collectedTrailer,
        allowAutoTrailer = allowAutoTrailer,
        effectiveHeroVisible = effectiveHeroVisible,
        lifecycleStarted = lifecycleStarted,
        heroTrailerAuthUrl = heroTrailerAuthUrl,
        heroTrailerAuthHeaders = heroTrailerAuthHeaders,
        onTrailerError = latestOnHeroTrailerError,
        trailerAudioEnabled = trailerAudioEnabled,
    )
    val backdropAlpha by animateFloatAsState(
        targetValue = if (trailerReady) 0f else 1f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "hero_backdrop_alpha",
    )

    Box(modifier.fillMaxSize()) {
        DashboardHeroBackdropLayer(
            profile = profile,
            isCompactMobile = isCompactMobile,
            items = items,
            pagerState = pagerState,
            safeHeroIndex = safeHeroIndex,
            displayedBgUrl = displayedBgUrl,
            backdropAlpha = backdropAlpha,
            activeTrailerPlayer = activeTrailerPlayer,
            onHeroItemClick = onHeroItemClick,
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(bottom = when {
                    !isCompactMobile -> 38.dp
                    items.size > 1 -> 6.dp
                    else -> 14.dp
                }),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (hero != null) {
                DashboardHeroMetadataBlock(
                    profile = profile,
                    isCompactMobile = isCompactMobile,
                    hero = hero,
                    itemCount = items.size,
                    safeHeroIndex = safeHeroIndex,
                    collectedMeta = collectedMeta,
                    ratingSources = ratingSources,
                    onHeroSelected = onHeroSelected,
                    onHeroItemClick = onHeroItemClick,
                )
            }
            if (showHeroThumbStrip && items.isNotEmpty()) {
                DashboardHeroThumbStrip(
                    profile = profile,
                    isCompactMobile = isCompactMobile,
                    items = items,
                    heroIndex = heroIndex,
                    stripListState = stripListState,
                    firstCardFocusRequester = firstCardFocusRequester,
                    returnFocusTargetIndex = returnFocusTargetIndex,
                    returnCardFocusRequester = returnCardFocusRequester,
                    onHeroCardFocusChanged = onHeroCardFocusChanged,
                    hasBodyRows = hasBodyRows,
                    showCardRatings = showCardRatings,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    onHeroSelected = onHeroSelected,
                    onHeroItemClick = onHeroItemClick,
                    onNavigateUpToTopBar = onNavigateUpToTopBar,
                    onNavigateDownFromHero = onNavigateDownFromHero,
                )
            }
        }
        HeroScrollDownCue(
            visible = !isCompactMobile && hasBodyRows && heroVisible,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
        )
    }
}
