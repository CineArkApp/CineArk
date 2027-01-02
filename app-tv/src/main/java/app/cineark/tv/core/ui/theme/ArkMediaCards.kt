package app.cineark.tv.core.ui.theme

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.data.cache.MediaImageCacheKey
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

val ArkCardShape = RoundedCornerShape(ArkCardMetrics.CardCornerRadius)
private val ArkInnerPosterShape = RoundedCornerShape(6.dp)
private val ArkInnerPosterBorderColor = Color.White.copy(alpha = 0.16f)
private val ArkPortraitBackdropScrim = Color(0xFF0A0D16).copy(alpha = 0.68f)

val CineArkCardBackdropBrush: Brush = Brush.verticalGradient(
    listOf(CineArkSurfaceElevated, CineArkSurface),
)

private val ArkVignetteBrush: Brush = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkBg.copy(alpha = 0.50f)),
)

private val ArkStrongVignetteBrush: Brush = Brush.verticalGradient(
    listOf(Color.Transparent, CineArkBg.copy(alpha = 0.84f)),
)

private val CARD_MAX_WIDTH_REGEX = Regex("""([?&]maxWidth=)(\d+)""", RegexOption.IGNORE_CASE)
private val CARD_QUALITY_REGEX = Regex("""[?&]quality=""", RegexOption.IGNORE_CASE)

/**
 * 缩略图 / 卡片封面 URL 降采样与宽度分桶归一：
 * - 已含 `maxWidth=` 且超出目标宽度的 URL 降采样至 [maxWidth]；
 * - 未含 `maxWidth=` 的 Emby / Jellyfin `/Images/` URL 自动补齐 `maxWidth` 与 `quality=80`，
 *   避免小卡直接下载原图并确保与列表页共享 Coil 磁盘缓存；
 * - 非 MediaBrowser URL（TMDB / 豆瓣 / Emoji）原样返回；全屏 Hero Backdrop 不经此函数保持原图。
 */
fun optimizeCardImageUrl(
    url: String?,
    maxWidth: Int = ArkCardMetrics.LandscapeImageMaxWidth,
): String? {
    if (url.isNullOrBlank() || maxWidth <= 0) return url
    val match = CARD_MAX_WIDTH_REGEX.find(url)
    if (match != null) {
        val current = match.groupValues[2].toIntOrNull() ?: return url
        if (current <= maxWidth) return url
        return url.replaceRange(match.range, "${match.groupValues[1]}$maxWidth")
    }
    if (!MediaImageCacheKey.isMediaBrowserImageUrl(url)) return url
    val trimmed = url.trim()
    val hashIdx = trimmed.indexOf('#')
    val base = if (hashIdx >= 0) trimmed.substring(0, hashIdx) else trimmed
    val fragment = if (hashIdx >= 0) trimmed.substring(hashIdx) else ""
    val sep = when {
        '?' !in base -> "?"
        base.endsWith('?') || base.endsWith('&') -> ""
        else -> "&"
    }
    val qualitySuffix = if (CARD_QUALITY_REGEX.containsMatchIn(base)) "" else "&quality=80"
    return "$base${sep}maxWidth=$maxWidth$qualitySuffix$fragment"
}

/** 安全附加最多两个互不重复的 [FocusRequester]，避免空判断样板重复。 */
fun Modifier.optionalFocusRequesters(
    first: FocusRequester?,
    second: FocusRequester?,
): Modifier = this
    .then(if (first != null) Modifier.focusRequester(first) else Modifier)
    .then(if (second != null && second !== first) Modifier.focusRequester(second) else Modifier)

/**
 * 水平行边界按键拦截判断：首项拦截向左、末项拦截向右，防止 Compose 2D 焦点搜索
 * 从短行（如仅 1~3 张卡的「继续观看」）末尾越界跳到悬浮顶栏的搜索/设置或账号按钮。
 */
