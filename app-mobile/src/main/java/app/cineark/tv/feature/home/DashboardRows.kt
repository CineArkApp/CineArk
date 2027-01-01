package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkCardBottomVignette
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.optionalFocusRequesters
import app.cineark.tv.feature.server.MediaLibraryView
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import app.cineark.tv.core.ui.theme.CineArkBeamBrush
import app.cineark.tv.core.ui.theme.DashboardLibraryTileBrush
import app.cineark.tv.core.ui.theme.ResumePillShape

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
    title: String,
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
            text = title,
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
internal fun DashboardLibraryViewCard(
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
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = CineArkGoldLight,
                        maxLines = 1,
                    )
                }
            }
        }
        val keepCaption = true
        ArkCardCaption(
            title = view.name,
            modifier = Modifier.clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
            subtitle = badgeLabel,
            rowFocused = if (keepCaption) true else rowFocused,
            cardFocused = hovered,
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
    totalViewsCount: Int = 0,
    onManageLibraries: (() -> Unit)? = null,
) {
    if (views.isEmpty()) {
        LaunchedEffect(returnFocus, loading) {
            if (!loading && returnFocus != null) {
                onNavigateUpToTopBar()
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val allHidden = !loading && error == null && totalViewsCount > 0
                Text(
                    text = when {
                        loading -> "加载媒体库…"
                        error != null -> "加载失败：$error"
                        allHidden -> "当前服务器的 $totalViewsCount 个媒体库已全部隐藏"
                        else -> "暂无媒体库"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
                if (allHidden && onManageLibraries != null) {
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(LibraryBadgeShape)
                            .background(CineArkGlassHighlight)
                            .border(1.dp, CineArkPrimary.copy(alpha = 0.55f), LibraryBadgeShape)
                            .arkInteractive(onClick = onManageLibraries)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("栏目管理 · 恢复显示", style = MaterialTheme.typography.labelLarge, color = CineArkGoldLight)
                    }
                }
            }
        }
        return
    }
    val gridState = rememberLazyGridState()
    val returnCardFocus = remember { FocusRequester() }
    var gridFocused by remember { mutableStateOf(false) }
    val latestGridFocused by rememberUpdatedState(gridFocused)
    var activeReturn by remember { mutableStateOf(returnFocus) }
    LaunchedEffect(returnFocus) {
        if (returnFocus != null) activeReturn = returnFocus
    }
    val targetIdx = remember(views, activeReturn) {
        val pending = activeReturn ?: return@remember -1
        val exact = views.indexOfFirst { it.id == pending.itemKey }
        if (exact >= 0) exact else pending.fallbackIndex.coerceIn(0, views.lastIndex)
    }
    LaunchedEffect(returnFocus, views.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        val idx = views.indexOfFirst { it.id == pending.itemKey }
            .takeIf { it >= 0 }
            ?: pending.fallbackIndex.coerceIn(0, views.lastIndex)
        awaitComposeFrameOrYield()
        for (attempt in 0 until 32) {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == idx }) {
                gridState.scrollToItem(idx)
                awaitComposeFrameOrYield()
                continue
            }
            val requested = runCatching { returnCardFocus.requestFocus() }.isSuccess
            awaitComposeFrameOrYield()
            if (requested && latestGridFocused) {
                awaitComposeFrameOrYield()
                if (latestGridFocused) break
            }
            if (attempt >= 12) delay(16)
        }
        if (pending.sectionKey == "library_views") onReturnFocusConsumed?.invoke()
    }
    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dirCols = resolveLibraryDirectoryColumns(profile)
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
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        gridContent()
        if (!profile.isTv && onManageLibraries != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        end = dimens.pageMarginHorizontal,
                        bottom = 86.dp + navBarBottom,
                    ),
                contentAlignment = Alignment.BottomEnd,
            ) {
                val hiddenCount = (totalViewsCount - views.size).coerceAtLeast(0)
                val btnLabel = if (hiddenCount > 0) "栏目管理 · 隐$hiddenCount" else "栏目管理"
                Box(
                    modifier = Modifier
                        .height(38.dp)
                        .clip(ResumePillShape)
                        .background(CineArkGlassFillStrong)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.55f), ResumePillShape)
                        .arkInteractive(onClick = onManageLibraries)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = btnLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = CineArkGoldLight,
                    )
                }
            }
        }
    }
}

internal fun collectionTypeDisplayLabel(collectionType: String?): String? =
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
 * 「媒体库」2:1 宽卡横栏：
 * 卡宽 196dp × 高 98dp（2:1，圆角 12dp）；非聚焦淡出库名（保留固定槽高防抖动），聚焦行平滑放大标题并淡入库名。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardLibrariesRow(
    views: List<MediaLibraryView>,
    onViewClick: (Int, MediaLibraryView) -> Unit,
    modifier: Modifier = Modifier,
    onCardFocused: (String?) -> Unit = {},
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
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
