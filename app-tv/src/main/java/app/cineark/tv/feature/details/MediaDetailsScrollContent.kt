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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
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
import app.cineark.tv.core.ui.theme.OverlayReturnFocusGate
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.CastMember
import app.cineark.tv.feature.metadata.Trailer
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.state.isDetailFavorite

@Immutable
internal data class DetailsScrollData(
    val detailsState: DetailsUiState,
    val activeServer: MediaServer?,
    val favorites: List<LibraryItem>,
    val item: LibraryItem?,
    val md: AggregatedMetadata?,
    val backdrop: String?,
    val displayTitle: String,
    val eyebrowText: String?,
    val ratingBadges: List<RatingBadgeModel>,
    val metaTextLine: String,
    val overview: String?,
    val mediaOwner: LibraryItem?,
    val activeVersion: MediaVersion?,
    val activeAudio: MediaAudioTrack?,
    val hasExplicitAudioSelection: Boolean = false,
    val hasMultiVersion: Boolean,
    val hasMultiAudio: Boolean,
    val currentWatchingEpisode: LibraryItem?,
    val showCrossServerPanel: Boolean,
    val isCompactMobile: Boolean,
    val sideMargin: Dp,
    val episodeViewMode: EpisodeViewMode,
    val episodeDescending: Boolean = false,
    val showCardWatchIndicators: Boolean,
    val showCardRatings: Boolean,
    val cardGlowEnabled: Boolean,
    val cardBorderBreathingEnabled: Boolean,
)

@Stable
internal data class DetailsScrollFocusState(
    val hasSideOverlay: Boolean,
    val overlayReturnGate: OverlayReturnFocusGate,
    val awaitingInitialPlayFocus: Boolean,
    val playFocus: TrackedFocusRequester,
    val specRowFocus: TrackedFocusRequester,
    val versionCapsuleFocus: TrackedFocusRequester,
    val audioCapsuleFocus: TrackedFocusRequester,
    val crossServerButtonFocus: TrackedFocusRequester,
    val overviewBoxFocus: TrackedFocusRequester,
    val seasonTriggerFocus: TrackedFocusRequester,
    val episodeEntryFocus: TrackedFocusRequester,
    val menuReturnEpisodeFocus: TrackedFocusRequester,
    val lastMenuEpisodeId: String?,
    val episodeRowFocused: Boolean,
    val episodePassingUp: Boolean,
    val castListState: LazyListState,
    val trailerListState: LazyListState,
    val similarListState: LazyListState,
    val castReturnTargetIdx: Int?,
    val trailerReturnTargetIdx: Int?,
    val similarReturnTargetIdx: Int?,
    val returnRowFocusRequester: FocusRequester,
    val unpinLeftFocus: Boolean,
)

@Immutable
internal data class DetailsScrollActions(
    val onHeroFocusChanged: (Boolean) -> Unit,
    val onPlayButtonFocusChanged: (Boolean) -> Unit = {},
    val shouldBlockHeroUpToSpec: () -> Boolean = { false },
    val onOpenMediaInfo: () -> Unit,
    val onOpenOverviewReader: () -> Unit,
    val onOpenVersionPanel: () -> Unit,
    val onOpenAudioPanel: () -> Unit,
    val onOpenSeasonPanel: () -> Unit = {},
    val onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    val onPlayFromStart: (MediaVersion?, MediaAudioTrack?) -> Unit = { ver, audio -> onPlay(ver, audio) },
    val onToggleFavorite: () -> Unit,
    val onTogglePlayed: () -> Unit,
    val onOpenCrossServer: () -> Unit,
    val onJumpDownToEpisodes: () -> Unit,
    val onPrepareLeaveHeroDown: () -> Unit = {},
    val onJumpUpToHeroPlay: () -> Unit,
    val onEnterEpisodesFromBelow: () -> Boolean = { false },
    val onUserInteractInEpisodes: () -> Unit = {},
    val onSelectSeason: (String) -> Unit,
    val onEpisodeViewModeChange: (EpisodeViewMode) -> Unit,
    val onEpisodeDescendingChange: (Boolean) -> Unit = {},
    val onPlayEpisode: (LibraryItem) -> Unit,
    val onLongClickEpisode: (LibraryItem) -> Unit,
    val onEpisodeRowFocusChanged: (Boolean) -> Unit,
    val onEpisodeFocusChanged: (String, Boolean) -> Unit = { _, _ -> },
    val onEpisodeSectionPositioned: (Int) -> Unit,
    val onPersonClick: (Int, CastMember) -> Unit,
    val onTrailerClick: (Int, DetailsTrailerItem.Metadata) -> Unit,
    val onPlayExternal: (Int, DetailsTrailerItem.External) -> Unit,
    val onSimilarClick: (Int, LibraryItem) -> Unit,
    val onRowCardFocusChanged: (DetailsReturnSection, String, Boolean) -> Unit,
)

