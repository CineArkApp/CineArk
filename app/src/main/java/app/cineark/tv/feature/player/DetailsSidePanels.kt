package app.cineark.tv.feature.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.adaptive.resolveShouldShowPageBackButton
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkScrimHeavy
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.optimizeCardImageUrl
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import coil3.compose.AsyncImage
import kotlinx.coroutines.yield

private val DetailsPosterShape14 = RoundedCornerShape(14.dp)
private val DetailsSidePanelShape = RoundedCornerShape(18.dp)

/** 全屏完整简介阅读浮层。 */
@Composable
internal fun OverviewReaderOverlay(
    title: String,
    overview: String,
    posterUrl: String?,
    onDismiss: () -> Unit = {},
) {
    val profile = LocalArkUiProfile.current
    val isCompactMobile = profile.isMobileLayout
    if (isCompactMobile) {
        val compactTopSafe = rememberCompactTopSafePadding(extra = 8.dp)
        Column(
            Modifier
                .fillMaxSize()
                .background(CineArkScrimHeavy)
                .pointerInput(Unit) { detectTapGestures {} }
                .horizontalDisplayCutoutPadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = compactTopSafe, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (resolveShouldShowPageBackButton(profile)) {
                    ArkCompactBackButton(onClick = onDismiss)
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = overview,
                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                color = CineArkTextBody,
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            )
        }
        return
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(CineArkScrimHeavy)
            .pointerInput(Unit) { detectTapGestures {} }
            .padding(horizontal = if (profile.isTv) 112.dp else 56.dp, vertical = if (profile.isTv) 76.dp else 48.dp),
    ) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(52.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (!profile.isTv) {
                        ArkCompactBackButton(onClick = onDismiss)
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = overview,
                    style = MaterialTheme.typography.titleMedium.copy(lineHeight = 30.sp),
                    color = CineArkTextBody,
                )
            }
            if (!posterUrl.isNullOrBlank()) {
                val optimizedPoster = remember(posterUrl) { optimizeCardImageUrl(posterUrl, 400) }
                AsyncImage(
                    model = optimizedPoster,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(172.dp)
                        .aspectRatio(2f / 3f)
                        .clip(DetailsPosterShape14),
                )
            }
        }
    }
}

