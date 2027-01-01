package app.cineark.tv.feature.details

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkCardCaption
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkCardFocus
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.arkHorizontalRowEntryContainer
import app.cineark.tv.core.ui.theme.arkHorizontalRowEntryItem
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.rememberArkHorizontalRowEntryFocus
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.Trailer
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.LibraryItem
import coil3.compose.AsyncImage
import java.util.Locale

private val DetailsCaptionShiftSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 440f)
private val DetailsTrailerBadgeShape = RoundedCornerShape(6.dp)
private val DEF_PREFIX_REGEX = Regex("^def_", RegexOption.IGNORE_CASE)

/** 详情页「预告片与花絮」统一条目模型：合并可内置直播的外部视频（IMDb / 豆瓣）与 TMDB 预告片。 */
internal sealed interface DetailsTrailerItem {
    val key: String
    val title: String
    val thumbnailUrl: String?
    val badgeText: String?

    data class External(
        val video: ExternalVideoProvider.ExternalVideo,
        override val title: String,
        override val thumbnailUrl: String?,
        override val badgeText: String?,
    ) : DetailsTrailerItem {
        override val key: String = "ext:${video.url}"
    }

    data class Metadata(
        val trailer: Trailer,
        override val title: String,
        override val thumbnailUrl: String?,
        override val badgeText: String?,
    ) : DetailsTrailerItem {
        override val key: String = "md:${trailer.site}:${trailer.key}"
    }
}

/** 清洗外部视频原始画质枚举（如 `DEF_720p` -> `720p`，隐藏无意义的 `DEF_AUTO` / `MP4`）。 */
internal fun formatExternalVideoQuality(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val stripped = trimmed.replace(DEF_PREFIX_REGEX, "").trim()
    val lower = stripped.lowercase(Locale.ROOT)
    return when {
        stripped.isEmpty() || lower in setOf("auto", "mp4", "m3u8", "hls") -> null
        lower == "sd" -> "SD"
        lower == "hd" -> "HD"
        lower in setOf("4k", "uhd", "2160p") -> "4K"
        lower.endsWith("p") && lower.length > 1 && lower.dropLast(1).all { it.isDigit() } -> lower
        else -> stripped
    }
}

/** 构造预告片卡片角标文案（例如 `IMDb · 720p`、`豆瓣`、`IMDb`）。 */
internal fun formatExternalVideoBadge(source: String, quality: String?): String? {
    val srcLabel = when (source.trim().lowercase(Locale.ROOT)) {
        "imdb" -> "IMDb"
        "douban" -> "豆瓣"
        "" -> null
        else -> source.trim()
    }
    val qualityLabel = formatExternalVideoQuality(quality)
    return listOfNotNull(srcLabel, qualityLabel)
        .joinToString(" · ")
        .takeIf { it.isNotBlank() }
}

/** 合并可直播外部预告片与元数据预告片，直播源排在前面并自动回退封面图。 */
internal fun buildDetailsTrailerItems(
    externalVideos: List<ExternalVideoProvider.ExternalVideo>,
    trailers: List<Trailer>,
    fallbackBackdropUrl: String? = null,
): List<DetailsTrailerItem> {
    val fallbackThumb = fallbackBackdropUrl?.trim()?.takeIf { it.isNotEmpty() }
    val out = ArrayList<DetailsTrailerItem>(externalVideos.size + trailers.size)
    val seenUrls = HashSet<String>()

    for (v in externalVideos) {
        val url = v.url.trim()
        if (url.isEmpty() || !seenUrls.add(url)) continue
        out += DetailsTrailerItem.External(
            video = v,
            title = v.title.trim().ifBlank { "预告片" },
            thumbnailUrl = v.thumbnailUrl?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackThumb,
            badgeText = formatExternalVideoBadge(v.source, v.quality),
        )
    }

    val seenMetadata = HashSet<String>()
    for (t in trailers) {
        val dedupeKey = "${t.site.trim().lowercase(Locale.ROOT)}:${t.key.trim()}"
        if (t.key.isBlank() || !seenMetadata.add(dedupeKey)) continue
        val isDirectUrl = t.key.startsWith("http://", ignoreCase = true) ||
            t.key.startsWith("https://", ignoreCase = true)
        val thumb = if (!isDirectUrl && (t.site.equals("YouTube", ignoreCase = true) || t.site.isBlank())) {
            "https://i.ytimg.com/vi/${t.key}/mqdefault.jpg"
        } else {
            fallbackThumb
        }
        out += DetailsTrailerItem.Metadata(
            trailer = t,
            title = t.name.trim().ifBlank { "预告片" },
            thumbnailUrl = thumb,
            badgeText = t.site.trim().takeIf { it.isNotEmpty() },
        )
    }
    return out
}

