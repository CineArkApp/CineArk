package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalFeed
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 「收藏」标签页：
 * - 零顶部筛选条、零类型胶囊、零海报左上角服务器角标、零标题数字计数。
 * - 多服务器模式：按服务器垂直分组（当前服置顶，空在线服自动隐藏；纯文本服务器名标题 + 细分割线；超时服显示「连接超时」+「重试」），
 *   每服内清晰拆分为「电影」「剧集」等 2:3 海报横行；超长行（TV >12 / 手机 >8）末尾追加暖玻璃「全部」卡进全屏多列海报网格。
 * - 单服务器模式：直接原生呈现「电影」「剧集」海报横行（不套服务器标题），同样支持末尾「全部」卡。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardFavoritesList(
    shelf: PersonalFavoritesShelf,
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
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onRetryServer: (String) -> Unit,
    onOpenExpandedGrid: (server: MediaServer, feed: PersonalFeed, itemType: ItemType?, title: String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onNavigateUpToTopBar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val favScope = rememberCoroutineScope()
    var favNavJob by remember { mutableStateOf<Job?>(null) }
    var pendingFavSectionIdx by remember { mutableStateOf<Int?>(null) }
    val top = if (isCompactChrome) rememberCompactTopSafePadding(extra = 10.dp) + 56.dp else 86.dp
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPad = if (isCompactChrome) 104.dp + navBarBottom else 56.dp
    val rowLimit = if (isCompactChrome) PERSONAL_FAVORITES_MOBILE_ROW_LIMIT else PERSONAL_FAVORITES_TV_ROW_LIMIT

    val flatEntries = remember(shelf.sections, shelf.isMultiServer) { buildFavoriteFlatEntries(shelf) }

    if (flatEntries.isEmpty()) {
        LaunchedEffect(returnFocus, shelf.loading) {
            if (!shelf.loading && returnFocus != null) {
                onNavigateUpToTopBar()
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(
            modifier = modifier.fillMaxSize().padding(top = top, bottom = bottomPad),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (shelf.loading) "正在加载…" else "暂无收藏",
                style = MaterialTheme.typography.bodyLarge,
                color = ArkTextSecondary,
            )
        }
        return
    }

    if (!shelf.isMultiServer && flatEntries.size == 1 && flatEntries.first() is FavLazyEntry.FailedServer) {
        val failed = flatEntries.first() as FavLazyEntry.FailedServer
        LaunchedEffect(returnFocus, shelf.loading) {
            if (!shelf.loading && returnFocus != null) {
                runCatching { contentFocusRequester.requestFocus() }
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(top = top, bottom = bottomPad)
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                        onNavigateUpToTopBar(); true
                    } else false
                },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text = personalSectionErrorText(failed.errorMessage), style = MaterialTheme.typography.bodyLarge, color = ArkTextSecondary)
                PersonalFrostedRetryButton(
                    retrying = failed.retrying,
                    focusRequester = contentFocusRequester,
                    onClick = { onRetryServer(failed.server.id) },
                )
            }
        }
        return
    }

    val favSectionEntries = remember(flatEntries, rowLimit) {
        flatEntries.mapIndexed { index, entry ->
            when (entry) {
                is FavLazyEntry.FailedServer -> DashboardSectionEntry(entry.sectionKey, index, emptyList(), false)
                is FavLazyEntry.TypeRow -> DashboardSectionEntry(
                    sectionKey = entry.sectionKey,
                    columnIndex = index,
                    itemKeys = entry.typeRow.cards.take(rowLimit).map { it.key },
                    hasViewAllTail = entry.typeRow.cards.size > rowLimit,
                )
            }
        }
    }

    val navigateToFavSection: (Int) -> Unit = navigate@{ targetIdx ->
        val target = favSectionEntries.getOrNull(targetIdx) ?: return@navigate
        val entry = flatEntries.getOrNull(targetIdx) ?: return@navigate
        favNavJob?.cancel()
        val hState = if (entry is FavLazyEntry.FailedServer) null else rowListState(target.sectionKey)
        val req = if (targetIdx == 0) contentFocusRequester else sectionEntryRequester(target.sectionKey)
        val rowVisNow = favoritesListState.layoutInfo.visibleItemsInfo.any { it.index == target.columnIndex }
        val hReady = hState == null || hState.layoutInfo.visibleItemsInfo.isNotEmpty()
        if (rowVisNow && hReady && runCatching { req.requestFocus() }.isSuccess) {
            pendingFavSectionIdx = null
            return@navigate
        }
        pendingFavSectionIdx = targetIdx
        val job = favScope.launch(start = CoroutineStart.LAZY) {
            try {
                focusPersonalVerticalSection(favoritesListState, hState, target.columnIndex, req)
            } finally {
                if (favNavJob === coroutineContext[Job]) pendingFavSectionIdx = null
            }
        }
        favNavJob = job
        job.start()
    }

    var listFocused by remember { mutableStateOf(false) }
    var focusedCardTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val latestListFocused by rememberUpdatedState(listFocused)
    val latestFocusedCardTarget by rememberUpdatedState(focusedCardTarget)
    val resolvedFavReturn = remember(activeReturnFocus, favSectionEntries) {
        activeReturnFocus?.let { resolveDashboardReturnTarget(it, favSectionEntries) }
    }
    LaunchedEffect(returnFocus, shelf.loading, favSectionEntries) {
        val pending = returnFocus ?: return@LaunchedEffect
        if (shelf.loading && favSectionEntries.none { pending.itemKey in it.itemKeys || it.sectionKey == pending.sectionKey }) {
            return@LaunchedEffect
        }
        val target = resolveDashboardReturnTarget(pending, favSectionEntries)
        if (target == null) {
            if (!shelf.loading) {
                onClearActiveReturnFocus()
                onReturnFocusConsumed?.invoke()
            }
            return@LaunchedEffect
        }
        val desiredItemKey = resolveDashboardReturnItemKey(target, favSectionEntries)
        val focusedOk = restoreDashboardSectionReturnFocus(
            verticalListState = favoritesListState,
            horizontalListState = rowListState(target.sectionKey),
            target = target,
            returnCardFocusRequester = returnCardFocusRequester,
            isTargetFocused = {
                latestListFocused &&
                    (desiredItemKey == null || latestFocusedCardTarget == (target.sectionKey to desiredItemKey))
            },
        )
        if (!focusedOk) {
            onClearActiveReturnFocus()
            runCatching { contentFocusRequester.requestFocus() }
        }
        onReturnFocusConsumed?.invoke()
    }

    // 多服收藏卡片上方有分割线(16.8dp)+服务器标题(30dp)+子类型标题(28dp)+行顶留白(24dp)≈98.8dp；单服有标题+留白≈62dp。
    val favPivotSpec = rememberArkPivotBringIntoViewSpec(if (shelf.isMultiServer) 108.dp else 72.dp)
    CompositionLocalProvider(LocalBringIntoViewSpec provides favPivotSpec) {
        LazyColumn(
            state = favoritesListState,
            modifier = modifier.fillMaxSize().padding(top = top).onFocusChanged {
                listFocused = it.hasFocus
                if (!it.hasFocus) focusedCardTarget = null
            },
            contentPadding = PaddingValues(bottom = bottomPad),
        ) {
            itemsIndexed(flatEntries, key = { _, entry -> entry.layoutKey }) { entryPos, entry ->
                val sectionKey = entry.sectionKey
                val entryReq = if (entryPos == 0) contentFocusRequester else sectionEntryRequester(sectionKey)
                val favRowMod = Modifier.dashboardSectionVerticalNav(
                    entryPos = entryPos,
                    totalCount = favSectionEntries.size,
                    effectivePosition = { if (favNavJob?.isActive == true) pendingFavSectionIdx ?: entryPos else entryPos },
                    onNavigateToSection = navigateToFavSection,
                    onNavigateUpToTopBar = onNavigateUpToTopBar,
                )
                when (entry) {
                    is FavLazyEntry.FailedServer -> PersonalServerHeaderRow(
                        serverName = entry.serverName,
                        showDivider = entry.showDivider,
                        isCompactChrome = isCompactChrome,
                        isError = true,
                        errorMessage = entry.errorMessage,
                        retrying = entry.retrying,
                        retryFocusRequester = entryReq,
                        onRetry = { onRetryServer(entry.server.id) },
                        modifier = favRowMod,
                    )
                    is FavLazyEntry.TypeRow -> FavoriteTypeRowItem(
                        entry = entry,
                        entryPos = entryPos,
                        isMultiServer = shelf.isMultiServer,
                        isCompactChrome = isCompactChrome,
                        rowLimit = rowLimit,
                        hState = rowListState(sectionKey),
                        entryReq = entryReq,
                        returnTargetIdx = resolvedFavReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex,
                        returnCardFocusRequester = returnCardFocusRequester,
                        horizontalPivotSpec = horizontalPivotSpec,
                        cardAppearance = cardAppearance,
                        modifier = favRowMod,
                        onSaveReturnFocus = onSaveReturnFocus,
                        onItemClick = onItemClick,
                        onItemMoreClick = onItemMoreClick,
                        onOpenExpandedGrid = onOpenExpandedGrid,
                        onBodyCardFocused = onBodyCardFocused,
                        onItemFocusChanged = { itemKey, nowFocused ->
                            val pair = sectionKey to itemKey
                            if (nowFocused) focusedCardTarget = pair
                            else if (focusedCardTarget == pair) focusedCardTarget = null
                        },
                    )
                }
            }
        }
    }
}
