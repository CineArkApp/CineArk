package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.data.home.ChartWork
import app.cineark.tv.core.data.home.HomeChartRow
import app.cineark.tv.core.data.home.formatChartSourceLabel
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveLibraryDirectoryColumns
import app.cineark.tv.core.ui.theme.ArkCardCaption
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkCardBottomVignette
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.optionalFocusRequesters
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaLibraryView
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

@Composable
internal fun ResumeDeleteActionRow(
    autoFocus: Boolean,
    onRemove: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    if (autoFocus) {
        LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    }
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(ResumeActionShape)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (autoFocus) Modifier.focusRequester(firstFocus) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .arkInteractive(onClick = onRemove)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.DeleteOutline,
            contentDescription = "移出继续观看",
            tint = if (focused) ArkFocusText else CineArkError,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = "移出继续观看",
            style = MaterialTheme.typography.bodyLarge,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

/** 「继续观看」长按右侧 280dp 面板。 */
@Composable
internal fun ResumeActionSidePanel(
    item: LibraryItem,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(304.dp)
            .fillMaxHeight()
            .padding(24.dp)
            .clip(ResumePanelShape)
            .background(CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, ResumePanelShape)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = item.seriesName?.takeIf { it.isNotBlank() } ?: item.name,
            style = MaterialTheme.typography.titleLarge,
            color = ArkTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        ResumeDeleteActionRow(autoFocus = true, onRemove = onRemove)
    }
}

/**
 * 共用 2:1 媒体库目录卡片（复用在首页「媒体库」横栏与「媒体库」标签 4 列网格中，统一 640px 降采样与静态缓存绘制）。
 */
@Composable
private fun DashboardLibraryViewCard(
    view: MediaLibraryView,
    rowFocused: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onClick: () -> Unit,
    onCardFocused: (String?) -> Unit,
    modifier: Modifier = Modifier,
    focusScale: Float = ArkCardMetrics.DefaultCardScale,
    badgeLabel: String? = null,
    showFocusedBottomAccent: Boolean = false,
    captionTwoLines: Boolean = false,
    captionAlwaysShow: Boolean = false,
    entryFocusRequester: FocusRequester? = null,
    returnFocusRequester: FocusRequester? = null,
    onNavigateUpToTopBar: (() -> Unit)? = null,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val optimizedUrl = remember(view.imageUrl) {
        optimizeCardImageUrl(view.imageUrl, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    val clickableModifier = Modifier
        .optionalFocusRequesters(entryFocusRequester, returnFocusRequester)
        .onFocusChanged {
            focused = it.isFocused || it.hasFocus
            if (it.isFocused) onCardFocused(optimizedUrl)
        }
        .then(
            if (onNavigateUpToTopBar != null) {
                Modifier.onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                        onNavigateUpToTopBar()
                        true
                    } else false
                }
            } else Modifier,
        )
        .arkInteractive(
            onClick = onClick,
            interactionSource = interactionSource,
        )
    Column(
        modifier = modifier.zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 1f)
                .then(clickableModifier)
                .arkCardHighlight(
                    focused = focused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = focusScale,
                    shape = ArkCardShape,
                    imageUrl = optimizedUrl,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(DashboardLibraryTileBrush, ArkCardShape)
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            if (optimizedUrl.isNullOrBlank()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(22.dp)
                            .height(2.5.dp)
                            .clip(ResumePillShape)
                            .background(CineArkBeamBrush),
                    )
                    Text(
                        text = view.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                AsyncImage(
                    model = optimizedUrl,
                    contentDescription = view.name,
                    contentScale = ContentScale.Crop,
                    onSuccess = { success ->
                        ImagePaletteExtractor.cacheFromCoilImageAsync(optimizedUrl, success.result.image)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                CineArkCardBottomVignette(modifier = Modifier.align(Alignment.BottomCenter))
                if (showFocusedBottomAccent && focused) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(CineArkPrimary.copy(alpha = 0.75f)),
                    )
                }
            }
            if (!badgeLabel.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(LibraryBadgeShape)
                        .background(CineArkBg.copy(alpha = 0.78f))
                        .border(0.8.dp, CineArkPrimary.copy(alpha = 0.45f), LibraryBadgeShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = CineArkGoldLight,
                        maxLines = 1,
                    )
                }
            }
        }
        val keepCaption = captionAlwaysShow || !profile.useFocusZoom
        ArkCardCaption(
            title = view.name,
            subtitle = badgeLabel,
            rowFocused = if (keepCaption) true else rowFocused,
            cardFocused = if (profile.useFocusZoom) focused else hovered,
            twoLines = captionTwoLines,
            alwaysShow = keepCaption,
        )
    }
}

