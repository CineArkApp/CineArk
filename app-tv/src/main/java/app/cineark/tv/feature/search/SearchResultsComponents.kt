package app.cineark.tv.feature.search

import app.cineark.tv.core.ui.adaptive.LocalArkDimens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer

internal data class SearchPosterCardModel(
    val key: String,
    val title: String,
    val subtitle: String?,
    val imageUrl: String?,
    val rating: Double?,
    val played: Boolean = false,
    val unplayedCount: Int? = null,
    val showWatchBadge: Boolean = false,
    val server: MediaServer? = null,
    val libraryItem: LibraryItem? = null,
    val searchHit: TmdbProvider.SearchHit? = null,
)

/** 搜索页顶栏按钮返回焦点分区键（用于从设置页或账号抽屉返回时精确归位）。 */
internal const val SEARCH_RETURN_TOPBAR_ROW_KEY = "__topbar__"

/** 搜索结果返回焦点目标：记录点击时所在分类行与卡片唯一键。 */
data class SearchReturnFocus(
    val rowKey: String,
    val cardKey: String,
    val fallbackIndex: Int = 0,
)

internal data class SearchPosterRowModel(
    val key: String,
    val title: String,
    val cards: List<SearchPosterCardModel>,
)

internal fun LibraryItem.toSearchCardModel(server: MediaServer?): SearchPosterCardModel = SearchPosterCardModel(
    key = "${server?.id ?: "local"}:$id",
    title = cardTitleText(),
    subtitle = cardSubtitleText(),
    imageUrl = imageTag,
    rating = communityRating,
    played = userDataPlayed,
    unplayedCount = unplayedItemCount,
    showWatchBadge = true,
    server = server,
    libraryItem = this,
)

internal fun TmdbProvider.SearchHit.toSearchCardModel(): SearchPosterCardModel = SearchPosterCardModel(
    key = "ext:$mediaType:$id:$title",
    title = title,
    subtitle = year?.toString(),
    imageUrl = posterUrl,
    rating = tmdbRating,
    showWatchBadge = false,
    searchHit = this,
)

internal val SearchRowTopPadding = 6.dp
internal val SearchRowBottomPadding = 18.dp

/** 统一懒加载 2:3 搜索海报书架行（合并站内与外部推荐渲染，支持左枢轴固定焦点与返回精准回焦）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchPosterBookshelfRow(
    title: String,
    cards: List<SearchPosterCardModel>,
    modifier: Modifier = Modifier,
    showCardServerBadge: Boolean = false,
    onCardClick: (Int, SearchPosterCardModel) -> Unit,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocus: FocusRequester? = null,
    returnFocusTargetIndex: Int? = null,
    returnCardFocusRequester: FocusRequester? = null,
    onCardFocused: ((String) -> Unit)? = null,
    onCardFocusChanged: ((String, Boolean) -> Unit)? = null,
) {
    val dimens = LocalArkDimens.current
    val searchPivot = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = dimens.pageMarginHorizontal,
        keepWithinBounds = unpinLeftFocus,
        boundsPaddingDp = dimens.pageMarginHorizontal,
    )
    ArkMediaBookshelfRow(
        title = title,
        items = cards,
        itemKey = { it.key },
        modifier = modifier,
        spacing = dimens.portraitSpacing,
        topPadding = SearchRowTopPadding,
        rowTopPadding = dimens.portraitRowTopPadding,
        rowBottomPadding = SearchRowBottomPadding,
        listState = listState,
        pivotSpec = searchPivot,
        firstCardFocusRequester = firstCardFocus,
        returnFocusTargetIndex = returnFocusTargetIndex,
        returnCardFocusRequester = returnCardFocusRequester,
    ) { idx, card, rowFocused, entryReq, returnReq ->
        val serverBadgeName = if (showCardServerBadge) {
            card.server?.let { it.name.ifBlank { it.type.name } }
        } else null
        ArkMediaCard(
            title = card.title,
            subtitle = card.subtitle,
            imageUrl = card.imageUrl,
            aspectRatio = 2f / 3f,
            cardWidth = dimens.portraitCardWidth,
            placeholderColor = CardIdleBg,
            optimizeMaxWidth = 400,
            played = card.played,
            unplayedCount = card.unplayedCount,
            rating = card.rating,
            showWatchIndicators = card.showWatchBadge && showCardWatchIndicators,
            showRatings = showCardRatings,
            rowFocused = rowFocused,
            alwaysShowCaption = true,
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            secondaryFocusRequester = returnReq,
            onClick = { onCardClick(idx, card) },
            modifier = Modifier.onFocusChanged {
                val nowFocused = it.isFocused || it.hasFocus
                if (nowFocused) onCardFocused?.invoke(card.key)
                onCardFocusChanged?.invoke(card.key, nowFocused)
            },
            overlayContent = if (serverBadgeName != null) {
                {
                    SearchCardServerBadge(
                        serverName = serverBadgeName,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    )
                }
            } else null,
        )
    }
}
