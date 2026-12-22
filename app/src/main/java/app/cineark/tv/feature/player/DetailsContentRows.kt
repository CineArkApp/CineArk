package app.cineark.tv.feature.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.theme.ArkCardCaption
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkCardFocus
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.Trailer
import app.cineark.tv.feature.server.LibraryItem
import coil3.compose.AsyncImage

private val DetailsCaptionShiftSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 440f)

/** 演职员行（统一 56dp 左对齐轴线）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailsCastRow(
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
internal fun DetailsTrailerRow(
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
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = captionShiftPxState.value }
                .padding(top = 10.dp),
        )
    }
}

/** 更多类似的 16:9 剧照横栏（统一 56dp 左对齐轴线）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailsSimilarRow(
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