internal fun shouldConsumeHorizontalRowBoundaryKey(
    isKeyDown: Boolean,
    isDirectionLeft: Boolean,
    isDirectionRight: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
): Boolean {
    if (!isKeyDown) return false
    return (isDirectionLeft && isFirst) || (isDirectionRight && isLast)
}

/** 拦截水平行首尾越界左右方向键，避免短行焦点逸出到顶栏或跨区按钮。 */
fun Modifier.arkHorizontalRowBoundaryTrap(
    isFirst: Boolean,
    isLast: Boolean,
): Modifier {
    if (!isFirst && !isLast) return this
    return this.onPreviewKeyEvent { ev ->
        shouldConsumeHorizontalRowBoundaryKey(
            isKeyDown = ev.type == KeyEventType.KeyDown,
            isDirectionLeft = ev.key == Key.DirectionLeft,
            isDirectionRight = ev.key == Key.DirectionRight,
            isFirst = isFirst,
            isLast = isLast,
        )
    }
}

/** 卡片底部暗渐层压暗：复用提升后的常量画刷，保障角标、评分与进度条清晰锐利。 */
@Composable
fun CineArkCardBottomVignette(
    modifier: Modifier = Modifier,
    strong: Boolean = false,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(if (strong) 0.46f else 0.36f)
            .background(if (strong) ArkStrongVignetteBrush else ArkVignetteBrush),
    )
}

