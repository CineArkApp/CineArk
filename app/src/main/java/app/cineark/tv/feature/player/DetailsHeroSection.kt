package app.cineark.tv.feature.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.cineark.tv.core.ui.theme.ArkAccentGold
import app.cineark.tv.core.ui.theme.ArkBgDeep
import app.cineark.tv.core.ui.theme.ArkFocusBg
import app.cineark.tv.core.ui.theme.ArkFocusText
import app.cineark.tv.core.ui.theme.ArkTextPrimary
import app.cineark.tv.core.ui.theme.ArkTextSecondary
import app.cineark.tv.core.ui.theme.CineArkError
import app.cineark.tv.core.ui.theme.CineArkGlassBorder
import app.cineark.tv.core.ui.theme.CineArkGlassBorderStrong
import app.cineark.tv.core.ui.theme.CineArkGlassFill
import app.cineark.tv.core.ui.theme.CineArkGlassHighlight
import app.cineark.tv.core.ui.theme.CineArkGlassHighlightStrong
import app.cineark.tv.core.ui.theme.CineArkSuccess
import app.cineark.tv.core.ui.theme.CineArkSurfaceDisabled
import app.cineark.tv.core.ui.theme.CineArkSurfaceElevated
import app.cineark.tv.core.ui.theme.CineArkTextBody
import app.cineark.tv.core.ui.theme.ImagePaletteExtractor
import app.cineark.tv.feature.metadata.AggregatedMetadata
import app.cineark.tv.feature.metadata.providers.ExternalVideoProvider
import app.cineark.tv.feature.server.LibraryItem
import app.cineark.tv.feature.server.MediaAudioTrack
import app.cineark.tv.feature.server.MediaVersion
import coil3.compose.AsyncImage

internal val DetailsSideMargin = 56.dp
private val DetailsGlassBg = CineArkGlassHighlight
private val DetailsGlassBorder = CineArkGlassBorderStrong
internal val DetailsAccentGold = ArkAccentGold
internal val DetailsBgBrush = Brush.verticalGradient(
    colors = listOf(CineArkSurfaceElevated, ArkBgDeep),
)
private val DetailsLeftScrimBrush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0f to ArkBgDeep.copy(alpha = 0.92f),
        0.44f to ArkBgDeep.copy(alpha = 0.72f),
        0.74f to ArkBgDeep.copy(alpha = 0.21f),
        1f to Color.Transparent,
    ),
)
private val DetailsBottomScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.55f to ArkBgDeep.copy(alpha = 0.60f),
        1f to ArkBgDeep.copy(alpha = 0.96f),
    ),
)
internal val DetailsPillShape = RoundedCornerShape(50)
internal val DetailsCardShape10 = RoundedCornerShape(10.dp)
private val DetailsFocusScaleSpec = tween<Float>(durationMillis = 130, easing = FastOutSlowInEasing)

