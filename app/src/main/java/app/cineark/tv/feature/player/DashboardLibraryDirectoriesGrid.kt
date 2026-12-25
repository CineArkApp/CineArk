package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkCardHighlight
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveLibraryDirectoryColumns
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkCardMetrics
import app.cineark.tv.core.ui.theme.ArkCardShape
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

private val LibraryGridFilterPillShape = RoundedCornerShape(10.dp)
private val LibraryGridRetryPillShape = RoundedCornerShape(12.dp)
private val LibraryGridTopGlowBrush = Brush.radialGradient(
    colors = listOf(CineArkPrimary.copy(alpha = 0.08f), Color.Transparent),
    radius = 960f,
)
private val LibraryGridCardScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.40f to CineArkBg.copy(alpha = 0.18f),
        1.0f to CineArkBg.copy(alpha = 0.88f),
    ),
)
private val LibraryGridButtonScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

private const val LIBRARY_FILTER_THRESHOLD = 8

/** 全屏媒体库目录网格的分类筛选标签（仅在目录数 > 8 且存在多类目时展示）。 */
internal enum class LibraryDirectoryFilter(val label: String) {
    ALL("全部"),
    MOVIES("电影"),
    SERIES("剧集"),
    MUSIC_OTHER("音乐/其它"),
}

internal fun classifyLibraryDirectory(collectionType: String?): LibraryDirectoryFilter =
    when (collectionType?.trim()?.lowercase()) {
        "movies" -> LibraryDirectoryFilter.MOVIES
        "tvshows" -> LibraryDirectoryFilter.SERIES
        else -> LibraryDirectoryFilter.MUSIC_OTHER
    }

internal fun resolveLibraryDirectoryFilters(views: List<MediaLibraryView>): List<LibraryDirectoryFilter> {
    if (views.size <= LIBRARY_FILTER_THRESHOLD) return emptyList()
    val present = views.map { classifyLibraryDirectory(it.collectionType) }.toSet()
    val ordered = listOf(
        LibraryDirectoryFilter.MOVIES,
        LibraryDirectoryFilter.SERIES,
        LibraryDirectoryFilter.MUSIC_OTHER,
    ).filter { it in present }
    return if (ordered.size > 1) listOf(LibraryDirectoryFilter.ALL) + ordered else emptyList()
}

internal fun filterLibraryDirectories(
    views: List<MediaLibraryView>,
    filter: LibraryDirectoryFilter,
): List<MediaLibraryView> =
    if (filter == LibraryDirectoryFilter.ALL) views
    else views.filter { classifyLibraryDirectory(it.collectionType) == filter }

