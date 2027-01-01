package app.cineark.tv.feature.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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
import androidx.media3.exoplayer.ExoPlayer
import app.cineark.tv.core.media.ClearLogoTone
import app.cineark.tv.core.settings.AppSettingsStore
import app.cineark.tv.core.ui.adaptive.ArkInputMode
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.HeroThumbClickAction
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.resolveHeroThumbClickAction
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardRatingText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldBrush
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.ResumePillShape
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.optionalFocusRequesters
import app.cineark.tv.core.ui.theme.arkHorizontalRowEntryContainer
import app.cineark.tv.core.ui.theme.arkHorizontalRowEntryItem
import app.cineark.tv.core.ui.theme.rememberArkHorizontalRowEntryFocus
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.details.ClearLogoToneCache
import app.cineark.tv.feature.details.buildRatingBadges
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.state.typeGroupLabel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.launch

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun DashboardHeroBackdropLayer(
    profile: ArkUiProfile,
    isCompactMobile: Boolean,
    items: List<LibraryItem>,
    pagerState: PagerState?,
    safeHeroIndex: Int,
    displayedBgUrl: String?,
    backdropAlpha: Float,
    scrimAlpha: Float = 1f,
    activeTrailerPlayer: ExoPlayer?,
    onHeroItemClick: (Int, LibraryItem) -> Unit,
) {
    if (activeTrailerPlayer != null) {
        DashboardHeroTrailerView(player = activeTrailerPlayer, modifier = Modifier.fillMaxSize())
    }
    if (profile.isTv || pagerState == null || items.isEmpty()) {
        Crossfade(
            targetState = displayedBgUrl,
            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
            label = "hero_backdrop",
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = backdropAlpha },
        ) { bgUrl ->
            if (bgUrl != null) {
                AsyncImage(
                    model = bgUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(HeroFallbackBrush))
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
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = pageCoverAlpha },
                    )
                } else {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = pageCoverAlpha }.background(HeroFallbackBrush))
                }
            }
        }
    }
    if (!isCompactMobile) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = scrimAlpha }.background(HeroLeftScrimBrush))
    }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = scrimAlpha }.background(if (isCompactMobile) HeroMobileBottomScrimBrush else HeroBottomScrimBrush))
}