/**
 * 「媒体库」顶栏标签页：展示服务器 /Users/{uid}/Views 返回的全部媒体库目录（4 列 2:1 卡片网格）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardLibraryDirectoriesGrid(
    views: List<MediaLibraryView>,
    loading: Boolean,
    error: String?,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    entryFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    onViewClick: (Int, MediaLibraryView) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    onCardFocused: (String?) -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (views.isEmpty()) {
        LaunchedEffect(returnFocus, loading) {
            if (!loading && returnFocus != null) {
                onNavigateUpToTopBar()
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = when {
                    loading -> "加载媒体库…"
                    error != null -> "加载失败：$error"
                    else -> "暂无媒体库"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = ArkTextSecondary,
            )
        }
        return
    }
    val gridState = rememberLazyGridState()
    val returnCardFocus = remember { FocusRequester() }
    val targetIdx = remember(views, returnFocus) {
        val pending = returnFocus ?: return@remember -1
        val exact = views.indexOfFirst { it.id == pending.itemKey }
        if (exact >= 0) exact else pending.fallbackIndex.coerceIn(0, views.lastIndex)
    }
    LaunchedEffect(returnFocus, views.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        val idx = targetIdx.coerceIn(0, views.lastIndex)
        for (attempt in 0 until 12) {
            yield()
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                gridState.scrollToItem(idx)
                delay(16)
                continue
            }
            if (runCatching { returnCardFocus.requestFocus() }.isSuccess) break
            delay(28)
        }
        if (pending.sectionKey == "library_views") onReturnFocusConsumed?.invoke()
    }
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dirCols = resolveLibraryDirectoryColumns(profile)
    val gridPivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
    var gridFocused by remember { mutableStateOf(false) }
    val gridContent: @Composable () -> Unit = {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(dirCols),
            contentPadding = PaddingValues(
                start = dimens.pageMarginHorizontal,
                end = dimens.pageMarginHorizontal,
                top = if (isCompactMobile) compactTopSafe + 56.dp else 104.dp,
                bottom = if (isCompactMobile) 104.dp + navBarBottom else 64.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isCompactMobile) 12.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 12.dp else 28.dp),
            modifier = modifier
                .fillMaxSize()
                .onFocusChanged { gridFocused = it.hasFocus },
        ) {
            gridItemsIndexed(views, key = { _, v -> v.id }) { idx, view ->
                val isFirstInRow = idx % dirCols == 0
                val isLastInRow = idx % dirCols == dirCols - 1 || idx == views.lastIndex
                DashboardLibraryViewCard(
                    view = view,
                    rowFocused = gridFocused,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    focusScale = dimens.wideCardScale,
                    badgeLabel = collectionTypeDisplayLabel(view.collectionType),
                    captionTwoLines = true,
                    captionAlwaysShow = true,
                    entryFocusRequester = if (idx == 0) entryFocusRequester else null,
                    returnFocusRequester = if (idx == targetIdx) returnCardFocus else null,
                    onNavigateUpToTopBar = if (idx < dirCols) onNavigateUpToTopBar else null,
                    onCardFocused = onCardFocused,
                    onClick = { onViewClick(idx, view) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .arkHorizontalRowBoundaryTrap(isFirst = isFirstInRow, isLast = isLastInRow),
                )
            }
        }
    }
    if (profile.usePivotScroll) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides gridPivotSpec) {
            gridContent()
        }
    } else {
        gridContent()
    }
}

private fun collectionTypeDisplayLabel(collectionType: String?): String? =
    when (collectionType?.trim()?.lowercase()) {
        "movies" -> "电影"
        "tvshows" -> "剧集"
        "music" -> "音乐"
        "boxsets" -> "合集"
        "playlists" -> "播放列表"
        "homevideos" -> "家庭视频"
        "books" -> "书籍"
        "photos" -> "照片"
        else -> null
    }

/**
 * 「继续观看」栏目：16:9 卡 392×220px + 底缘 3.5dp 进度条（白/半透灰）
 * + 仅聚焦卡左下暗底「继续播放」胶囊 + 居中剧名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardResumeRow(
    items: List<LibraryItem>,
    onItemClick: (Int, LibraryItem) -> Unit,
    onItemLongPress: (LibraryItem) -> Unit = {},
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    ArkMediaBookshelfRow(
        title = "继续观看",
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = LocalArkDimens.current.landscapeSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, item, rowFocused, entryReq, returnReq ->
        DashboardResumeCard(
            item = item,
            rowFocused = rowFocused,
            showCardWatchIndicators = showCardWatchIndicators,
            showCardRatings = showCardRatings,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            onClick = { onItemClick(idx, item) },
            onLongClick = { onItemLongPress(item) },
            onCardFocused = onCardFocused,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
        )
    }
}

/**
 * 「媒体库」2:1 宽卡横栏：
 * 卡宽 196dp × 高 98dp（2:1，圆角 12dp）；非聚焦淡出库名（保留固定槽高防抖动），聚焦行平滑放大标题并淡入库名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardLibrariesRow(
    views: List<MediaLibraryView>,
    onViewClick: (Int, MediaLibraryView) -> Unit,
    onCardFocused: (String?) -> Unit = {},
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    ArkMediaBookshelfRow(
        title = "媒体库",
        items = views,
        itemKey = { it.id },
        modifier = modifier,
        spacing = dimens.landscapeSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, view, rowFocused, entryReq, returnReq ->
        DashboardLibraryViewCard(
            view = view,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            showFocusedBottomAccent = true,
            entryFocusRequester = entryReq,
            returnFocusRequester = returnReq,
            onCardFocused = onCardFocused,
            onClick = { onViewClick(idx, view) },
            modifier = Modifier.width(dimens.landscapeCardWidth),
        )
    }
}

/**
 * 首页 TMDB / 豆瓣公共影视榜单横栏（今日热门电影 / 热门国产剧 / 高分电影等）：
 * - 横版行（TMDB）：16:9 196×110dp
 * - 竖版行（豆瓣 / 海报兜底）：2:3 124×186dp
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardChartRow(
    chart: HomeChartRow,
    onWorkClick: (Int, ChartWork) -> Unit,
    onCardFocused: (String?) -> Unit = {},
    effectiveIsLandscape: Boolean = chart.isLandscape,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val cardWidth = if (effectiveIsLandscape) dimens.landscapeCardWidth else dimens.portraitCardWidth
    val cardSpacing = if (effectiveIsLandscape) dimens.landscapeSpacing else dimens.portraitSpacing
    val aspectRatio = if (effectiveIsLandscape) 16f / 9f else 2f / 3f
    ArkMediaBookshelfRow(
        title = chart.title,
        items = chart.works,
        itemKey = { it.id },
        modifier = modifier,
        sourceLabel = formatChartSourceLabel(chart),
        spacing = cardSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, work, rowFocused, entryReq, returnReq ->
        val imgUrl = if (effectiveIsLandscape) {
            work.backdropUrl ?: work.posterUrl
        } else {
            work.posterUrl ?: work.backdropUrl
        }
        ArkMediaCard(
            title = work.title,
            subtitle = work.year?.toString(),
            imageUrl = imgUrl,
            aspectRatio = aspectRatio,
            cardWidth = cardWidth,
            optimizeMaxWidth = if (effectiveIsLandscape) {
                ArkCardMetrics.LandscapeImageMaxWidth
            } else {
                ArkCardMetrics.PortraitImageMaxWidth
            },
            enablePortraitInLandscapeFallback = effectiveIsLandscape,
            initialPortraitInLandscape = effectiveIsLandscape && work.backdropUrl.isNullOrBlank(),
            rating = work.rating,
            showWatchIndicators = false,
            showRatings = showCardRatings,
            showBottomVignette = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onWorkClick(idx, work) },
        )
    }
}

/**
 * 统一首页媒体库分类横栏（同时支持 16:9 横版与 2:3 竖版，并附带尾部「查看全部」卡）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardLibraryBookshelfRow(
    title: String,
    items: List<LibraryItem>,
    isPortrait: Boolean,
    onItemClick: (Int, LibraryItem) -> Unit,
    onViewAll: () -> Unit = {},
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val cardSpacing = if (isPortrait) dimens.portraitSpacing else dimens.landscapeSpacing
    val aspectRatio = if (isPortrait) 2f / 3f else 16f / 9f
    val maxWidth = if (isPortrait) {
        ArkCardMetrics.PortraitImageMaxWidth
    } else {
        ArkCardMetrics.LandscapeImageMaxWidth
    }
    ArkMediaBookshelfRow(
        title = title,
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = cardSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
        trailingItemKey = if (isPortrait) "view_all_portrait_$title" else "view_all_$title",
        trailingItem = { rowFocused, returnReq ->
            DashboardViewAllCard(
                categoryName = title,
                isPortrait = isPortrait,
                rowFocused = rowFocused,
                cardGlowEnabled = cardGlowEnabled,
                cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                cardFocusRequester = returnReq,
                onClick = onViewAll,
            )
        },
    ) { idx, item, rowFocused, entryReq, returnReq ->
        ArkMediaCard(
            title = item.cardTitleText(),
            subtitle = item.cardSubtitleText(),
            imageUrl = if (isPortrait) (item.imageTag ?: item.backdropUrl) else (item.backdropUrl ?: item.imageTag),
            aspectRatio = aspectRatio,
            cardWidth = cardWidth,
            placeholderText = item.name.take(1),
            optimizeMaxWidth = maxWidth,
            played = item.userDataPlayed,
            unplayedCount = item.unplayedItemCount,
            rating = item.communityRating,
            showWatchIndicators = showCardWatchIndicators,
            showRatings = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onItemClick(idx, item) },
        )
    }
}

/** 分类横栏末尾「查看全部」跳转卡（圆形暗底箭头 + 加粗「查看全部」+ 灰字分类名，底部保留等高占位）。 */
@Composable
private fun DashboardViewAllCard(
    categoryName: String,
    isPortrait: Boolean,
    rowFocused: Boolean = false,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    cardFocusRequester: FocusRequester? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val cardWidth = if (isPortrait) dimens.portraitCardWidth else dimens.landscapeCardWidth
    val ratio = if (isPortrait) 2f / 3f else 16f / 9f
    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused || hovered) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .then(if (cardFocusRequester != null) Modifier.focusRequester(cardFocusRequester) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .arkInteractive(
                    onClick = onClick,
                    interactionSource = interactionSource,
                )
                .arkCardHighlight(
                    focused = focused,
                    hovered = hovered,
                    pressed = pressed,
                    scale = dimens.defaultCardScale,
                    shape = ArkCardShape,
                    glowColor = CineArkPrimary,
                    enableGlow = cardGlowEnabled,
                    enableBreathing = cardBorderBreathingEnabled,
                    dimmed = rowFocused && !focused,
                )
                .background(
                    if (focused) DashboardLibraryTileBrush else ViewAllIdleBrush,
                    ArkCardShape,
                )
                .clip(ArkCardShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
            ) {
                Box(
                    Modifier
                        .size(if (isPortrait) 44.dp else 38.dp)
                        .clip(CircleShape)
                        .then(
                            if (focused) {
                                Modifier.background(CineArkGoldBrush, CircleShape)
                            } else {
                                Modifier
                                    .background(CineArkPrimary.copy(alpha = 0.16f), CircleShape)
                                    .border(1.dp, CineArkPrimary.copy(alpha = 0.45f), CircleShape)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "查看全部",
                        tint = if (focused) ArkFocusText else CineArkGoldLight,
                        modifier = Modifier.size(if (isPortrait) 22.dp else 20.dp),
                    )
                }
                Spacer(Modifier.height(if (isPortrait) 12.dp else 8.dp))
                Text(
                    text = "查看全部",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = categoryName,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) CineArkGoldLight else ArkTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(56.dp))
    }
}

