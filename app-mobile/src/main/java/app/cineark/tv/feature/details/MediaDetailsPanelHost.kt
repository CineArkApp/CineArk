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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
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
import androidx.compose.ui.unit.dp
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DetailsUiState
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
    md: AggregatedMetadata?,
    profile: app.cineark.tv.core.ui.adaptive.ArkUiProfile,
    displayTitle: String,
    overview: String?,
    availableVersions: List<MediaVersion>,
    activeVersion: MediaVersion?,
    availableAudioTracks: List<MediaAudioTrack>,
    activeAudio: MediaAudioTrack?,
    showVersionPanel: Boolean,
    showAudioPanel: Boolean,
    showCrossServerPanel: Boolean,
    activeMenuEpisode: LibraryItem?,
    menuEpisodeSubVersions: Boolean,
    showOverviewReader: Boolean,
    overviewOverride: Triple<String, String, String?>?,
    visibleNotice: String?,
    versionCapsuleFocus: FocusRequester,
    audioCapsuleFocus: FocusRequester,
    crossServerButtonFocus: FocusRequester,
    playFocus: FocusRequester,
    restoreFocusTo: (FocusRequester, FocusRequester) -> Unit,
    onSelectVersionId: (String?) -> Unit,
    onSelectAudioOrder: (Int?) -> Unit,
    onSetShowVersionPanel: (Boolean) -> Unit,
    onSetShowAudioPanel: (Boolean) -> Unit,
    onSetShowCrossServerPanel: (Boolean) -> Unit,
    onSetMenuEpisode: (LibraryItem?) -> Unit,
    onSetMenuEpisodeSubVersions: (Boolean) -> Unit,
    onSetShowOverviewReader: (Boolean) -> Unit,
    onSetOverviewOverride: (Triple<String, String, String?>?) -> Unit,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onPlayEpisode: (LibraryItem) -> Unit,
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

        // 右侧「选择视频版本」预选面板（手机竖屏切换为底部弹窗）
        if (showVersionPanel) {
            val dismissVersion: () -> Unit = {
                onSetShowVersionPanel(false)
                restoreFocusTo(versionCapsuleFocus, playFocus)
            }
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissVersion, title = "选择视频版本") {
                    DetailsVersionListContent(
                        subtitle = displayTitle,
                        versions = availableVersions,
                        selectedVersionId = activeVersion?.id,
                        firstFocus = null,
                        onPick = { ver ->
                            onSelectVersionId(ver.id)
                            dismissVersion()
                        },
                        onPlayDefault = {
                            onSetShowVersionPanel(false)
                            onPlay(activeVersion, activeAudio)
                        },
                        titleHints = versionTitleHints,
                        itemYear = versionYear,
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissVersion) else Modifier),
                ) {
                    DetailsVersionSidePanel(
                        header = "选择视频版本",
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
        }

        // 右侧「选择音轨」预选面板
        if (showAudioPanel) {
            val dismissAudio: () -> Unit = {
                onSetShowAudioPanel(false)
                restoreFocusTo(audioCapsuleFocus, playFocus)
            }
            val audioSub = activeVersion?.let { formatVersionCapsuleLabel(it, versionTitleHints, versionYear) } ?: displayTitle
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissAudio, title = "选择音轨") {
                    DetailsAudioListContent(
                        subtitle = audioSub,
                        tracks = availableAudioTracks,
                        selectedAudioOrder = activeAudio?.audioOrderIndex,
                        firstFocus = null,
                        onPick = { track ->
                            onSelectAudioOrder(track.audioOrderIndex)
                            dismissAudio()
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissAudio) else Modifier),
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
        }

        // 右侧「搜索其它版本」跨服务器搜索面板
        if (showCrossServerPanel) {
            val dismissCrossServer: () -> Unit = {
                onSetShowCrossServerPanel(false)
                restoreFocusTo(crossServerButtonFocus, playFocus)
            }
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissCrossServer, title = "搜索其它版本") {
                    DetailsCrossServerListContent(
                        candidates = detailsState.crossServerVersions,
                        isSearching = detailsState.crossServerSearching,
                        serverCount = detailsState.crossServerServerCount,
                        warning = formatSearchWarning(servers, detailsState.failedVersionServers),
                        firstFocus = null,
                        onSelect = { cand ->
                            onSetShowCrossServerPanel(false)
                            onPlayCrossServerCandidate(cand)
                        },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissCrossServer) else Modifier),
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
        }

        // 右侧单集长按操作菜单 & 多版本子面板
        if (activeMenuEpisode != null) {
            val epLabel = activeMenuEpisode.indexNumber?.let { "第 $it 集" } ?: activeMenuEpisode.name
            val isEpFavorite = detailsState.isDetailFavorite(activeMenuEpisode, activeServer, favorites)
            val dismissEpMenu: () -> Unit = {
                onSetMenuEpisodeSubVersions(false)
                onSetMenuEpisode(null)
            }
            if (profile.useBottomSheetForPanels) {
                // 手机底部面板后注册返回处理器，优先关闭其上层的简介或版本列表。
                ArkAdaptiveSheet(visible = true, title = epLabel, onDismiss = {
                    when {
                        overviewOverride != null -> onSetOverviewOverride(null)
                        menuEpisodeSubVersions -> onSetMenuEpisodeSubVersions(false)
                        else -> dismissEpMenu()
                    }
                }) {
                    if (menuEpisodeSubVersions) {
                        val epHints = listOfNotNull(
                            activeMenuEpisode.seriesName,
                            activeMenuEpisode.name,
                            displayTitle,
                            item?.name,
                            item?.originalTitle,
                            md?.title,
                            md?.originalTitle,
                        )
                        DetailsVersionListContent(
                            subtitle = null,
                            versions = activeMenuEpisode.mediaVersions,
                            selectedVersionId = null,
                            firstFocus = null,
                            onPick = { ver ->
                                dismissEpMenu()
                                onPlayEpisodeVersion(activeMenuEpisode, ver)
                            },
                            onPlayDefault = {
                                dismissEpMenu()
                                onPlayEpisode(activeMenuEpisode)
                            },
                            titleHints = epHints,
                            itemYear = activeMenuEpisode.year ?: versionYear,
                        )
                    } else {
                        EpisodeMenuRow(
                            icon = Icons.Filled.Layers,
                            label = "选择版本",
                            trailingChevron = true,
                            onClick = { onSetMenuEpisodeSubVersions(true) },
                        )
                        EpisodeMenuRow(
                            icon = if (isEpFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            label = if (isEpFavorite) "取消收藏" else "加入收藏",
                            onClick = { onToggleEpisodeFavorite(activeMenuEpisode) },
                        )
                        EpisodeMenuRow(
                            icon = Icons.Filled.CheckCircle,
                            label = if (activeMenuEpisode.userDataPlayed) "标为未看" else "标为已看",
                            onClick = { onToggleEpisodePlayed(activeMenuEpisode) },
                        )
                        EpisodeMenuRow(
                            icon = Icons.Filled.Info,
                            label = "查看简介",
                            onClick = {
                                val epOverview = activeMenuEpisode.overview?.takeIf { it.isNotBlank() }
                                    ?: overview
                                    ?: "暂无简介"
                                onSetOverviewOverride(Triple(
                                    "$epLabel · ${activeMenuEpisode.name}",
                                    epOverview,
                                    activeMenuEpisode.imageTag ?: md?.posterUrl ?: item?.imageTag,
                                ))
                            },
                        )
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(CineArkScrimMedium)
                        .then(if (!profile.isTv) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissEpMenu) else Modifier),
                ) {
                    if (menuEpisodeSubVersions) {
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
                    } else {
                        DetailsEpisodeMenuSidePanel(
                            epTitle = epLabel,
                            isFavorite = isEpFavorite,
                            isPlayed = activeMenuEpisode.userDataPlayed,
                            onSelectVersion = { onSetMenuEpisodeSubVersions(true) },
                            onToggleFavorite = { onToggleEpisodeFavorite(activeMenuEpisode) },
                            onTogglePlayed = { onToggleEpisodePlayed(activeMenuEpisode) },
                            onShowOverview = {
                                val epOverview = activeMenuEpisode.overview?.takeIf { it.isNotBlank() }
                                    ?: overview
                                    ?: "暂无简介"
                                onSetOverviewOverride(Triple(
                                    "$epLabel · ${activeMenuEpisode.name}",
                                    epOverview,
                                    activeMenuEpisode.imageTag ?: md?.posterUrl ?: item?.imageTag,
                                ))
                            },
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }
            }
        }

        val ovTarget = overviewOverride
        if (ovTarget != null) {
            OverviewReaderOverlay(
                title = ovTarget.first,
                overview = ovTarget.second,
                posterUrl = ovTarget.third,
                onDismiss = { onSetOverviewOverride(null) },
            )
        } else if (showOverviewReader && !overview.isNullOrBlank()) {
            OverviewReaderOverlay(
                title = displayTitle,
                overview = overview,
                posterUrl = md?.posterUrl ?: item?.imageTag,
                onDismiss = { onSetShowOverviewReader(false) },
            )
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