/** 演职员行（统一 56dp 左对齐轴线）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailsCastRow(
    cast: List<CastMember>,
    onPersonClick: (Int, CastMember) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    returnFocusTargetIndex: Int? = null,
    returnFocusRequester: FocusRequester? = null,
    onCardFocused: ((String) -> Unit)? = null,
    onCardFocusChanged: ((String, Boolean) -> Unit)? = null,
    sideMargin: Dp = DetailsSideMargin,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onMoveUp: (() -> Boolean)? = null,
    modifier: Modifier = Modifier,
) {
    var rowFocused by remember { mutableStateOf(false) }
    val castEntryFocus = rememberArkHorizontalRowEntryFocus(
        listState = listState,
        itemCount = cast.size,
    )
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
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(
                    start = sideMargin,
                    end = sideMargin,
                    top = 16.dp,
                    bottom = 8.dp,
                ),
                modifier = Modifier
                    .arkHorizontalRowEntryContainer(
                        entryFocus = castEntryFocus,
                        enabled = LocalArkUiProfile.current.isTv,
                        onRowFocusChanged = { rowFocused = it },
                    )
                    .then(
                        if (onMoveUp != null) {
                            Modifier.onPreviewKeyEvent { ev ->
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && onMoveUp()
                            }
                        } else Modifier,
                    )
                    .arkHorizontalKeyThrottle(),
            ) {
                items(cast.size) { idx ->
                    val member = cast[idx]
                    val memberKey = castMemberReturnKey(member)
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        Modifier
                            .width(156.dp)
                            .zIndex(if (focused) 1f else 0f)
                            .arkHorizontalRowEntryItem(castEntryFocus, idx, attachRequester = true)
                            .then(
                                if (returnFocusRequester != null && idx == returnFocusTargetIndex) {
                                    Modifier.focusRequester(returnFocusRequester)
                                } else Modifier,
                            )
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                focused = nowFocused
                                if (nowFocused) onCardFocused?.invoke(memberKey)
                                onCardFocusChanged?.invoke(memberKey, nowFocused)
                            }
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
                                onClick = { onPersonClick(idx, member) },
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

/** 预告片与花絮行（统一 56dp 左对齐轴线，合并 IMDb/豆瓣直播预告与 TMDB 预告片）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailsTrailerRow(
    items: List<DetailsTrailerItem>,
    onTrailerClick: (Int, DetailsTrailerItem.Metadata) -> Unit = { _, _ -> },
    onPlayExternal: (Int, DetailsTrailerItem.External) -> Unit = { _, _ -> },
    listState: LazyListState = rememberLazyListState(),
    returnFocusTargetIndex: Int? = null,
    returnFocusRequester: FocusRequester? = null,
    onCardFocused: ((String) -> Unit)? = null,
    onCardFocusChanged: ((String, Boolean) -> Unit)? = null,
    sideMargin: Dp = DetailsSideMargin,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onMoveUp: (() -> Boolean)? = null,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val cardWidth = if (profile.isTv) 262.dp else dimens.landscapeCardWidth
    var rowFocused by remember { mutableStateOf(false) }
    val trailerEntryFocus = rememberArkHorizontalRowEntryFocus(
        listState = listState,
        itemCount = items.size,
    )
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
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(dimens.episodeSpacing),
                contentPadding = PaddingValues(
                    start = sideMargin,
                    end = sideMargin,
                    top = 16.dp,
                    bottom = 12.dp,
                ),
                modifier = Modifier
                    .arkHorizontalRowEntryContainer(
                        entryFocus = trailerEntryFocus,
                        enabled = profile.isTv,
                        onRowFocusChanged = { rowFocused = it },
                    )
                    .then(
                        if (onMoveUp != null) {
                            Modifier.onPreviewKeyEvent { ev ->
                                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && onMoveUp()
                            }
                        } else Modifier,
                    )
                    .arkHorizontalKeyThrottle(),
            ) {
                itemsIndexed(items, key = { _, item -> item.key }) { idx, item ->
                    TrailerCard(
                        item = item,
                        cardWidth = cardWidth,
                        cardScale = dimens.wideCardScale,
                        useFocusZoom = profile.useFocusZoom,
                        onClick = {
                            when (item) {
                                is DetailsTrailerItem.External -> onPlayExternal(idx, item)
                                is DetailsTrailerItem.Metadata -> onTrailerClick(idx, item)
                            }
                        },
                        rowFocused = rowFocused,
                        cardGlowEnabled = cardGlowEnabled,
                        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                        modifier = Modifier
                            .arkHorizontalRowEntryItem(trailerEntryFocus, idx, attachRequester = true)
                            .then(
                                if (returnFocusRequester != null && idx == returnFocusTargetIndex) {
                                    Modifier.focusRequester(returnFocusRequester)
                                } else Modifier,
                            )
                            .onFocusChanged {
                                val nowFocused = it.isFocused || it.hasFocus
                                if (nowFocused) onCardFocused?.invoke(item.key)
                                onCardFocusChanged?.invoke(item.key, nowFocused)
                            }
                            .arkHorizontalRowBoundaryTrap(
                                isFirst = idx == 0,
                                isLast = idx == items.lastIndex,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrailerCard(
    item: DetailsTrailerItem,
    cardWidth: Dp,
    cardScale: Float,
    useFocusZoom: Boolean,
    onClick: () -> Unit = {},
    rowFocused: Boolean = false,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val captionShiftPxState = animateFloatAsState(
        targetValue = if (focused && useFocusZoom) with(density) { 8.dp.toPx() } else 0f,
        animationSpec = DetailsCaptionShiftSpring,
        label = "trailerCaptionShift",
    )
    val thumbUrl = remember(item.thumbnailUrl) { optimizeCardImageUrl(item.thumbnailUrl, 640) }
    Column(
        modifier
            .width(cardWidth)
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
                    scale = cardScale,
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
            if (!thumbUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    onSuccess = { success ->
                        ImagePaletteExtractor.cacheFromCoilImageAsync(thumbUrl, success.result.image)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(CineArkBg.copy(alpha = 0.62f))
                    .border(0.8.dp, CineArkGlassBorderStrong, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
            item.badgeText?.let { badge ->
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(DetailsTrailerBadgeShape)
                        .background(CineArkBg.copy(alpha = 0.76f))
                        .border(0.75.dp, CineArkGlassBorder, DetailsTrailerBadgeShape)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(
            text = item.title,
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
    onClick: (Int, LibraryItem) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    returnFocusTargetIndex: Int? = null,
    returnFocusRequester: FocusRequester? = null,
    onCardFocused: ((String) -> Unit)? = null,
    onCardFocusChanged: ((String, Boolean) -> Unit)? = null,
    sideMargin: Dp = DetailsSideMargin,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    onMoveUp: (() -> Boolean)? = null,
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
        modifier = modifier.then(
            if (onMoveUp != null) {
                Modifier.onPreviewKeyEvent { ev ->
                    ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && onMoveUp()
                }
            } else Modifier,
        ),
        spacing = LocalArkDimens.current.landscapeSpacing,
        horizontalPadding = sideMargin,
        topPadding = 0.dp,
        rowTopPadding = 16.dp,
        rowBottomPadding = 10.dp,
        listState = listState,
        pivotSpec = pivotSpec,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnFocusRequester,
    ) { idx, sim, rowFocused, entryReq, returnReq ->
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
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onClick = { onClick(idx, sim) },
            modifier = Modifier.onFocusChanged {
                val nowFocused = it.isFocused || it.hasFocus
                if (nowFocused) onCardFocused?.invoke(sim.id)
                onCardFocusChanged?.invoke(sim.id, nowFocused)
            },
        )
    }
}