/**
 * 媒体详情主滚动区：
 * CRITICAL: `LocalBringIntoViewSpec` 必须严格仅包裹本主列表 `Column`，绝不能包裹外层或 `MediaDetailsPanelHost`。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun MediaDetailsScrollContent(
    profile: ArkUiProfile,
    viewportHeight: Dp,
    scrollState: ScrollState,
    verticalKeepInBoundsSpec: BringIntoViewSpec,
    data: DetailsScrollData,
    focus: DetailsScrollFocusState,
    actions: DetailsScrollActions,
) {
    val detailsState = data.detailsState
    val item = data.item
    val md = data.md
    val sideMargin = data.sideMargin
    val cardGlowEnabled = data.cardGlowEnabled
    val cardBorderBreathingEnabled = data.cardBorderBreathingEnabled
    val unpinLeftFocus = focus.unpinLeftFocus
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalKeepInBoundsSpec) {
        Column(
            Modifier
                .fillMaxSize()
                .then(if (!profile.isTv) Modifier.horizontalDisplayCutoutPadding() else Modifier)
                .focusProperties {
                    enter = {
                        val gateTarget = focus.overlayReturnGate.resolveEnter(focus.hasSideOverlay)
                        if (gateTarget != FocusRequester.Default) {
                            gateTarget
                        } else if (focus.awaitingInitialPlayFocus && focus.playFocus.isAttached && item != null) {
                            focus.playFocus.requester
                        } else {
                            FocusRequester.Default
                        }
                    }
                }
                .focusGroup()
                .verticalScroll(scrollState),
        ) {
            val isFavorite = item?.let { detailsState.isDetailFavorite(it, data.activeServer, data.favorites) } ?: false
            val isPlayed = item?.userDataPlayed == true

            val orderedEpisodesForHero = remember(detailsState.episodes, data.episodeDescending) {
                orderEpisodesForDisplay(detailsState.episodes, data.episodeDescending)
            }
            val heroBucketsCount = remember(orderedEpisodesForHero) {
                buildEpisodeRangeBuckets(orderedEpisodesForHero).size
            }
            val splitBucketsToSecondRow = heroBucketsCount > 1 &&
                (detailsState.seasons.size > 1 || heroBucketsCount > 2)

            val hasEpisodesSection = detailsState.episodes.isNotEmpty() || detailsState.seasons.isNotEmpty()
            DetailsHeroSection(
                item = item, md = md, displayTitle = data.displayTitle, eyebrowText = data.eyebrowText,
                ratingBadges = data.ratingBadges, metaTextLine = data.metaTextLine, overview = data.overview,
                mediaOwner = data.mediaOwner, activeVersion = data.activeVersion, activeAudio = data.activeAudio,
                hasExplicitAudioSelection = data.hasExplicitAudioSelection,
                hasMultiVersion = data.hasMultiVersion, hasMultiAudio = data.hasMultiAudio,
                currentWatchingEpisode = data.currentWatchingEpisode,
                detailsPreviewEpisode = detailsState.detailsPreviewEpisode,
                hasEpisodes = hasEpisodesSection,
                splitBucketsToSecondRow = splitBucketsToSecondRow,
                heroMinHeight = resolveTvDetailsHeroMinHeight(
                    viewportHeight = viewportHeight,
                    splitBucketsToSecondRow = splitBucketsToSecondRow,
                    hasEpisodes = hasEpisodesSection,
                ),
                isFavorite = isFavorite, isPlayed = isPlayed,
                showCrossServerPanel = data.showCrossServerPanel,
                isCompactMobile = data.isCompactMobile, sideMargin = sideMargin,
                playFocus = focus.playFocus, specRowFocus = focus.specRowFocus,
                versionCapsuleFocus = focus.versionCapsuleFocus,
                audioCapsuleFocus = focus.audioCapsuleFocus, crossServerButtonFocus = focus.crossServerButtonFocus,
                overviewBoxFocus = focus.overviewBoxFocus,
                onHeroFocusChanged = actions.onHeroFocusChanged,
                onPlayButtonFocusChanged = actions.onPlayButtonFocusChanged,
                shouldBlockHeroUpToSpec = actions.shouldBlockHeroUpToSpec,
                onOpenMediaInfo = actions.onOpenMediaInfo,
                onOpenOverviewReader = actions.onOpenOverviewReader,
                onOpenVersionPanel = actions.onOpenVersionPanel,
                onOpenAudioPanel = actions.onOpenAudioPanel,
                onPlay = actions.onPlay, onPlayFromStart = actions.onPlayFromStart,
                onToggleFavorite = actions.onToggleFavorite, onTogglePlayed = actions.onTogglePlayed,
                onOpenCrossServer = actions.onOpenCrossServer, onJumpDownToEpisodes = actions.onJumpDownToEpisodes,
                onPrepareLeaveHeroDown = actions.onPrepareLeaveHeroDown,
                crossServerOriginLabel = formatDetailsCrossServerOriginLabel(detailsState.detailServer, data.activeServer),
            )

            if (hasEpisodesSection) {
                val activeEpisodeTarget = resolveDetailsResumeTarget(
                    item = item,
                    currentWatchingEpisode = data.currentWatchingEpisode,
                    detailsPreviewEpisode = detailsState.detailsPreviewEpisode,
                )
                SegmentedEpisodePicker(
                    episodes = detailsState.episodes,
                    currentItemId = activeEpisodeTarget?.id ?: data.currentWatchingEpisode?.id ?: item?.id,
                    seasons = detailsState.seasons,
                    selectedSeasonId = detailsState.selectedSeasonId,
                    onSelectSeason = actions.onSelectSeason,
                    onOpenSeasonPanel = if (detailsState.seasons.size > 1) actions.onOpenSeasonPanel else null,
                    seasonTriggerFocus = focus.seasonTriggerFocus,
                    viewMode = data.episodeViewMode,
                    onViewModeChange = actions.onEpisodeViewModeChange,
                    onSelectEpisode = actions.onPlayEpisode,
                    onLongClickEpisode = actions.onLongClickEpisode,
                    horizontalPadding = sideMargin,
                    badgeTextForCurrent = "当前在看",
                    hintText = if (profile.isTv && focus.episodeRowFocused) "长按确定更多选项" else null,
                    cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    compactDrawerStyle = false,
                    externalEntryFocusRequester = focus.episodeEntryFocus.requester,
                    externalEntryFocusAttachment = focus.episodeEntryFocus.attachment,
                    returnFocusItemId = focus.lastMenuEpisodeId,
                    returnFocusRequester = focus.menuReturnEpisodeFocus.requester,
                    returnFocusAttachment = focus.menuReturnEpisodeFocus.attachment,
                    passThroughUp = focus.episodePassingUp,
                    onUserInteractInEpisodes = actions.onUserInteractInEpisodes,
                    onMoveUpOut = actions.onJumpUpToHeroPlay,
                    onUserFocusChanged = actions.onEpisodeRowFocusChanged,
                    onEpisodeFocusChanged = actions.onEpisodeFocusChanged,
                    descendingOverride = data.episodeDescending,
                    onDescendingChange = actions.onEpisodeDescendingChange,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .onGloballyPositioned { actions.onEpisodeSectionPositioned(it.positionInParent().y.toInt()) },
                )
            }

            val cast = remember(md?.cast, item?.castMembers) {
                md?.cast?.takeIf { it.isNotEmpty() } ?: item?.castMembers.orEmpty()
            }
            val trailerItems = remember(detailsState.externalVideos, md?.trailers, data.backdrop) {
                buildDetailsTrailerItems(
                    externalVideos = detailsState.externalVideos,
                    trailers = md?.trailers.orEmpty(),
                    fallbackBackdropUrl = data.backdrop,
                )
            }
            val firstBelowRowMoveUp: () -> Boolean = {
                if (hasEpisodesSection && detailsState.episodes.isNotEmpty()) {
                    actions.onEnterEpisodesFromBelow()
                } else {
                    actions.onJumpUpToHeroPlay()
                    true
                }
            }
            val castIsFirstBelow = cast.isNotEmpty()
            val trailerIsFirstBelow = !castIsFirstBelow && trailerItems.isNotEmpty()
            val similarIsFirstBelow = !castIsFirstBelow && !trailerIsFirstBelow && detailsState.similarItems.isNotEmpty()

            if (cast.isNotEmpty()) {
                DetailsCastRow(
                    cast = cast,
                    onPersonClick = actions.onPersonClick,
                    listState = focus.castListState,
                    returnFocusTargetIndex = focus.castReturnTargetIdx,
                    returnFocusRequester = focus.returnRowFocusRequester,
                    onCardFocusChanged = { key, nowFocused ->
                        actions.onRowCardFocusChanged(DetailsReturnSection.CAST, key, nowFocused)
                    },
                    sideMargin = sideMargin,
                    cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    onMoveUp = if (castIsFirstBelow) firstBelowRowMoveUp else null,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            if (trailerItems.isNotEmpty()) {
                DetailsTrailerRow(
                    items = trailerItems,
                    onTrailerClick = actions.onTrailerClick,
                    onPlayExternal = actions.onPlayExternal,
                    listState = focus.trailerListState,
                    returnFocusTargetIndex = focus.trailerReturnTargetIdx,
                    returnFocusRequester = focus.returnRowFocusRequester,
                    onCardFocusChanged = { key, nowFocused ->
                        actions.onRowCardFocusChanged(DetailsReturnSection.TRAILER, key, nowFocused)
                    },
                    sideMargin = sideMargin, cardGlowEnabled = cardGlowEnabled,
                    cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    onMoveUp = if (trailerIsFirstBelow) firstBelowRowMoveUp else null,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            if (detailsState.similarItems.isNotEmpty()) {
                DetailsSimilarRow(
                    items = detailsState.similarItems,
                    onClick = actions.onSimilarClick,
                    listState = focus.similarListState,
                    returnFocusTargetIndex = focus.similarReturnTargetIdx,
                    returnFocusRequester = focus.returnRowFocusRequester,
                    onCardFocusChanged = { key, nowFocused ->
                        actions.onRowCardFocusChanged(DetailsReturnSection.SIMILAR, key, nowFocused)
                    },
                    sideMargin = sideMargin,
                    showCardWatchIndicators = data.showCardWatchIndicators, showCardRatings = data.showCardRatings,
                    cardGlowEnabled = cardGlowEnabled, cardBorderBreathingEnabled = cardBorderBreathingEnabled,
                    unpinLeftFocus = unpinLeftFocus,
                    onMoveUp = if (similarIsFirstBelow) firstBelowRowMoveUp else null,
                    modifier = Modifier.padding(top = 10.dp),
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
