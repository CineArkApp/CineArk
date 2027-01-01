package app.cineark.tv.feature.details

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillStrong
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextOnFocusMuted
import app.cineark.tv.core.ui.theme.DynamicRangeSpecRow
import app.cineark.tv.core.ui.theme.rememberArkPivotBringIntoViewSpec
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.core.model.formatDynamicRangeLabel
import app.cineark.tv.core.model.normalizeDvProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import app.cineark.tv.feature.server.CrossServerVersionCandidate
import app.cineark.tv.feature.server.FormattedVersionRow
import app.cineark.tv.feature.server.formatAudioTrackCapsuleLabel
import app.cineark.tv.feature.server.stripVersionTitlePrefix

internal val DetailsPosterShape14 = RoundedCornerShape(14.dp)
internal val DetailsSidePanelShape = RoundedCornerShape(18.dp)
internal val DetailsSidePanelFocusBrush = Brush.linearGradient(
    colors = listOf(
        app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.GradientStart,
        app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.GradientEnd,
    ),
)
internal val DetailsSidePanelFocusBorder = CineArkGoldLight.copy(alpha = 0.90f)
internal val DetailsSidePanelFocusSubText = app.cineark.tv.core.ui.theme.CineArkPalette.SidePanelFocus.SubtitleText


