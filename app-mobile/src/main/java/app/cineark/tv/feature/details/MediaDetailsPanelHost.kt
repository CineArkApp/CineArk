package app.cineark.tv.feature.details

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkAdaptiveSheet
import app.cineark.tv.core.ui.adaptive.LocalArkDimens
import app.cineark.tv.core.ui.adaptive.arkInteractive
import app.cineark.tv.feature.home.AnchoredCardContextMenu
import app.cineark.tv.feature.home.AnchoredCardMenuAction
import app.cineark.tv.feature.home.AnchoredDropdownAlignment
import app.cineark.tv.feature.home.CineArkAnchoredDropdownOverlay
import app.cineark.tv.feature.home.CineArkFloatingCardDividerColor
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkOnDark
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimMedium
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.ui.theme.DynamicRangeSpecRow
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.server.FormattedVersionRow
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.MediaServer
import app.cineark.tv.feature.state.DetailsUiState
import app.cineark.tv.feature.server.formatAudioTrackCapsuleLabel
import app.cineark.tv.feature.server.formatDetailsMediaInfo
import app.cineark.tv.feature.server.stripVersionTitlePrefix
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
    episodeMenuTouchPoint: Offset? = null,
    versionMenuAnchorRect: Rect? = null,
    audioMenuAnchorRect: Rect? = null,
    seasonMenuAnchorRect: Rect? = null,
    menuEpisodeSubVersions: Boolean,
    showOverviewReader: Boolean,
    overviewOverride: Triple<String, String, String?>?,
    visibleNotice: String?,
    specRowFocus: FocusRequester,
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
    onSetShowSeasonPanel: (Boolean) -> Unit = {},
    onSelectSeason: (String) -> Unit = {},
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
        val dimens = LocalArkDimens.current
        val anchoredDropdownMaxHeight = (profile.windowHeightDp * 0.52f).dp.coerceIn(168.dp, 296.dp)
        val versionTitleHints = listOfNotNull(
            displayTitle,
            item?.name,
            item?.originalTitle,
            item?.seriesName,
            md?.title,
            md?.originalTitle,
        )
        val versionYear = item?.year ?: md?.year

        // 选季就地下拉卡片（紧贴「第 X 季 v」胶囊下方/上方展开，宽度随季名长度自适应）
        if (showSeasonPanel && detailsState.seasons.size > 1) {
            CineArkAnchoredDropdownOverlay(
                anchorRect = seasonMenuAnchorRect,
                onDismiss = { onSetShowSeasonPanel(false) },
                alignment = AnchoredDropdownAlignment.START,
                minWidth = 104.dp,
                maxWidth = 240.dp,
                maxHeight = anchoredDropdownMaxHeight.coerceAtMost(280.dp),
                horizontalMargin = dimens.pageMarginHorizontal,
            ) {
                detailsState.seasons.forEachIndexed { idx, season ->
                    val isSelected = if (detailsState.selectedSeasonId != null) {
                        season.id == detailsState.selectedSeasonId
                    } else {
                        idx == 0
                    }
                    if (idx > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp)
                                .height(0.5.dp)
                                .background(CineArkFloatingCardDividerColor),
                        )
                    }
                    DetailsAnchoredSeasonRow(
                        label = formatSeasonPickerLabel(season),
                        selected = isSelected,
                        onClick = {
                            onSetShowSeasonPanel(false)
                            onSelectSeason(season.id)
                        },
                    )
                }
            }
        }

        // 「选择片源」就地下拉卡片：移动端全尺寸（竖屏/横屏/平板）统一紧贴芯片展开，优先展示规格与音频信息、不显示字幕
        if (showVersionPanel) {
            val dismissVersion: () -> Unit = {
                onSetShowVersionPanel(false)
                restoreFocusTo(versionCapsuleFocus, playFocus)
            }
            CineArkAnchoredDropdownOverlay(
                anchorRect = versionMenuAnchorRect,
                onDismiss = dismissVersion,
                alignment = AnchoredDropdownAlignment.START,
                minWidth = 148.dp,
                maxWidth = 420.dp,
                maxHeight = anchoredDropdownMaxHeight,
                horizontalMargin = dimens.pageMarginHorizontal,
            ) {
                if (availableVersions.isEmpty()) {
                    DetailsAnchoredSeasonRow(
                        label = "默认片源",
                        selected = true,
                        onClick = {
                            onSetShowVersionPanel(false)
                            onPlay(activeVersion, activeAudio)
                        },
                    )
                } else {
                    availableVersions.forEachIndexed { idx, ver ->
                        if (idx > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp)
                                    .height(0.5.dp)
                                    .background(CineArkFloatingCardDividerColor),
                            )
                        }
                        val row = formatMobileVersionDropdownRow(
                            version = ver,
                            titleHints = versionTitleHints,
                            itemYear = versionYear,
                        )
                        val selected = activeVersion?.id != null && ver.id == activeVersion.id
                        DetailsAnchoredVersionRow(
                            row = row,
                            selected = selected,
                            onClick = {
                                onSelectVersionId(ver.id)
                                dismissVersion()
                            },
                        )
                    }
                }
            }
        }

        // 「选择音轨」就地下拉卡片：移动端全尺寸统一紧贴音轨芯片展开
        if (showAudioPanel) {
            val dismissAudio: () -> Unit = {
                onSetShowAudioPanel(false)
                restoreFocusTo(audioCapsuleFocus, playFocus)
            }
            CineArkAnchoredDropdownOverlay(
                anchorRect = audioMenuAnchorRect,
                onDismiss = dismissAudio,
                alignment = AnchoredDropdownAlignment.START,
                minWidth = 156.dp,
                maxWidth = 360.dp,
                maxHeight = anchoredDropdownMaxHeight,
                horizontalMargin = dimens.pageMarginHorizontal,
            ) {
                availableAudioTracks.forEachIndexed { idx, track ->
                    if (idx > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp)
                                .height(0.5.dp)
                                .background(CineArkFloatingCardDividerColor),
                        )
                    }
                    val primary = formatAudioTrackCapsuleLabel(track)
                    val rawTitle = track.title?.trim()?.takeIf { it.isNotEmpty() && it != primary }
                    val layoutInText = track.channelLayout?.takeIf { it.isNotBlank() }?.let { lay ->
                        lay in primary || (rawTitle != null && lay in rawTitle)
                    } ?: false
                    val bitrateText = track.bitrate?.takeIf { it > 0L }?.let(::formatMobileBitrateShort)
                    val hasDefaultInTitle = rawTitle != null && (
                        "默认" in rawTitle || rawTitle.contains("default", ignoreCase = true)
                        )
                    val baseSecondary = listOfNotNull(
                        rawTitle,
                        track.channels?.takeIf { it > 0 && !layoutInText && rawTitle == null }?.let { "$it 声道" },
                        bitrateText?.takeIf { rawTitle == null || it !in rawTitle },
                        if (track.isDefault && !hasDefaultInTitle) "默认轨" else null,
                    ).joinToString(" · ")
                    val hasDuplicateRow = availableAudioTracks.count { other ->
                        formatAudioTrackCapsuleLabel(other) == primary &&
                            (other.title?.trim().orEmpty() == track.title?.trim().orEmpty()) &&
                            (other.bitrate == track.bitrate)
                    } > 1
                    val secondary = if (hasDuplicateRow) {
                        listOfNotNull(
                            baseSecondary.takeIf { it.isNotBlank() },
                            "音轨 ${track.audioOrderIndex + 1}",
                        ).joinToString(" · ")
                    } else {
                        baseSecondary
                    }
                    val selected = activeAudio?.audioOrderIndex != null &&
                        track.audioOrderIndex == activeAudio.audioOrderIndex
                    DetailsAnchoredAudioRow(
                        primary = primary,
                        secondary = secondary,
                        selected = selected,
                        onClick = {
                            onSelectAudioOrder(track.audioOrderIndex)
                            dismissAudio()
                        },
                    )
                }
            }
        }

        // 右侧「搜索其它片源」跨服务器搜索面板
        if (showCrossServerPanel) {
            val dismissCrossServer: () -> Unit = {
                onSetShowCrossServerPanel(false)
                restoreFocusTo(crossServerButtonFocus, playFocus)
            }
            if (profile.useBottomSheetForPanels) {
                ArkAdaptiveSheet(visible = true, onDismiss = dismissCrossServer, title = "搜索其它片源") {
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
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismissCrossServer),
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

        // 单集长按就地锚定精简操作卡片 & 多版本片源子面板（精简冗余项：仅保留单集核心操作）
        if (activeMenuEpisode != null) {
            val epLabel = activeMenuEpisode.indexNumber?.let { "第 $it 集" } ?: activeMenuEpisode.name
            val epDistinctTitle = activeMenuEpisode.distinctEpisodeTitle()
            val epHasMultiVersion = activeMenuEpisode.mediaVersions.size > 1
            val dismissEpMenu: () -> Unit = {
                onSetMenuEpisodeSubVersions(false)
                onSetMenuEpisode(null)
            }
            if (menuEpisodeSubVersions && epHasMultiVersion) {
                val epHints = listOfNotNull(
                    activeMenuEpisode.seriesName,
                    activeMenuEpisode.name,
                    displayTitle,
                    item?.name,
                    item?.originalTitle,
                    md?.title,
                    md?.originalTitle,
                )
                if (profile.useBottomSheetForPanels) {
                    val subAnchorRect = episodeMenuTouchPoint?.let { pt ->
                        Rect(pt.x - 1f, pt.y - 1f, pt.x + 1f, pt.y + 1f)
                    } ?: episodeMenuAnchorRect
                    CineArkAnchoredDropdownOverlay(
                        anchorRect = subAnchorRect,
                        onDismiss = dismissEpMenu,
                        alignment = AnchoredDropdownAlignment.START,
                        minWidth = 148.dp,
                        maxWidth = 420.dp,
                        maxHeight = 296.dp,
                        horizontalMargin = dimens.pageMarginHorizontal,
                    ) {
                        activeMenuEpisode.mediaVersions.forEachIndexed { idx, ver ->
                            if (idx > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                        .height(0.5.dp)
                                        .background(CineArkFloatingCardDividerColor),
                                )
                            }
                            val row = formatMobileVersionDropdownRow(
                                version = ver,
                                titleHints = epHints,
                                itemYear = activeMenuEpisode.year ?: versionYear,
                            )
                            DetailsAnchoredVersionRow(
                                row = row,
                                selected = false,
                                onClick = {
                                    dismissEpMenu()
                                    onPlayEpisodeVersion(activeMenuEpisode, ver)
                                },
                            )
                        }
                    }
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(CineArkScrimMedium)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = dismissEpMenu,
                            ),
                    ) {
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
                                trailingChevron = true,
                                badgeText = "${activeMenuEpisode.mediaVersions.size}",
                                onClick = { onSetMenuEpisodeSubVersions(true) },
                            ),
                        )
                    }
                    add(
                        AnchoredCardMenuAction(
                            label = if (activeMenuEpisode.userDataPlayed) "标为未看" else "标为已看",
                            icon = Icons.Filled.CheckCircle,
                            activeTint = activeMenuEpisode.userDataPlayed,
                            onClick = { onToggleEpisodePlayed(activeMenuEpisode) },
                        ),
                    )
                    add(
                        AnchoredCardMenuAction(
                            label = "查看简介",
                            icon = Icons.Filled.Info,
                            trailingChevron = true,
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
                }
                AnchoredCardContextMenu(
                    anchorRect = episodeMenuAnchorRect,
                    touchPoint = episodeMenuTouchPoint,
                    actions = epActions,
                    onDismiss = dismissEpMenu,
                )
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

private val DetailsDropdownRowShape = RoundedCornerShape(12.dp)

@Composable
private fun DetailsAnchoredVersionRow(
    row: FormattedVersionRow,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DetailsDropdownRowShape)
            .then(
                if (selected) {
                    Modifier
                        .background(CineArkGlassFillWarm, DetailsDropdownRowShape)
                        .border(0.7.dp, CineArkPrimary.copy(alpha = 0.44f), DetailsDropdownRowShape)
                } else {
                    Modifier
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = if (selected) 10.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            DynamicRangeSpecRow(
                leadingText = row.leadingText,
                videoRange = row.videoRange,
                dvProfile = row.dvProfile,
                trailingText = row.trailingText,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                textColor = if (selected) CineArkGoldLight else CineArkOnDark,
                onLightSurface = false,
                fallbackText = row.primaryText,
                chipFontSize = 11.sp,
            )
            if (row.secondaryText.isNotBlank()) {
                Text(
                    text = row.secondaryText,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                    color = if (selected) CineArkGoldLight.copy(alpha = 0.72f) else ArkTextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "当前选中",
                tint = CineArkGoldLight,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun DetailsAnchoredAudioRow(
    primary: String,
    secondary: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DetailsDropdownRowShape)
            .then(
                if (selected) {
                    Modifier
                        .background(CineArkGlassFillWarm, DetailsDropdownRowShape)
                        .border(0.7.dp, CineArkPrimary.copy(alpha = 0.44f), DetailsDropdownRowShape)
                } else {
                    Modifier
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = if (selected) 10.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = primary,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) CineArkGoldLight else CineArkOnDark,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondary.isNotBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                    color = if (selected) CineArkGoldLight.copy(alpha = 0.72f) else ArkTextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "当前选中",
                tint = CineArkGoldLight,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun DetailsAnchoredSeasonRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DetailsDropdownRowShape)
            .then(
                if (selected) {
                    Modifier
                        .background(CineArkGlassFillWarm, DetailsDropdownRowShape)
                        .border(0.7.dp, CineArkPrimary.copy(alpha = 0.44f), DetailsDropdownRowShape)
                } else {
                    Modifier
                },
            )
            .arkInteractive(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) CineArkGoldLight else CineArkOnDark,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(end = if (selected) 10.dp else 0.dp),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "当前选中",
                tint = CineArkGoldLight,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun resolveMobileVersionAudioSummary(version: MediaVersion): String? {
    version.audioSummary?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val track = version.audioTracks.firstOrNull { it.isDefault } ?: version.audioTracks.firstOrNull() ?: return null
    val codec = track.codec?.trim()?.takeIf { it.isNotEmpty() }
    val layout = track.channelLayout?.trim()?.takeIf { it.isNotEmpty() }
    return buildList {
        if (codec != null) add(codec)
        if (layout != null && (codec == null || layout !in codec)) add(layout)
    }.joinToString(" ").takeIf { it.isNotBlank() }
}

private fun formatMobileBitrateShort(bps: Long): String =
    if (bps >= 1_000_000L) String.format(java.util.Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0)
    else "${(bps / 1_000L).coerceAtLeast(1L)} kbps"

private fun formatMobileFileSizeShort(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return when {
        gb >= 1.0 -> "${String.format(java.util.Locale.ROOT, "%.2f", gb).trimEnd('0').trimEnd('.')} GB"
        bytes >= 1024L * 1024L -> "${bytes / (1024 * 1024)} MB"
        else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

/**
 * 手机端多版本下拉选项行：
 * - 第一行优先展示「分辨率 · 动态范围 · 音频信息」；
 * - 第二行仅保留干净的视频流参数（编码 · 码率 · 体积），彻底不显示任何字幕条数或含字幕标签的杂乱文件名。
 */
internal fun formatMobileVersionDropdownRow(
    version: MediaVersion,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): FormattedVersionRow {
    val cleanName = stripVersionTitlePrefix(version.name, titleHints, itemYear)
        .ifBlank { version.name.trim().ifBlank { "默认片源" } }
    val res = version.resolution?.trim()?.takeIf { it.isNotEmpty() }
    val rangeLabel = formatDynamicRangeLabel(version.videoRange, version.dvProfile)
    val audio = resolveMobileVersionAudioSummary(version)
    val hasPrimarySpec = res != null || rangeLabel != null || audio != null

    val leadingText = if (hasPrimarySpec) res else cleanName
    val primaryText = if (hasPrimarySpec) {
        listOfNotNull(res, rangeLabel, audio).joinToString(" · ")
    } else {
        cleanName
    }

    val codec = version.videoCodec?.trim()?.takeIf { it.isNotEmpty() }
    val mbps = version.bitrate?.takeIf { it > 0L }?.let(::formatMobileBitrateShort)
    val sizeLabel = version.sizeBytes?.takeIf { it > 0L }?.let(::formatMobileFileSizeShort)
    val containerLabel = if (codec == null && mbps == null && sizeLabel == null) {
        version.container?.trim()?.takeIf { it.isNotEmpty() && !it.equals("strm", ignoreCase = true) }?.uppercase()
    } else null
    val secondaryText = listOfNotNull(codec, mbps, sizeLabel, containerLabel).joinToString(" · ")

    return FormattedVersionRow(
        leadingText = leadingText,
        videoRange = version.videoRange,
        dvProfile = version.dvProfile,
        trailingText = audio,
        primaryText = primaryText,
        secondaryText = secondaryText,
    )
}