/**
 * 统一高性能 TV 媒体海报/剧照卡片：
 * - 支持 16:9 横版与 2:3 竖版，可选降采样 [optimizeMaxWidth]；
 * - 复用提升后的圆角形状与渐变画刷，零冗余每帧对象分配；
 * - 支持竖图填横卡自动 64×96 小图氛围铺底（无 GPU blur）；
 * - 支持长按菜单、双 FocusRequester、自定义覆盖层（如继续观看进度条）与主色光晕。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArkMediaCard(
    title: String,
    subtitle: String? = null,
    subtitleParts: ArkCardSubtitleParts? = null,
    imageUrl: String?,
    aspectRatio: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = null,
    placeholderText: String = title.trim().take(1),
    placeholderBrush: Brush = CineArkCardBackdropBrush,
    placeholderColor: Color? = null,
    optimizeMaxWidth: Int? = if (aspectRatio < 1f) {
        ArkCardMetrics.PortraitImageMaxWidth
    } else {
        ArkCardMetrics.LandscapeImageMaxWidth
    },
    enablePortraitInLandscapeFallback: Boolean = false,
    initialPortraitInLandscape: Boolean = false,
    played: Boolean = false,
    unplayedCount: Int? = null,
    rating: Double? = null,
    showWatchIndicators: Boolean = true,
    showRatings: Boolean = true,
    showBottomVignette: Boolean = showWatchIndicators || showRatings,
    strongVignette: Boolean = false,
    ratingBottomPadding: Dp = 0.dp,
    rowFocused: Boolean = false,
    alwaysShowCaption: Boolean = true,
    twoLineCaption: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    focusScale: Float? = null,
    keepHighlighted: Boolean = false,
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onFocused: ((String?) -> Unit)? = null,
    onImageCoordinates: ((LayoutCoordinates) -> Unit)? = null,
    overlayContent: (@Composable BoxScope.(focused: Boolean) -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val visuallyFocused = focused || keepHighlighted
    val resolvedUrl = remember(imageUrl, optimizeMaxWidth) {
        if (optimizeMaxWidth != null) optimizeCardImageUrl(imageUrl, optimizeMaxWidth) else imageUrl
    }
    var portraitInLandscape by remember(resolvedUrl, enablePortraitInLandscapeFallback, initialPortraitInLandscape) {
        mutableStateOf(enablePortraitInLandscapeFallback && initialPortraitInLandscape)
    }
    val clickModifier = Modifier.arkInteractive(
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        interactionSource = interactionSource,
    )
    val bgModifier = if (placeholderColor != null) {
        Modifier.background(placeholderColor, ArkCardShape)
    } else {
        Modifier.background(placeholderBrush, ArkCardShape)
    }

    Column(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
            .zIndex(if (visuallyFocused) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .then(if (onImageCoordinates != null) Modifier.onGloballyPositioned(onImageCoordinates) else Modifier)
                .optionalFocusRequesters(cardFocusRequester, secondaryFocusRequester)
                .then(focusModifier)
                .onFocusChanged {
                    focused = it.isFocused || it.hasFocus
                    if (it.isFocused) onFocused?.invoke(resolvedUrl)
                }
                .then(clickModifier)
                .arkCardHighlight(
                    focused = visuallyFocused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = focusScale,
                    shape = ArkCardShape,
                    imageUrl = resolvedUrl,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled && !keepHighlighted,
                    dimmed = rowFocused && !visuallyFocused,
                )
                .then(bgModifier)
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            var imgLoaded by remember(resolvedUrl) { mutableStateOf(false) }
            if (!imgLoaded && placeholderText.isNotEmpty()) {
                Text(
                    text = placeholderText,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = if (visuallyFocused) CineArkGoldLight else CineArkTextDim,
                    textAlign = TextAlign.Center,
                )
            }
            if (!resolvedUrl.isNullOrBlank()) {
                if (enablePortraitInLandscapeFallback && portraitInLandscape) {
                    val ctx = LocalContext.current
                    val softBgModel = remember(resolvedUrl) {
                        ImageRequest.Builder(ctx)
                            .data(resolvedUrl)
                            .size(64, 96)
                            .build()
                    }
                    AsyncImage(
                        model = softBgModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = 1.18f
                                scaleY = 1.18f
                            },
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(ArkPortraitBackdropScrim),
                    )
                    AsyncImage(
                        model = resolvedUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        onSuccess = { success ->
                            imgLoaded = true
                            ImagePaletteExtractor.cacheFromCoilImageAsync(resolvedUrl, success.result.image)
                        },
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(vertical = 6.dp)
                            .aspectRatio(2f / 3f)
                            .clip(ArkInnerPosterShape)
                            .border(0.75.dp, ArkInnerPosterBorderColor, ArkInnerPosterShape),
                    )
                } else {
                    AsyncImage(
                        model = resolvedUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        onSuccess = { success ->
                            imgLoaded = true
                            if (enablePortraitInLandscapeFallback &&
                                success.result.image.width > 0 &&
                                success.result.image.height > success.result.image.width
                            ) {
                                portraitInLandscape = true
                            }
                            ImagePaletteExtractor.cacheFromCoilImageAsync(resolvedUrl, success.result.image)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (showBottomVignette) {
                CineArkCardBottomVignette(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    strong = strongVignette,
                )
            }
            if (showWatchIndicators) {
                ArkCardWatchBadge(
                    played = played,
                    unplayedCount = unplayedCount,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
            if (showRatings) {
                ArkCardRatingText(
                    rating = rating,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .then(if (ratingBottomPadding > 0.dp) Modifier.padding(bottom = ratingBottomPadding) else Modifier),
                )
            }
            overlayContent?.invoke(this, visuallyFocused)
        }
        ArkCardCaption(
            title = title,
            subtitle = subtitle,
            subtitleParts = subtitleParts,
            rowFocused = if (profile.useFocusZoom) (rowFocused || keepHighlighted) else true,
            cardFocused = if (profile.useFocusZoom) visuallyFocused else hovered,
            twoLines = twoLineCaption,
            alwaysShow = alwaysShowCaption || !profile.useFocusZoom,
        )
    }
}

/**
 * 统一高性能 TV 横向书架行：
 * - 将 `firstVisibleItemIndex` 的 `derivedStateOf` 读取下沉至 `itemsIndexed` 作用域，
 *   横向滚动时不再触发整行 `Column` / `ArkSectionTitle` / `LazyRow` 重组。
 * - 内置 `arkHorizontalKeyThrottle`、可选 `BringIntoViewSpec` 与尾部「查看全部」插槽。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> ArkMediaBookshelfRow(
    title: String,
    items: List<T>,
    itemKey: (T) -> Any,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
    spacing: Dp = LocalArkDimens.current.landscapeSpacing,
    horizontalPadding: Dp = LocalArkDimens.current.pageMarginHorizontal,
    topPadding: Dp = 6.dp,
    rowTopPadding: Dp = LocalArkDimens.current.rowTopPadding,
    rowBottomPadding: Dp = LocalArkDimens.current.rowBottomPadding,
    listState: LazyListState = rememberLazyListState(),
    pivotSpec: BringIntoViewSpec? = null,
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    highlightedItemKey: Any? = null,
    trailingItemKey: Any? = null,
    trailingItem: (@Composable (rowFocused: Boolean, returnRequester: FocusRequester?) -> Unit)? = null,
    itemContent: @Composable (
        idx: Int,
        item: T,
        rowFocused: Boolean,
        entryRequester: FocusRequester?,
        returnRequester: FocusRequester?,
    ) -> Unit,
) {
    val profile = LocalArkUiProfile.current
    var rowFocused by remember { mutableStateOf(false) }
    val rowEntryFocus = rememberArkHorizontalRowEntryFocus(
        listState = listState,
        itemCount = items.size,
    )
    val entryFocusIdxState = remember(listState, items.size) {
        derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)) }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (topPadding > 0.dp) Modifier.padding(top = topPadding) else Modifier),
    ) {
        ArkSectionTitle(
            title = title,
            rowFocused = if (profile.useFocusZoom) rowFocused else true,
            modifier = Modifier.padding(horizontal = horizontalPadding),
            sourceLabel = sourceLabel,
        )
        val rowContent: @Composable () -> Unit = {
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(spacing),
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = rowTopPadding,
                    bottom = rowBottomPadding,
                ),
                modifier = Modifier
                    .arkHorizontalRowEntryContainer(
                        entryFocus = rowEntryFocus,
                        enabled = profile.isTv,
                        onRowFocusChanged = { rowFocused = it },
                    )
                    .arkHorizontalKeyThrottle(),
            ) {
                itemsIndexed(items, key = { _, it -> itemKey(it) }) { idx, item ->
                    val entryRequester = if (firstCardFocusRequester != null && idx == entryFocusIdxState.value) {
                        firstCardFocusRequester
                    } else null
                    val returnRequester = if (returnCardFocusRequester != null && idx == returnFocusTargetIndex) {
                        returnCardFocusRequester
                    } else null
                    val isFirst = idx == 0
                    val isLast = trailingItem == null && idx == items.lastIndex
                    val isHighlighted = highlightedItemKey != null && itemKey(item) == highlightedItemKey
                    var itemFocused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .zIndex(if (itemFocused || isHighlighted) 1f else 0f)
                            .arkHorizontalRowEntryItem(rowEntryFocus, idx, attachRequester = true)
                            .onFocusChanged { itemFocused = it.hasFocus }
                            .arkHorizontalRowBoundaryTrap(isFirst = isFirst, isLast = isLast),
                    ) {
                        itemContent(idx, item, rowFocused, entryRequester, returnRequester)
                    }
                }
                if (trailingItem != null) {
                    item(key = trailingItemKey ?: "trailing_$title") {
                        val returnRequester = if (returnCardFocusRequester != null && returnFocusTargetIndex == items.size) {
                            returnCardFocusRequester
                        } else null
                        var itemFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .zIndex(if (itemFocused) 1f else 0f)
                                .onFocusChanged { itemFocused = it.hasFocus }
                                .arkHorizontalRowBoundaryTrap(isFirst = items.isEmpty(), isLast = true),
                        ) {
                            trailingItem(rowFocused, returnRequester)
                        }
                    }
                }
            }
        }
        if (pivotSpec != null && profile.usePivotScroll) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                rowContent()
            }
        } else {
            rowContent()
        }
    }
}
