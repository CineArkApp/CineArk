package app.cineark.tv.feature.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkBackHandler
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveLibraryDirectoryColumns
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkBg
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.MediaLibraryView
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

internal val LibraryGridFilterPillShape = RoundedCornerShape(10.dp)
internal val LibraryGridRetryPillShape = RoundedCornerShape(12.dp)
internal val LibraryGridTopGlowBrush = Brush.radialGradient(
    colors = listOf(CineArkPrimary.copy(alpha = 0.08f), Color.Transparent),
    radius = 960f,
)
internal val LibraryGridCardScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Transparent,
        0.40f to CineArkBg.copy(alpha = 0.18f),
        1.0f to CineArkBg.copy(alpha = 0.88f),
    ),
)
internal val LibraryGridButtonScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

internal const val LIBRARY_FILTER_THRESHOLD = 8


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
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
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
    val latestScreenHasFocus by rememberUpdatedState(screenHasFocus)
    val latestGridFocused by rememberUpdatedState(gridFocused)
    var initialGridCardFocused by remember(server.id) { mutableStateOf(false) }
    val hasRetryButton = !error.isNullOrBlank() && views.isEmpty() && onRetry != null
    val awaitingInitialGridFocus = profile.isTv && filteredViews.isNotEmpty() && !initialGridCardFocused

    LaunchedEffect(server.id, selectedFilter) {
        gridState.scrollToItem(0)
    }

    LaunchedEffect(server.id, profile.isTv, filteredViews.isNotEmpty(), hasRetryButton) {
        if (!profile.isTv) return@LaunchedEffect
        if (filteredViews.isNotEmpty()) {
            if (initialGridCardFocused && latestScreenHasFocus) return@LaunchedEffect
            withFrameNanos { }
            var landed = false
            for (attempt in 0 until 32) {
                val requested = runCatching { firstCardFocus.requestFocus() }.isSuccess
                withFrameNanos { }
                if (requested && latestGridFocused) {
                    withFrameNanos { }
                    if (latestGridFocused) {
                        landed = true
                        break
                    }
                }
                if (attempt >= 12) delay(16)
            }
            initialGridCardFocused = true
            if (!landed && !latestScreenHasFocus) {
                withFrameNanos { }
                runCatching { backFocus.requestFocus() }
            }
        } else if (!latestScreenHasFocus) {
            val fallbackTarget = if (hasRetryButton) retryFocus else backFocus
            withFrameNanos { }
            for (attempt in 0 until 8) {
                runCatching { fallbackTarget.requestFocus() }
                withFrameNanos { }
                if (latestScreenHasFocus) return@LaunchedEffect
                delay(25)
            }
            if (!latestScreenHasFocus && fallbackTarget !== backFocus) {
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
                    canFocus = !awaitingInitialGridFocus,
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