@Composable
internal fun BoxScope.DetailsBackdropLayer(
    backdrop: String?,
    ambientColor: Color,
    scrollState: ScrollState,
    onBackdropGlowColor: (Color?) -> Unit,
) {
    // 整屏高清背景剧照
    if (backdrop != null) {
        AsyncImage(
            model = backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = { success ->
                ImagePaletteExtractor.cacheFromCoilImageAsync(backdrop, success.result.image)
                onBackdropGlowColor(ImagePaletteExtractor.peekCachedColor(backdrop))
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    // 左侧映画暗角渐变（保主标题与简介极高对比度）
    Box(
        Modifier
            .fillMaxSize()
            .background(DetailsLeftScrimBrush),
    )
    // 底部柔和暗渐层
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(320.dp)
            .background(DetailsBottomScrimBrush),
    )
    // 向下滚动时在绘制阶段平滑压暗并融入动态主色氛围底（零组合态整页重组）。
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val dim = (scrollState.value / 320f).coerceIn(0f, 1f)
                if (dim > 0.01f) {
                    drawRect(ambientColor.copy(alpha = dim * 0.56f))
                    drawRect(ArkBgDeep.copy(alpha = dim * 0.72f))
                }
            },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailsHeroSection(
    item: LibraryItem?,
    md: AggregatedMetadata?,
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
    detailsPreviewEpisode: LibraryItem?,
    hasEpisodes: Boolean,
    externalVideos: List<ExternalVideoProvider.ExternalVideo>,
    isFavorite: Boolean,
    isPlayed: Boolean,
    showCrossServerPanel: Boolean,
    isCompactMobile: Boolean,
    sideMargin: Dp,
    playFocus: FocusRequester,
    versionCapsuleFocus: FocusRequester,
    audioCapsuleFocus: FocusRequester,
    crossServerButtonFocus: FocusRequester,
    overviewBoxFocus: FocusRequester,
    onHeroFocusChanged: (Boolean) -> Unit,
    onOpenOverviewReader: () -> Unit,
    onOpenVersionPanel: () -> Unit,
    onOpenAudioPanel: () -> Unit,
    onPlay: (MediaVersion?, MediaAudioTrack?) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onOpenCrossServer: () -> Unit,
    onPlayExternal: (String) -> Unit,
    onJumpDownToEpisodes: () -> Unit,
) {
    // 首屏 Hero 区（minHeight=432dp，防止双胶囊出现时顶边裁切，底部干净托出选集标题与分段胶囊）
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (isCompactMobile) 310.dp else 432.dp)
            .onFocusChanged { onHeroFocusChanged(it.hasFocus) },
    ) {
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(if (isCompactMobile) 1f else 0.58f)
                .padding(
                    start = sideMargin,
                    end = if (isCompactMobile) sideMargin else 24.dp,
                    top = if (isCompactMobile) 64.dp else 28.dp,
                    bottom = if (isCompactMobile) 18.dp else 26.dp,
                ),
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (!eyebrowText.isNullOrBlank()) {
                Text(
                    text = eyebrowText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = DetailsAccentGold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
            }

            var logoFailed by remember(item?.id, item?.logoUrl) { mutableStateOf(false) }
            if (!item?.logoUrl.isNullOrBlank() && !logoFailed) {
                AsyncImage(
                    model = item?.logoUrl,
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .width(if (isCompactMobile) 210.dp else 290.dp)
                        .height(if (isCompactMobile) 54.dp else 74.dp),
                )
            } else {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = if (isCompactMobile) 24.sp else 34.sp,
                        lineHeight = if (isCompactMobile) 30.sp else 40.sp,
                    ),
                    fontWeight = FontWeight.Bold,
                    color = ArkTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 多源评分徽章行（按设置页勾选来源显示：豆瓣 / IMDb / TMDB / 烂番茄 / Bangumi / 媒体库）
            if (ratingBadges.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ratingBadges.forEach { badge ->
                        DetailsSourceRatingBadge(badge = badge)
                    }
                }
            }

            // 年份 · 时长 · 类型 · 分级
            if (metaTextLine.isNotBlank()) {
                Spacer(Modifier.height(if (ratingBadges.isNotEmpty()) 8.dp else 10.dp))
                Text(
                    text = metaTextLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CineArkTextBody,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 始终完整展示当前生效版本与音轨的规格胶囊（切换版本/音轨后实时同步更新）
            val staticSpecs = remember(activeVersion, activeAudio, mediaOwner, item, hasMultiVersion) {
                buildDetailsSpecBadges(
                    activeVersion = activeVersion,
                    activeAudio = activeAudio,
                    mediaOwner = mediaOwner,
                    item = item,
                    hasMultiVersion = hasMultiVersion,
                )
            }
            if (staticSpecs.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                if (isCompactMobile) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        staticSpecs.forEach { spec ->
                            DetailsGlassBadge(text = spec)
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        staticSpecs.forEach { spec ->
                            DetailsGlassBadge(text = spec)
                        }
                    }
                }
            }

            // 剧情简介（聚焦柔和玻璃框，按确认展开全文）
            overview?.let { ovText ->
                Spacer(Modifier.height(12.dp))
                var ovFocused by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .clip(DetailsCardShape10)
                        .background(if (ovFocused) CineArkGlassBorder else Color.Transparent)
                        .border(
                            width = if (ovFocused) 1.dp else 0.dp,
                            color = if (ovFocused) CineArkGlassBorderStrong else Color.Transparent,
                            shape = DetailsCardShape10,
                        )
                        .focusRequester(overviewBoxFocus)
                        .onFocusChanged { f -> ovFocused = f.isFocused || f.hasFocus }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onOpenOverviewReader() }
                        .padding(horizontal = if (ovFocused) 10.dp else 0.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = ovText,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        color = if (ovFocused) Color.White else CineArkTextBody,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "展开全文 ›",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ovFocused) DetailsAccentGold else ArkTextSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            // 方案 B 起播前预选双胶囊（仅有多片源/多音轨时自动露出，无则彻底隐藏）
            if (hasMultiVersion || hasMultiAudio) {
                Spacer(Modifier.height(14.dp))
                if (isCompactMobile) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hasMultiVersion && activeVersion != null) {
                            DetailsSelectorCapsule(
                                icon = Icons.Filled.Layers,
                                text = formatVersionCapsuleLabel(activeVersion),
                                onClick = onOpenVersionPanel,
                                modifier = Modifier.focusRequester(versionCapsuleFocus),
                            )
                        }
                        if (hasMultiAudio && activeAudio != null) {
                            DetailsSelectorCapsule(
                                icon = Icons.Rounded.Audiotrack,
                                text = formatAudioTrackCapsuleLabel(activeAudio),
                                onClick = onOpenAudioPanel,
                                modifier = Modifier.focusRequester(audioCapsuleFocus),
                            )
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasMultiVersion && activeVersion != null) {
                            DetailsSelectorCapsule(
                                icon = Icons.Filled.Layers,
                                text = formatVersionCapsuleLabel(activeVersion),
                                onClick = onOpenVersionPanel,
                                modifier = Modifier.focusRequester(versionCapsuleFocus),
                            )
                        }
                        if (hasMultiAudio && activeAudio != null) {
                            DetailsSelectorCapsule(
                                icon = Icons.Rounded.Audiotrack,
                                text = formatAudioTrackCapsuleLabel(activeAudio),
                                onClick = onOpenAudioPanel,
                                modifier = Modifier.focusRequester(audioCapsuleFocus),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                Spacer(Modifier.height(18.dp))
            }

            // 高反差操作栏（矢量播放图标 + 聚焦纯白发光 / 未聚焦玻璃暗底）
            val playLabel = resolveDetailsPlayButtonLabel(
                item = item,
                currentWatchingEpisode = currentWatchingEpisode,
                detailsPreviewEpisode = detailsPreviewEpisode,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (hasEpisodes && externalVideos.isEmpty()) {
                    Modifier.onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                            onJumpDownToEpisodes()
                            true
                        } else false
                    }
                } else Modifier,
            ) {
                DetailsPrimaryPill(
                    text = playLabel,
                    onClick = { onPlay(activeVersion, activeAudio) },
                    enabled = item != null,
                    modifier = Modifier.focusRequester(playFocus),
                )
                DetailsIconButton(
                    icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "收藏",
                    activeTint = if (isFavorite) CineArkError else null,
                    onClick = onToggleFavorite,
                )
                DetailsIconButton(
                    icon = Icons.Filled.CheckCircle,
                    contentDescription = "已看",
                    activeTint = if (isPlayed) CineArkSuccess else null,
                    onClick = onTogglePlayed,
                )
                DetailsIconButton(
                    icon = Icons.AutoMirrored.Filled.ManageSearch,
                    contentDescription = "搜索其它版本",
                    activeTint = if (showCrossServerPanel) DetailsAccentGold else null,
                    modifier = Modifier.focusRequester(crossServerButtonFocus),
                    onClick = onOpenCrossServer,
                )
            }

            if (externalVideos.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (hasEpisodes) {
                                Modifier.onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown) {
                                        onJumpDownToEpisodes()
                                        true
                                    } else false
                                }
                            } else Modifier,
                        ),
                ) {
                    externalVideos.forEach { v ->
                        DetailsSecondaryPill(
                            text = v.quality ?: v.source,
                            onClick = { onPlayExternal(v.url) },
                        )
                    }
                }
            }
        }

        // 右下角极简主创呼应（两行平衡 16:9 左右重心）
        val studiosLine = item?.studios?.takeIf { it.isNotEmpty() }?.take(2)?.joinToString(" / ")
        val castLine = item?.people?.takeIf { it.isNotEmpty() }?.take(3)?.joinToString("、")
            ?: md?.cast?.takeIf { it.isNotEmpty() }?.take(3)?.joinToString("、") { it.name }
        if (!isCompactMobile && (!studiosLine.isNullOrBlank() || !castLine.isNullOrBlank())) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .fillMaxWidth(0.32f)
                    .padding(end = sideMargin, bottom = 32.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!studiosLine.isNullOrBlank()) {
                    CreditMiniRow(label = "制作", value = studiosLine)
                }
                if (!castLine.isNullOrBlank()) {
                    CreditMiniRow(label = "主演", value = castLine)
                }
            }
        }
    }
}

