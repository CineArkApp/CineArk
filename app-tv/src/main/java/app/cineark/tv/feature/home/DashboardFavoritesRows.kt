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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.core.ui.theme.ArkSectionTitle
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.arkHorizontalKeyThrottle
import app.cineark.tv.core.ui.theme.arkHorizontalRowBoundaryTrap
import app.cineark.tv.feature.server.ItemType
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.PersonalCard
import app.cineark.tv.feature.state.PersonalFavoriteTypeRow
import app.cineark.tv.feature.state.PersonalFavoritesShelf
import app.cineark.tv.feature.state.PersonalFeed

private val MobileViewAllChipShape = RoundedCornerShape(percent = 50)

internal sealed interface FavLazyEntry {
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

internal fun buildFavoriteFlatEntries(shelf: PersonalFavoritesShelf): List<FavLazyEntry> = buildList {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FavoriteTypeRowItem(
    entry: FavLazyEntry.TypeRow,
    entryPos: Int,
    isMultiServer: Boolean,
    isCompactChrome: Boolean,
    rowLimit: Int,
    hState: LazyListState,
    entryReq: FocusRequester,
    returnTargetIdx: Int?,
    returnCardFocusRequester: FocusRequester,
    horizontalPivotSpec: BringIntoViewSpec,
    cardAppearance: DashboardCardAppearance,
    modifier: Modifier,
    onSaveReturnFocus: ((DashboardReturnFocus) -> Unit)?,
    onItemClick: (PersonalCard) -> Unit,
    onItemMoreClick: (PersonalCard) -> Unit,
    onOpenExpandedGrid: (server: MediaServer, feed: PersonalFeed, itemType: ItemType?, title: String) -> Unit,
    onBodyCardFocused: (String?) -> Unit,
    onItemFocusChanged: ((String, Boolean) -> Unit)? = null,
) {
    val dimens = LocalArkDimens.current
    val profile = LocalArkUiProfile.current
    val typeRow = entry.typeRow
    val sectionKey = entry.sectionKey
    val hasOverflow = typeRow.cards.size > rowLimit
    val visibleCards = remember(typeRow.cards, rowLimit) { typeRow.cards.take(rowLimit) }
    val entryFocusIdxState = remember(hState, visibleCards.size) {
        derivedStateOf { hState.firstVisibleItemIndex.coerceIn(0, (visibleCards.size - 1).coerceAtLeast(0)) }
    }
    var rowFocused by remember { mutableStateOf(false) }
    val gridTitle = if (isMultiServer) "${entry.serverName} · ${typeRow.title}" else typeRow.title
    val openRowAll: () -> Unit = {
        onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, DASHBOARD_RETURN_VIEW_ALL_KEY, visibleCards.size))
        onOpenExpandedGrid(entry.server, PersonalFeed.FAVORITES, typeRow.type, gridTitle)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (entry.showServerHeader) {
            PersonalServerHeaderRow(
                serverName = entry.serverName,
                showDivider = entry.showDivider,
                isCompactChrome = isCompactChrome,
            )
        }
        if (isMultiServer) {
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
                    top = if (isCompactChrome) 6.dp else dimens.rowTopPadding,
                    bottom = if (isCompactChrome) 8.dp else dimens.rowBottomPadding,
                ),
                modifier = Modifier.arkHorizontalKeyThrottle().onFocusChanged { rowFocused = it.hasFocus },
            ) {
                itemsIndexed(visibleCards, key = { _, card -> card.key }) { cardIdx, card ->
                    var itemFocused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .zIndex(if (itemFocused) 1f else 0f)
                            .onFocusChanged {
                                val nowFocused = it.hasFocus
                                itemFocused = nowFocused
                                onItemFocusChanged?.invoke(card.key, nowFocused)
                            }
                            .arkHorizontalRowBoundaryTrap(isFirst = cardIdx == 0, isLast = !hasOverflow && cardIdx == visibleCards.lastIndex),
                    ) {
                        PersonalFavoritePosterCard(
                            card = card,
                            cardWidth = dimens.portraitCardWidth,
                            rowFocused = rowFocused,
                            cardAppearance = cardAppearance,
                            cardFocusRequester = if (cardIdx == entryFocusIdxState.value) entryReq else null,
                            secondaryFocusRequester = if (cardIdx == returnTargetIdx) returnCardFocusRequester else null,
                            onClick = {
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, cardIdx))
                                onItemClick(card)
                            },
                            onMoreClick = {
                                onSaveReturnFocus?.invoke(DashboardReturnFocus(sectionKey, card.key, cardIdx))
                                onItemMoreClick(card)
                            },
                            onCardFocused = onBodyCardFocused,
                        )
                    }
                }
                if (hasOverflow) {
                    item(key = "fav_all_${entry.server.id}_${typeRow.type.name}") {
                        var tailFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .zIndex(if (tailFocused) 1f else 0f)
                                .onFocusChanged {
                                    val nowFocused = it.hasFocus
                                    tailFocused = nowFocused
                                    onItemFocusChanged?.invoke(DASHBOARD_RETURN_VIEW_ALL_KEY, nowFocused)
                                }
                                .arkHorizontalRowBoundaryTrap(isFirst = visibleCards.isEmpty(), isLast = true),
                        ) {
                            PersonalViewAllCard(
                                label = "全部 ›",
                                countLabel = "共 ${typeRow.cards.size} 部",
                                isPortrait = true,
                                rowFocused = rowFocused,
                                cardGlowEnabled = cardAppearance.cardGlowEnabled,
                                cardBorderBreathingEnabled = cardAppearance.cardBorderBreathingEnabled,
                                cardFocusRequester = if (returnTargetIdx == visibleCards.size) returnCardFocusRequester else null,
                                onClick = openRowAll,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 多服务器收藏组内的子类型标题（如「电影」「剧集」），纯文本零计数，手机端溢出时右侧提供「全部 ›」。 */
@Composable
internal fun FavoriteTypeSubHeader(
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
                top = 4.dp,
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