/** 详情页右侧毛玻璃侧栏共用壳。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
private fun DetailsSidePanelShell(
    width: Dp,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isTv = LocalArkUiProfile.current.isTv
    val panelBringIntoViewSpec = rememberArkPivotBringIntoViewSpec(
        pivotOffsetDp = 16.dp,
        keepWithinBounds = true,
        boundsPaddingDp = 16.dp,
    )
    Box(
        modifier
            .width(width)
            .fillMaxHeight()
            .padding(24.dp)
            .clip(DetailsSidePanelShape)
            .background(if (isTv) CineArkGlassFillStrong.copy(alpha = 1f) else CineArkGlassFillStrong)
            .border(1.dp, CineArkGlassBorder, DetailsSidePanelShape)
            .pointerInput(Unit) { detectTapGestures {} }
            .onPreviewKeyEvent { ev ->
                ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft
            }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides panelBringIntoViewSpec) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = horizontalPadding, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun DetailsVersionListContent(
    subtitle: String?,
    versions: List<MediaVersion>,
    selectedVersionId: String?,
    firstFocus: FocusRequester?,
    onPick: (MediaVersion) -> Unit,
    onPlayDefault: () -> Unit,
) {
    if (!subtitle.isNullOrBlank()) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(4.dp))
    if (versions.isEmpty()) {
        VersionPanelRow(
            primary = "默认流",
            secondary = "播放默认版本",
            focusRequester = firstFocus,
            onClick = onPlayDefault,
        )
    } else {
        versions.forEachIndexed { idx, ver ->
            val mbps = ver.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) }
            val sizeLabel = ver.sizeBytes?.let { bytes ->
                val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                if (gb >= 1.0) "%.1f GB".format(gb) else "${bytes / (1024 * 1024)} MB"
            }
            val head = listOfNotNull(
                ver.resolution ?: ver.name,
                ver.videoRange,
                ver.audioSummary,
            ).joinToString(" · ")
            val subCount = ver.externalSubtitles.size.takeIf { it > 0 }?.let { "外挂字幕 $it 条" }
            val sub = listOfNotNull(
                ver.videoCodec,
                mbps,
                sizeLabel,
                subCount,
                ver.name.takeIf { it.isNotBlank() && it != ver.resolution },
            ).joinToString(" / ")
            VersionPanelRow(
                primary = head.ifBlank { ver.name },
                secondary = sub.ifBlank { ver.name },
                selected = selectedVersionId != null && ver.id == selectedVersionId,
                focusRequester = if (idx == 0) firstFocus else null,
                onClick = { onPick(ver) },
            )
        }
    }
}

/** 右侧「选择版本」面板。 */
@Composable
internal fun DetailsVersionSidePanel(
    header: String,
    subtitle: String?,
    versions: List<MediaVersion>,
    selectedVersionId: String? = null,
    onPick: (MediaVersion) -> Unit,
    onPlayDefault: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(header, versions.size) {
        for (attempt in 0 until 5) {
            if (runCatching { firstFocus.requestFocus() }.isSuccess) break
            yield()
        }
    }
    DetailsSidePanelShell(width = 340.dp, modifier = modifier) {
        Text(header, style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        DetailsVersionListContent(
            subtitle = subtitle,
            versions = versions,
            selectedVersionId = selectedVersionId,
            firstFocus = firstFocus,
            onPick = onPick,
            onPlayDefault = onPlayDefault,
        )
    }
}

@Composable
internal fun DetailsAudioListContent(
    subtitle: String?,
    tracks: List<MediaAudioTrack>,
    selectedAudioOrder: Int?,
    firstFocus: FocusRequester?,
    onPick: (MediaAudioTrack) -> Unit,
) {
    if (!subtitle.isNullOrBlank()) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Spacer(Modifier.height(4.dp))
    tracks.forEachIndexed { idx, track ->
        val primary = formatAudioTrackCapsuleLabel(track)
        val rawTitle = track.title?.trim()?.takeIf { it.isNotEmpty() && it != primary }
        val layoutInText = track.channelLayout?.takeIf { it.isNotBlank() }?.let { lay ->
            lay in primary || (rawTitle != null && lay in rawTitle)
        } ?: false
        val secondary = listOfNotNull(
            rawTitle,
            track.channels?.takeIf { it > 0 && !layoutInText && rawTitle == null }?.let { "$it 声道" },
            if (track.isDefault) "默认轨" else null,
        ).joinToString(" · ").ifBlank { "音轨 ${track.audioOrderIndex + 1}" }
        VersionPanelRow(
            primary = primary,
            secondary = secondary,
            selected = selectedAudioOrder != null && track.audioOrderIndex == selectedAudioOrder,
            focusRequester = if (idx == 0) firstFocus else null,
            onClick = { onPick(track) },
        )
    }
}

/** 右侧「选择音轨」预选面板。 */
@Composable
internal fun DetailsAudioSidePanel(
    subtitle: String?,
    tracks: List<MediaAudioTrack>,
    selectedAudioOrder: Int?,
    onPick: (MediaAudioTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(tracks.size, selectedAudioOrder) {
        for (attempt in 0 until 5) {
            if (runCatching { firstFocus.requestFocus() }.isSuccess) break
            yield()
        }
    }
    DetailsSidePanelShell(width = 380.dp, modifier = modifier) {
        Text("选择音轨", style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        DetailsAudioListContent(
            subtitle = subtitle,
            tracks = tracks,
            selectedAudioOrder = selectedAudioOrder,
            firstFocus = firstFocus,
            onPick = onPick,
        )
    }
}

@Composable
internal fun DetailsCrossServerListContent(
    candidates: List<CrossServerVersionCandidate>,
    isSearching: Boolean,
    serverCount: Int,
    warning: String?,
    firstFocus: FocusRequester?,
    onSelect: (CrossServerVersionCandidate) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("共 ${candidates.size} 个", style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
        if (isSearching) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp, color = ArkTextSecondary)
        }
    }
    Spacer(Modifier.height(4.dp))
    if (warning != null && candidates.isNotEmpty()) {
        Text(warning, style = MaterialTheme.typography.bodySmall, color = ArkTextSecondary)
    }
    if (candidates.isEmpty()) {
        val emptyText = when {
            isSearching -> "搜索中…"
            warning != null -> warning
            serverCount == 0 -> "无可搜索服务器"
            serverCount == 1 -> "未找到其它版本"
            else -> "无结果"
        }
        var focused by remember { mutableStateOf(false) }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(DetailsCardShape10)
                .background(if (focused) CineArkGlassHighlightStrong else CineArkGlassHighlight)
                .border(
                    width = if (focused) 1.dp else 0.dp,
                    color = if (focused) CineArkGlassBorderStrong else Color.Transparent,
                    shape = DetailsCardShape10,
                )
                .then(if (firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .focusable()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (focused) CineArkTextBody else ArkTextSecondary,
            )
        }
    } else {
        candidates.forEachIndexed { idx, cand ->
            androidx.compose.runtime.key(cand.key) {
                CrossServerCandidateRow(
                    candidate = cand,
                    focusRequester = if (idx == 0) firstFocus else null,
                    onClick = { onSelect(cand) },
                )
            }
        }
    }
}

/** 右侧「搜索其它版本」跨服务器搜索面板。 */
@Composable
internal fun DetailsCrossServerVersionPanel(
    candidates: List<CrossServerVersionCandidate>,
    isSearching: Boolean,
    serverCount: Int,
    warning: String?,
    onSelect: (CrossServerVersionCandidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(candidates.isEmpty()) { runCatching { firstFocus.requestFocus() } }
    DetailsSidePanelShell(width = 356.dp, modifier = modifier) {
        Text("搜索其它版本", style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        DetailsCrossServerListContent(
            candidates = candidates,
            isSearching = isSearching,
            serverCount = serverCount,
            warning = warning,
            firstFocus = firstFocus,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun CrossServerCandidateRow(
    candidate: CrossServerVersionCandidate,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(DetailsCardShape10)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = candidate.serverLabel,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = candidate.resolutionSpec,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (focused) CineArkTextOnFocusMuted else CineArkTextBody,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = candidate.detailSpec,
            style = MaterialTheme.typography.bodySmall,
            color = if (focused) CineArkTextOnFocusMuted else ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DetailsEpisodeMenuSidePanel(
    epTitle: String,
    isFavorite: Boolean,
    isPlayed: Boolean,
    onSelectVersion: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onShowOverview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(epTitle) {
        for (attempt in 0 until 5) {
            if (runCatching { firstFocus.requestFocus() }.isSuccess) break
            yield()
        }
    }
    DetailsSidePanelShell(width = 320.dp, horizontalPadding = 18.dp, modifier = modifier) {
        Text(
            text = epTitle,
            style = MaterialTheme.typography.titleLarge,
            color = ArkTextPrimary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(4.dp))
        EpisodeMenuRow(
            icon = Icons.Filled.Layers,
            label = "选择版本",
            trailingChevron = true,
            focusRequester = firstFocus,
            onClick = onSelectVersion,
        )
        EpisodeMenuRow(
            icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            label = if (isFavorite) "取消收藏" else "收藏",
            activeTint = isFavorite,
            onClick = onToggleFavorite,
        )
        EpisodeMenuRow(
            icon = Icons.Filled.CheckCircle,
            label = if (isPlayed) "标为未看" else "标为已看",
            activeTint = isPlayed,
            onClick = onTogglePlayed,
        )
        EpisodeMenuRow(
            icon = Icons.Filled.Info,
            label = "查看简介",
            onClick = onShowOverview,
        )
    }
}

@Composable
internal fun EpisodeMenuRow(
    icon: ImageVector,
    label: String,
    trailingChevron: Boolean = false,
    activeTint: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(DetailsCardShape10)
            .background(if (focused) ArkFocusBg else Color.Transparent)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = when {
                focused -> ArkFocusText
                activeTint -> DetailsAccentGold
                else -> ArkTextPrimary
            },
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingChevron) {
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = if (focused) ArkFocusText else ArkTextSecondary,
            )
        }
    }
}

@Composable
private fun VersionPanelRow(
    primary: String,
    secondary: String,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(DetailsCardShape10)
            .background(if (focused) ArkFocusBg else CineArkGlassHighlight)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = primary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (focused) ArkFocusText else ArkTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = secondary,
                style = MaterialTheme.typography.bodySmall,
                color = if (focused) CineArkTextOnFocusMuted else ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = if (focused) ArkFocusText else DetailsAccentGold,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