@Composable
private fun CreditMiniRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ArkTextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = CineArkTextBody,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 方案 B 起播前预选毛玻璃胶囊（高 34dp，左侧图标 + 规格文案 + 右侧下拉三角）。 */
@Composable
private fun DetailsSelectorCapsule(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsSelScale",
    )
    Row(
        modifier = modifier
            .height(34.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(if (focused) ArkFocusBg else CineArkGlassFill)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) Color.White else CineArkGlassBorderStrong,
                shape = DetailsPillShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextPrimary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = if (focused) ArkFocusText else ArkTextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** 主按钮药丸：矢量 Play 图标；聚焦=纯白发光底+深黑字，未聚焦=通透毛玻璃底+白字。 */
@Composable
private fun DetailsPrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused && enabled) 1.06f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsPrimaryScale",
    )
    Row(
        modifier = modifier
            .height(46.dp)
            .zIndex(if (focused && enabled) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(
                when {
                    !enabled -> CineArkSurfaceDisabled
                    focused -> ArkFocusBg
                    else -> CineArkGlassHighlightStrong
                },
            )
            .border(
                width = if (focused && enabled) 2.dp else 1.dp,
                color = if (focused && enabled) Color.White else CineArkGlassBorderStrong,
                shape = DetailsPillShape,
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = when {
                !enabled -> ArkTextSecondary
                focused -> ArkFocusText
                else -> Color.White
            },
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
            fontWeight = FontWeight.Bold,
            color = when {
                !enabled -> ArkTextSecondary
                focused -> ArkFocusText
                else -> Color.White
            },
        )
    }
}

/** 次要按钮药丸：通透玻璃底 + 白字；聚焦切纯白底深黑字。 */
@Composable
private fun DetailsSecondaryPill(
    text: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsSecondaryScale",
    )
    Row(
        modifier = modifier
            .height(46.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(DetailsPillShape)
            .background(if (focused) ArkFocusBg else DetailsGlassBg)
            .border(1.dp, if (focused) Color.White else DetailsGlassBorder, DetailsPillShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) ArkFocusText else Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) ArkFocusText else ArkTextPrimary,
        )
    }
}

/** 毛玻璃圆形图标键（收藏/已看/跨服搜源）。 */
@Composable
private fun DetailsIconButton(
    icon: ImageVector,
    contentDescription: String,
    activeTint: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.10f else 1f,
        animationSpec = DetailsFocusScaleSpec,
        label = "detailsIconScale",
    )
    Box(
        modifier
            .size(46.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(if (focused) ArkFocusBg else DetailsGlassBg)
            .border(1.dp, if (focused) Color.White else DetailsGlassBorder, CircleShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                focused -> ArkFocusText
                activeTint != null -> activeTint
                else -> Color.White
            },
            modifier = Modifier.size(21.dp),
        )
    }
}
