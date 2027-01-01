package app.cineark.tv.feature.details

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import app.cineark.tv.feature.home.AnchoredCardContextMenu
import app.cineark.tv.feature.home.AnchoredCardMenuAction
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.ui.theme.TrackedFocusRequester
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.server.formatDetailsMediaInfo
import app.cineark.tv.feature.server.formatVersionCapsuleLabel
import app.cineark.tv.feature.state.formatSearchWarning
import app.cineark.tv.feature.state.isDetailFavorite

@Composable
internal fun BoxScope.MediaDetailsPanelHost(
    detailsState: DetailsUiState,
    servers: List<MediaServer>,
    activeServer: MediaServer?,
    favorites: List<LibraryItem>,
    item: LibraryItem?,
    mediaOwner: LibraryItem?,
    md: AggregatedMetadata?,
    profile: app.cineark.tv.core.ui.adaptive.ArkUiProfile,
    displayTitle: String,
    overview: String?,
    availableVersions: List<MediaVersion>,
    activeVersion: MediaVersion?,
    availableAudioTracks: List<MediaAudioTrack>,
    activeAudio: MediaAudioTrack?,
    selectedAudioOrder: Int?,
    showVersionPanel: Boolean,
    showAudioPanel: Boolean,
    showCrossServerPanel: Boolean,
    showSeasonPanel: Boolean = false,
    showMediaInfoOverlay: Boolean,
    activeMenuEpisode: LibraryItem?,
    episodeMenuAnchorRect: Rect? = null,
    menuEpisodeSubVersions: Boolean,
    episodeViewMode: EpisodeViewMode = EpisodeViewMode.CARDS,
    episodeDescending: Boolean = false,
    showOverviewReader: Boolean,
    overviewOverride: Triple<String, String, String?>?,
    visibleNotice: String?,
    specRowFocus: TrackedFocusRequester,
    versionCapsuleFocus: TrackedFocusRequester,
    audioCapsuleFocus: TrackedFocusRequester,
    crossServerButtonFocus: TrackedFocusRequester,
    seasonTriggerFocus: TrackedFocusRequester? = null,
    overviewBoxFocus: TrackedFocusRequester? = null,
    playFocus: FocusRequester,
    restoreFocusTo: (TrackedFocusRequester, FocusRequester) -> Unit,
    onRestoreEpisodeFocus: () -> Unit = {},
    onSelectVersionId: (String?) -> Unit,
    onSelectAudioOrder: (Int?) -> Unit,
    onSelectSeason: (String) -> Unit = {},
    onToggleEpisodeDescending: () -> Unit = {},
    onToggleEpisodeViewMode: () -> Unit = {},
    onSetShowVersionPanel: (Boolean) -> Unit,
    onSetShowAudioPanel: (Boolean) -> Unit,
    onSetShowCrossServerPanel: (Boolean) -> Unit,
    onSetShowSeasonPanel: (Boolean) -> Unit = {},
    onSetShowMediaInfoOverlay: (Boolean) -> Unit,
    onSetMenuEpisode: (LibraryItem?) -> Unit,
    onSetMenuEpisodeSubVersions: (Boolean) -> Unit,
    onSetShowOverviewReader: (Boolean) -> Unit,
    onSetOverviewOverride: (Triple<String, String, String?>?) -> Unit,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onPlayEpisode: (LibraryItem) -> Unit,
    onPlayEpisodeFromStart: (LibraryItem) -> Unit = onPlayEpisode,
    onPlayEpisodeVersion: (LibraryItem, MediaVersion) -> Unit,
    onPlayCrossServerCandidate: (CrossServerVersionCandidate) -> Unit,
    onToggleEpisodeFavorite: (LibraryItem) -> Unit,
    onToggleEpisodePlayed: (LibraryItem) -> Unit,
) {
        val versionTitleHints = listOfNotNull(
            displayTitle,
            item?.name,
            item?.originalTitle,
            item?.seriesName,
            md?.title,
            md?.originalTitle,
        )
        val versionYear = item?.year ?: md?.year

        // 右侧「选择片源」预选面板
        if (showVersionPanel) {
            val dismissVersion: () -> Unit = {
                onSetShowVersionPanel(false)
                restoreFocusTo(versionCapsuleFocus, playFocus)
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium),
            ) {
                DetailsVersionSidePanel(
                    header = "选择片源",
                    subtitle = displayTitle,
                    versions = availableVersions,
                    selectedVersionId = activeVersion?.id,
                    onPick = { ver ->
                        onSelectVersionId(ver.id)
                        dismissVersion()
                    },
                    onPlayDefault = {
                        onSetShowVersionPanel(false)
                        onPlay(activeVersion, activeAudio)
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                    titleHints = versionTitleHints,
                    itemYear = versionYear,
                )
            }
        }

        // 右侧「选择音轨」预选面板
        if (showAudioPanel) {
            val dismissAudio: () -> Unit = {
                onSetShowAudioPanel(false)
                restoreFocusTo(audioCapsuleFocus, playFocus)
            }
            val audioSub = activeVersion?.let { formatVersionCapsuleLabel(it, versionTitleHints, versionYear) } ?: displayTitle
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium),
            ) {
                DetailsAudioSidePanel(
                    subtitle = audioSub,
                    tracks = availableAudioTracks,
                    selectedAudioOrder = activeAudio?.audioOrderIndex,
                    onPick = { track ->
                        onSelectAudioOrder(track.audioOrderIndex)
                        dismissAudio()
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }

        // 右侧「搜索其它版本」跨服务器搜索面板
        if (showCrossServerPanel) {
            val dismissCrossServer: () -> Unit = {
                onSetShowCrossServerPanel(false)
                restoreFocusTo(crossServerButtonFocus, playFocus)
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium),
            ) {
                DetailsCrossServerVersionPanel(
                    candidates = detailsState.crossServerVersions,
                    isSearching = detailsState.crossServerSearching,
                    serverCount = detailsState.crossServerServerCount,
                    warning = formatSearchWarning(servers, detailsState.failedVersionServers),
                    onSelect = { cand ->
                        onSetShowCrossServerPanel(false)
                        onPlayCrossServerCandidate(cand)
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }

        // 右侧「选择分季」面板（多季剧集统一折叠为单颗下拉胶囊）
        if (showSeasonPanel && detailsState.seasons.size > 1) {
            val dismissSeason: () -> Unit = {
                onSetShowSeasonPanel(false)
                if (seasonTriggerFocus != null) {
                    restoreFocusTo(seasonTriggerFocus, playFocus)
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(CineArkScrimMedium),
            ) {
                DetailsSeasonSidePanel(
                    subtitle = displayTitle,
                    seasons = detailsState.seasons,
                    selectedSeasonId = detailsState.selectedSeasonId,
                    onPick = { seasonId ->
                        onSelectSeason(seasonId)
                        dismissSeason()
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }

        // 单集长按就地锚定精简菜单 & 多版本片源子面板（单片源隐藏「选择片源」，收藏默认作用到整部剧集）
        if (activeMenuEpisode != null) {
            val epLabel = activeMenuEpisode.indexNumber?.let { "第 $it 集" } ?: activeMenuEpisode.name
            val favTarget = app.cineark.tv.feature.state.resolveFavoriteTargetItem(activeMenuEpisode)
            val isEpFavorite = detailsState.isDetailFavorite(favTarget, activeServer, favorites)
            val epHasMultiVersion = activeMenuEpisode.mediaVersions.size > 1
            val dismissEpMenu: () -> Unit = {
                onRestoreEpisodeFocus()
                onSetMenuEpisodeSubVersions(false)
                onSetMenuEpisode(null)
            }
            if (menuEpisodeSubVersions && epHasMultiVersion) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium),
                ) {
                    val epHints = listOfNotNull(
                        activeMenuEpisode.seriesName,
                        activeMenuEpisode.name,
                        displayTitle,
                        item?.name,
                        item?.originalTitle,
                        md?.title,
                        md?.originalTitle,
                    )
                    DetailsVersionSidePanel(
                        header = epLabel,
                        subtitle = null,
                        versions = activeMenuEpisode.mediaVersions,
                        onPick = { ver ->
                            dismissEpMenu()
                            onPlayEpisodeVersion(activeMenuEpisode, ver)
                        },
                        onPlayDefault = {
                            dismissEpMenu()
                            onPlayEpisode(activeMenuEpisode)
                        },
                        modifier = Modifier.align(Alignment.CenterEnd),
                        titleHints = epHints,
                        itemYear = activeMenuEpisode.year ?: versionYear,
                    )
                }
            } else if (overviewOverride == null) {
                val epHasProgress = !activeMenuEpisode.userDataPlayed &&
                    (activeMenuEpisode.playbackPositionTicks ?: 0L) > 0L
                val epActions = buildList {
                    if (epHasProgress) {
                        add(
                            AnchoredCardMenuAction(
                                label = "从头播放",
                                icon = Icons.Rounded.Replay,
                                onClick = { onPlayEpisodeFromStart(activeMenuEpisode) },
                            ),
                        )
                    }
                    if (epHasMultiVersion) {
                        add(
                            AnchoredCardMenuAction(
                                label = "选择片源",
                                icon = Icons.Filled.Layers,
                                dismissOnClick = false,
                                onClick = { onSetMenuEpisodeSubVersions(true) },
                            ),
                        )
                    }
                    add(
                        AnchoredCardMenuAction(
                            label = if (isEpFavorite) "取消收藏" else "收藏",
                            icon = if (isEpFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            onClick = { onToggleEpisodeFavorite(activeMenuEpisode) },
                        ),
                    )
                    add(
                        AnchoredCardMenuAction(
                            label = if (activeMenuEpisode.userDataPlayed) "标为未看" else "标为已看",
                            icon = Icons.Filled.CheckCircle,
                            onClick = { onToggleEpisodePlayed(activeMenuEpisode) },
                        ),
                    )
                    add(
                        AnchoredCardMenuAction(
                            label = "查看简介",
                            icon = Icons.Filled.Info,
                            dismissOnClick = false,
                            onClick = {
                                val epOverview = activeMenuEpisode.overview?.takeIf { it.isNotBlank() }
                                    ?: overview
                                    ?: "暂无简介"
                                onSetOverviewOverride(
                                    Triple(
                                        "$epLabel · ${activeMenuEpisode.name}",
                                        epOverview,
                                        activeMenuEpisode.imageTag ?: md?.posterUrl ?: item?.imageTag,
                                    ),
                                )
                            },
                        ),
                    )
                    if (detailsState.episodes.size > 1) {
                        add(
                            AnchoredCardMenuAction(
                                label = if (episodeDescending) "切换为正序" else "切换为倒序",
                                icon = if (episodeDescending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                                onClick = onToggleEpisodeDescending,
                            ),
                        )
                    }
                    if (detailsState.episodes.size > 12) {
                        add(
                            AnchoredCardMenuAction(
                                label = if (episodeViewMode == EpisodeViewMode.GRID) "切换为剧照卡片" else "切换为数字网格",
                                icon = if (episodeViewMode == EpisodeViewMode.GRID) Icons.Rounded.ViewCarousel else Icons.Rounded.GridView,
                                onClick = onToggleEpisodeViewMode,
                            ),
                        )
                    }
                }
                AnchoredCardContextMenu(
                    anchorRect = episodeMenuAnchorRect,
                    actions = epActions,
                    onDismiss = dismissEpMenu,
                    focusKey = activeMenuEpisode.id,
                )
            }
        }

        val ovTarget = overviewOverride
        if (ovTarget != null) {
            OverviewReaderOverlay(
                title = ovTarget.first,
                overview = ovTarget.second,
                posterUrl = ovTarget.third,
                onDismiss = {
                    onSetOverviewOverride(null)
                    if (activeMenuEpisode == null) onRestoreEpisodeFocus()
                },
            )
        } else if (showOverviewReader && !overview.isNullOrBlank()) {
            OverviewReaderOverlay(
                title = displayTitle,
                overview = overview,
                posterUrl = md?.posterUrl ?: item?.imageTag,
                onDismiss = {
                    onSetShowOverviewReader(false)
                    if (overviewBoxFocus != null) restoreFocusTo(overviewBoxFocus, playFocus)
                },
            )
        } else if (showMediaInfoOverlay) {
            val targetOwner = mediaOwner ?: item
            val mediaInfoSpec = remember(targetOwner, activeVersion) {
                targetOwner?.let { formatDetailsMediaInfo(it, activeVersion) }
            }
            if (mediaInfoSpec != null) {
                val infoServer = detailsState.detailServer ?: activeServer
                val runtimeText = (targetOwner?.runTicks ?: item?.runTicks)?.let { ticks ->
                    val mins = (ticks / 10_000_000L) / 60L
                    if (mins > 0L) {
                        if (mins >= 60L) "${mins / 60}小时 ${mins % 60}分钟" else "${mins}分钟"
                    } else null
                }
                val infoSubtitle = listOfNotNull(
                    infoServer?.name?.trim()?.takeIf { it.isNotEmpty() },
                    runtimeText,
                ).joinToString(" · ").takeIf { it.isNotBlank() }
                DetailsMediaInfoOverlay(
                    title = displayTitle,
                    subtitle = infoSubtitle,
                    spec = mediaInfoSpec,
                    availableVersions = availableVersions,
                    activeVersionId = activeVersion?.id,
                    selectedAudioOrder = activeAudio?.audioOrderIndex ?: selectedAudioOrder,
                    versionTitleHints = versionTitleHints,
                    itemYear = versionYear,
                    onSelectVersionId = { verId -> onSelectVersionId(verId) },
                    onSelectAudioOrder = { ord -> onSelectAudioOrder(ord) },
                    onDismiss = {
                        onSetShowMediaInfoOverlay(false)
                        restoreFocusTo(specRowFocus, playFocus)
                    },
                )
            }
        }

        // 顶部居中轻提示（收藏 / 已观看 / 操作失败）
        AnimatedVisibility(
            visible = visibleNotice != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp),
        ) {
            Box(
                Modifier
                    .shadow(12.dp, DetailsPillShape)
                    .clip(DetailsPillShape)
                    .background(CineArkGlassFillStrong)
                    .border(1.dp, CineArkGlassBorderStrong, DetailsPillShape)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text(
                    text = visibleNotice.orEmpty(),
                    style = MaterialTheme.typography.labelLarge,
                    color = ArkTextPrimary,
                )
            }
        }

}