@Composable
internal fun DashboardHeroMetadataBlock(
    profile: ArkUiProfile,
    isCompactMobile: Boolean,
    hero: LibraryItem,
    itemCount: Int,
    safeHeroIndex: Int,
    collectedMeta: AggregatedMetadata?,
    ratingSources: String,
    onHeroSelected: (Int) -> Unit,
    onHeroItemClick: (Int, LibraryItem) -> Unit,
) {
    val dimens = LocalArkDimens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = dimens.pageMarginHorizontal),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val logoUrl = hero.logoUrl?.trim()?.takeIf { it.isNotEmpty() }
        var logoFailed by remember(hero.id, logoUrl) { mutableStateOf(false) }
        var logoLoaded by remember(hero.id, logoUrl) { mutableStateOf(false) }
        var logoTone by remember(hero.id, logoUrl) {
            mutableStateOf(ClearLogoToneCache.peek(logoUrl) ?: ClearLogoTone.NORMAL)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f).height(if (isCompactMobile) 48.dp else 64.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                val showLogo = logoUrl != null && !logoFailed && logoTone != ClearLogoTone.FALLBACK_TEXT
                if (!showLogo || !logoLoaded) {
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
                if (showLogo) {
                    val logoRequest = remember(context, logoUrl) {
                        ImageRequest.Builder(context)
                            .data(logoUrl)
                            .allowHardware(false)
                            .build()
                    }
                    AsyncImage(
                        model = logoRequest,
                        contentDescription = hero.name,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        colorFilter = if (logoTone == ClearLogoTone.TINT_WHITE) {
                            ColorFilter.tint(Color.White, BlendMode.SrcIn)
                        } else {
                            null
                        },
                        onSuccess = { success ->
                            logoLoaded = true
                            if (ClearLogoToneCache.peek(logoUrl) == null) {
                                scope.launch {
                                    logoTone = ClearLogoToneCache.analyzeFromCoilImage(logoUrl, success.result.image)
                                }
                            }
                        },
                        onError = { logoFailed = true },
                        modifier = Modifier
                            .width(if (isCompactMobile) 180.dp else 220.dp)
                            .height(if (isCompactMobile) 48.dp else 64.dp),
                    )
                }
            }
            if (!profile.isTv && !isCompactMobile) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (itemCount > 1) {
                        Text(
                            text = "${safeHeroIndex + 1}/$itemCount",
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
        val enabledSources = remember(ratingSources) { AppSettingsStore.parseRatingSources(ratingSources) }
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
            modifier = Modifier.fillMaxWidth(if (isCompactMobile) 1f else 0.46f).height(38.dp),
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
            if (itemCount > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(itemCount) { idx ->
                        val active = idx == safeHeroIndex
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 10.dp else 3.dp,
                            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                            label = "heroDotWidth",
                        )
                        Box(
                            modifier = Modifier
                                .semantics {
                                    contentDescription = "推荐海报 ${idx + 1}/$itemCount"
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardHeroThumbStrip(
    profile: ArkUiProfile,
    isCompactMobile: Boolean,
    items: List<LibraryItem>,
    heroIndex: Int,
    stripListState: LazyListState,
    firstCardFocusRequester: FocusRequester?,
    returnFocusTargetIndex: Int?,
    returnCardFocusRequester: FocusRequester?,
    onHeroCardFocusChanged: ((String, Boolean) -> Unit)? = null,
    hasBodyRows: Boolean,
    showCardRatings: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    unpinLeftFocus: Boolean,
    onHeroSelected: (Int) -> Unit,
    onHeroItemClick: (Int, LibraryItem) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    onNavigateDownFromHero: () -> Unit,
) {
    val dimens = LocalArkDimens.current
    var stripFocused by remember { mutableStateOf(false) }
    val activeRequesterIdx = heroIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val stripEntryFocus = rememberArkHorizontalRowEntryFocus(
        listState = stripListState,
        itemCount = items.size,
        customEntryIndex = { activeRequesterIdx },
    )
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
                .arkHorizontalRowEntryContainer(
                    entryFocus = stripEntryFocus,
                    enabled = profile.isTv,
                    onRowFocusChanged = { stripFocused = it },
                )
                .arkHorizontalKeyThrottle()
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown) {
                        when (ev.key) {
                            Key.DirectionUp -> { onNavigateUpToTopBar(); true }
                            Key.DirectionDown -> if (hasBodyRows) { onNavigateDownFromHero(); true } else false
                            else -> false
                        }
                    } else false
                },
        ) {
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
                        .arkHorizontalRowEntryItem(stripEntryFocus, idx, attachRequester = true)
                        .arkHorizontalRowBoundaryTrap(isFirst = idx == 0, isLast = idx == items.lastIndex)
                        .optionalFocusRequesters(
                            if (idx == activeRequesterIdx) firstCardFocusRequester else null,
                            if (idx == returnFocusTargetIndex) returnCardFocusRequester else null,
                        )
                        .onFocusChanged {
                            val nowFocused = it.isFocused || it.hasFocus
                            focused = nowFocused
                            onHeroCardFocusChanged?.invoke(it2.id, nowFocused)
                            if (it.isFocused && (profile.isTv || profile.inputMode == ArkInputMode.DPAD)) {
                                onHeroSelected(idx)
                            }
                        }
                        .arkInteractive(
                            onClick = {
                                when (resolveHeroThumbClickAction(profile, tappedIndex = idx, activeIndex = heroIndex)) {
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
                                    color = if (profile.isTv) CineArkPrimary.copy(alpha = 0.25f) else CineArkPrimary.copy(alpha = 0.85f),
                                    cornerRadius = CornerRadius(r, r),
                                    style = Stroke(width = if (profile.isTv) 1.dp.toPx() else 1.8.dp.toPx()),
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
                    if (isSelected && thumbLoaded) {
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
                        ArkCardRatingText(rating = it2.communityRating, modifier = Modifier.align(Alignment.BottomEnd))
                    }
                }
            }
        }
    }
    if (profile.usePivotScroll) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides heroStripPivotSpec) { heroStripRow() }
    } else {
        heroStripRow()
    }
}
