package app.cineark.tv.feature.details

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.adaptive.ArkCompactBackButton
import app.cineark.tv.core.ui.adaptive.LocalArkUiProfile
import app.cineark.tv.core.ui.adaptive.horizontalDisplayCutoutPadding
import app.cineark.tv.core.ui.adaptive.rememberCompactTopSafePadding
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.CineArkSuccessSoft
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.CineArkTextDim
import app.cineark.tv.core.ui.theme.CineArkTextSubtle
import app.cineark.tv.core.ui.theme.CineArkWarning
import app.cineark.tv.core.ui.theme.CineArkWarningSoft
import app.cineark.tv.feature.server.DetailsMediaAudioItem
import app.cineark.tv.feature.server.DetailsMediaInfoSpec
import app.cineark.tv.feature.server.DetailsMediaSpecTile
import app.cineark.tv.feature.server.DetailsMediaSubtitleItem
import app.cineark.tv.feature.server.MediaVersion
import app.cineark.tv.feature.server.formatDistinctMediaInfoVersionLabels

private val MobileMediaInfoTileShape = RoundedCornerShape(10.dp)
private val MobileMediaInfoCardShape = RoundedCornerShape(12.dp)
private val MobileMediaInfoChipShape = RoundedCornerShape(6.dp)
private val MobileMediaInfoSwitcherShape = RoundedCornerShape(12.dp)
private val MobileMediaInfoSwitcherPillShape = RoundedCornerShape(9.dp)
private val MobileMediaInfoActiveTrackBrush = Brush.linearGradient(
    colors = listOf(
        CineArkPrimary.copy(alpha = 0.20f),
        CineArkGlassFillWarm,
    ),
)

/** 极简细线规格明细图标（圆角细框 + 两条参数线 + 点缀圆点，无圆圈无方底）。 */
@Composable
internal fun DetailsSpecDetailIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val strokePx = (size.minDimension * 0.085f).coerceAtLeast(1.3f)
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val left = size.width * 0.12f
        val top = size.height * 0.19f
        val rectW = size.width * 0.76f
        val rectH = size.height * 0.62f
        drawRoundRect(
            color = tint,
            topLeft = Offset(left, top),
            size = Size(rectW, rectH),
            cornerRadius = CornerRadius(size.minDimension * 0.14f, size.minDimension * 0.14f),
            style = stroke,
        )
        val lineX = size.width * 0.30f
        drawLine(
            color = tint,
            start = Offset(lineX, size.height * 0.40f),
            end = Offset(size.width * 0.70f, size.height * 0.40f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(lineX, size.height * 0.56f),
            end = Offset(size.width * 0.56f, size.height * 0.56f),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = tint,
            radius = strokePx * 0.72f,
            center = Offset(size.width * 0.68f, size.height * 0.56f),
        )
    }
}