/**
 * 收藏页 2:3 竖版海报书架：
 * 卡宽 124dp（248px）、2:3、圆角 12dp、间距 20dp；固定槽高防抖动，支持角标与评分。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FavoritesPosterRow(
    title: String,
    items: List<LibraryItem>,
    onItemClick: (Int, LibraryItem) -> Unit,
    onCardFocused: (String?) -> Unit = {},
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val dimens = LocalArkDimens.current
    ArkMediaBookshelfRow(
        title = title,
        items = items,
        itemKey = { it.id },
        modifier = modifier,
        spacing = dimens.portraitSpacing,
        listState = listState,
        firstCardFocusRequester = firstCardFocusRequester,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, item, rowFocused, entryReq, returnReq ->
        ArkMediaCard(
            title = item.cardTitleText(),
            subtitle = item.cardSubtitleText(),
            imageUrl = item.imageTag ?: item.backdropUrl,
            aspectRatio = 2f / 3f,
            cardWidth = dimens.portraitCardWidth,
            placeholderText = item.name.take(1),
            optimizeMaxWidth = ArkCardMetrics.PortraitImageMaxWidth,
            played = item.userDataPlayed,
            unplayedCount = item.unplayedItemCount,
            rating = item.communityRating,
            showWatchIndicators = showCardWatchIndicators,
            showRatings = showCardRatings,
            rowFocused = rowFocused,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onFocused = onCardFocused,
            onClick = { onItemClick(idx, item) },
        )
    }
}

/**
 * 「继续观看」卡片（16:9 392×220px，底缘 3.5dp 进度条，聚焦平滑放大+外描边+光晕）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardResumeCard(
    item: LibraryItem,
    rowFocused: Boolean = false,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onCardFocused: (String?) -> Unit = {},
    cardFocusRequester: FocusRequester? = null,
    secondaryFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val run = item.runTicks ?: 0L
    val pos = item.playbackPositionTicks ?: 0L
    val progress = if (run > 0) (pos.toFloat() / run.toFloat()).coerceIn(0f, 1f) else 0f
    val mainTitle = item.cardTitleText()
    val episodeSub = item.cardSubtitleText()
    ArkMediaCard(
        title = mainTitle,
        subtitle = episodeSub,
        imageUrl = item.backdropUrl ?: item.imageTag,
        aspectRatio = 16f / 9f,
        cardWidth = LocalArkDimens.current.landscapeCardWidth,
        placeholderText = mainTitle.take(1),
        optimizeMaxWidth = ArkCardMetrics.LandscapeImageMaxWidth,
        played = item.userDataPlayed,
        unplayedCount = item.unplayedItemCount,
        rating = item.communityRating,
        showWatchIndicators = showCardWatchIndicators,
        showRatings = showCardRatings,
        showBottomVignette = true,
        strongVignette = true,
        ratingBottomPadding = if (progress > 0f) 10.dp else 0.dp,
        rowFocused = rowFocused,
        cardGlowEnabled = cardGlowEnabled,
        cardBorderBreathingEnabled = cardBorderBreathingEnabled,
        cardFocusRequester = cardFocusRequester,
        secondaryFocusRequester = secondaryFocusRequester,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "继续观看选项",
        onFocused = onCardFocused,
        modifier = modifier,
    ) { focused ->
        val pillAlphaState = animateFloatAsState(
            targetValue = if (focused) 1f else 0f,
            animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
            label = "resumePillAlpha",
        )
        if (progress > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(3.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkOnDark.copy(alpha = 0.24f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(3.5.dp)
                        .clip(ResumePillShape)
                        .background(CineArkBeamBrush),
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 14.dp)
                .graphicsLayer { alpha = pillAlphaState.value }
                .background(CineArkBg.copy(alpha = 0.86f), ResumePillShape)
                .border(1.dp, CineArkPrimary.copy(alpha = 0.72f), ResumePillShape)
                .padding(start = 6.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = CineArkGoldLight,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "继续播放",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = ArkTextPrimary,
            )
        }
    }
}
