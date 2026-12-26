package app.cineark.tv.feature.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.HeroThumbClickAction
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.adaptive.resolveHeroThumbClickAction
import app.cineark.tv.core.ui.adaptive.resolveShouldAutoPlayHeroTrailer
import app.cineark.tv.core.ui.adaptive.resolveShouldShowHeroThumbStrip
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardRatingText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.optionalFocusRequesters
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.LibraryItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import app.cineark.tv.feature.details.buildRatingBadges
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.ResumePillShape
import app.cineark.tv.feature.state.typeGroupLabel

/**
 * 全屏 Hero 聚光灯：右侧 Backdrop + 左/底深色渐暗遮罩；
 * 左侧堆叠 ClearLogo → 类型·年份 → 最多 2 行简介；
 * 下方 16:9 精选缩略图横条（5 张完整 + 左右探头），点击切换驱动上方 Backdrop 与元数据。
 * 无图源时用紫→黑渐变占位。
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
    onNavigateUpToTopBar: () -> Unit = {},
    hasBodyRows: Boolean = false,
    onNavigateDownFromHero: () -> Unit = {},
    showCardRatings: Boolean = true,
    ratingSources: String = app.cineark.tv.core.settings.AppSettingsStore.DEFAULT_RATING_SOURCES,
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
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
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
                if (clamped != latestHeroIndex) {
                    latestOnHeroSelected(clamped)
                }
            }
        }
        LaunchedEffect(safeHeroIndex, items.size, showHeroThumbStrip) {
            if (pagerState.currentPage != safeHeroIndex) {
                pagerState.animateScrollToPage(safeHeroIndex)
            }
            if (showHeroThumbStrip) {
                stripListState.animateScrollToItem(safeHeroIndex)
            }
        }
    }
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var lifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> lifecycleStarted = true
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> lifecycleStarted = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val effectiveHeroVisible = heroVisible && lifecycleStarted
    val latestOnHeroActiveVisible by rememberUpdatedState(onHeroActiveItemVisible)
    val latestOnHeroTrailerError by rememberUpdatedState(onHeroTrailerError)
    // TV/大屏停留或返回当前推荐海报时确保幂等触发预告片解析（不依赖 heroIndex 发生变化）。
    LaunchedEffect(hero?.id, allowAutoTrailer, effectiveHeroVisible) {
        val activeHero = hero
        if (allowAutoTrailer && effectiveHeroVisible && activeHero != null) {
            latestOnHeroActiveVisible(activeHero)
        }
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
    )

    val backdropAlpha by animateFloatAsState(
        targetValue = if (trailerReady) 0f else 1f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "hero_backdrop_alpha",
    )

    Box(modifier.fillMaxSize()) {
        if (activeTrailerPlayer != null) {
            DashboardHeroTrailerView(
                player = activeTrailerPlayer,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 高清 Backdrop：TV 端保持 Crossfade 防抖切换；非 TV 端使用 HorizontalPager 支持左右滑动切换推荐影片与点击进详情。
        if (profile.isTv || pagerState == null || items.isEmpty()) {
            Crossfade(
                targetState = displayedBgUrl,
                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                label = "hero_backdrop",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = backdropAlpha },
            ) { bgUrl ->
                if (bgUrl != null) {
                    AsyncImage(
                        model = bgUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(HeroFallbackBrush),
                    )
                }
            }
        } else {
            HorizontalPager(
                state = pagerState,
                key = { items[it].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageItem = items[page]
                val pageBgUrl = pageItem.backdropUrl ?: pageItem.imageTag
                val pageCoverAlpha = if (page == safeHeroIndex) backdropAlpha else 1f
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onHeroItemClick(page, pageItem) },
                        ),
                ) {
                    if (pageBgUrl != null) {
                        AsyncImage(
                            model = pageBgUrl,
                            contentDescription = pageItem.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = pageCoverAlpha },
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = pageCoverAlpha }
                                .background(HeroFallbackBrush),
                        )
                    }
                }
            }
        }
        // 左侧深色渐暗遮罩：仅在非紧凑横屏/TV 端渲染，手机竖屏全幅释放清晰海报。
        if (!isCompactMobile) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(HeroLeftScrimBrush),
            )
        }
        // 底部深色渐暗遮罩。
        Box(
            Modifier
                .fillMaxSize()
                .background(if (isCompactMobile) HeroMobileBottomScrimBrush else HeroBottomScrimBrush),
        )
        // 左侧元数据堆叠（紧凑排版：ClearLogo/片名 → 类型·年份·IMDb·TMDB → 2行简介）+ 精选缩略图横条（底部）。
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
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dimens.pageMarginHorizontal),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                var logoFailed by remember(hero.id, hero.logoUrl) { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(if (isCompactMobile) 48.dp else 64.dp),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        if (!hero.logoUrl.isNullOrBlank() && !logoFailed) {
                            AsyncImage(
                                model = hero.logoUrl,
                                contentDescription = hero.name,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.CenterStart,
                                onError = { logoFailed = true },
                                modifier = Modifier
                                    .width(if (isCompactMobile) 180.dp else 220.dp)
                                    .height(if (isCompactMobile) 48.dp else 64.dp),
                            )
                        } else {
                            Text(
                                text = hero.seriesName?.takeIf { it.isNotBlank() } ?: hero.name,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = if (isCompactMobile) 24.sp else 28.sp,
                                ),
                                fontWeight = if (isCompactMobile) FontWeight.ExtraBold else FontWeight.Bold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!profile.isTv && !isCompactMobile) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (items.size > 1) {
                                Text(
                                    text = "${safeHeroIndex + 1}/${items.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArkTextSecondary,
                                    maxLines = 1,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(ResumePillShape)
                                    .background(CineArkGlassHighlightStrong)
                                    .border(1.dp, CineArkGlassBorder, ResumePillShape)
                                    .arkInteractive(onClick = { onHeroItemClick(safeHeroIndex, hero) })
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "详情 ›",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkTextPrimary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                val genres = (collectedMeta?.genres?.takeIf { it.isNotEmpty() } ?: hero.genres).take(2)
                val genreText = if (genres.isNotEmpty()) genres.joinToString(" / ") else typeGroupLabel(hero.type)
                val enabledSources = remember(ratingSources) {
                    app.cineark.tv.core.settings.AppSettingsStore.parseRatingSources(ratingSources)
                }
                val heroBadges = remember(collectedMeta?.ratings, hero.communityRating, hero.criticRating, enabledSources) {
                    buildRatingBadges(
                        ratings = collectedMeta?.ratings,
                        serverCommunityRating = hero.communityRating,
                        serverCriticRating = hero.criticRating,
                        enabledSources = enabledSources,
                        maxCount = 6,
                    )
                }
                androidx.compose.runtime.key(hero.id) {
                    HeroFacts(
                        summary = listOfNotNull(genreText, hero.year?.toString(), hero.officialRating)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        badges = heroBadges,
                        compact = isCompactMobile,
                    )
                }
                val overviewText = hero.overview?.takeIf { it.isNotBlank() }
                    ?: collectedMeta?.overview?.takeIf { it.isNotBlank() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (isCompactMobile) 1f else 0.46f)
                        .height(38.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    if (!overviewText.isNullOrBlank()) {
                        Text(
                            text = overviewText,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
                            color = ArkTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isCompactMobile) {
                    if (items.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.indices.forEach { idx ->
                                val active = idx == safeHeroIndex
                                val dotWidth by animateDpAsState(
                                    targetValue = if (active) 10.dp else 3.dp,
                                    animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                                    label = "heroDotWidth",
                                )
                                Box(
                                    modifier = Modifier
                                        .semantics {
                                            contentDescription = "推荐海报 ${idx + 1}/${items.size}"
                                            selected = active
                                        }
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { onHeroSelected(idx) }
                                        .padding(horizontal = 3.dp, vertical = 8.dp)
                                        .width(dotWidth)
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(if (active) CineArkPrimary else Color.White.copy(alpha = 0.36f)),
                                )
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                }
                }
            }
            // 精选缩略图横条：TV 与宽屏展示 16:9 缩略图横条；紧凑手机竖屏取消以释放全幅海报画幅。
            if (showHeroThumbStrip && items.isNotEmpty()) {
                var stripFocused by remember { mutableStateOf(false) }
                val heroStripPivotSpec = rememberArkPivotBringIntoViewSpec(
                    pivotOffsetDp = dimens.pageMarginHorizontal,
                    keepWithinBounds = unpinLeftFocus,
                    boundsPaddingDp = dimens.pageMarginHorizontal,
                )
                val heroStripRow: @Composable () -> Unit = {
                    LazyRow(
                        state = stripListState,
                        horizontalArrangement = Arrangement.spacedBy(dimens.heroThumbSpacing),
                        contentPadding = PaddingValues(
                            start = dimens.pageMarginHorizontal,
                            end = dimens.pageMarginHorizontal,
                            top = if (isCompactMobile) 8.dp else 16.dp,
                            bottom = if (isCompactMobile) 6.dp else 14.dp,
                        ),
                        modifier = Modifier
                            .arkHorizontalKeyThrottle()
                            .onFocusChanged { stripFocused = it.hasFocus }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown) {
                                    when (ev.key) {
                                        Key.DirectionUp -> {
                                            onNavigateUpToTopBar()
                                            true
                                        }
                                        Key.DirectionDown -> if (hasBodyRows) {
                                            onNavigateDownFromHero()
                                            true
                                        } else false
                                        else -> false
                                    }
                                } else false
                            },
                    ) {
                        val activeRequesterIdx = heroIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                        items(items.size) { idx ->
                            val it2 = items[idx]
                            val thumbInteraction = remember { MutableInteractionSource() }
                            val thumbHovered by thumbInteraction.collectIsHoveredAsState()
                            val thumbPressed by thumbInteraction.collectIsPressedAsState()
                            var focused by remember { mutableStateOf(false) }
                            val thumbUrl = remember(it2.backdropUrl, it2.imageTag) {
                                optimizeCardImageUrl(it2.backdropUrl ?: it2.imageTag, 640)
                            }
                            val isSelected = !focused && idx == heroIndex
                            Box(
                                Modifier
                                    .width(dimens.heroThumbWidth)
                                    .aspectRatio(16f / 9f)
                                    .zIndex(if (focused || thumbHovered) 1f else 0f)
                                    .arkHorizontalRowBoundaryTrap(isFirst = idx == 0, isLast = idx == items.lastIndex)
                                    .optionalFocusRequesters(
                                        if (idx == activeRequesterIdx) firstCardFocusRequester else null,
                                        if (idx == returnFocusTargetIndex) returnCardFocusRequester else null,
                                    )
                                    .onFocusChanged {
                                        focused = it.isFocused || it.hasFocus
                                        if (it.isFocused && (profile.isTv || profile.inputMode == ArkInputMode.DPAD)) {
                                            onHeroSelected(idx)
                                        }
                                    }
                                    .arkInteractive(
                                        onClick = {
                                            when (resolveHeroThumbClickAction(profile, tappedIndex = idx, activeIndex = heroIndex)) {
                                                HeroThumbClickAction.SELECT_HERO -> onHeroSelected(idx)
                                                HeroThumbClickAction.OPEN_DETAILS -> onHeroItemClick(idx, it2)
                                            }
                                        },
                                        interactionSource = thumbInteraction,
                                    )
                                    .arkCardHighlight(
                                        focused = focused,
                                        hovered = thumbHovered,
                                        pressed = thumbPressed,
                                        scale = dimens.defaultCardScale,
                                        shape = HeroThumbShape,
                                        imageUrl = thumbUrl,
                                        enableGlow = cardGlowEnabled,
                                        enableBreathing = cardBorderBreathingEnabled,
                                        dimmed = stripFocused && !focused,
                                    )
                                    .drawWithContent {
                                        drawContent()
                                        if (isSelected) {
                                            val r = ArkCardMetrics.CompactCornerRadius.toPx()
                                            drawRoundRect(
                                                color = CineArkPrimary.copy(alpha = 0.85f),
                                                cornerRadius = CornerRadius(r, r),
                                                style = Stroke(width = 1.8.dp.toPx()),
                                            )
                                        }
                                    }
                                    .clip(HeroThumbShape)
                                    .background(DashboardCardBg, HeroThumbShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                var thumbLoaded by remember(thumbUrl) { mutableStateOf(false) }
                                if (!thumbLoaded) {
                                    Text(
                                        text = it2.name.take(1),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (focused) CineArkGoldLight else CineArkTextDim,
                                    )
                                }
                                if (thumbUrl != null) {
                                    AsyncImage(
                                        model = thumbUrl,
                                        contentDescription = it2.name,
                                        contentScale = ContentScale.Crop,
                                        onSuccess = { success ->
                                            thumbLoaded = true
                                            ImagePaletteExtractor.cacheFromCoilImageAsync(thumbUrl, success.result.image)
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 5.dp)
                                            .width(20.dp)
                                            .height(2.5.dp)
                                            .clip(ResumePillShape)
                                            .background(CineArkGoldBrush),
                                    )
                                }
                                if (showCardRatings) {
                                    ArkCardRatingText(
                                        rating = it2.communityRating,
                                        modifier = Modifier.align(Alignment.BottomEnd),
                                    )
                                }
                            }
                        }
                    }
                }
                if (profile.usePivotScroll) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides heroStripPivotSpec) {
                        heroStripRow()
                    }
                } else {
                    heroStripRow()
                }
            }
        }
        // 第一屏底部居中向下引导提示动画（离开第一屏自动停播，零 GPU 开销；紧凑竖屏手机隐藏）。
        HeroScrollDownCue(
            visible = !isCompactMobile && hasBodyRows && heroVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        )
    }
}