/** 极简细线右向箭头 ›，搭配规格明细图标使用。 */
@Composable
internal fun DetailsSpecChevronIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val strokePx = (size.minDimension * 0.12f).coerceAtLeast(1.4f)
        val path = Path().apply {
            moveTo(size.width * 0.36f, size.height * 0.24f)
            lineTo(size.width * 0.64f, size.height * 0.50f)
            lineTo(size.width * 0.36f, size.height * 0.76f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * 移动端 / 平板端全屏毛玻璃媒体信息页：
 * - 紧凑手机竖屏：按「视频规格 → 音频轨道 → 字幕轨道 → 底部极弱化文件脚注」顺序排布
 * - 平板宽屏：左右 5:7 双栏一屏全览 + 底部极弱化文件脚注
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailsMediaInfoOverlay(
    title: String,
    subtitle: String?,
    spec: DetailsMediaInfoSpec,
    availableVersions: List<MediaVersion>,
    activeVersionId: String?,
    selectedAudioOrder: Int?,
    versionTitleHints: List<String>,
    itemYear: Int?,
    onSelectVersionId: (String) -> Unit,
    onSelectAudioOrder: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val profile = LocalArkUiProfile.current
    val isCompactMobile = profile.isMobileLayout
    val topSafePad = if (isCompactMobile) rememberCompactTopSafePadding(extra = 8.dp) else 24.dp
    val sidePad = if (isCompactMobile) 18.dp else 48.dp
    val scrollState = rememberScrollState()
    var subsExpanded by remember(activeVersionId) { mutableStateOf(false) }
    var fileExpanded by remember(activeVersionId) { mutableStateOf(false) }

    val hasSelectableAudio = remember(spec.audioTracks) { spec.audioTracks.any { it.audioOrderIndex >= 0 } }
    val effectiveSelectedAudioOrder = remember(spec.audioTracks, selectedAudioOrder) {
        selectedAudioOrder
            ?: spec.audioTracks.firstOrNull { it.audioOrderIndex >= 0 && it.isDefault }?.audioOrderIndex
            ?: spec.audioTracks.firstOrNull { it.audioOrderIndex >= 0 }?.audioOrderIndex
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(60f)
            .background(CineArkScrimSolid.copy(alpha = 0.96f))
            .pointerInput(Unit) { detectTapGestures {} }
            .horizontalDisplayCutoutPadding()
            .navigationBarsPadding(),
    ) {
        // 顶栏
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = sidePad, end = sidePad, top = topSafePad, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArkCompactBackButton(onClick = onDismiss)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            DetailsSpecDetailIcon(
                                tint = CineArkGoldLight,
                                modifier = Modifier.size(if (isCompactMobile) 18.dp else 21.dp),
                            )
                            Text(
                                text = title,
                                style = if (isCompactMobile) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = ArkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        spec.summaryPill?.takeIf { it.isNotBlank() }?.let { summaryPill ->
                            Box(
                                modifier = Modifier
                                    .clip(MobileMediaInfoChipShape)
                                    .background(CineArkPrimary.copy(alpha = 0.16f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = summaryPill,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CineArkGoldLight,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = ArkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!isCompactMobile && availableVersions.size > 1) {
                    MobileMediaInfoVersionSwitcher(
                        availableVersions = availableVersions,
                        activeVersionId = activeVersionId,
                        versionTitleHints = versionTitleHints,
                        itemYear = itemYear,
                        onSelectVersionId = onSelectVersionId,
                    )
                }
            }

            if (isCompactMobile && availableVersions.size > 1) {
                MobileMediaInfoVersionSwitcher(
                    availableVersions = availableVersions,
                    activeVersionId = activeVersionId,
                    versionTitleHints = versionTitleHints,
                    itemYear = itemYear,
                    onSelectVersionId = onSelectVersionId,
                )
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f), thickness = 1.dp)

        // 主体滚区：使用 BoxWithConstraints 保证底部文件脚注在内容短时稳稳沉底
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val minBodyHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .heightIn(min = minBodyHeight)
                    .padding(horizontal = sidePad, vertical = 18.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                if (isCompactMobile) {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        MobileVideoSpecsBlock(spec = spec)
                        if (spec.audioTracks.isNotEmpty()) {
                            MobileAudioTracksBlock(
                                tracks = spec.audioTracks,
                                hasSelectableAudio = hasSelectableAudio,
                                effectiveSelectedAudioOrder = effectiveSelectedAudioOrder,
                                twoColumns = false,
                                onSelectAudioOrder = onSelectAudioOrder,
                            )
                        }
                        if (spec.subtitleTracks.isNotEmpty()) {
                            MobileSubtitleTracksBlock(
                                tracks = spec.subtitleTracks,
                                expanded = subsExpanded,
                                twoColumns = false,
                                onToggleExpand = { subsExpanded = !subsExpanded },
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(5f)) {
                            MobileVideoSpecsBlock(spec = spec)
                        }
                        Column(
                            modifier = Modifier.weight(7f),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            if (spec.audioTracks.isNotEmpty()) {
                                MobileAudioTracksBlock(
                                    tracks = spec.audioTracks,
                                    hasSelectableAudio = hasSelectableAudio,
                                    effectiveSelectedAudioOrder = effectiveSelectedAudioOrder,
                                    twoColumns = true,
                                    onSelectAudioOrder = onSelectAudioOrder,
                                )
                            }
                            if (spec.subtitleTracks.isNotEmpty()) {
                                MobileSubtitleTracksBlock(
                                    tracks = spec.subtitleTracks,
                                    expanded = subsExpanded,
                                    twoColumns = true,
                                    onToggleExpand = { subsExpanded = !subsExpanded },
                                )
                            }
                        }
                    }
                }

                // 底部极弱化单行文件脚注（低调沉底，无复制按钮）
                if (!spec.fileName.isNullOrBlank() || !spec.filePath.isNullOrBlank()) {
                    MobileQuietFileFooter(
                        fileName = spec.fileName,
                        filePath = spec.filePath,
                        expanded = fileExpanded,
                        onToggle = { fileExpanded = !fileExpanded },
                    )
                }
            }
        }
    }
}

@Composable
private fun MobileMediaInfoVersionSwitcher(
    availableVersions: List<MediaVersion>,
    activeVersionId: String?,
    versionTitleHints: List<String>,
    itemYear: Int?,
    onSelectVersionId: (String) -> Unit,
) {
    val versionLabels = remember(availableVersions, versionTitleHints, itemYear) {
        formatDistinctMediaInfoVersionLabels(availableVersions, versionTitleHints, itemYear)
    }
    Row(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .clip(MobileMediaInfoSwitcherShape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, CineArkGlassBorder, MobileMediaInfoSwitcherShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        availableVersions.forEachIndexed { idx, ver ->
            val isSelected = ver.id == activeVersionId || (activeVersionId == null && idx == 0)
            val label = versionLabels.getOrElse(idx) { ver.name }
            Box(
                modifier = Modifier
                    .clip(MobileMediaInfoSwitcherPillShape)
                    .background(if (isSelected) CineArkPrimary.copy(alpha = 0.24f) else Color.Transparent)
                    .border(
                        width = if (isSelected) 1.dp else 0.dp,
                        color = if (isSelected) CineArkPrimary.copy(alpha = 0.72f) else Color.Transparent,
                        shape = MobileMediaInfoSwitcherPillShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { if (!isSelected) onSelectVersionId(ver.id) }
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) CineArkGoldLight else ArkTextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MobileVideoSpecsBlock(spec: DetailsMediaInfoSpec) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "视频规格",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = DetailsAccentGold,
            )
            spec.resolutionHeader?.takeIf { it.isNotBlank() }?.let { resHeader ->
                Text(
                    text = resHeader,
                    style = MaterialTheme.typography.bodySmall,
                    color = ArkTextSecondary,
                )
            }
        }

        spec.dvNotice?.takeIf { it.isNotBlank() }?.let { dvNotice ->
            val tintBg = if (spec.dvNoticeIsWarning) CineArkWarning.copy(alpha = 0.12f) else CineArkInfo.copy(alpha = 0.12f)
            val tintBorder = if (spec.dvNoticeIsWarning) CineArkWarning.copy(alpha = 0.34f) else CineArkInfo.copy(alpha = 0.34f)
            val tintFg = if (spec.dvNoticeIsWarning) CineArkWarningSoft else CineArkInfoSoft
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MobileMediaInfoCardShape)
                    .background(tintBg)
                    .border(1.dp, tintBorder, MobileMediaInfoCardShape)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = tintFg,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = dvNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = tintFg,
                )
            }
        }

        if (spec.videoTiles.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                spec.videoTiles.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { tile ->
                            MobileSpecTileCard(tile = tile, modifier = Modifier.weight(1f))
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileSpecTileCard(
    tile: DetailsMediaSpecTile,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(MobileMediaInfoTileShape)
            .background(Color.White.copy(alpha = 0.045f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), MobileMediaInfoTileShape)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = tile.label,
            style = MaterialTheme.typography.labelSmall,
            color = CineArkTextSubtle,
            maxLines = 1,
        )
        Text(
            text = tile.value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobileAudioTracksBlock(
    tracks: List<DetailsMediaAudioItem>,
    hasSelectableAudio: Boolean,
    effectiveSelectedAudioOrder: Int?,
    twoColumns: Boolean,
    onSelectAudioOrder: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "音频轨道 (${tracks.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = DetailsAccentGold,
            )
            if (hasSelectableAudio) {
                Text(
                    text = "点选同步切换",
                    style = MaterialTheme.typography.labelSmall,
                    color = CineArkTextSubtle,
                )
            }
        }
        val cols = if (twoColumns) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tracks.chunked(cols).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowItems.forEach { track ->
                        val selectable = track.audioOrderIndex >= 0
                        val selected = selectable && track.audioOrderIndex == effectiveSelectedAudioOrder
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(MobileMediaInfoCardShape)
                                .then(
                                    if (selected) Modifier.background(MobileMediaInfoActiveTrackBrush, MobileMediaInfoCardShape)
                                    else Modifier.background(Color.White.copy(alpha = 0.045f), MobileMediaInfoCardShape),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) CineArkPrimary.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.10f),
                                    shape = MobileMediaInfoCardShape,
                                )
                                .then(
                                    if (selectable) {
                                        Modifier.clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) { onSelectAudioOrder(track.audioOrderIndex) }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = track.languageLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ArkTextPrimary,
                                    )
                                    track.codecLabel?.takeIf { it.isNotBlank() }?.let { codecLabel ->
                                        Box(
                                            modifier = Modifier
                                                .clip(MobileMediaInfoChipShape)
                                                .background(CineArkInfo.copy(alpha = 0.18f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = codecLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = CineArkInfoSoft,
                                            )
                                        }
                                    }
                                    if (track.isAtmos) {
                                        Box(
                                            modifier = Modifier
                                                .clip(MobileMediaInfoChipShape)
                                                .background(CineArkPrimary.copy(alpha = 0.22f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = "Atmos",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = CineArkGoldLight,
                                            )
                                        }
                                    }
                                    if (track.isDefault) {
                                        Text(
                                            text = "· 默认",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ArkTextSecondary,
                                        )
                                    }
                                }
                                if (track.subtitleLine.isNotBlank()) {
                                    Text(
                                        text = track.subtitleLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArkTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "已选中",
                                    tint = CineArkGoldLight,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    if (twoColumns && rowItems.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobileSubtitleTracksBlock(
    tracks: List<DetailsMediaSubtitleItem>,
    expanded: Boolean,
    twoColumns: Boolean,
    onToggleExpand: () -> Unit,
) {
    val collapsedLimit = 6
    val shownSubs = if (expanded) tracks else tracks.take(collapsedLimit)
    val hasHiddenSubs = tracks.size > collapsedLimit
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "字幕轨道 (${tracks.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = DetailsAccentGold,
            )
            if (hasHiddenSubs) {
                Text(
                    text = if (expanded) "收起其余字幕" else "展开全部 ${tracks.size} 条",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = CineArkGoldLight,
                    modifier = Modifier
                        .clip(MobileMediaInfoChipShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onToggleExpand,
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        val cols = if (twoColumns) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            shownSubs.chunked(cols).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowItems.forEach { sub ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(MobileMediaInfoCardShape)
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(1.dp, Color.White.copy(alpha = 0.09f), MobileMediaInfoCardShape)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = sub.languageLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArkTextPrimary,
                                )
                                sub.codecLabel?.takeIf { it.isNotBlank() }?.let { codecLabel ->
                                    Box(
                                        modifier = Modifier
                                            .clip(MobileMediaInfoChipShape)
                                            .background(Color.White.copy(alpha = 0.10f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = codecLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CineArkTextBody,
                                        )
                                    }
                                }
                                Text(
                                    text = if (sub.isExternal) "外挂" else "内封",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (sub.isExternal) CineArkSuccessSoft else ArkTextSecondary,
                                )
                                if (sub.isDefault) {
                                    Text(
                                        text = "· 默认",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CineArkGoldLight,
                                    )
                                }
                            }
                            sub.title?.takeIf { it.isNotBlank() }?.let { subTitle ->
                                Text(
                                    text = subTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CineArkTextSubtle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (twoColumns && rowItems.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileQuietFileFooter(
    fileName: String?,
    filePath: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val primaryLine = fileName ?: filePath.orEmpty()
    val canExpand = !filePath.isNullOrBlank() && filePath != primaryLine
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
    ) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 1.dp)
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (canExpand) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onToggle,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "文件",
                    style = MaterialTheme.typography.labelSmall,
                    color = CineArkTextDim,
                )
                Text(
                    text = primaryLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp,
                    ),
                    color = if (expanded) CineArkTextSubtle else CineArkTextDim,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (canExpand) {
                    Text(
                        text = if (expanded) "收起" else "路径 ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = CineArkTextDim,
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded && canExpand,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Text(
                    text = filePath.orEmpty(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp,
                    ),
                    color = CineArkTextDim,
                    modifier = Modifier.padding(start = 32.dp),
                )
            }
        }
    }
}
