package app.cineark.tv.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaServer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import app.cineark.tv.feature.state.PersonalFeed
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFavoriteTypeRow
import app.cineark.tv.feature.state.PersonalFavoritesShelf

private val MobileViewAllChipShape = RoundedCornerShape(percent = 50)

private sealed interface FavLazyEntry {
    val sectionKey: String
    val layoutKey: String

    data class FailedServer(
        override val sectionKey: String,
        override val layoutKey: String,
        val server: MediaServer,
        val serverName: String,
        val errorMessage: String?,
        val retrying: Boolean,
        val showDivider: Boolean,
    ) : FavLazyEntry

    data class TypeRow(
        override val sectionKey: String,
        override val layoutKey: String,
        val server: MediaServer,
        val serverName: String,
        val showServerHeader: Boolean,
        val showDivider: Boolean,
        val typeRow: PersonalFavoriteTypeRow,
    ) : FavLazyEntry
}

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
    val dimens = LocalArkDimens.current
    val profile = LocalArkUiProfile.current
    var favNavJob by remember { mutableStateOf<Job?>(null) }
    var pendingFavSectionIdx by remember { mutableStateOf<Int?>(null) }
    val top = if (isCompactChrome) rememberCompactTopSafePadding(extra = 10.dp) + 56.dp else 94.dp
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPad = if (isCompactChrome) 104.dp + navBarBottom else 56.dp
    val rowLimit = if (isCompactChrome) PERSONAL_FAVORITES_MOBILE_ROW_LIMIT else PERSONAL_FAVORITES_TV_ROW_LIMIT

    val flatEntries = remember(shelf.sections, shelf.isMultiServer) {
        buildList {
            shelf.sections.forEachIndexed { secIdx, sec ->
                val serverName = personalServerDisplayName(sec.server, sec.rows.flatMap { it.cards })
                if (sec.isError) {
                    val key = "fav_err_${sec.server.id}"
                    add(
                        FavLazyEntry.FailedServer(
                            sectionKey = key,
                            layoutKey = key,
                            server = sec.server,
                            serverName = serverName,
                            errorMessage = sec.errorMessage,
                            retrying = sec.retrying,
                            showDivider = shelf.isMultiServer && secIdx > 0,
                        ),
                    )
                } else {
                    sec.rows.forEachIndexed { rowIdx, typeRow ->
                        val sectionKey = if (shelf.isMultiServer) {
                            "fav_${sec.server.id}_${typeRow.type.name}"
                        } else {
                            dashboardFavoriteSectionKey(typeRow.type)
                        }
                        val layoutKey = if (shelf.isMultiServer) {
                            sectionKey
                        } else {
                            dashboardFavoriteLayoutKey(typeRow.type)
                        }
                        add(
                            FavLazyEntry.TypeRow(
                                sectionKey = sectionKey,
                                layoutKey = layoutKey,
                                server = sec.server,
                                serverName = serverName,
                                showServerHeader = shelf.isMultiServer && rowIdx == 0,
                                showDivider = shelf.isMultiServer && secIdx > 0 && rowIdx == 0,
                                typeRow = typeRow,
                            ),
                        )
                    }
                }
            }
        }
    }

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

    // 单服且仅有失败项时展示简洁的「连接超时」+「重试」。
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
                        onNavigateUpToTopBar()
                        true
                    } else false
                },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = personalSectionErrorText(failed.errorMessage),
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArkTextSecondary,
                )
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
                is FavLazyEntry.FailedServer -> DashboardSectionEntry(
                    sectionKey = entry.sectionKey,
                    columnIndex = index,
                    itemKeys = emptyList(),
                    hasViewAllTail = false,
                )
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

    val favPivotSpec = rememberArkPivotBringIntoViewSpec(38.dp)
    CompositionLocalProvider(LocalBringIntoViewSpec provides favPivotSpec) {
        LazyColumn(
            state = favoritesListState,
            modifier = modifier.fillMaxSize().padding(top = top),
            contentPadding = PaddingValues(bottom = bottomPad),
        ) {
            itemsIndexed(flatEntries, key = { _, entry -> entry.layoutKey }) { entryPos, entry ->
                val isFirst = entryPos == 0
                val sectionKey = entry.sectionKey
                val entryReq = if (isFirst) contentFocusRequester else sectionEntryRequester(sectionKey)
                val favRowMod = Modifier.dashboardSectionVerticalNav(
                    entryPos = entryPos,
                    totalCount = favSectionEntries.size,
                    effectivePosition = {
                        if (favNavJob?.isActive == true) pendingFavSectionIdx ?: entryPos else entryPos
                    },
                    onNavigateToSection = navigateToFavSection,
                    onNavigateUpToTopBar = onNavigateUpToTopBar,
                )
                when (entry) {
                    is FavLazyEntry.FailedServer -> {
                        PersonalServerHeaderRow(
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
                    }
                    is FavLazyEntry.TypeRow -> {
                        val typeRow = entry.typeRow
                        val hasOverflow = typeRow.cards.size > rowLimit
                        val visibleCards = remember(typeRow.cards, rowLimit) { typeRow.cards.take(rowLimit) }
                        val hState = rowListState(sectionKey)
                        val returnTargetIdx = resolvedFavReturn?.takeIf { it.sectionKey == sectionKey }?.itemIndex
                        val entryFocusIdxState = remember(hState, visibleCards.size) {
                            derivedStateOf {
                                hState.firstVisibleItemIndex.coerceIn(0, (visibleCards.size - 1).coerceAtLeast(0))
                            }
                        }
                        var rowFocused by remember { mutableStateOf(false) }
                        val gridTitle = if (shelf.isMultiServer) {
                            "${entry.serverName} · ${typeRow.title}"
                        } else {
                            typeRow.title
                        }
                        val openRowAll: () -> Unit = {
                            onSaveReturnFocus?.invoke(
                                DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, visibleCards.size),
                            )
                            onOpenExpandedGrid(entry.server, PersonalFeed.FAVORITES, typeRow.type, gridTitle)
                        }

                        Column(modifier = favRowMod.fillMaxWidth()) {
                            if (entry.showServerHeader) {
                                PersonalServerHeaderRow(
                                    serverName = entry.serverName,
                                    showDivider = entry.showDivider,
                                    isCompactChrome = isCompactChrome,
                                )
                            }
                            if (shelf.isMultiServer) {
                                FavoriteTypeSubHeader(
                                    title = typeRow.title,
                                    rowFocused = if (profile.useFocusZoom) rowFocused else true,
                                    isCompactChrome = isCompactChrome,
                                    showMobileViewAll = isCompactChrome && hasOverflow,
                                    onViewAll = openRowAll,
                                )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = dimens.pageMarginHorizontal,
                                            end = dimens.pageMarginHorizontal,
                                            top = if (entryPos == 0) 4.dp else 10.dp,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    ArkSectionTitle(
                                        title = typeRow.title,
                                        rowFocused = if (profile.useFocusZoom) rowFocused else true,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isCompactChrome && hasOverflow) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "全部 ›",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Medium,
                                            color = CineArkGoldLight.copy(alpha = 0.90f),
                                            modifier = Modifier
                                                .clip(MobileViewAllChipShape)
                                                .arkInteractive(onClick = openRowAll)
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalPivotSpec) {
                                LazyRow(
                                    state = hState,
                                    horizontalArrangement = Arrangement.spacedBy(dimens.portraitSpacing),
                                    contentPadding = PaddingValues(
                                        start = dimens.pageMarginHorizontal,
                                        end = dimens.pageMarginHorizontal,
                                        top = if (isCompactChrome) 6.dp else dimens.rowTopPadding * 0.72f,
                                        bottom = if (isCompactChrome) 8.dp else dimens.rowBottomPadding * 0.78f,
                                    ),
                                    modifier = Modifier
                                        .arkHorizontalKeyThrottle()
                                        .onFocusChanged { rowFocused = it.hasFocus },
                                ) {
                                    itemsIndexed(visibleCards, key = { _, card -> card.key }) { cardIdx, card ->
                                        val cardEntryReq = if (cardIdx == entryFocusIdxState.value) entryReq else null
                                        val cardReturnReq = if (cardIdx == returnTargetIdx) returnCardFocusRequester else null
                                        val isFirstCard = cardIdx == 0
                                        val isLastCard = !hasOverflow && cardIdx == visibleCards.lastIndex
                                        var itemFocused by remember { mutableStateOf(false) }
                                        Box(
                                            modifier = Modifier
                                                .zIndex(if (itemFocused) 1f else 0f)
                                                .onFocusChanged { itemFocused = it.hasFocus }
                                                .arkHorizontalRowBoundaryTrap(isFirst = isFirstCard, isLast = isLastCard),
                                        ) {
                                            PersonalFavoritePosterCard(
                                                card = card,
                                                cardWidth = dimens.portraitCardWidth,
                                                rowFocused = rowFocused,
                                                cardAppearance = cardAppearance,
                                                cardFocusRequester = cardEntryReq,
                                                secondaryFocusRequester = cardReturnReq,
                                                onClick = {
                                                    onSaveReturnFocus?.invoke(
                                                        DashboardReturnFocus(sectionKey, card.key, cardIdx),
                                                    )
                                                    onItemClick(card)
                                                },
                                                onMoreClick = {
                                                    onSaveReturnFocus?.invoke(
                                                        DashboardReturnFocus(sectionKey, card.key, cardIdx),
                                                    )
                                                    onItemMoreClick(card)
                                                },
                                                onCardFocused = onBodyCardFocused,
                                            )
                                        }
                                    }
                                    if (hasOverflow) {
                                        item(key = "fav_all_${entry.server.id}_${typeRow.type.name}") {
                                            val tailReturnReq = if (returnTargetIdx == visibleCards.size) {
                                                returnCardFocusRequester
                                            } else null
                                            var tailFocused by remember { mutableStateOf(false) }
                                            Box(
                                                modifier = Modifier
                                                    .zIndex(if (tailFocused) 1f else 0f)
                                                    .onFocusChanged { tailFocused = it.hasFocus }
                                                    .arkHorizontalRowBoundaryTrap(
                                                        isFirst = visibleCards.isEmpty(),
                                                        isLast = true,
                                                    ),
                                            ) {
                                                PersonalViewAllCard(
                                                    label = "全部 ›",
                                                    countLabel = "共 ${typeRow.cards.size} 部",
                                                    isPortrait = true,
                                                    rowFocused = rowFocused,
                                                    cardGlowEnabled = cardAppearance.cardGlowEnabled,
                                                    cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                                                    cardFocusRequester = tailReturnReq,
                                                    onClick = openRowAll,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 多服务器收藏组内的子类型标题（如「电影」「剧集」），纯文本零计数，手机端溢出时右侧提供「全部 ›」。 */
@Composable
private fun FavoriteTypeSubHeader(
    title: String,
    rowFocused: Boolean,
    isCompactChrome: Boolean,
    showMobileViewAll: Boolean,
    onViewAll: () -> Unit,
) {
    val margin = LocalArkDimens.current.pageMarginHorizontal
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = margin,
                end = margin,
                top = if (isCompactChrome) 4.dp else 6.dp,
                bottom = 2.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = if (isCompactChrome) 14.sp else 16.sp,
                lineHeight = if (isCompactChrome) 18.sp else 22.sp,
            ),
            fontWeight = if (rowFocused) FontWeight.SemiBold else FontWeight.Medium,
            color = if (rowFocused) ArkTextPrimary else ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showMobileViewAll) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "全部 ›",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = CineArkGoldLight.copy(alpha = 0.90f),
                modifier = Modifier
                    .clip(MobileViewAllChipShape)
                    .arkInteractive(onClick = onViewAll)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
