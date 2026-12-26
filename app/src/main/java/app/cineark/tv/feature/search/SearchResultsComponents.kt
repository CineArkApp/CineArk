package app.cineark.tv.feature.search

import app.cineark.tv.core.ui.adaptive.LocalArkDimens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.theme.ArkMediaBookshelfRow
import app.cineark.tv.core.ui.theme.ArkMediaCard
import app.cineark.tv.core.ui.theme.CardIdleBg
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.metadata.providers.TmdbProvider
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.library.placeholderColor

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

/** 统一懒加载 2:3 搜索海报书架行（合并站内与外部推荐渲染，支持左枢轴固定焦点）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchPosterBookshelfRow(
    title: String,
    cards: List<SearchPosterCardModel>,
    showCardServerBadge: Boolean = false,
    onCardClick: (SearchPosterCardModel) -> Unit,
    showCardWatchIndicators: Boolean = true,
    showCardRatings: Boolean = true,
    cardGlowEnabled: Boolean = true,
    cardBorderBreathingEnabled: Boolean = true,
    unpinLeftFocus: Boolean = false,
    firstCardFocus: FocusRequester? = null,
    modifier: Modifier = Modifier,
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
        topPadding = 6.dp,
        pivotSpec = searchPivot,
        firstCardFocusRequester = firstCardFocus,
    ) { _, card, rowFocused, entryReq, _ ->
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
            cardGlowEnabled = cardGlowEnabled,
            cardBorderBreathingEnabled = cardBorderBreathingEnabled,
            cardFocusRequester = entryReq,
            onClick = { onCardClick(card) },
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