/**
 * 全屏 2:1 媒体库原图封面目录页（从左侧抽屉「其余 N 个 ›」进入）：
 * - 顶栏：返回按钮 + `${server.name} · 媒体库 (${views.size})`；
 * - 目录数 > 8 时展示派生自 `collectionType` 的磨砂分类筛选胶囊（全部 / 电影 / 剧集 / 音乐/其它，仅保留实际存在的类目）；
 * - 主体：多列 2:1 服务器原图封面网格（TV 4 列带 CineArk 琥珀聚焦缩放与光晕，手机 2 列）。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DashboardLibraryDirectoriesGrid(
    server: MediaServer,
    views: List<MediaLibraryView>,
    onOpenLibraryView: (MediaServer, MediaLibraryView) -> Unit,
    onBack: () -> Unit,
    loading: Boolean = false,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    ArkBackHandler(enabled = true, onBack = onBack)

    val profile = LocalArkUiProfile.current
    val dimens = LocalArkDimens.current
    val isCompactMobile = profile.isMobileLayout
    val compactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cols = when {
        profile.isTv -> 4
        profile.isMobileLayout -> 2
        else -> resolveLibraryDirectoryColumns(profile)
    }

    val filterOptions = remember(views) { resolveLibraryDirectoryFilters(views) }
    var selectedFilter by remember(server.id) { mutableStateOf(LibraryDirectoryFilter.ALL) }
    if (selectedFilter != LibraryDirectoryFilter.ALL && selectedFilter !in filterOptions) {
        selectedFilter = LibraryDirectoryFilter.ALL
    }
    val filteredViews = remember(views, selectedFilter) {
        filterLibraryDirectories(views, selectedFilter)
    }

    val backFocus = remember { FocusRequester() }
    val firstFilterFocus = remember { FocusRequester() }
    val firstCardFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val gridState = rememberLazyGridState()
    var screenHasFocus by remember { mutableStateOf(false) }
    var gridFocused by remember { mutableStateOf(false) }
    var initialGridCardFocused by remember(server.id) { mutableStateOf(false) }
    val hasRetryButton = !error.isNullOrBlank() && views.isEmpty() && onRetry != null

    LaunchedEffect(server.id, selectedFilter) {
        gridState.scrollToItem(0)
    }

    LaunchedEffect(server.id, profile.isTv, filteredViews.isNotEmpty(), hasRetryButton, screenHasFocus) {
        if (!profile.isTv) return@LaunchedEffect
        if (filteredViews.isNotEmpty()) {
            if (initialGridCardFocused && screenHasFocus) return@LaunchedEffect
            val needInitialGridFocus = !initialGridCardFocused
            for (attempt in 0 until 12) {
                yield()
                runCatching { firstCardFocus.requestFocus() }
                yield()
                val landed = if (needInitialGridFocus) gridFocused else (gridFocused || screenHasFocus)
                if (landed) {
                    initialGridCardFocused = true
                    return@LaunchedEffect
                }
                delay(25)
            }
            if (!screenHasFocus) {
                runCatching { backFocus.requestFocus() }
            }
        } else if (!screenHasFocus) {
            val fallbackTarget = if (hasRetryButton) retryFocus else backFocus
            for (attempt in 0 until 8) {
                yield()
                runCatching { fallbackTarget.requestFocus() }
                yield()
                if (screenHasFocus) return@LaunchedEffect
                delay(25)
            }
            if (!screenHasFocus && fallbackTarget !== backFocus) {
                runCatching { backFocus.requestFocus() }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ArkBgDeep)
            .pointerInput(Unit) { detectTapGestures {} }
            .onFocusChanged { screenHasFocus = it.hasFocus }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LibraryGridTopGlowBrush),
        )
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶栏：返回按钮 + 服务器名与媒体库数量
            val backDownFocus = when {
                filterOptions.isNotEmpty() -> firstFilterFocus
                filteredViews.isNotEmpty() -> firstCardFocus
                hasRetryButton -> retryFocus
                else -> FocusRequester.Cancel
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalDisplayCutoutPadding()
                    .padding(
                        start = dimens.pageMarginHorizontal,
                        end = dimens.pageMarginHorizontal,
                        top = if (isCompactMobile) compactTopSafe else 26.dp,
                        bottom = if (filterOptions.isNotEmpty()) 14.dp else 18.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LibraryGridBackButton(
                    onClick = onBack,
                    focusRequester = backFocus,
                    downFocusRequester = backDownFocus,
                )
                Text(
                    text = "${server.name.ifBlank { server.baseUrl }} · 媒体库 (${views.size})",
                    style = if (isCompactMobile) {
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.headlineSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                    color = ArkTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // 当 views.size > 8 且存在多类目时展示紧凑磨砂分类筛选胶囊
            if (filterOptions.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalDisplayCutoutPadding()
                        .padding(bottom = 14.dp),
                    contentPadding = PaddingValues(horizontal = dimens.pageMarginHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItemsIndexed(filterOptions, key = { _, f -> f.name }) { idx, filter ->
                        LibraryDirectoryFilterPill(
                            label = filter.label,
                            selected = selectedFilter == filter,
                            focusRequester = if (idx == 0) firstFilterFocus else null,
                            upFocusRequester = backFocus,
                            downFocusRequester = if (filteredViews.isNotEmpty()) firstCardFocus else FocusRequester.Cancel,
                            blockLeft = idx == 0,
                            blockRight = idx == filterOptions.lastIndex,
                            onClick = { selectedFilter = filter },
                        )
                    }
                }
            }

            // 内容网格区
            when {
                loading && views.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                color = CineArkPrimary,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = "加载媒体库…",
                                style = MaterialTheme.typography.bodyLarge,
                                color = ArkTextSecondary,
                            )
                        }
                    }
                }
                !error.isNullOrBlank() && views.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = dimens.pageMarginHorizontal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodyLarge,
                                color = ArkTextSecondary,
                            )
                            if (onRetry != null) {
                                LibraryGridRetryButton(
                                    onClick = onRetry,
                                    focusRequester = retryFocus,
                                    upFocusRequester = backFocus,
                                )
                            }
                        }
                    }
                }
                filteredViews.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无媒体库",
                            style = MaterialTheme.typography.bodyLarge,
                            color = ArkTextSecondary,
                        )
                    }
                }
                else -> {
                    val pivotSpec = rememberArkPivotBringIntoViewSpec(96.dp)
                    val lastRowStart = ((filteredViews.size - 1) / cols) * cols
                    val moveUpFromFirstRow: () -> Unit = {
                        val moved = if (filterOptions.isNotEmpty()) {
                            runCatching { firstFilterFocus.requestFocus() }.isSuccess
                        } else {
                            false
                        }
                        if (!moved) {
                            runCatching { backFocus.requestFocus() }
                        }
                    }
                    val gridBody: @Composable () -> Unit = {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(cols),
                            contentPadding = PaddingValues(
                                start = dimens.pageMarginHorizontal,
                                end = dimens.pageMarginHorizontal,
                                top = 8.dp,
                                bottom = if (isCompactMobile) 32.dp + navBarBottom else 56.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(if (isCompactMobile) 12.dp else 22.dp),
                            verticalArrangement = Arrangement.spacedBy(if (isCompactMobile) 14.dp else 24.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalDisplayCutoutPadding()
                                .onFocusChanged { gridFocused = it.hasFocus },
                        ) {
                            itemsIndexed(filteredViews, key = { _, v -> v.id }) { idx, view ->
                                val isFirstInRow = idx % cols == 0
                                val isLastInRow = idx % cols == cols - 1 || idx == filteredViews.lastIndex
                                val isLastRow = idx >= lastRowStart
                                FullScreenLibraryCoverCard(
                                    view = view,
                                    gridFocused = gridFocused,
                                    cardGlowEnabled = cardGlowEnabled,
                                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                                    focusScale = dimens.wideCardScale,
                                    focusRequester = if (idx == 0) firstCardFocus else null,
                                    onMoveUp = if (idx < cols) moveUpFromFirstRow else null,
                                    blockDown = isLastRow,
                                    onClick = { onOpenLibraryView(server, view) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .arkHorizontalRowBoundaryTrap(
                                            isFirst = isFirstInRow,
                                            isLast = isLastInRow,
                                        ),
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        if (profile.usePivotScroll) {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides pivotSpec) {
                                gridBody()
                            }
                        } else {
                            gridBody()
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LibraryGridBackButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.07f else 1f,
        animationSpec = LibraryGridButtonScaleSpec,
        label = "libraryGridBackScale",
    )
    Box(
        modifier = Modifier
            .size(40.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusRequester(focusRequester)
            .focusProperties {
                up = FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = downFocusRequester
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(CircleShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, CircleShape)
                        .border(1.dp, CineArkGoldLight, CircleShape)
                } else {
                    Modifier
                        .background(CineArkGlassFillStrong, CircleShape)
                        .border(1.dp, CineArkGlassBorder, CircleShape)
                },
            )
            .arkInteractive(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "返回",
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LibraryDirectoryFilterPill(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    blockLeft: Boolean,
    blockRight: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = LibraryGridButtonScaleSpec,
        label = "libraryGridFilterScale",
    )
    Box(
        modifier = Modifier
            .height(34.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                up = upFocusRequester
                down = downFocusRequester
                if (blockLeft) left = FocusRequester.Cancel
                if (blockRight) right = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(LibraryGridFilterPillShape)
            .then(
                when {
                    focused -> Modifier
                        .background(CineArkGoldBrush, LibraryGridFilterPillShape)
                        .border(1.dp, CineArkGoldLight, LibraryGridFilterPillShape)
                    selected -> Modifier
                        .background(CineArkGlassFillWarm, LibraryGridFilterPillShape)
                        .border(1.dp, CineArkPrimary.copy(alpha = 0.55f), LibraryGridFilterPillShape)
                    else -> Modifier
                        .background(CineArkGlassFill, LibraryGridFilterPillShape)
                        .border(1.dp, CineArkGlassBorder, LibraryGridFilterPillShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LibraryGridRetryButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(40.dp)
            .focusRequester(focusRequester)
            .focusProperties {
                up = upFocusRequester
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clip(LibraryGridRetryPillShape)
            .then(
                if (focused) {
                    Modifier
                        .background(CineArkGoldBrush, LibraryGridRetryPillShape)
                        .border(1.dp, CineArkGoldLight, LibraryGridRetryPillShape)
                } else {
                    Modifier
                        .background(CineArkGlassHighlight, LibraryGridRetryPillShape)
                        .border(1.dp, CineArkGlassBorder, LibraryGridRetryPillShape)
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = "重试",
            tint = if (focused) ArkFocusText else CineArkGoldLight,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = "重新加载",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FullScreenLibraryCoverCard(
    view: MediaLibraryView,
    gridFocused: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    focusScale: Float,
    focusRequester: FocusRequester?,
    onMoveUp: (() -> Unit)?,
    blockDown: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = LocalArkUiProfile.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val optimizedUrl = remember(view.imageUrl) {
        optimizeCardImageUrl(view.imageUrl, ArkCardMetrics.LandscapeImageMaxWidth)
    }
    var loadFailed by remember(optimizedUrl) { mutableStateOf(false) }
    val highlighted = focused || (profile.useHoverEffects && hovered)

    Box(
        modifier = modifier
            .zIndex(if (highlighted) 1f else 0f)
            .aspectRatio(2f / 1f)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (blockDown) down = FocusRequester.Cancel
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .then(
                if (onMoveUp != null) {
                    Modifier.onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                            onMoveUp()
                            true
                        } else {
                            false
                        }
                    }
                } else {
                    Modifier
                },
            )
            .arkInteractive(
                onClick = onClick,
                interactionSource = interactionSource,
            )
            .arkCardHighlight(
                focused = focused,
                hovered = hovered,
                pressed = pressed,
                scale = focusScale,
                shape = ArkCardShape,
                imageUrl = optimizedUrl,
                enableGlow = cardGlowEnabled,
                enableBreathing = cardBorderBreathingEnabled,
                dimmed = gridFocused && !focused,
            )
            .background(DashboardLibraryTileBrush, ArkCardShape)
            .clip(ArkCardShape),
    ) {
        if (!optimizedUrl.isNullOrBlank() && !loadFailed) {
            AsyncImage(
                model = optimizedUrl,
                contentDescription = view.name,
                contentScale = ContentScale.Crop,
                onSuccess = { success ->
                    ImagePaletteExtractor.cacheFromCoilImageAsync(optimizedUrl, success.result.image)
                },
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LibraryGridCardScrimBrush),
            )
        } else {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 14.dp)
                    .width(24.dp)
                    .height(2.5.dp)
                    .clip(ResumePillShape)
                    .background(CineArkBeamBrush),
            )
        }

        Text(
            text = view.name,
            style = if (profile.isMobileLayout) {
                MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp)
            } else {
                MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp)
            },
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) CineArkGoldLight else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
        )

        if (highlighted) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(CineArkPrimary.copy(alpha = 0.85f)),
            )
        }
    }
}
