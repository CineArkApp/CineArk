package app.cineark.tv.feature.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.LibraryItem
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 收藏标签页内容区：无 Hero、无筛选胶囊，按类型渲染 2:3 竖版海报书架。
 * 自身的垂直导航作用域、在途任务与返回目标恢复效果留在收藏分支组合生命周期内。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardFavoritesList(
    items: List<LibraryItem>,
    loading: Boolean,
    isCompactChrome: Boolean,
    horizontalPivotSpec: BringIntoViewSpec,
    favoritesListState: LazyListState,
    rowListState: (String) -> LazyListState,
    contentFocusRequester: FocusRequester,
    sectionEntryRequester: (String) -> FocusRequester,
    returnCardFocusRequester: FocusRequester,
    returnFocus: DashboardReturnFocus?,
    activeReturnFocus: DashboardReturnFocus?,
    cardAppearance: DashboardCardAppearance,
    onClearActiveReturnFocus: () -> Unit,
    onReturnFocusConsumed: (() -> Unit)?,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (LibraryItem) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val favScope = rememberCoroutineScope()
    var favNavJob by remember { mutableStateOf<Job?>(null) }
    var pendingFavSectionIdx by remember { mutableStateOf<Int?>(null) }
    if (items.isEmpty()) {
        LaunchedEffect(returnFocus, loading) {
            if (!loading && returnFocus != null) {
                onNavigateUpToTopBar()
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "暂无收藏",
                style = MaterialTheme.typography.bodyLarge,
                color = ArkTextSecondary,
            )
        }
        return
    }
    val favGroups = remember(items) { groupFavoriteDashboardItems(items) }
    val favTypes = remember(favGroups) { orderFavoriteDashboardTypes(favGroups) }
    val favSectionEntries = remember(favTypes, favGroups) {
        buildFavoriteDashboardSectionEntries(favTypes, favGroups)
    }
    val navigateToFavSection: (Int) -> Unit = { targetIdx ->
        favSectionEntries.getOrNull(targetIdx)?.let { target ->
            favNavJob?.cancel()
            val hState = rowListState(target.sectionKey)
            val req = if (targetIdx == 0) contentFocusRequester else sectionEntryRequester(target.sectionKey)
            val rowVisNow = favoritesListState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
            if (rowVisNow && hState.layoutInfo.visibleItemsInfo.isNotEmpty() && runCatching { req.requestFocus() }.isSuccess) {
                pendingFavSectionIdx = null
                return@let
            }
            pendingFavSectionIdx = targetIdx
            val job = favScope.launch(start = CoroutineStart.LAZY) {
                try {
                    focusDashboardLazySection(
                        verticalListState = favoritesListState,
                        horizontalListState = hState,
                        targetColumnIndex = target.columnIndex,
                        targetRequester = req,
                    )
                } finally {
                    if (favNavJob === coroutineContext[Job]) pendingFavSectionIdx = null
                }
            }
            favNavJob = job
            job.start()
        }
    }
    val resolvedFavReturn = remember(activeReturnFocus, favSectionEntries) {
        activeReturnFocus?.let { resolveDashboardReturnTarget(it, favSectionEntries) }
    }
    LaunchedEffect(returnFocus, loading, favSectionEntries.size) {
        val pending = returnFocus ?: return@LaunchedEffect
        val target = resolveDashboardReturnTarget(pending, favSectionEntries)
        if (target == null) {
            if (!loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val focusedOk = restoreDashboardSectionReturnFocus(
            verticalListState = favoritesListState,
            horizontalListState = rowListState(target.sectionKey),
            target = target,
            returnCardFocusRequester = returnCardFocusRequester,
        )
        if (!focusedOk) {
            runCatching { contentFocusRequester.requestFocus() }
        }
        onClearActiveReturnFocus()
        onReturnFocusConsumed?.invoke()
    }
    val favPivotSpec = rememberArkPivotBringIntoViewSpec(110.dp)
    val favCompactTopSafe = rememberCompactTopSafePadding(extra = 10.dp)
    val favNavBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalBringIntoViewSpec provides favPivotSpec) {
        LazyColumn(
            state = favoritesListState,
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = if (isCompactChrome) favCompactTopSafe + 56.dp else 104.dp,
                bottom = if (isCompactChrome) 104.dp + favNavBarBottom else 56.dp,
            ),
        ) {
            itemsIndexed(favTypes, key = { _, it -> dashboardFavoriteLayoutKey(it) }) { entryPos, type ->
                val isFirst = entryPos == 0
                val sectionKey = dashboardFavoriteSectionKey(type)
                val favRowMod = Modifier.dashboardSectionVerticalNav(
                    entryPos = entryPos,
                    totalCount = favSectionEntries.size,
                    effectivePosition = {
                        if (favNavJob?.isActive == true) pendingFavSectionIdx ?: entryPos else entryPos
                    },
                    onNavigateToSection = navigateToFavSection,
                    onNavigateUpToTopBar = onNavigateUpToTopBar,
                )
                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                    FavoritesPosterRow(
                        modifier = favRowMod,
                        listState = rowListState(sectionKey),
                        firstCardFocusRequester = if (isFirst) contentFocusRequester else sectionEntryRequester(sectionKey),
                        returnFocusTargetIndex = resolvedFavReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                        returnCardFocusRequester = returnCardFocusRequester,
                        title = if (type == ItemType.EPISODE) "收藏的剧" else typeGroupLabel(type),
                        items = favGroups[type] ?: emptyList(),
                        showCardWatchIndicators = cardAppearance.showWatchIndicators,
                        showCardRatings = cardAppearance.showRatings,
                        cardGlowEnabled = cardAppearance.cardGlowEnabled,
                        cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                        onItemClick = { idx, item ->
                            onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, item.id, idx))
                            onItemClick(item)
                        },
                        onCardFocused = onBodyCardFocused,
                    )
                }
            }
        }
    }
}
