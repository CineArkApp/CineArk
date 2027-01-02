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
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFillWarm
import app.cineark.tv.core.ui.theme.CineArkGoldLight
import app.cineark.tv.core.ui.theme.CineArkInfo
import app.cineark.tv.core.ui.theme.CineArkInfoSoft
import app.cineark.tv.core.ui.theme.CineArkPrimary
import app.cineark.tv.core.ui.theme.CineArkScrimSolid
import app.cineark.tv.core.ui.theme.FocusAttachmentCounter
import app.cineark.tv.core.ui.theme.trackFocusAttachment
import kotlinx.coroutines.launch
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

private val MediaInfoTileShape = RoundedCornerShape(10.dp)
private val MediaInfoCardShape = RoundedCornerShape(12.dp)
private val MediaInfoChipShape = RoundedCornerShape(6.dp)
private val MediaInfoSwitcherShape = RoundedCornerShape(12.dp)
private val MediaInfoSwitcherPillShape = RoundedCornerShape(9.dp)
private val MediaInfoActiveTrackBrush = Brush.linearGradient(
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
 * TV 端全屏毛玻璃媒体信息页：
 * - 顶栏：细线规格图标 + 片名 + 封装/体积/码率胶囊 + 多片源切换 + 返回
 * - 主体：左栏（5/12）视频规格参数网格，右栏（7/12）可同步切换的音频轨道与可展开字幕轨道
 * - 底部：极弱化单行文件脚注（默认隐藏完整路径，按确认展开，无复制按钮）
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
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
    val firstFocus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    var subsExpanded by remember(activeVersionId) { mutableStateOf(false) }
    var fileExpanded by remember(activeVersionId) { mutableStateOf(false) }

    val hasSelectableAudio = remember(spec.audioTracks) { spec.audioTracks.any { it.audioOrderIndex >= 0 } }
    val effectiveSelectedAudioOrder = remember(spec.audioTracks, selectedAudioOrder) {
        selectedAudioOrder
            ?: spec.audioTracks.firstOrNull { it.audioOrderIndex >= 0 && it.isDefault }?.audioOrderIndex
            ?: spec.audioTracks.firstOrNull { it.audioOrderIndex >= 0 }?.audioOrderIndex
    }

    LaunchedEffect(title) {
        for (attempt in 0 until 8) {
            withFrameNanos { }
            if (runCatching { firstFocus.requestFocus() }.isSuccess) break
        }
    }

    val focusAssignedToVersion = availableVersions.size > 1
    val focusAssignedToAudio = !focusAssignedToVersion && hasSelectableAudio
    val focusAssignedToClose = !focusAssignedToVersion && !focusAssignedToAudio

    Column(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(60f)
            .background(CineArkScrimSolid.copy(alpha = 0.96f))
            .pointerInput(Unit) { detectTapGestures {} }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        // 顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 56.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DetailsSpecDetailIcon(
                        tint = CineArkGoldLight,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = ArkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    spec.summaryPill?.takeIf { it.isNotBlank() }?.let { summaryPill ->
                        Box(
                            modifier = Modifier
                                .clip(MediaInfoChipShape)
                                .background(CineArkPrimary.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = summaryPill,
                                style = MaterialTheme.typography.labelMedium,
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

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (availableVersions.size > 1) {
                    val versionLabels = remember(availableVersions, versionTitleHints, itemYear) {
                        formatDistinctMediaInfoVersionLabels(availableVersions, versionTitleHints, itemYear)
                    }
                    val selectedVersionIndex = remember(availableVersions, activeVersionId) {
                        availableVersions.indexOfFirst { it.id == activeVersionId }.takeIf { it >= 0 } ?: 0
                    }
                    var switcherRowFocused by remember { mutableStateOf(false) }
                    val versionFocusTracker = remember { FocusAttachmentCounter() }
                    Row(
                        modifier = Modifier
                            .clip(MediaInfoSwitcherShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, CineArkGlassBorder, MediaInfoSwitcherShape)
                            .focusProperties {
                                enter = {
                                    if (!switcherRowFocused && versionFocusTracker.isAttached) firstFocus else FocusRequester.Default
                                }
                            }
                            .focusGroup()
                            .onFocusChanged { switcherRowFocused = it.hasFocus }
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        availableVersions.forEachIndexed { idx, ver ->
                            val isSelected = idx == selectedVersionIndex
                            val label = versionLabels.getOrElse(idx) { ver.name }
                            MediaInfoVersionChip(
                                label = label,
                                selected = isSelected,
                                focusRequester = if (focusAssignedToVersion && isSelected) firstFocus else null,
                                onClick = { if (!isSelected) onSelectVersionId(ver.id) },
                                modifier = if (focusAssignedToVersion && isSelected) {
                                    Modifier.trackFocusAttachment(versionFocusTracker)
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }
                }
                MediaInfoCloseButton(
                    focusRequester = if (focusAssignedToClose) firstFocus else null,
                    onClick = onDismiss,
                )
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f), thickness = 1.dp)

        // 主体滚区：支持遥控器方向键翻页滚动，确保无可选音轨或展开多条字幕时均可顺畅触达底部
        val stepPx = with(LocalDensity.current) { 110.dp.toPx() }
        val coroutineScope = rememberCoroutineScope()
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (!hasSelectableAudio && spec.subtitleTracks.isEmpty() &&
                        (ev.key == Key.DirectionDown || ev.key == Key.DirectionUp)
                    ) {
                        val delta = if (ev.key == Key.DirectionDown) stepPx else -stepPx
                        val canScroll = if (delta > 0f) scrollState.canScrollForward else scrollState.canScrollBackward
                        if (canScroll) {
                            coroutineScope.launch { scrollState.animateScrollBy(delta) }
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                },
        ) {
            val minBodyHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .heightIn(min = minBodyHeight)
                    .padding(horizontal = 56.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // 左栏 5/12：视频规格
                    Column(
                        modifier = Modifier.weight(5f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                                    .clip(MediaInfoCardShape)
                                    .background(tintBg)
                                    .border(1.dp, tintBorder, MediaInfoCardShape)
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
                            var videoSectionFocused by remember { mutableStateOf(false) }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MediaInfoCardShape)
                                    .border(
                                        width = if (videoSectionFocused) 1.5.dp else 0.dp,
                                        color = if (videoSectionFocused) CineArkGoldLight else Color.Transparent,
                                        shape = MediaInfoCardShape,
                                    )
                                    .onFocusChanged { videoSectionFocused = it.isFocused || it.hasFocus }
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (ev.key) {
                                            Key.DirectionDown -> if (scrollState.canScrollForward) {
                                                coroutineScope.launch { scrollState.animateScrollBy(stepPx) }
                                                true
                                            } else false
                                            Key.DirectionUp -> if (scrollState.canScrollBackward) {
                                                coroutineScope.launch { scrollState.animateScrollBy(-stepPx) }
                                                true
                                            } else false
                                            else -> false
                                        }
                                    }
                                    .focusable()
                                    .padding(if (videoSectionFocused) 4.dp else 0.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                spec.videoTiles.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        pair.forEach { tile ->
                                            MediaInfoSpecTileCard(
                                                tile = tile,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (pair.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 右栏 7/12：音频轨道 + 字幕轨道
                    Column(
                        modifier = Modifier.weight(7f),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        if (spec.audioTracks.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "音频轨道 (${spec.audioTracks.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = DetailsAccentGold,
                                    )
                                    if (hasSelectableAudio) {
                                        Text(
                                            text = "点选同步切换",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                            color = CineArkTextSubtle,
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    var audioFocusClaimed = false
                                    spec.audioTracks.chunked(2).forEach { pair ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            pair.forEach { track ->
                                                val selectable = track.audioOrderIndex >= 0
                                                val selected = selectable && track.audioOrderIndex == effectiveSelectedAudioOrder
                                                val useFocus = focusAssignedToAudio && selectable && !audioFocusClaimed
                                                if (useFocus) audioFocusClaimed = true
                                                MediaInfoAudioCard(
                                                    track = track,
                                                    selected = selected,
                                                    selectable = selectable,
                                                    focusRequester = if (useFocus) firstFocus else null,
                                                    onClick = { if (selectable) onSelectAudioOrder(track.audioOrderIndex) },
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                            if (pair.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (spec.subtitleTracks.isNotEmpty()) {
                            val collapsedLimit = 6
                            val shownSubs = if (subsExpanded) spec.subtitleTracks else spec.subtitleTracks.take(collapsedLimit)
                            val hasHiddenSubs = spec.subtitleTracks.size > collapsedLimit
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "字幕轨道 (${spec.subtitleTracks.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = DetailsAccentGold,
                                    )
                                    if (hasHiddenSubs) {
                                        MediaInfoInlineActionText(
                                            text = if (subsExpanded) "收起其余字幕" else "展开全部 ${spec.subtitleTracks.size} 条",
                                            onClick = { subsExpanded = !subsExpanded },
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    shownSubs.chunked(2).forEach { pair ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            pair.forEach { sub ->
                                                MediaInfoSubtitleCard(
                                                    sub = sub,
                                                    modifier = Modifier.weight(1f),
                                                )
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
                }

                // 底部极弱化单行文件脚注（低调沉底，无复制按钮）
                if (!spec.fileName.isNullOrBlank() || !spec.filePath.isNullOrBlank()) {
                    MediaInfoQuietFileFooter(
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
private fun MediaInfoVersionChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .clip(MediaInfoSwitcherPillShape)
            .background(
                when {
                    focused -> ArkFocusBg
                    selected -> CineArkPrimary.copy(alpha = 0.22f)
                    else -> Color.Transparent
                },
            )
            .border(
                width = when {
                    focused -> 2.dp
                    selected -> 1.dp
                    else -> 0.dp
                },
                color = when {
                    focused -> CineArkGoldLight
                    selected -> CineArkPrimary.copy(alpha = 0.72f)
                    else -> Color.Transparent
                },
                shape = MediaInfoSwitcherPillShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { state ->
                focused = state.isFocused || state.hasFocus
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "当前片源",
                tint = CineArkGoldLight,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = when {
                focused -> ArkFocusText
                selected -> CineArkGoldLight
                else -> ArkTextSecondary
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun MediaInfoCloseButton(
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .clip(MediaInfoSwitcherShape)
            .background(if (focused) ArkFocusBg else Color.White.copy(alpha = 0.05f))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) CineArkGoldLight else CineArkGlassBorder,
                shape = MediaInfoSwitcherShape,
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "返回",
            tint = if (focused) ArkFocusText else CineArkTextBody,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "返回",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (focused) ArkFocusText else CineArkTextBody,
        )
    }
}

@Composable
private fun MediaInfoSpecTileCard(
    tile: DetailsMediaSpecTile,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(MediaInfoTileShape)
            .background(Color.White.copy(alpha = 0.045f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), MediaInfoTileShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = tile.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
            color = CineArkTextSubtle,
            maxLines = 1,
        )
        Text(
            text = tile.value,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
            fontWeight = FontWeight.SemiBold,
            color = ArkTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaInfoAudioCard(
    track: DetailsMediaAudioItem,
    selected: Boolean,
    selectable: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val cardModifier = modifier
        .clip(MediaInfoCardShape)
        .then(
            when {
                focused -> Modifier.background(ArkFocusBg, MediaInfoCardShape)
                selected -> Modifier.background(MediaInfoActiveTrackBrush, MediaInfoCardShape)
                else -> Modifier.background(Color.White.copy(alpha = 0.045f), MediaInfoCardShape)
            },
        )
        .border(
            width = if (focused) 2.dp else 1.dp,
            color = when {
                focused -> CineArkGoldLight
                selected -> CineArkPrimary.copy(alpha = 0.78f)
                else -> Color.White.copy(alpha = 0.10f)
            },
            shape = MediaInfoCardShape,
        )
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .then(
            if (selectable) {
                Modifier
                    .onFocusChanged { focused = it.isFocused || it.hasFocus }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
            } else {
                Modifier
                    .onFocusChanged { focused = it.isFocused || it.hasFocus }
                    .focusable()
            },
        )
        .padding(horizontal = 12.dp, vertical = 10.dp)

    Row(
        modifier = cardModifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = track.languageLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = if (focused) ArkFocusText else ArkTextPrimary,
                )
                track.codecLabel?.takeIf { it.isNotBlank() }?.let { codecLabel ->
                    Box(
                        modifier = Modifier
                            .clip(MediaInfoChipShape)
                            .background(CineArkInfo.copy(alpha = if (focused) 0.24f else 0.18f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = codecLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                            color = CineArkInfoSoft,
                        )
                    }
                }
                if (track.isAtmos) {
                    Box(
                        modifier = Modifier
                            .clip(MediaInfoChipShape)
                            .background(CineArkPrimary.copy(alpha = if (focused) 0.28f else 0.22f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "Atmos",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = CineArkGoldLight,
                        )
                    }
                }
                if (track.isDefault) {
                    Text(
                        text = "· 默认",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = if (focused) CineArkTextBody else ArkTextSecondary,
                    )
                }
            }
            if (track.subtitleLine.isNotBlank()) {
                Text(
                    text = track.subtitleLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = if (focused) CineArkTextBody else ArkTextSecondary,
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
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaInfoSubtitleCard(
    sub: DetailsMediaSubtitleItem,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .clip(MediaInfoCardShape)
            .background(if (focused) ArkFocusBg else Color.White.copy(alpha = 0.04f))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) CineArkGoldLight else Color.White.copy(alpha = 0.09f),
                shape = MediaInfoCardShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .focusable()
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = sub.languageLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                color = if (focused) ArkFocusText else ArkTextPrimary,
            )
            sub.codecLabel?.takeIf { it.isNotBlank() }?.let { codecLabel ->
                Box(
                    modifier = Modifier
                        .clip(MediaInfoChipShape)
                        .background(Color.White.copy(alpha = if (focused) 0.14f else 0.10f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = codecLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = if (focused) ArkFocusText else CineArkTextBody,
                    )
                }
            }
            Text(
                text = if (sub.isExternal) "外挂" else "内封",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = when {
                    sub.isExternal -> CineArkSuccessSoft
                    focused -> CineArkTextBody
                    else -> ArkTextSecondary
                },
            )
            if (sub.isDefault) {
                Text(
                    text = "· 默认",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    color = CineArkGoldLight,
                )
            }
        }
        sub.title?.takeIf { it.isNotBlank() }?.let { subTitle ->
            Text(
                text = subTitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                color = if (focused) CineArkTextBody else CineArkTextSubtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MediaInfoInlineActionText(
    text: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(MediaInfoChipShape)
            .background(if (focused) ArkFocusBg else Color.Transparent)
            .border(
                width = if (focused) 1.5.dp else 0.dp,
                color = if (focused) CineArkGoldLight else Color.Transparent,
                shape = MediaInfoChipShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp),
            fontWeight = FontWeight.Bold,
            color = if (focused) ArkFocusText else CineArkGoldLight,
        )
    }
}

@Composable
private fun MediaInfoQuietFileFooter(
    fileName: String?,
    filePath: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val primaryLine = fileName ?: filePath.orEmpty()
    val canExpand = !filePath.isNullOrBlank() && filePath != primaryLine
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
    ) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MediaInfoChipShape)
                .background(if (focused) ArkFocusBg else Color.Transparent)
                .border(
                    width = if (focused) 1.5.dp else 0.dp,
                    color = if (focused) CineArkGoldLight else Color.Transparent,
                    shape = MediaInfoChipShape,
                )
                .then(
                    if (canExpand) {
                        Modifier
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onToggle,
                            )
                    } else {
                        Modifier
                            .onFocusChanged { focused = it.isFocused || it.hasFocus }
                            .focusable()
                    },
                )
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "文件",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    color = if (focused) ArkFocusText else ArkTextSecondary,
                )
                Text(
                    text = primaryLine,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 18.sp,
                    ),
                    color = if (focused) ArkFocusText else if (expanded) CineArkTextBody else ArkTextSecondary,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (canExpand) {
                    Text(
                        text = if (expanded) "收起" else "路径 ›",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = if (focused) ArkFocusText else CineArkGoldLight,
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
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 18.sp,
                    ),
                    color = if (focused) ArkFocusText.copy(alpha = 0.80f) else ArkTextSecondary,
                    modifier = Modifier.padding(start = 34.dp),
                )
            }
        }
    }
}
