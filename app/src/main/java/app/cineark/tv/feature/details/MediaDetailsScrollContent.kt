package app.cineark.tv.feature.details

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.Trailer
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.isDetailFavorite

/**
 * 媒体详情主滚动区：
 * CRITICAL: `LocalBringIntoViewSpec` 必须严格仅包裹本主列表 `Column`，绝不能包裹外层或 `MediaDetailsPanelHost`。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun MediaDetailsScrollContent(
    profile: ArkUiProfile,
    scrollState: ScrollState,
    verticalKeepInBoundsSpec: BringIntoViewSpec,
    hasSideOverlay: Boolean,
    pendingOverlayReturnFocus: FocusRequester?,
    detailsState: DetailsUiState,
    activeServer: MediaServer?,
    favorites: List<LibraryItem>,
    item: LibraryItem?,
    md: AggregatedMetadata?,
    backdrop: String?,
    displayTitle: String,
    eyebrowText: String?,
    ratingBadges: List<RatingBadgeModel>,
    metaTextLine: String,
    overview: String?,
    mediaOwner: LibraryItem?,
    activeVersion: MediaVersion?,
    activeAudio: MediaAudioTrack?,
    hasMultiVersion: Boolean,
    hasMultiAudio: Boolean,
    currentWatchingEpisode: LibraryItem?,
    showCrossServerPanel: Boolean,
    isCompactMobile: Boolean,
    sideMargin: Dp,
    playFocus: FocusRequester,
    versionCapsuleFocus: FocusRequester,
    audioCapsuleFocus: FocusRequester,
    crossServerButtonFocus: FocusRequester,
    overviewBoxFocus: FocusRequester,
    episodeEntryFocus: FocusRequester,
    menuReturnEpisodeFocus: FocusRequester,
    lastMenuEpisodeId: String?,
    episodeViewMode: EpisodeViewMode,
    episodeRowFocused: Boolean,
    unpinLeftFocus: Boolean,
    showCardWatchIndicators: Boolean,
    showCardRatings: Boolean,
    cardGlowEnabled: Boolean,
    cardBorderBreathingEnabled: Boolean,
    onHeroFocusChanged: (Boolean) -> Unit,
    onOpenOverviewReader: () -> Unit,
    onOpenVersionPanel: () -> Unit,
    onOpenAudioPanel: () -> Unit,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onOpenCrossServer: () -> Unit,
    onJumpDownToEpisodes: () -> Unit,
    onJumpUpToHeroPlay: () -> Unit,
    onSelectSeason: (String) -> Unit,
    onEpisodeViewModeChange: (EpisodeViewMode) -> Unit,
    onPlayEpisode: (LibraryItem) -> Unit,
    onLongClickEpisode: (LibraryItem) -> Unit,
    onEpisodeRowFocusChanged: (Boolean) -> Unit,
    onEpisodeSectionPositioned: (Int) -> Unit,
    onPersonClick: (CastMember) -> Unit,
    onTrailerClick: (Trailer) -> Unit,
    onPlayExternal: (String) -> Unit,
    onSimilarClick: (LibraryItem) -> Unit,
) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalKeepInBoundsSpec) {
        Column(
            Modifier
                .fillMaxSize()
                .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                .focusProperties {
                    enter = {
                        when {
                            hasSideOverlay -> FocusRequester.Cancel
                            pendingOverlayReturnFocus != null -> pendingOverlayReturnFocus
                            else -> FocusRequester.Default
                        }
                    }
                }
                .focusGroup()
                .verticalScroll(scrollState),
        ) {
            val isFavorite = item?.let { detailsState.isDetailFavorite(it, activeServer, favorites) } ?: false
            val isPlayed = item?.userDataPlayed == true

            DetailsHeroSection(
                item = item, md = md, displayTitle = displayTitle, eyebrowText = eyebrowText,
                ratingBadges = ratingBadges, metaTextLine = metaTextLine, overview = overview,
                mediaOwner = mediaOwner, activeVersion = activeVersion, activeAudio = activeAudio,
                hasMultiVersion = hasMultiVersion, hasMultiAudio = hasMultiAudio,
                currentWatchingEpisode = currentWatchingEpisode,
                detailsPreviewEpisode = detailsState.detailsPreviewEpisode,
                hasEpisodes = detailsState.episodes.isNotEmpty(),
                isFavorite = isFavorite, isPlayed = isPlayed,
                showCrossServerPanel = showCrossServerPanel,
                isCompactMobile = isCompactMobile, sideMargin = sideMargin,
                playFocus = playFocus, versionCapsuleFocus = versionCapsuleFocus,
                audioCapsuleFocus = audioCapsuleFocus, crossServerButtonFocus = crossServerButtonFocus,
                overviewBoxFocus = overviewBoxFocus,
                onHeroFocusChanged = onHeroFocusChanged,
                onOpenOverviewReader = onOpenOverviewReader,
                onOpenVersionPanel = onOpenVersionPanel,
                onOpenAudioPanel = onOpenAudioPanel,
                onPlay = onPlay, onToggleFavorite = onToggleFavorite, onTogglePlayed = onTogglePlayed,
                onOpenCrossServer = onOpenCrossServer, onJumpDownToEpisodes = onJumpDownToEpisodes,
                crossServerOriginLabel = formatDetailsCrossServerOriginLabel(detailsState.detailServer, activeServer),
            )

            if (detailsState.episodes.isNotEmpty() || detailsState.seasons.isNotEmpty()) {
                SegmentedEpisodePicker(
                    episodes = detailsState.episodes,
                    currentItemId = currentWatchingEpisode?.id ?: item?.id,
                    seasons = detailsState.seasons,
                    selectedSeasonId = detailsState.selectedSeasonId,
                    onSelectSeason = onSelectSeason,
                    viewMode = episodeViewMode,
                    onViewModeChange = onEpisodeViewModeChange,
                    onSelectEpisode = onPlayEpisode,
                    onLongClickEpisode = onLongClickEpisode,
                    horizontalPadding = sideMargin,
                    badgeTextForCurrent = "当前在看",
                    hintText = if (profile.isTv && episodeRowFocused) "长按确定更多选项" else null,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    compactDrawerStyle = false,
                    externalEntryFocusRequester = episodeEntryFocus,
                    returnFocusItemId = lastMenuEpisodeId,
                    returnFocusRequester = menuReturnEpisodeFocus,
                    onMoveUpOut = onJumpUpToHeroPlay,
                    onUserFocusChanged = onEpisodeRowFocusChanged,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .onGloballyPositioned { onEpisodeSectionPositioned(it.positionInParent().y.toInt()) },
                )
            }

            val cast = remember(md?.cast, item?.castMembers) {
                md?.cast?.takeIf { it.isNotEmpty() } ?: item?.castMembers.orEmpty()
            }
            if (cast.isNotEmpty()) {
                DetailsCastRow(
                    cast = cast, onPersonClick = onPersonClick, sideMargin = sideMargin,
                    cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus, modifier = Modifier.padding(top = 14.dp),
                )
            }

            val trailerItems = remember(detailsState.externalVideos, md?.trailers, backdrop) {
                buildDetailsTrailerItems(
                    externalVideos = detailsState.externalVideos,
                    trailers = md?.trailers.orEmpty(),
                    fallbackBackdropUrl = backdrop,
                )
            }
            if (trailerItems.isNotEmpty()) {
                DetailsTrailerRow(
                    items = trailerItems, onTrailerClick = onTrailerClick, onPlayExternal = onPlayExternal,
                    sideMargin = sideMargin, cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus, modifier = Modifier.padding(top = 14.dp),
                )
            }

            if (detailsState.similarItems.isNotEmpty()) {
                DetailsSimilarRow(
                    items = detailsState.similarItems, onClick = onSimilarClick, sideMargin = sideMargin,
                    showCardWatchIndicators = showCardWatchIndicators, showCardRatings = showCardRatings,
                    cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus, modifier = Modifier.padding(top = 10.dp),
                )
            }

            Spacer(
                Modifier
                    .then(if (!profile.isTv) Modifier.navigationBarsPadding() else Modifier)
                    .height(48.dp),
            )
        }
    }
}