/** 详情页右侧毛玻璃侧栏共用壳。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun DetailsSidePanelShell(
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
    titleHints: List<String> = listOfNotNull(subtitle),
    itemYear: Int? = null,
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
            secondary = "播放默认片源",
            focusRequester = firstFocus,
            onClick = onPlayDefault,
        )
    } else {
        versions.forEachIndexed { idx, ver ->
            val row = formatCleanTvVersionRow(ver, titleHints = titleHints, itemYear = itemYear)
            VersionPanelRow(
                primary = row.primaryText,
                secondary = row.secondaryText,
                selected = selectedVersionId != null && ver.id == selectedVersionId,
                focusRequester = if (idx == 0) firstFocus else null,
                primaryContent = { focused ->
                    DynamicRangeSpecRow(
                        leadingText = row.leadingText,
                        videoRange = row.videoRange,
                        dvProfile = row.dvProfile,
                        trailingText = row.trailingText,
                        textStyle = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textColor = if (focused) Color.White else ArkTextPrimary,
                        onLightSurface = false,
                        fallbackText = row.primaryText,
                        chipFontSize = 12.sp,
                    )
                },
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
    modifier: Modifier = Modifier,
    selectedVersionId: String? = null,
    onPick: (MediaVersion) -> Unit,
    onPlayDefault: () -> Unit,
    titleHints: List<String> = listOfNotNull(subtitle),
    itemYear: Int? = null,
) {
    val firstFocus = remember { FocusRequester() }
    var panelHasFocus by remember { mutableStateOf(false) }
    val latestPanelHasFocus by rememberUpdatedState(panelHasFocus)
    LaunchedEffect(header, versions.size) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            val ok = runCatching { firstFocus.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestPanelHasFocus) break
            if (attempt >= 3) delay(16)
        }
    }
    DetailsSidePanelShell(
        width = 340.dp,
        modifier = modifier.onFocusChanged { panelHasFocus = it.hasFocus },
    ) {
        Text(header, style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        DetailsVersionListContent(
            subtitle = subtitle,
            versions = versions,
            selectedVersionId = selectedVersionId,
            firstFocus = firstFocus,
            onPick = onPick,
            onPlayDefault = onPlayDefault,
            titleHints = titleHints,
            itemYear = itemYear,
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
    if (tracks.isEmpty()) {
        var emptyFocused by remember { mutableStateOf(false) }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(DetailsCardShape10)
                .then(
                    if (emptyFocused) {
                        Modifier
                            .background(DetailsSidePanelFocusBrush, DetailsCardShape10)
                            .border(2.dp, DetailsSidePanelFocusBorder, DetailsCardShape10)
                    } else {
                        Modifier.background(CineArkGlassHighlight, DetailsCardShape10)
                    },
                )
                .then(if (firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                .onFocusChanged { emptyFocused = it.isFocused || it.hasFocus }
                .focusable()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "暂无可选音轨",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (emptyFocused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (emptyFocused) Color.White else ArkTextSecondary,
            )
            Text(
                text = "按返回键关闭",
                style = MaterialTheme.typography.labelSmall,
                color = if (emptyFocused) DetailsSidePanelFocusSubText else ArkTextSecondary.copy(alpha = 0.78f),
            )
        }
    } else {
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
    var panelHasFocus by remember { mutableStateOf(false) }
    val latestPanelHasFocus by rememberUpdatedState(panelHasFocus)
    LaunchedEffect(tracks.size, selectedAudioOrder) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            val ok = runCatching { firstFocus.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestPanelHasFocus) break
            if (attempt >= 3) delay(16)
        }
    }
    DetailsSidePanelShell(
        width = 380.dp,
        modifier = modifier.onFocusChanged { panelHasFocus = it.hasFocus },
    ) {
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

/** 右侧「选择分季」面板（多季剧集统一折叠为单颗下拉胶囊，打开此面板高速纵向选季）。 */
@Composable
internal fun DetailsSeasonSidePanel(
    subtitle: String?,
    seasons: List<LibraryItem>,
    selectedSeasonId: String?,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedIdx = remember(seasons, selectedSeasonId) {
        seasons.indexOfFirst { it.id == selectedSeasonId }.coerceAtLeast(0)
    }
    val selectedFocus = remember { FocusRequester() }
    var panelHasFocus by remember { mutableStateOf(false) }
    val latestPanelHasFocus by rememberUpdatedState(panelHasFocus)
    LaunchedEffect(seasons.size, selectedSeasonId) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            val ok = runCatching { selectedFocus.requestFocus() }.isSuccess
            withFrameNanos { }
            if (ok && latestPanelHasFocus) break
            if (attempt >= 3) delay(16)
        }
    }
    DetailsSidePanelShell(
        width = 328.dp,
        modifier = modifier.onFocusChanged { panelHasFocus = it.hasFocus },
    ) {
        Text("选择分季", style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = "$subtitle · 共 ${seasons.size} 季",
                style = MaterialTheme.typography.bodySmall,
                color = ArkTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(4.dp))
        seasons.forEachIndexed { idx, season ->
            val primary = season.parentIndexNumber?.let { "第 $it 季" } ?: season.name.ifBlank { "第 ${idx + 1} 季" }
            val isSelected = season.id == selectedSeasonId || (selectedSeasonId == null && idx == 0)
            val secondary = buildList {
                season.year?.let { add("$it") }
                season.name.trim().takeIf { it.isNotEmpty() && it != primary }?.let { add(it) }
                when {
                    season.userDataPlayed -> add("已看完")
                    (season.unplayedItemCount ?: 0) > 0 -> add("剩余 ${season.unplayedItemCount} 集")
                }
            }.joinToString(" · ").ifBlank { if (isSelected) "当前分季" else "按确定切换" }
            VersionPanelRow(
                primary = primary,
                secondary = secondary,
                selected = isSelected,
                focusRequester = if (idx == selectedIdx) selectedFocus else null,
                onClick = { onPick(season.id) },
            )
        }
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
            serverCount == 1 -> "未找到其它片源"
            else -> "无结果"
        }
        var focused by remember { mutableStateOf(false) }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(DetailsCardShape10)
                .then(
                    if (focused) {
                        Modifier
                            .background(DetailsSidePanelFocusBrush, DetailsCardShape10)
                            .border(2.dp, DetailsSidePanelFocusBorder, DetailsCardShape10)
                    } else {
                        Modifier.background(CineArkGlassHighlight, DetailsCardShape10)
                    },
                )
                .then(if (firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus }
                .focusable()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (focused) Color.White else ArkTextSecondary,
            )
            if (!isSearching) {
                Text(
                    text = "按返回键关闭",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) DetailsSidePanelFocusSubText else ArkTextSecondary.copy(alpha = 0.78f),
                )
            }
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
    LaunchedEffect(candidates.isEmpty(), candidates.size) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { firstFocus.requestFocus() }.isSuccess) break
        }
    }
    DetailsSidePanelShell(width = 356.dp, modifier = modifier) {
        Text("搜索其它片源", style = MaterialTheme.typography.titleLarge, color = ArkTextPrimary)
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

internal data class CrossServerCandidateDisplaySpec(
    val leadingResolution: String?,
    val videoRange: String?,
    val dvProfile: String?,
)

/** 解析跨服候选条目的展示规格：存在具体 MediaVersion 时仅使用该版本自身字段，禁止泄漏条目首版本的 DV Profile。 */
internal fun resolveCrossServerCandidateSpec(
    candidate: CrossServerVersionCandidate,
): CrossServerCandidateDisplaySpec {
    val ver = candidate.version
    return if (ver != null) {
        CrossServerCandidateDisplaySpec(
            leadingResolution = ver.resolution,
            videoRange = ver.videoRange,
            dvProfile = normalizeDvProfile(ver.dvProfile),
        )
    } else {
        CrossServerCandidateDisplaySpec(
            leadingResolution = candidate.item.resolution,
            videoRange = candidate.item.videoRange,
            dvProfile = normalizeDvProfile(candidate.item.dvProfile),
        )
    }
}

@Composable
internal fun CrossServerCandidateRow(
    candidate: CrossServerVersionCandidate,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused && profile.useFocusZoom) 1.02f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "cross_server_row_scale",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(DetailsCardShape10)
            .then(
                if (focused) {
                    Modifier
                        .background(DetailsSidePanelFocusBrush, DetailsCardShape10)
                        .border(2.dp, DetailsSidePanelFocusBorder, DetailsCardShape10)
                } else {
                    Modifier.background(CineArkGlassHighlight, DetailsCardShape10)
                },
            )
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
            color = if (focused) Color.White else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val ver = candidate.version
        val spec = resolveCrossServerCandidateSpec(candidate)
        if (spec.dvProfile != null) {
            val bitrateStr = ver?.bitrate?.let {
                if (it >= 1_000_000L) "%.1f Mbps".format(it / 1_000_000.0) else "${it / 1000L} kbps"
            }
            DynamicRangeSpecRow(
                leadingText = spec.leadingResolution,
                videoRange = spec.videoRange,
                dvProfile = spec.dvProfile,
                trailingText = bitrateStr,
                textStyle = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                textColor = if (focused) DetailsSidePanelFocusSubText else CineArkTextBody,
                onLightSurface = false,
                fallbackText = candidate.resolutionSpec,
                chipFontSize = 11.sp,
            )
        } else {
            Text(
                text = candidate.resolutionSpec,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (focused) DetailsSidePanelFocusSubText else CineArkTextBody,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = candidate.detailSpec,
            style = MaterialTheme.typography.bodySmall,
            color = if (focused) DetailsSidePanelFocusSubText.copy(alpha = 0.85f) else ArkTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun resolveTvVersionAudioSummary(version: MediaVersion): String? {
    version.audioSummary?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val track = version.audioTracks.firstOrNull { it.isDefault } ?: version.audioTracks.firstOrNull() ?: return null
    val codec = track.codec?.trim()?.takeIf { it.isNotEmpty() }
    val layout = track.channelLayout?.trim()?.takeIf { it.isNotEmpty() }
    return buildList {
        if (codec != null) add(codec)
        if (layout != null && (codec == null || layout !in codec)) add(layout)
    }.joinToString(" ").takeIf { it.isNotBlank() }
}

private fun formatTvBitrateShort(bps: Long): String =
    if (bps >= 1_000_000L) String.format(java.util.Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0)
    else "${(bps / 1_000L).coerceAtLeast(1L)} kbps"

private fun formatTvFileSizeShort(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return when {
        gb >= 1.0 -> "${String.format(java.util.Locale.ROOT, "%.2f", gb).trimEnd('0').trimEnd('.')} GB"
        bytes >= 1024L * 1024L -> "${bytes / (1024 * 1024)} MB"
        else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

/** TV 端精简多片源胶囊文案：优先展示「分辨率 · 动态范围 · 音频」，剥离冗长字幕与文件名噪音。 */
internal fun formatCleanTvVersionCapsuleLabel(
    version: MediaVersion,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): String {
    val res = version.resolution?.trim()?.takeIf { it.isNotEmpty() }
    val rangeLabel = formatDynamicRangeLabel(version.videoRange, version.dvProfile)
    val audio = resolveTvVersionAudioSummary(version)
    val fallbackBitrate = if (audio == null) {
        version.bitrate?.takeIf { it > 0L }?.let(::formatTvBitrateShort)
    } else null
    val parts = listOfNotNull(res, rangeLabel, audio, fallbackBitrate)
    return if (parts.isNotEmpty()) {
        parts.joinToString(" · ")
    } else {
        stripVersionTitlePrefix(version.name, titleHints, itemYear).ifBlank { "默认片源" }
    }
}

private val RAW_RELEASE_VERSION_NAME_REGEX = Regex(
    """(?i)(\.(mkv|mp4|m2ts|ts|avi|mov|iso|strm|webm|flv|wmv)$|(\b(2160p|1080p|720p|480p|web[-.]?dl|webrip|bluray|blu[-.]?ray|remux|bdrip|hdrip|hdtv|x264|x265|h264|h265|hevc|av1|aac|ac3|eac3|dts|truehd|atmos)\b.*){2,})""",
)

/** TV 端精简多片源列表行：主行突出分辨率/动态范围/音轨，次行保留可区分的非原始文件名标签与视频编码·码率·体积。 */
internal fun formatCleanTvVersionRow(
    version: MediaVersion,
    titleHints: List<String> = emptyList(),
    itemYear: Int? = null,
): FormattedVersionRow {
    val cleanName = stripVersionTitlePrefix(version.name, titleHints, itemYear)
        .ifBlank { version.name.trim().ifBlank { "默认片源" } }
    val res = version.resolution?.trim()?.takeIf { it.isNotEmpty() }
    val rangeLabel = formatDynamicRangeLabel(version.videoRange, version.dvProfile)
    val audio = resolveTvVersionAudioSummary(version)
    val hasPrimarySpec = res != null || rangeLabel != null || audio != null
    val leadingText = if (hasPrimarySpec) res else cleanName
    val primaryText = if (hasPrimarySpec) {
        listOfNotNull(res, rangeLabel, audio).joinToString(" · ")
    } else {
        cleanName
    }
    val distinctName = if (hasPrimarySpec) {
        cleanName.takeIf { name ->
            name.isNotBlank() &&
                name.length <= 28 &&
                !name.equals("默认片源", ignoreCase = true) &&
                !name.equals(primaryText, ignoreCase = true) &&
                !name.equals(res, ignoreCase = true) &&
                !RAW_RELEASE_VERSION_NAME_REGEX.containsMatchIn(name)
        }
    } else null
    val codec = version.videoCodec?.trim()?.takeIf { it.isNotEmpty() }
    val mbps = version.bitrate?.takeIf { it > 0L }?.let(::formatTvBitrateShort)
    val sizeLabel = version.sizeBytes?.takeIf { it > 0L }?.let(::formatTvFileSizeShort)
    val containerLabel = if (codec == null && mbps == null && sizeLabel == null) {
        version.container?.trim()?.takeIf { it.isNotEmpty() && !it.equals("strm", ignoreCase = true) }?.uppercase()
    } else null
    val secondaryText = listOfNotNull(distinctName, codec, mbps, sizeLabel, containerLabel).joinToString(" · ")
    return FormattedVersionRow(
        leadingText = leadingText,
        videoRange = version.videoRange,
        dvProfile = version.dvProfile,
        trailingText = audio,
        primaryText = primaryText,
        secondaryText = secondaryText,
    )
}

